/*
 * WorldGuard, a suite of tools for Minecraft
 * Copyright (C) sk89q <http://www.sk89q.com>
 * Copyright (C) WorldGuard team and contributors
 *
 * This program is free software: you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published by the
 * Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public License
 * for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */

package com.sk89q.worldguard.protection.managers.index;

import com.google.common.base.Predicate;
import com.google.common.base.Supplier;
import com.sk89q.worldedit.Vector;
import com.sk89q.worldedit.Vector2D;
import com.sk89q.worldguard.bukkit.lang.Messages;
import com.sk89q.worldguard.protection.managers.RegionDifference;
import com.sk89q.worldguard.protection.managers.RemovalStrategy;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.google.common.base.Preconditions.checkNotNull;
import static com.sk89q.worldguard.util.Normal.normalize;

/**
 * An index that stores regions in a hash map, which allows for fast lookup
 * by ID but O(n) performance for spatial queries.
 *
 * <p>This implementation supports concurrency to the extent that
 * a {@link ConcurrentMap} does.</p>
 */
public class HashMapIndex extends AbstractRegionIndex implements ConcurrentRegionIndex {

    private static final Logger logger = Logger.getLogger(HashMapIndex.class.getName());

    private final ConcurrentMap<String, ProtectedRegion> regions = new ConcurrentHashMap<String, ProtectedRegion>();
    private Set<ProtectedRegion> removed = new HashSet<ProtectedRegion>();
    private final Object lock = new Object();

    /**
     * Called to rebuild the index after changes.
     */
    protected void rebuildIndex() {
        // Can be implemented by subclasses
    }

    protected final Object getIndexLock() {
        return lock;
    }

    /**
     * Perform the add operation.
     *
     * @param region the region
     */
    private void performAdd(ProtectedRegion region) {
        checkNotNull(region);
        
        region.setDirty(true);

        synchronized (lock) {
            String normalId = normalize(region.getId());

            ProtectedRegion parent = region.getParent();
            if (parent != null) {
                ProtectedRegion indexedParent = regions.get(normalize(parent.getId()));
                if (indexedParent == null) {
                    performAdd(parent);
                } else if (indexedParent != parent) {
                    rebindParent(region, indexedParent);
                }
            }

            ProtectedRegion existing = regions.put(normalId, region);
            if (existing != null && existing != region) {
                // Children must inherit from the new region after a redefine.
                for (ProtectedRegion child : regions.values()) {
                    ProtectedRegion currentParent = child.getParent();
                    if (currentParent != null && currentParent != region
                            && normalize(currentParent.getId()).equals(normalId)) {
                        rebindParent(child, region);
                    }
                }

                // A temporary replacement cannot overwrite the previous entry on disk.
                if (!existing.isTransient() && (region.isTransient() || !existing.getId().equals(region.getId()))) {
                    removed.add(existing);
                }
            }

            if (!region.isTransient()) {
                removed.remove(region);
            }
        }
    }

    private void rebindParent(ProtectedRegion child, ProtectedRegion parent) {
        try {
            child.setParent(parent);
        } catch (ProtectedRegion.CircularInheritanceException e) {
            child.clearParent();
            logger.log(Level.WARNING, Messages.text("region.storage.index.parent-cycle", "Cannot rebind parent '%1%' of region '%2%' because it would create a cycle", parent.getId(), child.getId()), e);
        }
    }

    @Override
    public void addAll(Collection<ProtectedRegion> regions) {
        checkNotNull(regions);
        
        synchronized (lock) {
            for (ProtectedRegion region : regions) {
                performAdd(region);
            }

            rebuildIndex();
        }
    }

    @Override
    public void bias(Vector2D chunkPosition) {
        // Nothing to do
    }

    @Override
    public void biasAll(Collection<Vector2D> chunkPositions) {
        // Nothing to do
    }

    @Override
    public void forget(Vector2D chunkPosition) {
        // Nothing to do
    }

    @Override
    public void forgetAll() {
        // Nothing to do
    }

    @Override
    public void add(ProtectedRegion region) {
        synchronized (lock) {
            performAdd(region);

            rebuildIndex();
        }
    }

    @Override
    public Set<ProtectedRegion> remove(String id, RemovalStrategy strategy) {
        checkNotNull(id);
        checkNotNull(strategy);

        Set<ProtectedRegion> removedSet = new LinkedHashSet<ProtectedRegion>();

        synchronized (lock) {
            String normalId = normalize(id);
            ProtectedRegion removed = regions.remove(normalId);

            if (removed != null) {
                removedSet.add(removed);

                Iterator<ProtectedRegion> it = regions.values().iterator();

                // Handle children
                while (it.hasNext()) {
                    ProtectedRegion current = it.next();
                    ProtectedRegion parent = current.getParent();

                    if (strategy == RemovalStrategy.REMOVE_CHILDREN) {
                        while (parent != null && !normalize(parent.getId()).equals(normalId)) {
                            parent = parent.getParent();
                        }
                        if (parent != null) {
                            removedSet.add(current);
                            it.remove();
                        }
                    } else if (parent != null && normalize(parent.getId()).equals(normalId)) {
                        current.clearParent();
                    }
                }
            }

            for (ProtectedRegion deleted : removedSet) {
                if (!deleted.isTransient()) {
                    this.removed.add(deleted);
                }
            }

            rebuildIndex();
        }

        return removedSet;
    }

    /**
     * Remove a tree only when it still contains the exact region objects approved by the caller.
     * Keep the validation and removal within the same index lock.
     */
    public Set<ProtectedRegion> removeApprovedTree(String id, Set<ProtectedRegion> approved) {
        checkNotNull(approved);
        String normalId = normalize(checkNotNull(id));
        synchronized (lock) {
            ProtectedRegion root = regions.get(normalId);
            if (root == null || !approved.contains(root)) {
                return Collections.emptySet();
            }

            int treeSize = 1;
            for (ProtectedRegion current : regions.values()) {
                for (ProtectedRegion parent = current.getParent(); parent != null; parent = parent.getParent()) {
                    if (normalize(parent.getId()).equals(normalId)) {
                        if (!approved.contains(current)) {
                            return Collections.emptySet();
                        }
                        treeSize++;
                        break;
                    }
                }
            }
            if (treeSize != approved.size()) {
                return Collections.emptySet();
            }
            return remove(id, RemovalStrategy.REMOVE_CHILDREN);
        }
    }

    @Override
    public boolean contains(String id) {
        return regions.containsKey(normalize(id));
    }

    @Nullable
    @Override
    public ProtectedRegion get(String id) {
        return regions.get(normalize(id));
    }

    @Override
    public void apply(Predicate<ProtectedRegion> consumer) {
        for (ProtectedRegion region : regions.values()) {
            if (!consumer.apply(region)) {
                break;
            }
        }
    }

    @Override
    public void applyContaining(final Vector position, final Predicate<ProtectedRegion> consumer) {
        apply(new Predicate<ProtectedRegion>() {
            @Override
            public boolean apply(ProtectedRegion region) {
                return !region.contains(position) || consumer.apply(region);
            }
        });
    }

    @Override
    public void applyIntersecting(ProtectedRegion region, Predicate<ProtectedRegion> consumer) {
        for (ProtectedRegion found : region.getIntersectingRegions(regions.values())) {
            if (!consumer.apply(found)) {
                break;
            }
        }
    }

    @Override
    public int size() {
        return regions.size();
    }

    @Override
    public RegionDifference getAndClearDifference() {
        synchronized (lock) {
            Set<ProtectedRegion> changed = new HashSet<ProtectedRegion>();
            Set<ProtectedRegion> removed = this.removed;

            for (ProtectedRegion region : regions.values()) {
                if (region.getAndClearDirty()) {
                    changed.add(region);
                }
            }

            this.removed = new HashSet<ProtectedRegion>();

            return new RegionDifference(changed, removed);
        }
    }

    @Override
    public void setDirty(RegionDifference difference) {
        synchronized (lock) {
            for (ProtectedRegion changed : difference.getChanged()) {
                ProtectedRegion current = regions.get(normalize(changed.getId()));
                if (current != null) {
                    current.setDirty(true);
                }
            }
            for (ProtectedRegion deleted : difference.getRemoved()) {
                ProtectedRegion current = regions.get(normalize(deleted.getId()));
                if (current != null && current.getId().equals(deleted.getId()) && !current.isTransient()) {
                    // A new region with the same ID superseded the failed deletion.
                    removed.remove(deleted);
                    current.setDirty(true);
                } else {
                    removed.add(deleted);
                }
            }
        }
    }

    @Override
    public Collection<ProtectedRegion> values() {
        return Collections.unmodifiableCollection(regions.values());
    }

    @Override
    public boolean isDirty() {
        synchronized (lock) {
            if (!removed.isEmpty()) {
                return true;
            }

            for (ProtectedRegion region : regions.values()) {
                if (region.isDirty()) {
                    return true;
                }
            }
        }

        return false;
    }

    @Override
    public void setDirty(boolean dirty) {
        synchronized (lock) {
            if (!dirty) {
                removed.clear();
            }

            for (ProtectedRegion region : regions.values()) {
                region.setDirty(dirty);
            }
        }
    }

    /**
     * A factory for new instances using this index.
     */
    public static final class Factory implements Supplier<HashMapIndex> {
        @Override
        public HashMapIndex get() {
            return new HashMapIndex();
        }
    }

}

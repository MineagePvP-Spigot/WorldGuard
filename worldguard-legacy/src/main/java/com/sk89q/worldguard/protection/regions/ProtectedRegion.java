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

package com.sk89q.worldguard.protection.regions;

import com.google.common.collect.Lists;
import com.sk89q.worldedit.BlockVector;
import com.sk89q.worldedit.BlockVector2D;
import com.sk89q.worldedit.Vector;
import com.sk89q.worldguard.LocalPlayer;
import com.sk89q.worldguard.domains.DefaultDomain;
import com.sk89q.worldguard.protection.flags.Flag;
import com.sk89q.worldguard.protection.flags.registry.UnknownFlag;
import com.sk89q.worldguard.protection.managers.storage.RegionDatabaseUtils;
import com.sk89q.worldguard.util.ChangeTracked;
import com.sk89q.worldguard.util.Normal;

import javax.annotation.Nullable;
import java.awt.geom.Area;
import java.awt.geom.Line2D;
import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * Represents a region that can be indexed and have spatial queries performed
 * against it.
 *
 * <p>Instances can be modified and access from several threads at a time.</p>
 */
public abstract class ProtectedRegion implements ChangeTracked, Comparable<ProtectedRegion> {

    public static final String GLOBAL_REGION = "__global__";
    private static final AtomicLong BOUNDS_REVISION = new AtomicLong();
    private static final Pattern VALID_ID_PATTERN = Pattern.compile("^[A-Za-z0-9_,'\\-\\+/]{1,}$");

    protected volatile BlockVector min;
    protected volatile BlockVector max;

    private final String id;
    private final boolean transientRegion;
    private volatile int priority = 0;
    private volatile ProtectedRegion parent;
    // A temporary ancestor may be reparented without setParent being called
    // on this child. Track the link that the storage drivers actually serialize.
    private volatile String collectedParentId;
    private volatile DefaultDomain owners = new DefaultDomain();
    private volatile DefaultDomain members = new DefaultDomain();
    private final AtomicBoolean dirty = new AtomicBoolean(true);
    private final DirtyFlagMap flags = new DirtyFlagMap();

    /**
     * Construct a new instance of this region.
     *
     * @param id the name of this region
     * @param transientRegion whether this region should only be kept in memory and not be saved
     * @throws IllegalArgumentException thrown if the ID is invalid (see {@link #isValidId(String)}
     */
    ProtectedRegion(String id, boolean transientRegion) { // Package private because we can't have people creating their own region types
        checkNotNull(id);

        if (!isValidId(id)) {
            throw new IllegalArgumentException("Invalid region ID: " + id);
        }

        this.id = Normal.normalize(id);
        this.transientRegion = transientRegion;
    }

    /**
     * Set the minimum and maximum points of the bounding box for a region
     *
     * @param points the points to set with at least one entry
     */
    protected void setMinMaxPoints(List<Vector> points) {
        int minX = points.get(0).getBlockX();
        int minY = points.get(0).getBlockY();
        int minZ = points.get(0).getBlockZ();
        int maxX = minX;
        int maxY = minY;
        int maxZ = minZ;

        for (Vector v : points) {
            int x = v.getBlockX();
            int y = v.getBlockY();
            int z = v.getBlockZ();

            if (x < minX) minX = x;
            if (y < minY) minY = y;
            if (z < minZ) minZ = z;

            if (x > maxX) maxX = x;
            if (y > maxY) maxY = y;
            if (z > maxZ) maxZ = z;
        }

        BlockVector previousMin = min;
        BlockVector previousMax = max;
        BlockVector nextMin = new BlockVector(minX, minY, minZ);
        BlockVector nextMax = new BlockVector(maxX, maxY, maxZ);
        min = nextMin;
        max = nextMax;
        if (previousMin != null && previousMax != null
                && (!previousMin.equals(nextMin) || !previousMax.equals(nextMax))) {
            BOUNDS_REVISION.incrementAndGet();
        }
        setDirty(true);
    }

    /**
     * Get the revision used to invalidate spatial snapshots after a region's bounds change.
     *
     * @return the current revision
     */
    public static long getBoundsRevision() {
        return BOUNDS_REVISION.get();
    }

    /**
     * Gets the name of this region
     *
     * @return the name
     */
    public String getId() {
        return id;
    }

    /**
     * Return whether this type of region encompasses physical area.
     *
     * @return Whether physical area is encompassed
     */
    public abstract boolean isPhysicalArea();

    /**
     * Get a vector containing the smallest X, Y, and Z components for the
     * corner of the axis-aligned bounding box that contains this region.
     *
     * @return the minimum point
     */
    public BlockVector getMinimumPoint() {
        return min;
    }

    /**
     * Get a vector containing the highest X, Y, and Z components for the
     * corner of the axis-aligned bounding box that contains this region.
     *
     * @return the maximum point
     */
    public BlockVector getMaximumPoint() {
        return max;
    }

    /**
     * Get the priority of the region, where higher numbers indicate a higher
     * priority.
     *
     * @return the priority
     */
    public int getPriority() {
        return priority;
    }

    /**
     * Set the priority of the region, where higher numbers indicate a higher
     * priority.
     *
     * @param priority the priority to set
     */
    public void setPriority(int priority) {
        this.priority = priority;
        setDirty(true);
    }

    /**
     * Get the parent of the region, if one exists.
     *
     * @return the parent, or {@code null}
     */
    @Nullable
    public ProtectedRegion getParent() {
        return parent;
    }

    /**
     * Set the parent of this region. This checks to make sure that it will
     * not result in circular inheritance.
     *
     * @param parent the new parent
     * @throws CircularInheritanceException when circular inheritance is detected
     */
    public void setParent(@Nullable ProtectedRegion parent) throws CircularInheritanceException {
        if (parent == null) {
            clearParent();
            return;
        }

        if (parent == this) {
            throw new CircularInheritanceException();
        }

        ProtectedRegion p = parent.getParent();
        while (p != null) {
            if (p == this) {
                throw new CircularInheritanceException();
            }
            p = p.getParent();
        }

        this.parent = parent;
        setDirty(true);
    }

    /**
     * Clear the parent (set the parent to {@code null}).
     */
    public void clearParent() {
        this.parent = null;
        setDirty(true);
    }

    /**
     * Get the domain that contains the owners of this region.
     *
     * @return the domain
     */
    public DefaultDomain getOwners() {
        return owners;
    }

    /**
     * Set the owner domain.
     *
     * @param owners the new domain
     */
    public void setOwners(DefaultDomain owners) {
        checkNotNull(owners);
        this.owners = new DefaultDomain(owners);
        setDirty(true);
    }

    /**
     * Get the domain that contains the members of this region, which does
     * not automatically include the owners.
     *
     * @return the members
     */
    public DefaultDomain getMembers() {
        return members;
    }

    /**
     * Set the members domain.
     *
     * @param members the new domain
     */
    public void setMembers(DefaultDomain members) {
        checkNotNull(members);
        this.members = new DefaultDomain(members);
        setDirty(true);
    }

    /**
     * Checks whether a region has members or owners.
     *
     * @return whether there are members or owners
     */
    public boolean hasMembersOrOwners() {
        return owners.size() > 0 || members.size() > 0;
    }

    /**
     * Checks whether a player is an owner of region or any of its parents.
     *
     * @param player player to check
     * @return whether an owner
     */
    public boolean isOwner(LocalPlayer player) {
        checkNotNull(player);

        if (owners.contains(player)) {
            return true;
        }

        ProtectedRegion curParent = getParent();
        while (curParent != null) {
            if (curParent.getOwners().contains(player)) {
                return true;
            }

            curParent = curParent.getParent();
        }

        return false;
    }

    /**
     * Checks whether a player is an owner of region or any of its parents.
     *
     * @param playerName player name to check
     * @return whether an owner
     * @deprecated Names are deprecated
     */
    @Deprecated
    public boolean isOwner(String playerName) {
        checkNotNull(playerName);

        if (owners.contains(playerName)) {
            return true;
        }

        ProtectedRegion curParent = getParent();
        while (curParent != null) {
            if (curParent.getOwners().contains(playerName)) {
                return true;
            }

            curParent = curParent.getParent();
        }

        return false;
    }

    /**
     * Checks whether a player is a member OR OWNER of the region
     * or any of its parents.
     *
     * @param player player to check
     * @return whether an owner or member
     */
    public boolean isMember(LocalPlayer player) {
        checkNotNull(player);

        if (isOwner(player)) {
            return true;
        }

        if (members.contains(player)) {
            return true;
        }

        ProtectedRegion curParent = getParent();
        while (curParent != null) {
            if (curParent.getMembers().contains(player)) {
                return true;
            }

            curParent = curParent.getParent();
        }

        return false;
    }

    /**
     * Checks whether a player is a member OR OWNER of the region
     * or any of its parents.
     *
     * @param playerName player name to check
     * @return whether an owner or member
     * @deprecated Names are deprecated
     */
    @Deprecated
    public boolean isMember(String playerName) {
        checkNotNull(playerName);

        if (isOwner(playerName)) {
            return true;
        }

        if (members.contains(playerName)) {
            return true;
        }

        ProtectedRegion curParent = getParent();
        while (curParent != null) {
            if (curParent.getMembers().contains(playerName)) {
                return true;
            }

            curParent = curParent.getParent();
        }

        return false;
    }

    /**
     * Checks whether a player is a member of the region or any of its parents.
     *
     * @param player player to check
     * @return whether an member
     */
    public boolean isMemberOnly(LocalPlayer player) {
        checkNotNull(player);

        if (members.contains(player)) {
            return true;
        }

        ProtectedRegion curParent = getParent();
        while (curParent != null) {
            if (curParent.getMembers().contains(player)) {
                return true;
            }

            curParent = curParent.getParent();
        }

        return false;
    }

    /**
     * Get a flag's value.
     *
     * @param flag the flag to check
     * @return the value or null if isn't defined
     * @param <T> the flag type
     * @param <V> the type of the flag's value
     */
    @SuppressWarnings("unchecked")
    @Nullable
    public <T extends Flag<V>, V> V getFlag(T flag) {
        checkNotNull(flag);

        Object obj = flags.get(flag);
        V val;

        if (obj != null) {
            val = (V) obj;
        } else {
            return null;
        }

        return val;
    }

    /**
     * Set a flag's value.
     *
     * @param flag the flag to check
     * @param val the value to set
     * @param <T> the flag type
     * @param <V> the type of the flag's value
     */
    public <T extends Flag<V>, V> void setFlag(T flag, @Nullable V val) {
        checkNotNull(flag);
        if (val == null) {
            flags.removeRawValue(flag);
            flags.remove(flag);
        } else {
            flags.put(flag, val);
        }
        setDirty(true);
    }

    /**
     * Get the map of flags.
     *
     * @return the map of flags currently used for this region
     */
    public Map<Flag<?>, Object> getFlags() {
        return flags;
    }

    /**
     * Set the map of flags.
     *
     * <p>A copy of the map will be used.</p>
     *
     * @param flags the flags to set
     */
    public void setFlags(Map<Flag<?>, Object> flags) {
        checkNotNull(flags);

        this.flags.replaceContents(flags);
        setDirty(true);
    }

    /**
     * The legacy API exposes a writable flag map, including its collection views.
     * Persist changes regardless of which of those entry points a plugin uses.
     */
    private final class DirtyFlagMap extends AbstractMap<Flag<?>, Object>
            implements ConcurrentMap<Flag<?>, Object> {
        private volatile ConcurrentMap<Flag<?>, Object> values = new ConcurrentHashMap<Flag<?>, Object>();
        private Map<Flag<?>, Collection<?>> savedCollections = Collections.emptyMap();

        private Map<Flag<?>, Collection<?>> snapshotCollections() {
            Map<Flag<?>, Collection<?>> snapshot = new HashMap<Flag<?>, Collection<?>>();
            for (Entry<Flag<?>, Object> entry : values.entrySet()) {
                Object value = entry.getValue();
                if (value instanceof Set<?>) {
                    snapshot.put(entry.getKey(), new HashSet<Object>((Set<?>) value));
                } else if (value instanceof Collection<?>) {
                    snapshot.put(entry.getKey(), new ArrayList<Object>((Collection<?>) value));
                }
            }
            return snapshot;
        }

        synchronized boolean collectionsChanged() {
            try {
                return !savedCollections.equals(snapshotCollections());
            } catch (ConcurrentModificationException e) {
                // The owner of a mutable flag value may still be editing it.
                return true;
            }
        }

        synchronized boolean collectChangedCollections() {
            try {
                Map<Flag<?>, Collection<?>> snapshot = snapshotCollections();
                boolean changed = !savedCollections.equals(snapshot);
                savedCollections = snapshot;
                return changed;
            } catch (ConcurrentModificationException e) {
                // Keep the last usable snapshot so a later save still detects the change.
                return true;
            }
        }

        void replaceContents(Map<Flag<?>, Object> replacement) {
            values = new ConcurrentHashMap<Flag<?>, Object>(replacement);
        }

        void removeRawValue(Flag<?> flag) {
            ConcurrentMap<Flag<?>, Object> current = values;
            for (Flag<?> stored : current.keySet()) {
                if (stored != flag && stored instanceof UnknownFlag
                        && stored.getName().equalsIgnoreCase(flag.getName())
                        && current.remove(stored) != null) {
                    dirty.set(true);
                }
            }
        }

        @Override
        public Object get(Object key) {
            return values.get(key);
        }

        @Override
        public boolean containsKey(Object key) {
            return values.containsKey(key);
        }

        @Override
        public int size() {
            return values.size();
        }

        @Override
        public Object put(Flag<?> flag, Object value) {
            Object previous = values.put(flag, value);
            removeRawValue(flag);
            dirty.set(true);
            return previous;
        }

        @Override
        public Object putIfAbsent(Flag<?> flag, Object value) {
            Object previous = values.putIfAbsent(flag, value);
            if (previous == null) {
                removeRawValue(flag);
                dirty.set(true);
            }
            return previous;
        }

        @Override
        public Object remove(Object key) {
            Object previous = values.remove(key);
            if (previous != null) {
                dirty.set(true);
            }
            return previous;
        }

        @Override
        public boolean remove(Object key, Object value) {
            boolean removed = values.remove(key, value);
            if (removed) {
                dirty.set(true);
            }
            return removed;
        }

        @Override
        public Object replace(Flag<?> flag, Object value) {
            Object previous = values.replace(flag, value);
            if (previous != null) {
                removeRawValue(flag);
                dirty.set(true);
            }
            return previous;
        }

        @Override
        public boolean replace(Flag<?> flag, Object oldValue, Object newValue) {
            boolean replaced = values.replace(flag, oldValue, newValue);
            if (replaced) {
                removeRawValue(flag);
                dirty.set(true);
            }
            return replaced;
        }

        @Override
        public void clear() {
            values.clear();
            dirty.set(true);
        }

        @Override
        public Set<Entry<Flag<?>, Object>> entrySet() {
            return new AbstractSet<Entry<Flag<?>, Object>>() {
                @Override
                public int size() {
                    return values.size();
                }

                @Override
                public Iterator<Entry<Flag<?>, Object>> iterator() {
                    final Iterator<Entry<Flag<?>, Object>> entries = values.entrySet().iterator();
                    return new Iterator<Entry<Flag<?>, Object>>() {
                        private Flag<?> last;

                        @Override
                        public boolean hasNext() {
                            return entries.hasNext();
                        }

                        @Override
                        public Entry<Flag<?>, Object> next() {
                            Entry<Flag<?>, Object> entry = entries.next();
                            last = entry.getKey();
                            return new SimpleEntry<Flag<?>, Object>(entry) {
                                @Override
                                public Object setValue(Object value) {
                                    DirtyFlagMap.this.put(getKey(), value);
                                    return super.setValue(value);
                                }
                            };
                        }

                        @Override
                        public void remove() {
                            if (last == null) {
                                throw new IllegalStateException("No flag to remove");
                            }
                            DirtyFlagMap.this.remove(last);
                            last = null;
                        }
                    };
                }

                @Override
                public boolean remove(Object object) {
                    if (!(object instanceof Entry)) {
                        return false;
                    }
                    Entry<?, ?> entry = (Entry<?, ?>) object;
                    return DirtyFlagMap.this.remove(entry.getKey(), entry.getValue());
                }

                @Override
                public void clear() {
                    DirtyFlagMap.this.clear();
                }
            };
        }
    }

    /**
     * Copy attributes from another region.
     *
     * @param other the other region
     */
    public void copyFrom(ProtectedRegion other) {
        checkNotNull(other);
        setMembers(other.getMembers());
        setOwners(other.getOwners());
        setFlags(other.getFlags());
        setPriority(other.getPriority());
        try {
            setParent(other.getParent());
        } catch (CircularInheritanceException ignore) {
            // This should not be thrown
        }
    }

    /**
     * Get points of the region projected onto the X-Z plane.
     *
     * @return the points
     */
    public abstract List<BlockVector2D> getPoints();

    /**
     * Get the number of blocks in this region.
     *
     * @return the volume of this region in blocks
     */
    public abstract int volume();

    /**
     * Check to see if a point is inside this region.
     *
     * @param pt The point to check
     * @return Whether {@code pt} is in this region
     */
    public abstract boolean contains(Vector pt);

    /**
     * Check to see if a position is contained within this region.
     *
     * @param position the position to check
     * @return whether {@code position} is in this region
     */
    public boolean contains(BlockVector2D position) {
        checkNotNull(position);
        return contains(new Vector(position.getBlockX(), min.getBlockY(), position.getBlockZ()));
    }

    /**
     * Check to see if a point is inside this region.
     *
     * @param x the x coordinate to check
     * @param y the y coordinate to check
     * @param z the z coordinate to check
     * @return whether this region contains the point
     */
    public boolean contains(int x, int y, int z) {
        return contains(new Vector(x, y, z));
    }

    /**
     * Check to see if any of the points are inside this region projected
     * onto the X-Z plane.
     *
     * @param positions a list of positions
     * @return true if contained
     */
    public boolean containsAny(List<BlockVector2D> positions) {
        checkNotNull(positions);

        for (BlockVector2D pt : positions) {
            if (contains(pt)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Get the type of region.
     *
     * @return the type
     */
    public abstract RegionType getType();

    /**
     * Return the type of region as a user-friendly, lowercase name.
     *
     * @return type of region
     * @deprecated use {@link #getType()}
     */
    @Deprecated
    public final String getTypeName() {
        return getType().getName();
    }

    /**
     * Return a list of regions from the given list of regions that intersect
     * with this region.
     *
     * @param regions a list of regions to source from
     * @return the elements of {@code regions} that intersect with this region
     */
    public List<ProtectedRegion> getIntersectingRegions(Collection<ProtectedRegion> regions) {
        checkNotNull(regions, "regions");

        List<ProtectedRegion> intersecting = Lists.newArrayList();
        Area thisArea = toArea();

        for (ProtectedRegion region : regions) {
            if (!region.isPhysicalArea()) continue;

            if (intersects(region, thisArea)) {
                intersecting.add(region);
            }
        }

        return intersecting;
    }

    /**
     * Test whether the given region intersects with this area.
     *
     * @param region the region to test
     * @param thisArea an area object for this region
     * @return true if the two regions intersect
     */
    protected boolean intersects(ProtectedRegion region, Area thisArea) {
        if (!intersectsBoundingBox(region)) {
            return false;
        }

        List<BlockVector2D> firstPoints = getPoints();
        List<BlockVector2D> secondPoints = region.getPoints();
        return containsAny(secondPoints)
                || region.containsAny(firstPoints)
                || BlockIntersection.containsSharedBlock(this, region, firstPoints, secondPoints);
    }

    /**
     * Checks if the bounding box of a region intersects with with the bounding
     * box of this region.
     *
     * @param region the region to check
     * @return whether the given region intersects
     */
    protected boolean intersectsBoundingBox(ProtectedRegion region) {
        BlockVector rMaxPoint = region.getMaximumPoint();
        BlockVector min = getMinimumPoint();

        if (rMaxPoint.getBlockX() < min.getBlockX()) return false;
        if (rMaxPoint.getBlockY() < min.getBlockY()) return false;
        if (rMaxPoint.getBlockZ() < min.getBlockZ()) return false;

        BlockVector rMinPoint = region.getMinimumPoint();
        BlockVector max = getMaximumPoint();

        if (rMinPoint.getBlockX() > max.getBlockX()) return false;
        if (rMinPoint.getBlockY() > max.getBlockY()) return false;
        if (rMinPoint.getBlockZ() > max.getBlockZ()) return false;

        return true;
    }

    /**
     * Compares all edges of two regions to see if any of them intersect.
     *
     * @param region the region to check
     * @return whether any edges of a region intersect
     */
    protected boolean intersectsEdges(ProtectedRegion region) {
        List<BlockVector2D> pts1 = getPoints();
        List<BlockVector2D> pts2 = region.getPoints();
        for (int i = 0; i < pts1.size(); i++) {
            BlockVector2D from = pts1.get(i);
            BlockVector2D to = pts1.get((i + 1) % pts1.size());
            if (from.equals(to)) {
                continue;
            }
            for (int j = 0; j < pts2.size(); j++) {
                BlockVector2D otherFrom = pts2.get(j);
                BlockVector2D otherTo = pts2.get((j + 1) % pts2.size());
                if (!otherFrom.equals(otherTo) && Line2D.linesIntersect(
                        from.getBlockX(), from.getBlockZ(), to.getBlockX(), to.getBlockZ(),
                        otherFrom.getBlockX(), otherFrom.getBlockZ(), otherTo.getBlockX(), otherTo.getBlockZ())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Return the AWT area, otherwise null if
     * {@link #isPhysicalArea()} if false.
     *
     * @return The shape version
     */
    abstract Area toArea();

    /**
     * @return <code>true</code> if this region should only be kept in memory and not be saved
     */
    public boolean isTransient() {
        return transientRegion;
    }

    /**
     * @return <code>true</code> if this region is not transient and changes have been made.
     */
    @Override
    public boolean isDirty() {
        if (isTransient()) {
            return false;
        }
        return dirty.get() || owners.isDirty() || members.isDirty() || flags.collectionsChanged()
                || !Objects.equals(collectedParentId, persistentParentId());
    }

    @Nullable
    private String persistentParentId() {
        ProtectedRegion storedParent = RegionDatabaseUtils.getPersistentParent(this);
        return storedParent == null ? null : storedParent.getId();
    }

    /**
     * Collect pending changes for a save. An edit publishes its values before
     * marking itself dirty, so it is either visible to this save or stays
     * pending for a subsequent one.
     */
    public boolean getAndClearDirty() {
        if (isTransient()) {
            return false;
        }
        boolean changed = dirty.getAndSet(false);
        boolean ownersChanged = owners.getAndClearDirty();
        boolean membersChanged = members.getAndClearDirty();
        boolean collectionsChanged = flags.collectChangedCollections();
        String currentParentId = persistentParentId();
        boolean parentChanged = !Objects.equals(collectedParentId, currentParentId);
        collectedParentId = currentParentId;
        return changed || ownersChanged || membersChanged || collectionsChanged || parentChanged;
    }

    @Override
    public void setDirty(boolean dirty) {
        this.dirty.set(dirty);
        owners.setDirty(dirty);
        members.setDirty(dirty);
        if (!dirty && !isTransient()) {
            collectedParentId = persistentParentId();
            flags.collectChangedCollections();
        }
    }

    @Override
    public int compareTo(ProtectedRegion other) {
        if (getPriority() > other.getPriority()) {
            return -1;
        } else if (getPriority() < other.getPriority()) {
            return 1;
        }

        return getId().compareTo(other.getId());
    }

    @Override
    public int hashCode(){
        return id.hashCode();
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof ProtectedRegion)) {
            return false;
        }

        ProtectedRegion other = (ProtectedRegion) obj;
        return other.getId().equals(getId());
    }

    @Override
    public String toString() {
        return "ProtectedRegion{" +
                "id='" + id + "', " +
                "type='" + getType() + '\'' +
                '}';
    }

    /**
     * Checks to see if the given ID is a valid ID.
     *
     * @param id the id to check
     * @return whether the region id given is valid
     */
    public static boolean isValidId(String id) {
        checkNotNull(id);
        return VALID_ID_PATTERN.matcher(id).matches();
    }

    /**
     * Thrown when setting a parent would create a circular inheritance
     * situation.
     */
    public static class CircularInheritanceException extends Exception {
    }

}

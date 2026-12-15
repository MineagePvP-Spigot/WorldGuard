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

package com.sk89q.worldguard.protection.managers;

import com.google.common.base.Predicate;
import com.google.common.base.Supplier;
import com.google.common.collect.Sets;
import com.sk89q.worldedit.Vector;
import com.sk89q.worldedit.Vector2D;
import com.sk89q.worldguard.LocalPlayer;
import com.sk89q.worldguard.bukkit.lang.Messages;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.RegionResultSet;
import com.sk89q.worldguard.protection.flags.registry.FlagRegistry;
import com.sk89q.worldguard.protection.managers.index.ChunkHashTable;
import com.sk89q.worldguard.protection.managers.index.ConcurrentRegionIndex;
import com.sk89q.worldguard.protection.managers.index.HashMapIndex;
import com.sk89q.worldguard.protection.managers.index.RegionIndex;
import com.sk89q.worldguard.protection.managers.storage.DifferenceSaveException;
import com.sk89q.worldguard.protection.managers.storage.RegionDatabase;
import com.sk89q.worldguard.protection.managers.storage.StorageException;
import com.sk89q.worldguard.protection.managers.storage.file.YamlRegionFile;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedPolygonalRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.util.RegionCollectionConsumer;
import com.sk89q.worldguard.util.Normal;

import javax.annotation.Nullable;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * A region manager holds the regions for a world.
 */
public final class RegionManager {

    private volatile RegionDatabase store;
    private final Supplier<? extends ConcurrentRegionIndex> indexFactory;
    private final FlagRegistry flagRegistry;
    private volatile ConcurrentRegionIndex index;
    private boolean retired;
    // A bulk replacement can remove all persistent regions without leaving a dirty entry.
    private boolean fullSaveRequired;

    /**
     * Create a new index.
     *
     * @param store the region store
     * @param indexFactory the factory for creating new instances of the index
     * @param flagRegistry the flag registry
     */
    public RegionManager(RegionDatabase store, Supplier<? extends ConcurrentRegionIndex> indexFactory, FlagRegistry flagRegistry) {
        checkNotNull(store);
        checkNotNull(indexFactory);
        checkNotNull(flagRegistry, "flagRegistry");

        this.store = store;
        this.indexFactory = indexFactory;
        this.index = indexFactory.get();
        this.flagRegistry = flagRegistry;
    }

    /**
     * Get a displayable name for this store.
     */
    public String getName() {
        return store.getName();
    }

    /**
     * Load regions from storage and replace the index on this manager with
     * the regions loaded from the store.
     *
     * <p>Readers can continue querying the previous index during validation.
     * Pending edits prevent an externally changed snapshot from replacing it.</p>
     *
     * @throws StorageException thrown when loading fails
     */
    public synchronized void load() throws StorageException {
        checkActiveStorage();
        if (canRetainOnReload()) {
            return;
        }
        verifyNoPendingChanges();
        RegionDatabase proposedStore = store instanceof YamlRegionFile
                ? ((YamlRegionFile) store).forReload()
                : store;
        Set<ProtectedRegion> regions = readRegions(proposedStore, requiresRegionDocument());
        if (proposedStore instanceof YamlRegionFile && ((YamlRegionFile) proposedStore).hasExternalChange()) {
            throw new StorageException(Messages.text("region.storage.reload.disk-changed", "Region data for '%1%' changed on disk during reload.", getName()));
        }
        Collection<ProtectedRegion> replacement = withTransientRegions(regions, index.values());
        verifyNoPendingChanges();
        replaceIndex(replacement, false);
        store = proposedStore;
    }

    synchronized void load(boolean requireRegionsMap) throws StorageException {
        checkActiveStorage();
        replaceIndex(readRegions(store, requireRegionsMap), false);
    }

    private Set<ProtectedRegion> readRegions(RegionDatabase source, boolean requireRegionsMap) throws StorageException {
        Set<ProtectedRegion> regions = requireRegionsMap && source instanceof YamlRegionFile
                ? ((YamlRegionFile) source).loadAll(flagRegistry, true)
                : source.loadAll(flagRegistry);
        for (ProtectedRegion region : regions) {
            region.setDirty(false);
        }
        return regions;
    }

    synchronized boolean hasPendingChanges() {
        return fullSaveRequired || index.isDirty();
    }

    synchronized void verifyNoPendingChanges() throws StorageException {
        if (hasPendingChanges()) {
            throw new StorageException(Messages.text("region.storage.reload.pending-edits", "Region data for '%1%' has pending in-game edits. WorldGuard kept both the active regions and the region file.", getName()));
        }
    }

    synchronized boolean canRetainOnReload() throws StorageException {
        return store instanceof YamlRegionFile && !((YamlRegionFile) store).hasExternalChange();
    }

    synchronized boolean requiresRegionDocument() {
        if (!(store instanceof YamlRegionFile)) {
            return false;
        }
        if (((YamlRegionFile) store).hasSavedRegions()) {
            return true;
        }
        for (ProtectedRegion region : index.values()) {
            if (!region.isTransient()) {
                return true;
            }
        }
        return false;
    }

    synchronized void verifyStorageCurrent() throws StorageException {
        if (store instanceof YamlRegionFile && ((YamlRegionFile) store).hasExternalChange()) {
            throw new StorageException(Messages.text("region.storage.reload.disk-changed-retained", "Region data for '%1%' changed on disk during reload. The active regions were retained.", getName()));
        }
    }

    synchronized void retainTransientRegions(RegionManager active) throws StorageException {
        Collection<ProtectedRegion> replacement = withTransientRegions(index.values(), active.getRegions().values());
        if (replacement.size() != index.size()) {
            replaceIndex(replacement, false);
        }
    }

    private Collection<ProtectedRegion> withTransientRegions(Collection<ProtectedRegion> saved,
                                                             Collection<ProtectedRegion> previous) throws StorageException {
        Map<String, ProtectedRegion> replacement = new LinkedHashMap<String, ProtectedRegion>();
        for (ProtectedRegion region : saved) {
            replacement.put(Normal.normalize(region.getId()), region);
        }

        Map<String, ProtectedRegion> transientRegions = new LinkedHashMap<String, ProtectedRegion>();
        for (ProtectedRegion region : previous) {
            if (region.isTransient()) {
                String key = Normal.normalize(region.getId());
                if (replacement.containsKey(key)) {
                    throw new StorageException(Messages.text("region.storage.reload.temporary-conflict", "A saved region conflicts with the temporary region '%1%' in '%2%'.", region.getId(), getName()));
                }
                transientRegions.put(key, region);
            }
        }
        if (transientRegions.isEmpty()) {
            return saved;
        }

        for (ProtectedRegion region : transientRegions.values()) {
            retainTransientRegion(region, replacement, transientRegions, new HashSet<String>());
        }
        // YAML stores the closest permanent ancestor for an inherited temporary region.
        // Keep the live parent when the author did not change that relationship on disk.
        for (ProtectedRegion region : previous) {
            ProtectedRegion oldParent = region.getParent();
            if (!region.isTransient() && oldParent != null && oldParent.isTransient()) {
                ProtectedRegion updated = replacement.get(Normal.normalize(region.getId()));
                if (updated != null && Objects.equals(updated.getParent(), permanentParent(oldParent))) {
                    assignParent(updated, replacement.get(Normal.normalize(oldParent.getId())));
                }
            }
        }
        return replacement.values();
    }

    private ProtectedRegion retainTransientRegion(ProtectedRegion region,
                                                   Map<String, ProtectedRegion> replacement,
                                                   Map<String, ProtectedRegion> transientRegions,
                                                   Set<String> visiting) throws StorageException {
        String key = Normal.normalize(region.getId());
        ProtectedRegion retained = replacement.get(key);
        if (retained != null) {
            return retained;
        }
        if (!visiting.add(key)) {
            throw new StorageException(Messages.text("region.storage.reload.temporary-cycle", "Circular temporary region hierarchy in '%1%'.", getName()));
        }

        ProtectedRegion parent = region.getParent();
        ProtectedRegion newParent = null;
        if (parent != null) {
            String parentKey = Normal.normalize(parent.getId());
            ProtectedRegion temporary = transientRegions.get(parentKey);
            newParent = temporary == null ? replacement.get(parentKey)
                    : retainTransientRegion(temporary, replacement, transientRegions, visiting);
            if (newParent == null) {
                throw new StorageException(Messages.text("region.storage.reload.temporary-parent-removed", "Reload would remove the parent of temporary region '%1%' in '%2%'.", region.getId(), getName()));
            }
        }

        retained = region;
        if (parent != newParent) {
            // The previous region remains live while the replacement is validated.
            if (region.getClass() == ProtectedCuboidRegion.class) {
                retained = new ProtectedCuboidRegion(region.getId(), true, region.getMinimumPoint(),
                        region.getMaximumPoint());
            } else if (region.getClass() == ProtectedPolygonalRegion.class) {
                retained = new ProtectedPolygonalRegion(region.getId(), true, region.getPoints(),
                        region.getMinimumPoint().getBlockY(), region.getMaximumPoint().getBlockY());
            } else {
                throw new StorageException(Messages.text("region.storage.reload.custom-parent-rebind-failed", "Reload cannot rebind the parent of custom temporary region '%1%' in '%2%'.", region.getId(), getName()));
            }
            retained.copyFrom(region);
            assignParent(retained, newParent);
        }
        visiting.remove(key);
        replacement.put(key, retained);
        return retained;
    }

    @Nullable
    private static ProtectedRegion permanentParent(ProtectedRegion region) {
        while (region != null && region.isTransient()) {
            region = region.getParent();
        }
        return region;
    }

    private void assignParent(ProtectedRegion child, @Nullable ProtectedRegion parent) throws StorageException {
        try {
            child.setParent(parent);
        } catch (ProtectedRegion.CircularInheritanceException e) {
            throw new StorageException(Messages.text("region.storage.reload.parent-cycle", "Reload would cause circular inheritance at region '%1%' in '%2%'.", child.getId(), getName()), e);
        }
    }

    synchronized void prepareRetirement() throws StorageException {
        verifyNoPendingChanges();
        retired = true;
    }

    synchronized void cancelRetirement() {
        retired = false;
    }

    synchronized void close() {
        retired = true;
        closeIndex(index);
    }

    private String retiredMessage() {
        return Messages.text("region.storage.manager-retired", "Region data for '%1%' is no longer active. Obtain the current region manager.", getName());
    }

    private void checkActiveStorage() throws StorageException {
        if (retired) {
            throw new StorageException(retiredMessage());
        }
    }

    private void checkActiveIndex() {
        if (retired) {
            throw new IllegalStateException(retiredMessage());
        }
    }

    private static void closeIndex(ConcurrentRegionIndex index) {
        if (index instanceof ChunkHashTable) {
            ((ChunkHashTable) index).close();
        }
    }

    /**
     * Save a snapshot of all the regions as it is right now to storage.
     *
     * @throws StorageException thrown on save error
     */
    public synchronized void save() throws StorageException {
        checkActiveStorage();
        RegionDifference diff = index.getAndClearDifference();
        boolean successful = false;
        try {
            store.saveAll(getFilteredValuesCopy());
            fullSaveRequired = false;
            successful = true;
        } finally {
            if (!successful) {
                index.setDirty(diff);
            }
        }
    }

    /**
     * Save changes to the region index to disk, preferring to only save
     * the changes (rather than the whole index), but choosing to save the
     * whole index if the underlying store does not support partial saves.
     *
     * <p>This method does nothing if there are no changes.</p>
     *
     * @return true if there were changes to be saved
     * @throws StorageException thrown on save error
     */
    public synchronized boolean saveChanges() throws StorageException {
        checkActiveStorage();
        if (fullSaveRequired) {
            save();
            return true;
        }
        RegionDifference diff = index.getAndClearDifference();
        if (!diff.containsChanges()) {
            return false;
        }
        boolean successful = false;

        try {
            try {
                store.saveChanges(diff);
            } catch (DifferenceSaveException e) {
                store.saveAll(getFilteredValuesCopy());
            }
            successful = true;
            return true;
        } finally {
            if (!successful) {
                index.setDirty(diff);
            }
        }
    }

    /**
     * Save a recovery copy without altering the active store or its dirty tracking.
     *
     * @param recovery the independent recovery store
     * @throws StorageException if the copy cannot be written
     */
    public synchronized void saveRecovery(RegionDatabase recovery) throws StorageException {
        recovery.saveAll(getFilteredValuesCopy());
    }

    /**
     * Load the regions for a chunk.
     *
     * @param position the position
     */
    public void loadChunk(Vector2D position) {
        index.bias(position);
    }

    /**
     * Load the regions for a chunk.
     *
     * @param positions a collection of positions
     */
    public void loadChunks(Collection<Vector2D> positions) {
        index.biasAll(positions);
    }

    /**
     * Unload the regions for a chunk.
     *
     * @param position the position
     */
    public void unloadChunk(Vector2D position) {
        index.forget(position);
    }

    /**
     * Get an unmodifiable map of regions containing the state of the
     * index at the time of call.
     *
     * <p>This call is relatively heavy (and may block other threads),
     * so refrain from calling it frequently.</p>
     *
     * @return a map of regions
     */
    public Map<String, ProtectedRegion> getRegions() {
        Map<String, ProtectedRegion> map = new HashMap<String, ProtectedRegion>();
        for (ProtectedRegion region : index.values()) {
            map.put(Normal.normalize(region.getId()), region);
        }
        return Collections.unmodifiableMap(map);
    }

    /**
     * Replace the index with the regions in the given map.
     *
     * <p>The parents of the regions will also be added to the index, even
     * if they are not in the provided map.</p>
     *
     * @param regions a map of regions
     */
    public void setRegions(Map<String, ProtectedRegion> regions) {
        checkNotNull(regions);

        setRegions(regions.values());
    }

    /**
     * Replace the index with the regions in the given collection.
     *
     * <p>The parents of the regions will also be added to the index, even
     * if they are not in the provided map.</p>
     *
     * @param regions a collection of regions
     */
    public synchronized void setRegions(Collection<ProtectedRegion> regions) {
        checkNotNull(regions);
        checkActiveIndex();
        replaceIndex(regions, true);
    }

    private void replaceIndex(Collection<ProtectedRegion> regions, boolean saveReplacement) {
        ConcurrentRegionIndex newIndex = indexFactory.get();
        newIndex.addAll(regions);
        if (!saveReplacement) {
            newIndex.getAndClearDifference();
        }
        ConcurrentRegionIndex previous = this.index;
        fullSaveRequired = saveReplacement;
        this.index = newIndex;
        if (previous != newIndex) {
            closeIndex(previous);
        }
    }

    /**
     * Add a region to the manager, replacing any existing region with the same ID.
     *
     * <p>The parents of the region will also be added to the index.</p>
     *
     * @param region the region
     */
    public synchronized void addRegion(ProtectedRegion region) {
        checkNotNull(region);
        checkActiveIndex();
        index.add(region);
    }

    /**
     * Return whether the index contains a region by the given name,
     * with equality determined by {@link Normal}.
     *
     * @param id the name of the region
     * @return true if this index contains the region
     */
    public boolean hasRegion(String id) {
        return index.contains(id);
    }

    /**
     * Get the region named by the given name (equality determined using
     * {@link Normal}).
     *
     * @param id the name of the region
     * @return a region or {@code null}
     */
    @Nullable
    public ProtectedRegion getRegion(String id) {
        checkNotNull(id);
        return index.get(id);
    }

    /**
     * Matches a region using either the pattern {@code #{region_index}} or
     * simply by the exact name of the region.
     *
     * @param pattern the pattern
     * @return a region
     */
    @Nullable
    public ProtectedRegion matchRegion(String pattern) {
        checkNotNull(pattern);

        if (pattern.startsWith("#")) {
            int index;
            try {
                index = Integer.parseInt(pattern.substring(1)) - 1;
            } catch (NumberFormatException e) {
                return null;
            }
            for (ProtectedRegion region : this.index.values()) {
                if (index == 0) {
                    return region;
                }
                --index;
            }
            return null;
        }

        return getRegion(pattern);
    }

    /**
     * Remove a region from the index with the given name, opting to remove
     * the children of the removed region.
     *
     * @param id the name of the region
     * @return a list of removed regions where the first entry is the region specified by {@code id}
     */
    @Nullable
    public Set<ProtectedRegion> removeRegion(String id) {
        return removeRegion(id, RemovalStrategy.REMOVE_CHILDREN);
    }

    /**
     * Remove a region from the index with the given name.
     *
     * @param id the name of the region
     * @param strategy what to do with children
     * @return a list of removed regions where the first entry is the region specified by {@code id}
     */
    @Nullable
    public synchronized Set<ProtectedRegion> removeRegion(String id, RemovalStrategy strategy) {
        checkActiveIndex();
        return index.remove(id, strategy);
    }

    public synchronized Set<ProtectedRegion> removeApprovedTree(String id, Collection<ProtectedRegion> approved) {
        checkActiveIndex();
        Set<ProtectedRegion> identities = Collections.newSetFromMap(new IdentityHashMap<ProtectedRegion, Boolean>());
        identities.addAll(approved);
        ConcurrentRegionIndex current = index;
        if (current instanceof ChunkHashTable) {
            return ((ChunkHashTable) current).removeApprovedTree(id, identities);
        }
        if (current instanceof HashMapIndex) {
            return ((HashMapIndex) current).removeApprovedTree(id, identities);
        }
        return Collections.emptySet();
    }

    /**
     * Query for effective flags and owners for the given positive.
     *
     * @param position the position
     * @return the query object
     */
    public ApplicableRegionSet getApplicableRegions(Vector position) {
        checkNotNull(position);

        Set<ProtectedRegion> regions = Sets.newHashSet();
        index.applyContaining(position, new RegionCollectionConsumer(regions, true));
        return new RegionResultSet(regions, index.get("__global__"));
    }

    /**
     * Query for effective flags and owners for the area represented
     * by the given region.
     *
     * @param region the region
     * @return the query object
     */
    public ApplicableRegionSet getApplicableRegions(ProtectedRegion region) {
        checkNotNull(region);

        Set<ProtectedRegion> regions = Sets.newHashSet();
        index.applyIntersecting(region, new RegionCollectionConsumer(regions, true));
        return new RegionResultSet(regions, index.get("__global__"));
    }

    /**
     * Get a list of region names for regions that contain the given position.
     *
     * @param position the position
     * @return a list of names
     */
    public List<String> getApplicableRegionsIDs(Vector position) {
        checkNotNull(position);

        final List<String> names = new ArrayList<String>();

        index.applyContaining(position, new Predicate<ProtectedRegion>() {
            @Override
            public boolean apply(ProtectedRegion region) {
                return names.add(region.getId());
            }
        });

        return names;
    }

    /**
     * Return whether there are any regions intersecting the given region that
     * are not owned by the given player.
     *
     * @param region the region
     * @param player the player
     * @return true if there are such intersecting regions
     */
    public boolean overlapsUnownedRegion(ProtectedRegion region, final LocalPlayer player) {
        checkNotNull(region);
        checkNotNull(player);

        RegionIndex index = this.index;

        final AtomicBoolean overlapsUnowned = new AtomicBoolean();

        index.applyIntersecting(region, new Predicate<ProtectedRegion>() {
            @Override
            public boolean apply(ProtectedRegion test) {
                if (!test.getOwners().contains(player)) {
                    overlapsUnowned.set(true);
                    return false;
                } else {
                    return true;
                }
            }
        });

        return overlapsUnowned.get();
    }

    /**
     * Get the number of regions.
     *
     * @return the number of regions
     */
    public int size() {
        return index.size();
    }

    /**
     * Get the number of regions that are owned by the given player.
     *
     * @param player the player
     * @return name number of regions that a player owns
     */
    public int getRegionCountOfPlayer(final LocalPlayer player) {
        checkNotNull(player);

        final AtomicInteger count = new AtomicInteger();

        index.apply(new Predicate<ProtectedRegion>() {
            @Override
            public boolean apply(ProtectedRegion test) {
                if (test.getOwners().contains(player)) {
                    count.incrementAndGet();
                }
                return true;
            }
        });

        return count.get();
    }

    /**
     * Get a snapshot of the persistent regions.
     *
     * @return a set of regions to save
     */
    private Set<ProtectedRegion> getFilteredValuesCopy() {
        Set<ProtectedRegion> filteredValues = new HashSet<ProtectedRegion>();
        for (ProtectedRegion region : index.values()) {
            if (!region.isTransient()) {
                filteredValues.add(region);
            }
        }
        return filteredValues;
    }

    // =============== HELPER METHODS ===============

    /**
     * Helper method for {@link #getApplicableRegions(Vector)} using Bukkit
     * locations.
     *
     * @param loc the location
     * @return an {@code ApplicableRegionSet}
     */
    public ApplicableRegionSet getApplicableRegions(org.bukkit.Location loc) {
        return getApplicableRegions(com.sk89q.worldedit.bukkit.BukkitUtil.toVector(loc).floor());
    }

}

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

package com.sk89q.worldguard.bukkit;

import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.RegionResultSet;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * Keeps a cache of {@link RegionResultSet}s. The contents of the cache
 * must be externally invalidated occasionally (and frequently).
 *
 * <p>This class is fully concurrent.</p>
 */
class QueryCache {

    private volatile ConcurrentMap<CacheKey, ApplicableRegionSet> cache = newCache();

    private static ConcurrentMap<CacheKey, ApplicableRegionSet> newCache() {
        return new ConcurrentHashMap<CacheKey, ApplicableRegionSet>(16, 0.75f, 2);
    }

    /**
     * Get from the cache a {@code ApplicableRegionSet} if an entry exists;
     * otherwise, query the given manager for a result and cache it.
     *
     * @param manager the region manager
     * @param location the location
     * @return a result
     */
    public ApplicableRegionSet queryContains(RegionManager manager, Location location) {
        checkNotNull(manager);
        checkNotNull(location);

        CacheKey key = new CacheKey(manager, location);
        ConcurrentMap<CacheKey, ApplicableRegionSet> snapshot = cache;
        ApplicableRegionSet result = snapshot.get(key);
        if (result == null) {
            result = manager.getApplicableRegions(location);
            ApplicableRegionSet existing = snapshot.putIfAbsent(key, result);
            if (existing != null) {
                return existing;
            }
        }

        return result;
    }

    /**
     * Invalidate the cache and clear its contents.
     */
    public void invalidateAll() {
        // A query already in progress can only populate the retired map.
        cache = newCache();
    }

    /**
     * Key object for the map.
     */
    private static class CacheKey {
        private final RegionManager manager;
        private final World world;
        private final int x;
        private final int y;
        private final int z;
        private final long boundsRevision;
        private final int hashCode;

        private CacheKey(RegionManager manager, Location location) {
            this.manager = manager;
            this.world = location.getWorld();
            this.x = location.getBlockX();
            this.y = location.getBlockY();
            this.z = location.getBlockZ();
            this.boundsRevision = ProtectedRegion.getBoundsRevision();

            // Pre-compute hash code
            int result = 31 * System.identityHashCode(manager) + world.hashCode();
            result = 31 * result + x;
            result = 31 * result + y;
            result = 31 * result + z;
            result = 31 * result + (int) (boundsRevision ^ (boundsRevision >>> 32));
            this.hashCode = result;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;

            CacheKey cacheKey = (CacheKey) o;

            if (manager != cacheKey.manager) return false;
            if (boundsRevision != cacheKey.boundsRevision) return false;
            if (x != cacheKey.x) return false;
            if (y != cacheKey.y) return false;
            if (z != cacheKey.z) return false;
            if (!world.equals(cacheKey.world)) return false;

            return true;
        }

        @Override
        public int hashCode() {
            return hashCode;
        }
    }

}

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

package com.sk89q.worldguard.protection.managers.storage;

import com.sk89q.worldguard.bukkit.lang.Messages;
import com.sk89q.worldguard.protection.regions.ProtectedPolygonalRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion.CircularInheritanceException;

import java.util.Map;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import javax.annotation.Nullable;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * This class provides utility methods that may be helpful in the
 * implementation of region databases.
 *
 * @see RegionDatabase
 */
public final class RegionDatabaseUtils {

    private static final Logger log = Logger.getLogger(RegionDatabaseUtils.class.getCanonicalName());

    private RegionDatabaseUtils() {
    }

    /**
     * Java 8 accepts shortened UUID components and silently pads them with zeroes.
     * Region files and databases store the full hyphenated form.
     */
    public static UUID parseStoredUuid(String value) {
        UUID id = UUID.fromString(value);
        if (!id.toString().equalsIgnoreCase(value)) {
            throw new IllegalArgumentException(value);
        }
        return id;
    }

    /**
     * Both storage backends require at least three vertices when reading a polygon.
     */
    public static void checkPolygon(ProtectedPolygonalRegion polygon) {
        if (polygon.getPoints().size() < 3) {
            String reason = Messages.text("region.storage.yaml.expected-polygon-points", "expected at least three valid polygon points");
            throw new IllegalArgumentException(polygon.getId() + ": " + reason);
        }
    }

    /**
     * Find the first ancestor that remains available after a restart.
     *
     * @param region the child region
     * @return its nearest stored ancestor, if one exists
     */
    @Nullable
    public static ProtectedRegion getPersistentParent(ProtectedRegion region) {
        ProtectedRegion parent = region.getParent();
        if (parent == null || !parent.isTransient()) {
            return parent;
        }

        Set<ProtectedRegion> visited = Collections.newSetFromMap(new IdentityHashMap<ProtectedRegion, Boolean>());
        while (parent != null && parent.isTransient()) {
            if (!visited.add(parent)) {
                throw new IllegalStateException(Messages.text("region.storage.parents.circular-inheritance", "Circular inheritance for region '%1%'", region.getId()));
            }
            parent = parent.getParent();
        }
        return parent;
    }

    /**
     * Re-link parent regions on each provided region using the two
     * provided maps.
     *
     * @param regions the map of regions from which parent regions are found
     * @param parentSets a mapping of region to parent name
     */
    public static void relinkParents(Map<String, ProtectedRegion> regions, Map<ProtectedRegion, String> parentSets) {
        checkNotNull(regions);
        checkNotNull(parentSets);

        for (Map.Entry<ProtectedRegion, String> entry : parentSets.entrySet()) {
            ProtectedRegion target = entry.getKey();
            ProtectedRegion parent = regions.get(entry.getValue());
            if (parent != null) {
                try {
                    target.setParent(parent);
                } catch (CircularInheritanceException e) {
                    log.warning(Messages.text("region.storage.parents.cycle", "Circular inheritance detected! Can't set the parent of '%1%' to parent '%2%'", target, parent.getId()));
                }
            } else {
                log.warning(Messages.text("region.storage.parents.unknown", "Unknown region parent: %1%", entry.getValue()));
            }
        }
    }

}

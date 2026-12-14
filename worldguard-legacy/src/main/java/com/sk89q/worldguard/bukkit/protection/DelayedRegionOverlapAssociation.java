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

package com.sk89q.worldguard.bukkit.protection;

import com.sk89q.worldedit.Vector;
import com.sk89q.worldguard.bukkit.RegionQuery;
import com.sk89q.worldguard.domains.Association;
import com.sk89q.worldguard.protection.association.RegionAssociable;
import com.sk89q.worldguard.protection.association.RegionOverlapAssociation;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import org.bukkit.Location;

import javax.annotation.Nullable;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * Determines that the association to a region is {@code OWNER} if the input
 * region is in a set of source regions.
 *
 * <p>This class only performs a spatial query if its
 * {@link #getAssociation(List)} method is called.</p>
 */
public class DelayedRegionOverlapAssociation implements RegionAssociable {

    private final RegionQuery query;
    private final Location location;
    private final boolean useMaxPriorityAssociation;
    @Nullable
    private RegionOverlapAssociation overlap;

    /**
     * Create a new instance.
     *
     * @param query the query
     * @param location the location
     */
    public DelayedRegionOverlapAssociation(RegionQuery query, Location location) {
        this(query, location, false);
    }

    /**
     * Create a delayed association for the regions at a non-player cause.
     *
     * @param query the query
     * @param location the location
     * @param useMaxPriorityAssociation restrict membership to its highest-priority regions
     */
    public DelayedRegionOverlapAssociation(RegionQuery query, Location location, boolean useMaxPriorityAssociation) {
        checkNotNull(query);
        checkNotNull(location);
        this.query = query;
        this.location = location;
        this.useMaxPriorityAssociation = useMaxPriorityAssociation;
    }

    @Override
    public Association getAssociation(List<ProtectedRegion> regions) {
        if (overlap == null) {
            Set<ProtectedRegion> source = query.getApplicableRegions(location).getRegions();
            if (useMaxPriorityAssociation) {
                // Legacy spatial queries also return ancestors outside their own boundaries.
                Vector position = new Vector(location.getBlockX(), location.getBlockY(), location.getBlockZ());
                Set<ProtectedRegion> containing = new HashSet<ProtectedRegion>();
                for (ProtectedRegion region : source) {
                    if (region.contains(position)) {
                        containing.add(region);
                    }
                }
                source = containing;
            }
            overlap = new RegionOverlapAssociation(source, useMaxPriorityAssociation);
        }

        return overlap.getAssociation(regions);
    }

}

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

package com.sk89q.worldguard.protection.association;

import com.sk89q.worldguard.domains.Association;
import com.sk89q.worldguard.protection.flags.DefaultFlag;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * Determines that the association to a region is {@code OWNER} if the input
 * region is in a set of source regions.
 */
public class RegionOverlapAssociation implements RegionAssociable {

    private final Set<ProtectedRegion> source;
    private final boolean useMaxPriorityAssociation;

    /**
     * Create a new instance.
     *
     * @param source set of regions that input regions must be contained within
     */
    public RegionOverlapAssociation(Set<ProtectedRegion> source) {
        this(source, false);
    }

    /**
     * Create an association for the regions at a non-player cause.
     *
     * @param source the regions at the source
     * @param useMaxPriorityAssociation restrict membership to its highest-priority regions
     */
    public RegionOverlapAssociation(Set<ProtectedRegion> source, boolean useMaxPriorityAssociation) {
        checkNotNull(source);
        this.useMaxPriorityAssociation = useMaxPriorityAssociation;
        if (!useMaxPriorityAssociation) {
            this.source = source;
            return;
        }

        Set<ProtectedRegion> highest = new HashSet<ProtectedRegion>();
        int priority = Integer.MIN_VALUE;
        for (ProtectedRegion region : source) {
            if (region.getPriority() > priority) {
                priority = region.getPriority();
                highest.clear();
            }
            if (region.getPriority() == priority) {
                highest.add(region);
            }
        }
        this.source = highest;
    }

    @Override
    public Association getAssociation(List<ProtectedRegion> regions) {
        for (ProtectedRegion region : regions) {
            for (ProtectedRegion target = region; target != null;
                    target = useMaxPriorityAssociation ? target.getParent() : null) {
                if ((target.getId().equals(ProtectedRegion.GLOBAL_REGION) && source.isEmpty())
                        || source.contains(target) || sharesProtectionDomain(target)) {
                    return Association.OWNER;
                }
            }
        }

        return Association.NON_MEMBER;
    }

    private boolean sharesProtectionDomain(ProtectedRegion target) {
        Set<String> targetDomains = getProtectionDomains(target);
        if (targetDomains.isEmpty()) {
            return false;
        }

        for (ProtectedRegion region : source) {
            if (!Collections.disjoint(targetDomains, getProtectionDomains(region))) {
                return true;
            }
        }
        return false;
    }

    private Set<String> getProtectionDomains(ProtectedRegion region) {
        for (ProtectedRegion current = region; current != null; current = current.getParent()) {
            Set<String> domains = current.getFlag(DefaultFlag.NONPLAYER_PROTECTION_DOMAINS);
            if (domains != null) {
                return domains;
            }
        }
        return Collections.emptySet();
    }

}

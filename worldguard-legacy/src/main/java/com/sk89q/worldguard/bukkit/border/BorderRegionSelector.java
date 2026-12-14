package com.sk89q.worldguard.bukkit.border;

import com.sk89q.worldedit.Vector;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedPolygonalRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Chooses a single physical region for the border preview. */
public final class BorderRegionSelector {

    private BorderRegionSelector() {
    }

    @Nullable
    public static ProtectedRegion select(Collection<ProtectedRegion> candidates, Vector position) {
        List<ProtectedRegion> highest = new ArrayList<ProtectedRegion>();
        int highestPriority = Integer.MIN_VALUE;
        for (ProtectedRegion region : candidates) {
            int priority = region.getPriority();
            if (priority < highestPriority || !region.isPhysicalArea()
                    || !(region instanceof ProtectedCuboidRegion || region instanceof ProtectedPolygonalRegion)
                    || !region.contains(position)) {
                continue;
            }
            if (priority > highestPriority) {
                highest.clear();
                highestPriority = priority;
            }
            highest.add(region);
        }
        if (highest.size() < 2) {
            return highest.isEmpty() ? null : highest.get(0);
        }

        // Among tied regions, exclude ancestors before comparing unrelated region IDs.
        Set<ProtectedRegion> ancestors = new HashSet<ProtectedRegion>();
        for (ProtectedRegion region : highest) {
            ProtectedRegion parent = region.getParent();
            while (parent != null && ancestors.add(parent)) {
                parent = parent.getParent();
            }
        }

        ProtectedRegion selected = null;
        for (ProtectedRegion region : highest) {
            if (!ancestors.contains(region)
                    && (selected == null || region.getId().compareTo(selected.getId()) < 0)) {
                selected = region;
            }
        }
        return selected;
    }
}

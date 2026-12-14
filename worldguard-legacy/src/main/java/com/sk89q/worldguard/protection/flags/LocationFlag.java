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

package com.sk89q.worldguard.protection.flags;

import com.sk89q.worldedit.Location;
import com.sk89q.worldedit.Vector;
import com.sk89q.worldedit.bukkit.BukkitUtil;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.bukkit.lang.Messages;
import com.sk89q.worldguard.bukkit.permission.RegionPermissionModel;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import org.bukkit.Bukkit;
import org.bukkit.World;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;

public class LocationFlag extends Flag<Location> {

    public LocationFlag(String name, RegionGroup defaultGroup) {
        super(name, defaultGroup);
    }

    public LocationFlag(String name) {
        super(name);
    }

    @Override
    public Location parseInput(FlagContext context) throws InvalidFlagFormat {
        String input = context.getUserInput();
        if ("none".equalsIgnoreCase(input)) {
            return null;
        }

        Object target = context.get("world");
        World regionWorld = target instanceof World ? (World) target : context.getPlayerSender().getWorld();
        LazyLocation loc;
        if ("here".equalsIgnoreCase(input)) {
            org.bukkit.Location here = context.getPlayerSender().getLocation();
            loc = new LazyLocation(here.getWorld().getName(), BukkitUtil.toVector(here), here.getYaw(), here.getPitch());
        } else {
            String[] split = input.split(",", -1);
            if (split.length < 3 || split.length > 5) {
                throw new InvalidFlagFormat(Messages.text("flag-error.coordinates", "Expected 'here' or x,y,z."));
            }
            try {
                double x = Double.parseDouble(split[0]);
                double y = Double.parseDouble(split[1]);
                double z = Double.parseDouble(split[2]);
                float yaw = split.length < 4 ? 0 : Float.parseFloat(split[3]);
                float pitch = split.length < 5 ? 0 : Float.parseFloat(split[4]);
                if (!isFinite(x) || !isFinite(y) || !isFinite(z) || !isFinite(yaw) || !isFinite(pitch)) {
                    throw new InvalidFlagFormat(Messages.text("flag-error.finite-coordinates", "Coordinates and angles must be finite numbers."));
                }
                loc = new LazyLocation(regionWorld.getName(), new Vector(x, y, z), yaw, pitch);
            } catch (NumberFormatException e) {
                throw new InvalidFlagFormat(Messages.text("flag-error.coordinates", "Expected 'here' or x,y,z."));
            }
        }

        Object obj = context.get("region");
        WorldGuardPlugin plugin = WorldGuardPlugin.inst();
        if (obj instanceof ProtectedRegion && plugin.getGlobalStateManager().get(regionWorld).boundedLocationFlags) {
            ProtectedRegion region = (ProtectedRegion) obj;
            if (!regionWorld.getName().equals(loc.getWorldName()) || !region.contains(loc.getPosition())) {
                if (!new RegionPermissionModel(plugin, context.getSender()).mayOverrideLocationFlagBounds(region)) {
                    throw new InvalidFlagFormat(Messages.text("flag-error.outside-region", "You can't set that flag outside of the region boundaries."));
                }
                context.getSender().sendMessage(Messages.prefixed(Messages.text("flag-error.outside-region-warning", "&7WARNING: Flag location is outside of region.")));
            }
            World destinationWorld = Bukkit.getWorld(loc.getWorldName());
            if (destinationWorld != null) {
                return loc.setPosition(loc.getPosition().clampY(0, destinationWorld.getMaxHeight()));
            }
        }
        return loc;
    }

    /**
     * Resolve a saved location against currently loaded worlds.
     */
    @Nullable
    public static org.bukkit.Location toBukkitLocation(Location location) {
        if (location instanceof LazyLocation) {
            World world = Bukkit.getWorld(((LazyLocation) location).getWorldName());
            Vector position = location.getPosition();
            return world == null ? null : new org.bukkit.Location(world, position.getX(), position.getY(), position.getZ(),
                    location.getYaw(), location.getPitch());
        }
        try {
            org.bukkit.Location result = BukkitUtil.toLocation(location);
            World world = result.getWorld();
            return world != null && Bukkit.getWorld(world.getUID()) == world ? result : null;
        } catch (NullPointerException | ClassCastException e) {
            return null;
        }
    }

    @Override
    public Location unmarshal(Object o) {
        if (o instanceof Map<?, ?>) {
            Map<?, ?> map = (Map<?, ?>) o;

            Object rawWorld = map.get("world");
            if (rawWorld == null) return null;

            Object rawX = map.get("x");
            if (rawX == null) return null;

            Object rawY = map.get("y");
            if (rawY == null) return null;

            Object rawZ = map.get("z");
            if (rawZ == null) return null;

            Object rawYaw = map.get("yaw");
            if (rawYaw == null) return null;

            Object rawPitch = map.get("pitch");
            if (rawPitch == null) return null;

            double x = toNumber(rawX);
            double y = toNumber(rawY);
            double z = toNumber(rawZ);
            float yaw = (float) toNumber(rawYaw);
            float pitch = (float) toNumber(rawPitch);
            if (!isFinite(x) || !isFinite(y) || !isFinite(z) || !isFinite(yaw) || !isFinite(pitch)) {
                return null;
            }

            return new LazyLocation(String.valueOf(rawWorld), new Vector(x, y, z), yaw, pitch);
        }

        return null;
    }

    @Override
    public Object marshal(Location o) {
        Vector position = o.getPosition();
        Map<String, Object> vec = new HashMap<String, Object>();
        if (o instanceof LazyLocation) {
            vec.put("world", ((LazyLocation) o).getWorldName());
        } else {
            try {
                vec.put("world", o.getWorld().getName());
            } catch (NullPointerException e) {
                return null;
            }
        }
        vec.put("x", position.getX());
        vec.put("y", position.getY());
        vec.put("z", position.getZ());
        vec.put("yaw", o.getYaw());
        vec.put("pitch", o.getPitch());
        return vec;
    }

    private double toNumber(Object o) {
        if (o instanceof Number) {
            return ((Number) o).doubleValue();
        } else {
            return Double.NaN;
        }

    }

    private static boolean isFinite(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value);
    }
}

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

import com.sk89q.worldedit.Vector;
import com.sk89q.worldguard.bukkit.BukkitUtil;
import com.sk89q.worldguard.bukkit.lang.Messages;

import java.util.HashMap;
import java.util.Map;

/**
 * Stores a vector.
 */
public class VectorFlag extends Flag<Vector> {
    
    public VectorFlag(String name, RegionGroup defaultGroup) {
        super(name, defaultGroup);
    }

    public VectorFlag(String name) {
        super(name);
    }

    @Override
    public Vector parseInput(FlagContext context) throws InvalidFlagFormat {
        String input = context.getUserInput();

        if ("here".equalsIgnoreCase(input)) {
            return BukkitUtil.toVector(context.getPlayerSender().getLocation());
        } else {
            String[] split = input.split(",", -1);
            if (split.length == 3) {
                try {
                    Vector vector = finiteVector(Double.parseDouble(split[0]), Double.parseDouble(split[1]),
                            Double.parseDouble(split[2]));
                    if (vector != null) {
                        return vector;
                    }
                } catch (NumberFormatException ignored) {
                }
            }

            throw new InvalidFlagFormat(Messages.text("flag-error.coordinates", "Expected 'here' or x,y,z."));
        }
    }

    @Override
    public Vector unmarshal(Object o) {
        if (o instanceof Map<?, ?>) {
            Map<?, ?> map  = (Map<?, ?>) o;

            Object rawX = map.get("x");
            Object rawY = map.get("y");
            Object rawZ = map.get("z");

            if (rawX instanceof Number && rawY instanceof Number && rawZ instanceof Number) {
                return finiteVector(((Number) rawX).doubleValue(), ((Number) rawY).doubleValue(),
                        ((Number) rawZ).doubleValue());
            }
        }

        return null;
    }

    @Override
    public Object marshal(Vector o) {
        Map<String, Object> vec = new HashMap<String, Object>();
        vec.put("x", o.getX());
        vec.put("y", o.getY());
        vec.put("z", o.getZ());
        return vec;
    }

    private static Vector finiteVector(double x, double y, double z) {
        return DoubleFlag.isFinite(x) && DoubleFlag.isFinite(y) && DoubleFlag.isFinite(z)
                ? new Vector(x, y, z) : null;
    }
}

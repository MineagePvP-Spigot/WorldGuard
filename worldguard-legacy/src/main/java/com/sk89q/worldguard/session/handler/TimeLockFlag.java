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

package com.sk89q.worldguard.session.handler;

import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.flags.DefaultFlag;
import com.sk89q.worldguard.session.MoveType;
import com.sk89q.worldguard.session.Session;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import javax.annotation.Nullable;
import java.util.regex.Pattern;

public class TimeLockFlag extends FlagValueChangeHandler<String> {

    public static final Factory FACTORY = new Factory();
    public static class Factory extends Handler.Factory<TimeLockFlag> {
        @Override
        public TimeLockFlag create(Session session) {
            return new TimeLockFlag(session);
        }
    }

    private Long initialTime;
    private boolean initialRelative;

    private static final Pattern TIME_PATTERN = Pattern.compile("[+-]?\\d+");

    public TimeLockFlag(Session session) {
        super(session, DefaultFlag.TIME_LOCK);
    }

    private void updatePlayerTime(Player player, @Nullable String value) {
        if (value == null || !TIME_PATTERN.matcher(value).matches()) {
            restorePlayerTime(player);
            return;
        }

        long time;
        try {
            time = Long.parseLong(value);
        } catch (NumberFormatException e) {
            restorePlayerTime(player);
            return;
        }

        if (initialTime == null) {
            initialRelative = player.isPlayerTimeRelative();
            initialTime = player.getPlayerTimeOffset();
        }
        player.setPlayerTime(time, value.startsWith("+") || value.startsWith("-"));
    }

    public void restorePlayerTime(Player player) {
        if (initialTime != null) {
            player.setPlayerTime(initialTime, initialRelative);
            initialTime = null;
        }
    }

    @Override
    protected void onInitialValue(Player player, ApplicableRegionSet set, String value) {
        updatePlayerTime(player, value);
    }

    @Override
    protected boolean onSetValue(Player player, Location from, Location to, ApplicableRegionSet toSet, String currentValue, String lastValue, MoveType moveType) {
        updatePlayerTime(player, currentValue);
        return true;
    }

    @Override
    protected boolean onAbsentValue(Player player, Location from, Location to, ApplicableRegionSet toSet, String lastValue, MoveType moveType) {
        restorePlayerTime(player);
        return true;
    }

}

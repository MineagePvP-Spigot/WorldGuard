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

import com.sk89q.worldguard.LocalPlayer;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.flags.DefaultFlag;
import com.sk89q.worldguard.session.Session;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;

public class FeedFlag extends Handler {

    public static final Factory FACTORY = new Factory();
    public static class Factory extends Handler.Factory<FeedFlag> {
        @Override
        public FeedFlag create(Session session) {
            return new FeedFlag(session);
        }
    }

    private long lastFeed = 0;

    public FeedFlag(Session session) {
        super(session);
    }

    @Override
    public void tick(Player player, ApplicableRegionSet set) {
        LocalPlayer localPlayer = getSession().getPlugin().wrapPlayer(player);
        Integer feedAmount = set.queryValue(localPlayer, DefaultFlag.FEED_AMOUNT);
        if (feedAmount == null || feedAmount == 0) {
            return;
        }

        Integer feedDelay = set.queryValue(localPlayer, DefaultFlag.FEED_DELAY);
        long now = System.currentTimeMillis();
        if (feedDelay == null || feedDelay < 0 || (feedDelay > 0 && now - lastFeed < feedDelay * 1000L)) {
            return;
        }
        if (feedAmount < 0
                && (getSession().isInvincible(player)
                || (player.getGameMode() != GameMode.SURVIVAL && player.getGameMode() != GameMode.ADVENTURE))) {
            // don't starve invincible players
            return;
        }
        Integer configuredMin = set.queryValue(localPlayer, DefaultFlag.MIN_FOOD);
        Integer configuredMax = set.queryValue(localPlayer, DefaultFlag.MAX_FOOD);
        int minHunger = configuredMin == null ? 0 : configuredMin;
        int maxHunger = configuredMax == null ? 20 : configuredMax;
        if (minHunger < 0 || maxHunger < minHunger) {
            return;
        }
        minHunger = Math.min(20, minHunger);
        maxHunger = Math.min(20, maxHunger);
        int hunger = player.getFoodLevel();
        if (feedAmount > 0 ? hunger >= maxHunger : hunger <= minHunger) {
            return;
        }

        int newHunger = feedDelay == 0 ? (feedAmount > 0 ? maxHunger : minHunger)
                : (int) Math.min(maxHunger, Math.max(minHunger, hunger + (long) feedAmount));
        float newSaturation = feedAmount > 0 ? newHunger : Math.min(player.getSaturation(), newHunger);
        player.setFoodLevel(newHunger);
        player.setSaturation(newSaturation);
        lastFeed = now;
    }

}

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

public class HealFlag extends Handler {

    public static final Factory FACTORY = new Factory();
    public static class Factory extends Handler.Factory<HealFlag> {
        @Override
        public HealFlag create(Session session) {
            return new HealFlag(session);
        }
    }

    private long lastHeal = 0;

    public HealFlag(Session session) {
        super(session);
    }

    @Override
    public void tick(Player player, ApplicableRegionSet set) {
        double health = player.getHealth();
        if (health <= 0) {
            return;
        }

        LocalPlayer localPlayer = getPlugin().wrapPlayer(player);
        Integer healAmount = set.queryValue(localPlayer, DefaultFlag.HEAL_AMOUNT);
        if (healAmount == null || healAmount == 0) {
            return;
        }

        Integer healDelay = set.queryValue(localPlayer, DefaultFlag.HEAL_DELAY);
        long now = System.currentTimeMillis();
        if (healDelay == null || healDelay < 0 || (healDelay > 0 && now - lastHeal < healDelay * 1000L)) {
            return;
        }

        if (healAmount < 0
                && (getSession().isInvincible(player)
                || (player.getGameMode() != GameMode.SURVIVAL && player.getGameMode() != GameMode.ADVENTURE))) {
            // don't damage invincible players
            return;
        }
        Double configuredMin = set.queryValue(localPlayer, DefaultFlag.MIN_HEAL);
        Double configuredMax = set.queryValue(localPlayer, DefaultFlag.MAX_HEAL);
        double playerMax = player.getMaxHealth();
        double minHealth = configuredMin == null ? 0.0 : configuredMin;
        double maxHealth = configuredMax == null ? playerMax : configuredMax;
        if (Double.isNaN(minHealth) || Double.isInfinite(minHealth) || minHealth < 0
                || Double.isNaN(maxHealth) || Double.isInfinite(maxHealth) || maxHealth < 0) {
            return;
        }

        minHealth = Math.min(playerMax, minHealth);
        maxHealth = Math.min(playerMax, maxHealth);
        if (minHealth > maxHealth || (healAmount > 0 ? health >= maxHealth : health <= minHealth)) {
            return;
        }

        double newHealth = healDelay == 0 ? (healAmount > 0 ? maxHealth : minHealth)
                : Math.min(maxHealth, Math.max(minHealth, health + healAmount));
        player.setHealth(newHealth);
        lastHeal = now;
    }

}

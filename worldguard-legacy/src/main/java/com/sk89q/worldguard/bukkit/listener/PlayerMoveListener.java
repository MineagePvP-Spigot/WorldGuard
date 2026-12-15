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

package com.sk89q.worldguard.bukkit.listener;

import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.session.MoveType;
import com.sk89q.worldguard.session.Session;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.plugin.PluginManager;
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.Set;

public class PlayerMoveListener implements Listener {

    private final WorldGuardPlugin plugin;
    private boolean registered;

    public PlayerMoveListener(WorldGuardPlugin plugin) {
        this.plugin = plugin;
    }

    public void registerEvents() {
        boolean enabled = plugin.getGlobalStateManager().usePlayerMove;
        if (enabled && !registered) {
            PluginManager pm = plugin.getServer().getPluginManager();
            pm.registerEvents(this, plugin);
        } else if (!enabled && registered) {
            HandlerList.unregisterAll(this);
        }
        registered = enabled;
    }

    public void onPlayerRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();

        Session session = plugin.getSessionManager().get(player);
        session.testMoveTo(player, event.getRespawnLocation(), MoveType.RESPAWN, true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVehicleEnter(VehicleEnterEvent event) {
        Entity entity = event.getEntered();
        if (entity instanceof Player) {
            Player player = (Player) entity;
            Session session = plugin.getSessionManager().get(player);
            if (session.checkMoveTo(player, event.getVehicle().getLocation(), MoveType.EMBARK, true) != null) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAcceptedVehicleEnter(VehicleEnterEvent event) {
        if (event.getEntered() instanceof Player) {
            Player player = (Player) event.getEntered();
            plugin.getSessionManager().get(player)
                    .observeEmbark(player, event.getVehicle());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (event.getTo() == null) {
            return;
        }
        final Player player = event.getPlayer();

        Session session = plugin.getSessionManager().get(player);
        final Location override = session.checkMoveTo(player, event.getTo(), MoveType.MOVE, false);

        if (override != null) {
            override.setX(override.getBlockX() + 0.5);
            override.setY(override.getBlockY());
            override.setZ(override.getBlockZ() + 0.5);
            override.setPitch(event.getTo().getPitch());
            override.setYaw(event.getTo().getYaw());

            event.setTo(override.clone());

            Entity vehicle = player.getVehicle();
            if (vehicle != null) {
                returnVehicleStack(vehicle, override);
                player.teleport(override.clone().add(0, 1, 0));

                Bukkit.getScheduler().runTaskLater(plugin, new Runnable() {
                    @Override
                    public void run() {
                        if (player.isOnline() && !player.isDead() && override.getWorld().equals(player.getWorld())) {
                            player.teleport(override.clone().add(0, 1, 0));
                        }
                    }
                }, 1);
            }
        }
    }

    static void returnVehicleStack(Entity vehicle, Location override) {
        Set<Entity> visited = new HashSet<Entity>();
        Entity current = vehicle;
        while (current != null && visited.add(current)) {
            // Bukkit can detach a rider from its own mount during teleport.
            Entity parent = current.getVehicle();
            current.eject();
            current.setVelocity(new Vector());
            Location target = override.clone();
            if (!(current instanceof LivingEntity)) {
                target.add(0, 1, 0);
            }
            current.teleport(target);
            current = parent;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAcceptedPlayerMove(PlayerMoveEvent event) {
        if (event.getTo() != null) {
            Player player = event.getPlayer();
            plugin.getSessionManager().get(player).observePlayerMove(player, event.getTo());
        }
    }

}

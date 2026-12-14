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

import com.sk89q.worldguard.bukkit.ConfigurationManager;
import com.sk89q.worldguard.bukkit.WorldConfiguration;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.bukkit.util.Locations;
import com.sk89q.worldguard.session.MoveType;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.util.Vector;
import org.spigotmc.event.entity.EntityMountEvent;

import javax.annotation.Nullable;

public class WorldGuardVehicleListener implements Listener {

    private WorldGuardPlugin plugin;

    /**
     * Construct the object;
     *
     * @param plugin
     */
    public WorldGuardVehicleListener(WorldGuardPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Register events.
     */
    public void registerEvents() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        try {
            plugin.getServer().getPluginManager().registerEvents(new SpigotMountListener(), plugin);
        } catch (LinkageError ignored) {
            // Older Bukkit servers may not expose Spigot's mount event.
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onMobEnterVehicle(VehicleEnterEvent event) {
        if (!(event.getEntered() instanceof Player)
                && plugin.getGlobalStateManager().get(event.getVehicle().getWorld()).blockMobVehicleEntry) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onVehicleMove(VehicleMoveEvent event) {
        Vehicle vehicle = event.getVehicle();
        if (vehicle.getPassenger() == null || !(vehicle.getPassenger() instanceof Player)) return;
        Player player = (Player) vehicle.getPassenger();
        World world = vehicle.getWorld();
        ConfigurationManager cfg = plugin.getGlobalStateManager();
        WorldConfiguration wcfg = cfg.get(world);

        if (wcfg.useRegions) {
            // Did we move a block?
            if (Locations.isDifferentBlock(event.getFrom(), event.getTo())) {
                if (null != plugin.getSessionManager().get(player).testMoveTo(player, event.getTo(), MoveType.RIDE)) {
                    vehicle.setVelocity(new Vector(0,0,0));
                    vehicle.teleport(event.getFrom());
                }
            }
        }
    }

    public class SpigotMountListener implements Listener {
        @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
        public void onMount(EntityMountEvent event) {
            Location target = getBoundaryTarget(event);
            if (target != null) {
                Player player = (Player) event.getEntity();
                if (plugin.getSessionManager().get(player).checkMoveTo(player, target, MoveType.EMBARK, true) != null) {
                    event.setCancelled(true);
                }
            }
        }

        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void onMountAccepted(EntityMountEvent event) {
            Location target = getBoundaryTarget(event);
            if (target != null) {
                Player player = (Player) event.getEntity();
                plugin.getSessionManager().get(player).observeEmbark(player, event.getMount());
            }
        }

        @Nullable
        private Location getBoundaryTarget(EntityMountEvent event) {
            // Bukkit vehicles are covered by VehicleEnterEvent.
            if (!(event.getEntity() instanceof Player) || event.getMount() instanceof Vehicle) {
                return null;
            }
            Player player = (Player) event.getEntity();
            Location target = event.getMount().getLocation();
            WorldConfiguration config = plugin.getGlobalStateManager().get(target.getWorld());
            return config.useRegions && config.protectMountBoundaries && Locations.isDifferentBlock(player.getLocation(), target)
                    ? target : null;
        }
    }
}

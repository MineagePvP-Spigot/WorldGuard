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
import com.sk89q.worldguard.bukkit.event.block.BreakBlockEvent;
import com.sk89q.worldguard.bukkit.event.block.PlaceBlockEvent;
import com.sk89q.worldguard.bukkit.event.block.UseBlockEvent;
import com.sk89q.worldguard.bukkit.event.entity.DestroyEntityEvent;
import com.sk89q.worldguard.bukkit.event.entity.SpawnEntityEvent;
import com.sk89q.worldguard.bukkit.event.entity.UseEntityEvent;
import com.sk89q.worldguard.bukkit.event.inventory.UseItemEvent;
import com.sk89q.worldguard.bukkit.lang.Messages;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.event.Event;
import org.bukkit.event.Event.Result;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;

import javax.annotation.Nullable;
import java.util.List;
import java.util.logging.Logger;

import static com.google.common.base.Preconditions.checkNotNull;

public class DebuggingListener extends AbstractListener {

    private final Logger logger;

    /**
     * Construct the listener.
     *
     * @param plugin an instance of WorldGuardPlugin
     * @param logger the logger
     */
    public DebuggingListener(WorldGuardPlugin plugin, Logger logger) {
        super(plugin);
        checkNotNull(logger);
        this.logger = logger;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlaceBlock(PlaceBlockEvent event) {
        logger.info(Messages.text("logs.debug-events.place", "PLACE %1% @%2% [%3%] :%4%%5%",
                event.getEffectiveMaterial(), toBlockString(event.getBlocks()), event.getCause(), getEventName(event.getOriginalEvent()), resultSuffix(event.getResult())));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBreakBlock(BreakBlockEvent event) {
        logger.info(Messages.text("logs.debug-events.dig", "DIG %1% [%2%] @%3% :%4%%5%",
                event.getEffectiveMaterial(), event.getCause(), toBlockString(event.getBlocks()), getEventName(event.getOriginalEvent()), resultSuffix(event.getResult())));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onUseBlock(UseBlockEvent event) {
        logger.info(Messages.text("logs.debug-events.interact-block", "INTERACT %1% [%2%] @%3% :%4%%5%",
                event.getEffectiveMaterial(), event.getCause(), toBlockString(event.getBlocks()), getEventName(event.getOriginalEvent()), resultSuffix(event.getResult())));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSpawnEntity(SpawnEntityEvent event) {
        logger.info(Messages.text("logs.debug-events.spawn", "SPAWN %1% [%2%] @%3% :%4%%5%",
                event.getEffectiveType(), event.getCause(), toBlockString(event.getTarget()), getEventName(event.getOriginalEvent()), resultSuffix(event.getResult())));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDestroyEntity(DestroyEntityEvent event) {
        logger.info(Messages.text("logs.debug-events.destroy", "DESTROY %1% [%2%] @%3% :%4%%5%",
                event.getEntity().getType(), event.getCause(), toBlockString(event.getTarget()), getEventName(event.getOriginalEvent()), resultSuffix(event.getResult())));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onUseEntity(UseEntityEvent event) {
        logger.info(Messages.text("logs.debug-events.interact-entity", "INTERACT %1% [%2%] @%3% :%4%%5%",
                event.getEntity().getType(), event.getCause(), toBlockString(event.getTarget()), getEventName(event.getOriginalEvent()), resultSuffix(event.getResult())));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onUseItem(UseItemEvent event) {
        logger.info(Messages.text("logs.debug-events.use", "USE %1% [%2%] @%3% :%4%%5%",
                event.getItemStack().getType(), event.getCause(), event.getWorld().getName(), getEventName(event.getOriginalEvent()), resultSuffix(event.getResult())));
    }
    
    private static String resultSuffix(Result result) {
        return result == Result.DEFAULT ? "" : Messages.text("logs.debug-events.result", " [%1%]", result);
    }

    private static String toBlockString(Location location) {
        return Messages.text("logs.debug-events.coordinates", "%1%,%2%,%3%",
                location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    private static String toBlockString(List<Block> blocks) {
        StringBuilder builder = new StringBuilder();
        String separator = Messages.text("logs.debug-events.block-separator", "|");
        boolean first = true;
        for (Block block : blocks) {
            if (!first) {
                builder.append(separator);
            }
            builder.append(Messages.text("logs.debug-events.coordinates", "%1%,%2%,%3%",
                    block.getX(), block.getY(), block.getZ()));
            first = false;
        }
        return builder.toString();
    }

    private String getEventName(@Nullable Event event) {
        return event != null ? event.getEventName() : Messages.text("logs.debug-events.unknown-event", "?");
    }

}

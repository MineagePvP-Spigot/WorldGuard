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

package com.sk89q.worldguard.bukkit.commands.region;

import com.google.common.base.Function;
import com.google.common.base.Joiner;
import com.google.common.base.Predicate;
import com.google.common.collect.Iterables;
import com.sk89q.minecraft.util.commands.CommandContext;
import com.sk89q.minecraft.util.commands.CommandException;
import com.sk89q.worldedit.BlockVector;
import com.sk89q.worldedit.Vector;
import com.sk89q.worldedit.bukkit.WorldEditPlugin;
import com.sk89q.worldedit.bukkit.selections.CuboidSelection;
import com.sk89q.worldedit.bukkit.selections.Polygonal2DSelection;
import com.sk89q.worldedit.bukkit.selections.Selection;
import com.sk89q.worldguard.bukkit.RegionContainer;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.bukkit.lang.Messages;
import com.sk89q.worldguard.bukkit.permission.RegionPermissionModel;
import com.sk89q.worldguard.protection.flags.Flag;
import com.sk89q.worldguard.protection.flags.FlagContext;
import com.sk89q.worldguard.protection.flags.InvalidFlagFormat;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.GlobalProtectedRegion;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedPolygonalRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

class RegionCommandsBase {

    protected RegionCommandsBase() {
    }

    /**
     * Get the permission model to lookup permissions.
     *
     * @param sender the sender
     * @return the permission model
     */
    protected static RegionPermissionModel getPermissionModel(CommandSender sender) {
        return new RegionPermissionModel(WorldGuardPlugin.inst(), sender);
    }

    /**
     * Gets the world from the given flag, or falling back to the the current player
     * if the sender is a player, otherwise reporting an error.
     *
     * @param args the arguments
     * @param sender the sender
     * @param flag the flag (such as 'w')
     * @return a world
     * @throws CommandException on error
     */
    protected static World checkWorld(CommandContext args, CommandSender sender, char flag) throws CommandException {
        if (args.hasFlag(flag)) {
            return WorldGuardPlugin.inst().matchWorld(sender, args.getFlag(flag));
        } else {
            if (sender instanceof Player) {
                return WorldGuardPlugin.inst().checkPlayer(sender).getWorld();
            } else {
                throw new CommandException(Messages.text("region.world.required", "Please specify the world with -%1% world_name.", flag));
            }
        }
    }

    /**
     * Validate a region ID.
     *
     * @param id the id
     * @param allowGlobal whether __global__ is allowed
     * @return the id given
     * @throws CommandException thrown on an error
     */
    protected static String checkRegionId(String id, boolean allowGlobal) throws CommandException {
        if (!ProtectedRegion.isValidId(id)) {
            throw new CommandException(Messages.text("region.id.invalid", "The region name of '%1%' contains characters that are not allowed.", id));
        }

        if (!allowGlobal && id.equalsIgnoreCase("__global__")) { // Sorry, no global
            throw new CommandException(Messages.text("region.id.global-not-allowed", "Sorry, you can't use __global__ here."));
        }

        return id;
    }

    /**
     * Get a protected region by a given name, otherwise throw a
     * {@link CommandException}.
     *
     * <p>This also validates the region ID.</p>
     *
     * @param regionManager the region manager
     * @param id the name to search
     * @param allowGlobal true to allow selecting __global__
     * @throws CommandException thrown if no region is found by the given name
     */
    protected static ProtectedRegion checkExistingRegion(RegionManager regionManager, String id, boolean allowGlobal) throws CommandException {
        // Validate the id
        checkRegionId(id, allowGlobal);

        ProtectedRegion region = regionManager.getRegion(id);

        if (region == null) {
            throw new CommandException(Messages.text("region.id.not-found", "No region could be found with the name of '%1%'.", id));
        }

        return region;
    }

    /** Inspect the implicit global region without adding it to the world data. */
    protected static ProtectedRegion checkRegionForInspection(RegionManager manager, String id) throws CommandException {
        if ("__global__".equalsIgnoreCase(id)) {
            ProtectedRegion global = manager.getRegion(id);
            return global != null ? global : new GlobalProtectedRegion("__global__");
        }
        return checkExistingRegion(manager, id, true);
    }


    /**
     * Get the region at the player's location, if possible.
     *
     * <p>If the player is standing in several regions, an error will be raised
     * and a list of regions will be provided.</p>
     *
     * <p>If the player is not standing in any regions, the global region will
     * returned if allowGlobal is true and it exists.</p>
     *
     * @param regionManager the region manager
     * @param player the player
     * @param allowGlobal whether to search for a global region if no others are found
     * @param permitted filters out regions the sender cannot use for the command
     * @return a region
     * @throws CommandException thrown if no region was found
     */
    protected static ProtectedRegion checkRegionStandingIn(RegionManager regionManager, Player player,
            boolean allowGlobal, Predicate<ProtectedRegion> permitted) throws CommandException {
        Vector position = com.sk89q.worldedit.bukkit.BukkitUtil.toVector(player.getLocation()).floor();
        List<String> ids = regionManager.getApplicableRegionsIDs(position);
        if (ids.isEmpty()) {
            if (allowGlobal) {
                ProtectedRegion global = regionManager.getRegion("__global__");
                if (global == null) {
                    global = new GlobalProtectedRegion("__global__");
                }
                player.sendMessage(Messages.prefixed(Messages.text("region.location.using-global", "&7You're not standing in any regions. Using the global region for this world instead.")));
                return global;
            }
            throw new CommandException(Messages.text("region.location.no-region", "You're not standing in a region. Specify a region ID."));
        }

        List<ProtectedRegion> allowed = new ArrayList<ProtectedRegion>();
        List<String> allowedIds = new ArrayList<String>();
        for (String id : ids) {
            ProtectedRegion region = regionManager.getRegion(id);
            if (region != null && permitted.apply(region)) {
                allowed.add(region);
                allowedIds.add(id);
            }
        }
        if (allowed.isEmpty()) {
            throw new CommandException(Messages.text("region.location.permission-denied", "You don't have permission to use this command on a region at your location."));
        }
        if (allowed.size() > 1) {
            Collections.sort(allowedIds);
            throw new CommandException(Messages.text("region.location.choose-region", "Choose a region: %1%", Joiner.on(", ").join(allowedIds)));
        }
        return allowed.get(0);
    }

    /**
     * Get a WorldEdit selection for a player, or emit an exception if there is none
     * available.
     *
     * @param player the player
     * @return the selection
     * @throws CommandException thrown on an error
     */
    protected static Selection checkSelection(Player player) throws CommandException {
        WorldEditPlugin worldEdit = WorldGuardPlugin.inst().getWorldEdit();
        Selection selection = worldEdit.getSelection(player);

        if (selection == null) {
            throw new CommandException(Messages.text("region.selection.required", "Please select an area first. Use WorldEdit to make a selection! (wiki: http://wiki.sk89q.com/wiki/WorldEdit)."));
        }

        return selection;
    }

    /**
     * Check that a region with the given ID does not already exist.
     *
     * @param manager the manager
     * @param id the ID
     * @throws CommandException thrown if the ID already exists
     */
    protected static void checkRegionDoesNotExist(RegionManager manager, String id, boolean mayRedefine) throws CommandException {
        if (manager.hasRegion(id)) {
            throw new CommandException(mayRedefine
                    ? Messages.text("region.id.already-exists-redefine", "A region with that name already exists. Please choose another name. To change the shape, use /region redefine %1%.", id)
                    : Messages.text("region.id.already-exists", "A region with that name already exists. Please choose another name."));
        }
    }

    /**
     * Check that the given region manager is not null.
     *
     * @param plugin the plugin
     * @param world the world
     * @throws CommandException thrown if the manager is null
     */
    protected static RegionManager checkRegionManager(WorldGuardPlugin plugin, World world) throws CommandException {
        if (!plugin.getGlobalStateManager().get(world).useRegions) {
            throw new CommandException(Messages.text("region.world.region-support-disabled", "Region support is disabled in the target world. It can be enabled per-world in WorldGuard's configuration files. However, you may need to restart your server afterwards."));
        }

        RegionManager manager = plugin.getRegionContainer().get(world);
        if (manager == null) {
            throw new CommandException(Messages.text("region.world.data-load-failed", "Region data failed to load for this world. Please ask a server administrator to read the logs to identify the reason."));
        }
        return manager;
    }

    protected static void checkCurrentRegionManager(WorldGuardPlugin plugin, World world, RegionManager expected)
            throws CommandException {
        if (Bukkit.getWorld(world.getUID()) != world || plugin.getRegionContainer().get(world) != expected) {
            throw new CommandException(Messages.text("region.world.data-changed", "Region data for '%1%' changed while the command was pending. Try again.", world.getName()));
        }
    }

    /**
     * Create a {@link ProtectedRegion} from the player's selection.
     *
     * @param player the player
     * @param id the ID of the new region
     * @return a new region
     * @throws CommandException thrown on an error
     */
    protected static ProtectedRegion checkRegionFromSelection(Player player, String id) throws CommandException {
        Selection selection = checkSelection(player);

        // Detect the type of region from WorldEdit
        if (selection instanceof Polygonal2DSelection) {
            Polygonal2DSelection polySel = (Polygonal2DSelection) selection;
            int minY = polySel.getNativeMinimumPoint().getBlockY();
            int maxY = polySel.getNativeMaximumPoint().getBlockY();
            return new ProtectedPolygonalRegion(id, polySel.getNativePoints(), minY, maxY);
        } else if (selection instanceof CuboidSelection) {
            BlockVector min = selection.getNativeMinimumPoint().toBlockVector();
            BlockVector max = selection.getNativeMaximumPoint().toBlockVector();
            return new ProtectedCuboidRegion(id, min, max);
        } else {
            throw new CommandException(Messages.text("region.selection.unsupported-shape", "Sorry, you can only use cuboids and polygons for WorldGuard regions."));
        }
    }

    /**
     * Warn the region saving is failing.
     *
     * @param sender the sender to send the message to
     */
    protected static void warnAboutSaveFailures(CommandSender sender) {
        RegionContainer container = WorldGuardPlugin.inst().getRegionContainer();
        Set<RegionManager> failures = container.getSaveFailures();

        if (failures.size() > 0) {
            String failingList = Joiner.on(", ").join(Iterables.transform(failures, new Function<RegionManager, String>() {
                @Override
                public String apply(RegionManager regionManager) {
                    return "'" + regionManager.getName() + "'";
                }
            }));

            sender.sendMessage(Messages.prefixed(Messages.text("region.warnings.background-save-failed", "&6(Warning: The background saving of region data is failing for these worlds: %1%. Your changes are getting lost. See the server log for more information.)", failingList)));
        }
    }

    /**
     * Warn the sender if the dimensions of the given region are worrying.
     *
     * @param sender the sender to send the message to
     * @param region the region
     */
    protected static void warnAboutDimensions(CommandSender sender, ProtectedRegion region) {
        int height = region.getMaximumPoint().getBlockY() - region.getMinimumPoint().getBlockY();
        if (height <= 2) {
            sender.sendMessage(Messages.prefixed(Messages.text("region.warnings.short-region", "&7(Warning: The height of the region was %1% block(s).)", height + 1)));
        }
    }

    protected static void warnAboutSpawnOverlap(CommandSender sender, World world, ProtectedRegion region) {
        int radius = Bukkit.getSpawnRadius();
        if (radius <= 0 || world.getEnvironment() != World.Environment.NORMAL
                || Bukkit.getOperators().isEmpty() || !region.isPhysicalArea()) {
            return;
        }
        org.bukkit.Location spawn = world.getSpawnLocation();
        BlockVector min = new BlockVector(spawn.getBlockX() - radius, 0, spawn.getBlockZ() - radius);
        BlockVector max = new BlockVector(spawn.getBlockX() + radius, world.getMaxHeight() - 1, spawn.getBlockZ() + radius);
        ProtectedRegion vanillaSpawn = new ProtectedCuboidRegion("__vanilla_spawn__", min, max);
        if (!vanillaSpawn.getIntersectingRegions(Collections.singleton(region)).isEmpty()) {
            sender.sendMessage(Messages.prefixed(Messages.text("region.warnings.vanilla-spawn-overlap", "&6This region overlaps vanilla spawn protection. WorldGuard cannot override vanilla spawn protection for non-operators.")));
        }
    }

    /**
     * Inform a new user about automatic protection.
     *
     * @param sender the sender to send the message to
     * @param manager the region manager
     * @param region the region
     */
    protected static void informNewUser(CommandSender sender, RegionManager manager, ProtectedRegion region) {
        if (manager.getRegions().size() <= 2) {
            sender.sendMessage(Messages.prefixed(Messages.text("region.warnings.region-now-protected", "&7(This region is NOW PROTECTED from modification from others. Don't want that? Use &b/rg flag %1% passthrough allow&7)", region.getId())));
        }
    }

    /**
     * Set a player's selection to a given region.
     *
     * @param player the player
     * @param region the region
     * @throws CommandException thrown on a command error
     */
    protected static void setPlayerSelection(Player player, ProtectedRegion region) throws CommandException {
        setPlayerSelection(player, player.getWorld(), region);
    }

    protected static void setPlayerSelection(Player player, World world, ProtectedRegion region) throws CommandException {
        WorldEditPlugin worldEdit = WorldGuardPlugin.inst().getWorldEdit();
        // Set selection
        if (region instanceof ProtectedCuboidRegion) {
            ProtectedCuboidRegion cuboid = (ProtectedCuboidRegion) region;
            Vector pt1 = cuboid.getMinimumPoint();
            Vector pt2 = cuboid.getMaximumPoint();
            CuboidSelection selection = new CuboidSelection(world, pt1, pt2);
            worldEdit.setSelection(player, selection);
            player.sendMessage(Messages.prefixed(Messages.text("region.selection.cuboid-selected", "&eRegion selected as a cuboid.")));

        } else if (region instanceof ProtectedPolygonalRegion) {
            ProtectedPolygonalRegion poly2d = (ProtectedPolygonalRegion) region;
            Polygonal2DSelection selection = new Polygonal2DSelection(
                    world, poly2d.getPoints(),
                    poly2d.getMinimumPoint().getBlockY(),
                    poly2d.getMaximumPoint().getBlockY() );
            worldEdit.setSelection(player, selection);
            player.sendMessage(Messages.prefixed(Messages.text("region.selection.polygon-selected", "&eRegion selected as a polygon.")));

        } else if (region instanceof GlobalProtectedRegion) {
            throw new CommandException(Messages.text("region.selection.global-region", "Can't select global regions! That would cover the entire world."));

        } else {
            throw new CommandException(Messages.text("region.selection.unknown-type", "Unknown region type: %1%", region.getClass().getCanonicalName()));
        }
    }

    /**
     * Utility method to set a flag.
     *
     * @param region the region
     * @param flag the flag
     * @param sender the sender
     * @param value the value
     * @throws InvalidFlagFormat thrown if the value is invalid
     */
    protected static <V> void setFlag(ProtectedRegion region, Flag<V> flag, CommandSender sender, String value) throws InvalidFlagFormat {
        region.setFlag(flag, flag.parseInput(FlagContext.create().setSender(sender).setInput(value).setObject("region", region).build()));
    }

    protected static <V> void setFlag(ProtectedRegion region, Flag<V> flag, CommandSender sender, World world, String value) throws InvalidFlagFormat {
        FlagContext context = FlagContext.create().setSender(sender).setInput(value)
                .setObject("region", region).setObject("world", world).build();
        region.setFlag(flag, flag.parseInput(context));
    }

}

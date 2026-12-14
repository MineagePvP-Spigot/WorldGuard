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

import com.google.common.base.Joiner;
import com.google.common.base.Predicate;
import com.google.common.collect.ImmutableSet;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.sk89q.minecraft.util.commands.Command;
import com.sk89q.minecraft.util.commands.CommandContext;
import com.sk89q.minecraft.util.commands.CommandException;
import com.sk89q.minecraft.util.commands.CommandPermissions;
import com.sk89q.minecraft.util.commands.CommandPermissionsException;
import com.sk89q.worldedit.Location;
import com.sk89q.worldedit.Vector;
import com.sk89q.worldedit.bukkit.BukkitUtil;
import com.sk89q.worldguard.LocalPlayer;
import com.sk89q.worldguard.bukkit.ConfigurationManager;
import com.sk89q.worldguard.bukkit.RegionContainer;
import com.sk89q.worldguard.bukkit.WorldConfiguration;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.bukkit.commands.AsyncCommandHelper;
import com.sk89q.worldguard.bukkit.border.BorderParticle;
import com.sk89q.worldguard.bukkit.border.BorderPreview;
import com.sk89q.worldguard.bukkit.commands.CommandUtils;
import com.sk89q.worldguard.bukkit.commands.FutureProgressListener;
import com.sk89q.worldguard.bukkit.commands.MessageFutureCallback.Builder;
import com.sk89q.worldguard.bukkit.commands.task.RegionAdder;
import com.sk89q.worldguard.bukkit.commands.task.RegionLister;
import com.sk89q.worldguard.bukkit.commands.task.RegionManagerSaver;
import com.sk89q.worldguard.bukkit.commands.task.RegionRemover;
import com.sk89q.worldguard.bukkit.lang.Messages;
import com.sk89q.worldguard.bukkit.permission.RegionPermissionModel;
import com.sk89q.worldguard.bukkit.util.logging.LoggerToChatHandler;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.FlagValueCalculator;
import com.sk89q.worldguard.protection.flags.DefaultFlag;
import com.sk89q.worldguard.protection.flags.Flag;
import com.sk89q.worldguard.protection.flags.FlagContext;
import com.sk89q.worldguard.protection.flags.InvalidFlagFormat;
import com.sk89q.worldguard.protection.flags.LocationFlag;
import com.sk89q.worldguard.protection.flags.RegionGroup;
import com.sk89q.worldguard.protection.flags.RegionGroupFlag;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.flags.registry.FlagRegistry;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.managers.RemovalStrategy;
import com.sk89q.worldguard.protection.managers.migration.DriverMigration;
import com.sk89q.worldguard.protection.managers.migration.MigrationException;
import com.sk89q.worldguard.protection.managers.migration.UUIDMigration;
import com.sk89q.worldguard.protection.managers.storage.DriverType;
import com.sk89q.worldguard.protection.managers.storage.RegionDriver;
import com.sk89q.worldguard.protection.managers.storage.StorageException;
import com.sk89q.worldguard.protection.regions.GlobalProtectedRegion;
import com.sk89q.worldguard.protection.regions.ProtectedPolygonalRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion.CircularInheritanceException;
import com.sk89q.worldguard.session.SessionManager;
import com.sk89q.worldguard.util.Enums;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * Implements the /region commands for WorldGuard.
 */
public final class RegionCommands extends RegionCommandsBase {

    private static final Logger log = Logger.getLogger(RegionCommands.class.getCanonicalName());
    private final WorldGuardPlugin plugin;

    public RegionCommands(WorldGuardPlugin plugin) {
        checkNotNull(plugin);
        this.plugin = plugin;
    }

    public static List<String> completeFlag(WorldGuardPlugin plugin, CommandSender sender, String[] args) {
        if (args.length < 3) {
            return Collections.emptyList();
        }
        try {
            CommandContext context = new CommandContext(Arrays.copyOf(args, args.length - 1),
                    ImmutableSet.of('g', 'w'));
            if (context.argsLength() != 1) {
                return Collections.emptyList();
            }
            World world = checkWorld(context, sender, 'w');
            RegionManager manager = checkRegionManager(plugin, world);
            String id = context.getString(0);
            ProtectedRegion region = manager.getRegion(id);
            if (region == null && "__global__".equalsIgnoreCase(id)) {
                region = new GlobalProtectedRegion("__global__");
            }
            RegionPermissionModel permissions = getPermissionModel(sender);
            if (region == null || !permissions.maySetFlag(region)) {
                return Collections.emptyList();
            }
            String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
            List<String> matches = new ArrayList<String>();
            for (Flag<?> flag : plugin.getFlagRegistry()) {
                if (flag.getName().toLowerCase(Locale.ROOT).startsWith(prefix) && permissions.maySetFlag(region, flag)) {
                    matches.add(flag.getName());
                }
            }
            Collections.sort(matches);
            return matches;
        } catch (CommandException e) {
            return Collections.emptyList();
        }
    }
    
    /**
     * Defines a new region.
     * 
     * @param args the arguments
     * @param sender the sender
     * @throws CommandException any error
     */
    @Command(aliases = {"define", "def", "d", "create"},
             usage = "<id> <owner1 <owner2 <owners>",
             flags = "ng",
             desc = "Defines a region",
             min = 1)
    public void define(CommandContext args, final CommandSender sender) throws CommandException {
        warnAboutSaveFailures(sender);
        Player player = plugin.checkPlayer(sender);
        final World world = player.getWorld();

        // Check permissions
        if (!getPermissionModel(sender).mayDefine()) {
            throw new CommandPermissionsException();
        }

        final String id = checkRegionId(args.getString(0), false);

        final RegionManager manager = checkRegionManager(plugin, world);

        checkRegionDoesNotExist(manager, id, true);

        ProtectedRegion region;

        if (args.hasFlag('g')) {
            region = new GlobalProtectedRegion(id);
        } else {
            region = checkRegionFromSelection(player, id);
            warnAboutDimensions(player, region);
            warnAboutSpawnOverlap(player, player.getWorld(), region);
            informNewUser(player, manager, region);
        }

        RegionAdder task = new RegionAdder(plugin, manager, region);
        task.addOwnersFromCommand(args, 2);
        task.setCommitValidation(new Callable<Void>() {
            @Override
            public Void call() throws CommandException {
                checkCurrentRegionManager(plugin, world, manager);
                if (!getPermissionModel(sender).mayDefine()) {
                    throw new CommandPermissionsException();
                }
                checkRegionDoesNotExist(manager, id, true);
                return null;
            }
        });
        ListenableFuture<?> future = plugin.getExecutorService().submit(task);

        AsyncCommandHelper.wrap(future, plugin, player)
                .registerWithSupervisor(Messages.text("region.define.task", "Adding the region '%1%'...", id))
                .sendMessageAfterDelay(Messages.text("region.define.progress", "(Please wait... adding '%1%'...)", id))
                .thenRespondWith(
                        Messages.text("region.define.success", "A new region has been made named '%1%'.", id),
                        Messages.text("region.define.failed", "Failed to add the region '%1%'", id));
    }

    /**
     * Re-defines a region with a new selection.
     * 
     * @param args the arguments
     * @param sender the sender
     * @throws CommandException any error
     */
    @Command(aliases = {"redefine", "update", "move"},
             usage = "<id>",
             desc = "Re-defines the shape of a region",
             flags = "g",
             min = 1, max = 1)
    public void redefine(CommandContext args, final CommandSender sender) throws CommandException {
        warnAboutSaveFailures(sender);

        Player player = plugin.checkPlayer(sender);
        final World world = player.getWorld();

        final String id = checkRegionId(args.getString(0), false);

        final RegionManager manager = checkRegionManager(plugin, world);

        final ProtectedRegion existing = checkExistingRegion(manager, id, false);

        // Check permissions
        if (!getPermissionModel(sender).mayRedefine(existing)) {
            throw new CommandPermissionsException();
        }

        final ProtectedRegion region;

        if (args.hasFlag('g')) {
            region = new GlobalProtectedRegion(id);
        } else {
            region = checkRegionFromSelection(player, id);
            warnAboutDimensions(player, region);
            warnAboutSpawnOverlap(player, world, region);
            informNewUser(player, manager, region);
        }

        RegionAdder task = new RegionAdder(plugin, manager, region);
        task.setCommitValidation(new Callable<Void>() {
            @Override
            public Void call() throws CommandException {
                checkCurrentRegionManager(plugin, world, manager);
                if (manager.getRegion(id) != existing) {
                    throw new CommandException(Messages.text("region.id.replaced", "Region '%1%' was replaced while the command was pending. Try again.", id));
                }
                if (!getPermissionModel(sender).mayRedefine(existing)) {
                    throw new CommandPermissionsException();
                }
                region.copyFrom(existing);
                return null;
            }
        });
        ListenableFuture<?> future = plugin.getExecutorService().submit(task);

        AsyncCommandHelper.wrap(future, plugin, player)
                .registerWithSupervisor(Messages.text("region.redefine.task", "Updating the region '%1%'...", id))
                .sendMessageAfterDelay(Messages.text("region.redefine.progress", "(Please wait... updating '%1%'...)", id))
                .thenRespondWith(
                        Messages.text("region.redefine.success", "Region '%1%' has been updated with a new area.", id),
                        Messages.text("region.redefine.failed", "Failed to update the region '%1%'", id));
    }

    /**
     * Claiming command for users.
     * 
     * <p>This command is a joke and it needs to be rewritten. It was contributed
     * code :(</p>
     * 
     * @param args the arguments
     * @param sender the sender
     * @throws CommandException any error
     */
    @Command(aliases = {"claim"},
             usage = "<id>",
             desc = "Claim a region",
             min = 1, max = 1)
    public void claim(CommandContext args, CommandSender sender) throws CommandException {
        warnAboutSaveFailures(sender);

        final Player player = plugin.checkPlayer(sender);
        final World world = player.getWorld();
        String id = checkRegionId(args.getString(0), false);
        final RegionManager manager = checkRegionManager(plugin, world);
        final ProtectedRegion region = checkRegionFromSelection(player, id);
        validateClaim(player, world, manager, region);
        warnAboutSpawnOverlap(player, world, region);

        final RegionAdder task = new RegionAdder(plugin, manager, region);
        region.getOwners().addPlayer(player.getUniqueId());
        task.setCommitValidation(new Callable<Void>() {
            @Override
            public Void call() throws CommandException {
                checkCurrentRegionManager(plugin, world, manager);
                String parent = validateClaim(player, world, manager, region).setParentOnClaim.trim();
                task.setParentOnClaim(parent.isEmpty() ? null : parent);
                return null;
            }
        });
        ListenableFuture<?> future = plugin.getExecutorService().submit(task);

        AsyncCommandHelper.wrap(future, plugin, player)
                .registerWithSupervisor(Messages.text("region.claim.task", "Claiming the region '%1%'...", id))
                .sendMessageAfterDelay(Messages.text("region.claim.progress", "(Please wait... claiming '%1%'...)", id))
                .thenRespondWith(
                        Messages.text("region.claim.success", "A new region has been claimed named '%1%'.", id),
                        Messages.text("region.claim.failed", "Failed to claim the region '%1%'", id));
    }

    private WorldConfiguration validateClaim(Player player, World world, RegionManager manager, ProtectedRegion region)
            throws CommandException {
        RegionPermissionModel permModel = getPermissionModel(player);
        if (!permModel.mayClaim()) {
            throw new CommandPermissionsException();
        }
        checkRegionDoesNotExist(manager, region.getId(), false);
        LocalPlayer localPlayer = plugin.wrapPlayer(player);
        WorldConfiguration wcfg = plugin.getGlobalStateManager().get(world);

        // Check whether the player has created too many regions
        if (!permModel.mayClaimRegionsUnbounded()) {
            int maxRegionCount = wcfg.getMaxRegionCount(player);
            if (maxRegionCount >= 0
                    && manager.getRegionCountOfPlayer(localPlayer) >= maxRegionCount) {
                throw new CommandException(Messages.text("region.claim.too-many-owned", "You own too many regions, delete one first to claim a new one."));
            }
        }

        // Check the claim against the regions currently in force.
        ApplicableRegionSet regions = manager.getApplicableRegions(region);

        // Check if this region overlaps any other region
        if (regions.size() > 0) {
            if (!regions.isOwnerOfAll(localPlayer)) {
                throw new CommandException(Messages.text("region.claim.overlap", "This region overlaps with someone else's region."));
            }
        } else {
            if (wcfg.claimOnlyInsideExistingRegions) {
                throw new CommandException(Messages.text("region.claim.must-be-inside-owned-region", "You may only claim regions inside existing regions that you or your group own."));
            }
        }

        if (wcfg.maxClaimVolume >= Integer.MAX_VALUE) {
            throw new CommandException(Messages.text("region.claim.invalid-volume-limit", "The maximum claim volume get in the configuration is higher than is supported. Currently, it must be %1% or smaller. Please contact a server administrator.", Integer.MAX_VALUE));
        }

        // Check claim volume
        if (!permModel.mayClaimRegionsUnbounded()) {
            if (region instanceof ProtectedPolygonalRegion) {
                throw new CommandException(Messages.text("region.claim.polygon-unsupported", "Polygons are currently not supported for /rg claim."));
            }

            if (region.volume() > wcfg.maxClaimVolume) {
                throw new CommandException(Messages.text("region.claim.volume-exceeded", "This region is too large to claim. Max. volume: %1%, your volume: %2%", wcfg.maxClaimVolume, region.volume()));
            }
        }
        return wcfg;
    }

    /**
     * Get a WorldEdit selection from a region.
     * 
     * @param args the arguments
     * @param sender the sender
     * @throws CommandException any error
     */
    @Command(aliases = {"select", "sel", "s"},
             usage = "<id>",
             desc = "Load a region as a WorldEdit selection",
             min = 0, max = 1)
    public void select(CommandContext args, CommandSender sender) throws CommandException {
        Player player = plugin.checkPlayer(sender);
        World world = player.getWorld();
        RegionManager manager = checkRegionManager(plugin, world);
        final RegionPermissionModel permModel = getPermissionModel(sender);
        ProtectedRegion existing;
        
        // If no arguments were given, get the region that the player is inside
        if (args.argsLength() == 0) {
            existing = checkRegionStandingIn(manager, player, false, new Predicate<ProtectedRegion>() {
                @Override
                public boolean apply(ProtectedRegion region) {
                    return permModel.maySelect(region);
                }
            });
        } else {
            existing = checkExistingRegion(manager, args.getString(0), false);
        }

        // Check permissions
        if (!permModel.maySelect(existing)) {
            throw new CommandPermissionsException();
        }

        // Select
        setPlayerSelection(player, existing);
    }

    /**
     * Get information about a region.
     * 
     * @param args the arguments
     * @param sender the sender
     * @throws CommandException any error
     */
    @Command(aliases = {"info", "i"},
             usage = "<id>",
             flags = "usw:",
             desc = "Get information about a region",
             min = 0, max = 1)
    public void info(CommandContext args, CommandSender sender) throws CommandException {
        warnAboutSaveFailures(sender);

        World world = checkWorld(args, sender, 'w'); // Get the world
        final RegionPermissionModel permModel = getPermissionModel(sender);
        final boolean select = args.hasFlag('s');

        // Lookup the existing region
        RegionManager manager = checkRegionManager(plugin, world);
        ProtectedRegion existing;

        if (args.argsLength() == 0) { // Get region from where the player is
            if (!(sender instanceof Player)) {
                throw new CommandException(Messages.textWithLegacyKey("region-info.console-id-required", "region.info.console-id-required", "Please specify the region with /region info -w world_name region_name."));
            }
            
            if (!((Player) sender).getWorld().equals(world)) {
                throw new CommandException(Messages.textWithLegacyKey("region-info.other-world-id-required", "region.info.other-world-id-required", "Specify a region ID when inspecting another world."));
            }
            existing = checkRegionStandingIn(manager, (Player) sender, true, new Predicate<ProtectedRegion>() {
                @Override
                public boolean apply(ProtectedRegion region) {
                    return permModel.mayLookup(region) && (!select || permModel.maySelect(region));
                }
            });
        } else { // Get region from the ID
            existing = checkRegionForInspection(manager, args.getString(0));
        }

        // Check permissions
        if (!permModel.mayLookup(existing)) {
            throw new CommandPermissionsException();
        }

        // Let the player select the region
        if (select) {
            // Check permissions
            if (!permModel.maySelect(existing)) {
                throw new CommandPermissionsException();
            }

            setPlayerSelection(plugin.checkPlayer(sender), world, existing);
        }

        // Print region information
        warnAboutSpawnOverlap(sender, world, existing);
        RegionPrintoutBuilder printout = new RegionPrintoutBuilder(existing, args.hasFlag('u') ? null : plugin.getProfileCache());
        ListenableFuture<?> future = Futures.transform(
                plugin.getExecutorService().submit(printout),
                CommandUtils.messageFunction(sender, false));

        // If it takes too long...
        FutureProgressListener.addProgressListener(
                future, sender, Messages.textWithLegacyKey("region-info.progress", "region.info.progress", "(Please wait... fetching region information...)"));

        // Send a response message
        Futures.addCallback(future,
                new Builder(plugin, sender)
                        .onFailure(Messages.textWithLegacyKey("region-info.failed", "region.info.failed", "Failed to fetch region information"))
                        .build());
    }

    /**
     * List regions.
     * 
     * @param args the arguments
     * @param sender the sender
     * @throws CommandException any error
     */
    @Command(aliases = {"list"},
             usage = "<-w world> <-p owner <-n>> <-i id-filter> <-s> <page>",
             desc = "Get a list of regions",
             flags = "np:w:i:s",
             max = 1)
    public void list(CommandContext args, CommandSender sender) throws CommandException {
        warnAboutSaveFailures(sender);

        World world = checkWorld(args, sender, 'w'); // Get the world
        String ownedBy;
        
        // Get page
        int page = args.getInteger(0, 1);
        if (page < 1) {
            throw new CommandException(Messages.text("region.list.page-required", "Page number must be at least 1."));
        }

        // -p flag to lookup a player's regions
        if (args.hasFlag('p')) {
            ownedBy = args.getFlag('p');
        } else {
            ownedBy = null; // List all regions
        }

        // Check permissions
        if (!getPermissionModel(sender).mayList(ownedBy)) {
            ownedBy = sender.getName(); // assume they only want their own
            if (!getPermissionModel(sender).mayList(ownedBy)) {
                throw new CommandPermissionsException();
            }
        }

        RegionManager manager = checkRegionManager(plugin, world);

        RegionLister task = new RegionLister(plugin, manager, sender);
        task.setPage(page - 1);
        if (ownedBy != null) {
            task.filterOwnedByName(ownedBy, args.hasFlag('n'));
        }
        if (args.hasFlag('i')) {
            task.filterById(args.getFlag('i'));
        }
        if (args.hasFlag('s')) {
            Player player = plugin.checkPlayer(sender);
            if (!player.getWorld().equals(world) || !checkSelection(player).getWorld().equals(world)) {
                throw new CommandException(Messages.text("region.list.selection-required", "Make a WorldEdit selection in the target world first."));
            }
            task.filterBySelection(checkRegionFromSelection(player, "__list_selection__"));
        }

        ListenableFuture<?> future = plugin.getExecutorService().submit(task);

        AsyncCommandHelper.wrap(future, plugin, sender)
                .registerWithSupervisor(Messages.text("region.list.task", "Getting list of regions..."))
                .sendMessageAfterDelay(Messages.text("region.list.progress", "(Please wait... fetching region list...)"))
                .thenTellErrorsOnly(Messages.text("region.list.failed", "Failed to fetch region list"));
    }

    /**
     * Set a flag.
     * 
     * @param args the arguments
     * @param sender the sender
     * @throws CommandException any error
     */
    @Command(aliases = {"flag", "f"},
             usage = "<id> <flag> <-w world> <-g group> <value>",
             flags = "g:w:e",
             desc = "Set flags",
             min = 2)
    public void flag(CommandContext args, CommandSender sender) throws CommandException {
        warnAboutSaveFailures(sender);

        World world = checkWorld(args, sender, 'w'); // Get the world
        String flagName = args.getString(1);
        String value = args.argsLength() >= 3 ? Joiner.on(' ').join(args.getParsedSlice(2)) : null;
        RegionGroup groupValue = null;
        FlagRegistry flagRegistry = plugin.getFlagRegistry();
        RegionPermissionModel permModel = getPermissionModel(sender);

        if (args.hasFlag('e')) {
            if (value != null) {
                throw new CommandException(Messages.text("region.flag.empty-with-value", "You cannot use -e(mpty) with a flag value."));
            }

            value = "";
        }

        // Add color codes
        if (value != null) {
            value = CommandUtils.replaceColorMacros(value);
        }

        // Lookup the existing region
        RegionManager manager = checkRegionManager(plugin, world);
        ProtectedRegion existing = checkRegionForInspection(manager, args.getString(0));

        // Check permissions
        if (!permModel.maySetFlag(existing)) {
            throw new CommandPermissionsException();
        }

        Flag<?> foundFlag = DefaultFlag.fuzzyMatchFlag(flagRegistry, flagName);

        // We didn't find the flag, so let's print a list of flags that the user
        // can use, and do nothing afterwards
        if (foundFlag == null) {
            List<String> available = new ArrayList<String>();
            for (Flag<?> flag : flagRegistry) {
                if (permModel.maySetFlag(existing, flag)) {
                    available.add(flag.getName());
                }
            }
            Collections.sort(available);
            sender.sendMessage(Messages.prefixed(Messages.text("region.flag.unknown", "&cUnknown flag specified: %1%", flagName)));
            if (!available.isEmpty()) {
                sender.sendMessage(Messages.prefixed(Messages.text("region.flag.available", "&aFlags: &f%1%", Joiner.on(", ").join(available))));
            }
            
            return;
        }
        
        // Also make sure that we can use this flag
        // This permission is confusing and probably should be replaced, but
        // but not here -- in the model
        if (!permModel.maySetFlag(existing, foundFlag, value)) {
            throw new CommandPermissionsException();
        }

        // -g for group flag
        if (args.hasFlag('g')) {
            String group = args.getFlag('g');
            RegionGroupFlag groupFlag = foundFlag.getRegionGroupFlag();
            
            if (groupFlag == null) {
                throw new CommandException(Messages.text("region.flag.group-unavailable", "Region flag '%1%' does not have a group flag!", foundFlag.getName()));
            }

            // Parse the [-g group] separately so entire command can abort if parsing
            // the [value] part throws an error.
            try {
                groupValue = groupFlag.parseInput(FlagContext.create().setSender(sender).setInput(group).setObject("region", existing).build());
            } catch (InvalidFlagFormat e) {
                throw new CommandException(e.getMessage());
            }

        }

        // Set the flag value if a value was set
        if (value != null) {
            // Set the flag if [value] was given even if [-g group] was given as well
            try {
                setFlag(existing, foundFlag, sender, world, value);
            } catch (InvalidFlagFormat e) {
                throw new CommandException(e.getMessage());
            }

            if (foundFlag instanceof StateFlag && "none".equalsIgnoreCase(value)) {
                sender.sendMessage(Messages.prefixed(Messages.text("region.flag.cleared", "&eRegion flag %1% cleared on '%2%'.", foundFlag.getName(), existing.getId())));
            } else {
                sender.sendMessage(Messages.prefixed(Messages.text("region.flag.set", "&eRegion flag %1% set on '%2%' to '%3%'.", foundFlag.getName(), existing.getId(), ChatColor.stripColor(value))));
            }
        
        // No value? Clear the flag, if -g isn't specified
        } else if (!args.hasFlag('g')) {
            // Clear the flag only if neither [value] nor [-g group] was given
            existing.setFlag(foundFlag, null);

            // Also clear the associated group flag if one exists
            RegionGroupFlag groupFlag = foundFlag.getRegionGroupFlag();
            if (groupFlag != null) {
                existing.setFlag(groupFlag, null);
            }

            sender.sendMessage(Messages.prefixed(Messages.text("region.flag.removed", "&eRegion flag %1% removed from '%2%'. (Any -g(roups) were also removed.)", foundFlag.getName(), existing.getId())));
        }

        // Now set the group
        if (groupValue != null) {
            RegionGroupFlag groupFlag = foundFlag.getRegionGroupFlag();

            // If group set to the default, then clear the group flag
            if (groupValue == groupFlag.getDefault()) {
                existing.setFlag(groupFlag, null);
                sender.sendMessage(Messages.prefixed(Messages.text("region.flag.group-reset", "&eRegion group flag for '%1%' reset to default.", foundFlag.getName())));
            } else {
                existing.setFlag(groupFlag, groupValue);
                sender.sendMessage(Messages.prefixed(Messages.text("region.flag.group-set", "&eRegion group flag for '%1%' set.", foundFlag.getName())));
            }
        }

        // Save an implicit global region only after successfully setting a value.
        if ("__global__".equals(existing.getId()) && !existing.getFlags().isEmpty()
                && manager.getRegion(existing.getId()) == null) {
            manager.addRegion(existing);
        }
        plugin.refreshRegionState();

        // Print region information
        RegionPrintoutBuilder printout = new RegionPrintoutBuilder(existing, null);
        printout.appendFlagsList(false);
        sender.sendMessage(Messages.prefixed(Messages.text("region.flag.current", "&7(Current flags: %1%)", printout.getText())));
    }

    @Command(aliases = {"flags"}, usage = "<-w world> <-p page> <id>",
             flags = "w:p:", desc = "View all region flags and their values", min = 0, max = 1)
    public void flags(CommandContext args, CommandSender sender) throws CommandException {
        World world = checkWorld(args, sender, 'w');
        RegionManager manager = checkRegionManager(plugin, world);
        final RegionPermissionModel permissions = getPermissionModel(sender);
        ProtectedRegion region;
        if (args.argsLength() == 0) {
            Player player = plugin.checkPlayer(sender);
            if (!player.getWorld().equals(world)) {
                throw new CommandException(Messages.textWithLegacyKey("region-info.other-world-id-required", "region.info.other-world-id-required", "Specify a region ID when inspecting another world."));
            }
            region = checkRegionStandingIn(manager, player, true, new Predicate<ProtectedRegion>() {
                @Override
                public boolean apply(ProtectedRegion candidate) {
                    return permissions.mayLookup(candidate);
                }
            });
        } else {
            region = checkRegionForInspection(manager, args.getString(0));
        }
        if (!permissions.mayLookup(region)) {
            throw new CommandPermissionsException();
        }

        List<Flag<?>> registered = new ArrayList<Flag<?>>();
        for (Flag<?> flag : plugin.getFlagRegistry()) {
            registered.add(flag);
        }
        Collections.sort(registered, new Comparator<Flag<?>>() {
            @Override
            public int compare(Flag<?> first, Flag<?> second) {
                return first.getName().compareTo(second.getName());
            }
        });

        int pageSize = 10;
        int totalPages = Math.max(1, (registered.size() + pageSize - 1) / pageSize);
        int page = Math.max(1, Math.min(totalPages, args.hasFlag('p') ? args.getFlagInteger('p') : 1));
        int firstIndex = (page - 1) * pageSize;
        sender.sendMessage(Messages.text("region.flags.heading", "&eFlags for %1% (page %2%/%3%)", region.getId(), page, totalPages));
        for (Flag<?> flag : registered.subList(firstIndex, Math.min(registered.size(), firstIndex + pageSize))) {
            Object value = region.getFlag(flag);
            RegionGroupFlag groupFlag = flag.getRegionGroupFlag();
            RegionGroup group = groupFlag != null ? region.getFlag(groupFlag) : null;
            String line = group == null
                    ? Messages.text("region.flags.entry", "&7%1% %2%", flag.getName(), formatFlagValue(value))
                    : Messages.text("region.flags.group-entry", "&7%1% %2%&7 (%3%)", flag.getName(), formatFlagValue(value), group);
            sender.sendMessage(line);
        }
        if (page < totalPages) {
            sender.sendMessage(Messages.text("region.flags.next-page", "&7Next page: /rg flags -w \"%1%\" %2% -p %3%", world.getName(), region.getId(), page + 1));
        }
    }

    private static String formatFlagValue(Object value) {
        if (value == null) {
            return Messages.text("region.flags.unset", "&8unset");
        }
        String rendered = ChatColor.stripColor(value.toString()).replace('\n', ' ').replace('\r', ' ');
        if (value == StateFlag.State.ALLOW) {
            return Messages.text("region.flags.allowed-value", "&a%1%", rendered);
        } else if (value == StateFlag.State.DENY) {
            return Messages.text("region.flags.denied-value", "&c%1%", rendered);
        }
        return Messages.text("region.flags.value", "&f%1%", rendered);
    }

    /**
     * Set the priority of a region.
     * 
     * @param args the arguments
     * @param sender the sender
     * @throws CommandException any error
     */
    @Command(aliases = {"setpriority", "priority", "pri"},
             usage = "<id> <priority>",
             flags = "w:",
             desc = "Set the priority of a region",
             min = 2, max = 2)
    public void setPriority(CommandContext args, CommandSender sender) throws CommandException {
        warnAboutSaveFailures(sender);

        World world = checkWorld(args, sender, 'w'); // Get the world
        int priority = args.getInteger(1);

        // Lookup the existing region
        RegionManager manager = checkRegionManager(plugin, world);
        ProtectedRegion existing = checkExistingRegion(manager, args.getString(0), false);

        // Check permissions
        if (!getPermissionModel(sender).maySetPriority(existing)) {
            throw new CommandPermissionsException();
        }

        existing.setPriority(priority);
        plugin.refreshRegionState();

        sender.sendMessage(Messages.prefixed(Messages.text("region.priority.set", "&ePriority of '%1%' set to %2% (higher numbers override).", existing.getId(), priority)));
    }

    /**
     * Set the parent of a region.
     * 
     * @param args the arguments
     * @param sender the sender
     * @throws CommandException any error
     */
    @Command(aliases = {"setparent", "parent", "par"},
             usage = "<id> <parent-id>",
             flags = "w:",
             desc = "Set the parent of a region",
             min = 1, max = 2)
    public void setParent(CommandContext args, CommandSender sender) throws CommandException {
        warnAboutSaveFailures(sender);

        World world = checkWorld(args, sender, 'w'); // Get the world
        ProtectedRegion parent;
        ProtectedRegion child;

        // Lookup the existing region
        RegionManager manager = checkRegionManager(plugin, world);
        
        // Get parent and child
        child = checkExistingRegion(manager, args.getString(0), false);
        if (args.argsLength() == 2) {
            parent = checkExistingRegion(manager, args.getString(1), false);
        } else {
            parent = null;
        }

        // Check permissions
        if (!getPermissionModel(sender).maySetParent(child, parent)) {
            throw new CommandPermissionsException();
        }

        try {
            child.setParent(parent);
        } catch (CircularInheritanceException e) {
            // Tell the user what's wrong
            RegionPrintoutBuilder printout = new RegionPrintoutBuilder(parent, null);
            assert parent != null;
            printout.appendParentTree(true);
            sender.sendMessage(Messages.prefixed(Messages.text("region.parent.circular-inheritance",
                    "&cUh oh! Setting '%1%' to be the parent of '%2%' would cause circular inheritance.\n&7(Current inheritance on '%1%':\n%3%&7)",
                    parent.getId(), child.getId(), printout.getText())));
            return;
        }
        
        plugin.refreshRegionState();

        // Tell the user the current inheritance
        RegionPrintoutBuilder printout = new RegionPrintoutBuilder(child, null);
        if (parent == null) {
            sender.sendMessage(Messages.prefixed(Messages.text("region.parent.set", "&eInheritance set for region '%1%'.", child.getId())));
        } else {
            printout.appendParentTree(true);
            sender.sendMessage(Messages.prefixed(Messages.text("region.parent.set-with-tree",
                    "&eInheritance set for region '%1%'.\n&7(Current inheritance:\n%2%&7)", child.getId(), printout.getText())));
        }
    }

    /**
     * Remove a region.
     * 
     * @param args the arguments
     * @param sender the sender
     * @throws CommandException any error
     */
    @Command(aliases = {"remove", "delete", "del", "rem"},
             usage = "<id>",
             flags = "fuw:",
             desc = "Remove a region",
             min = 1, max = 1)
    public void remove(CommandContext args, CommandSender sender) throws CommandException {
        warnAboutSaveFailures(sender);

        World world = checkWorld(args, sender, 'w'); // Get the world
        boolean removeChildren = args.hasFlag('f');
        boolean unsetParent = args.hasFlag('u');

        // Lookup the existing region
        RegionManager manager = checkRegionManager(plugin, world);
        ProtectedRegion existing = checkExistingRegion(manager, args.getString(0), true);

        // Check permissions
        RegionPermissionModel permissions = getPermissionModel(sender);
        if (!permissions.mayDelete(existing)) {
            throw new CommandPermissionsException();
        }

        RegionRemover task = new RegionRemover(manager, existing);

        if (removeChildren && unsetParent) {
            throw new CommandException(Messages.text("region.remove.conflicting-flags", "You cannot use both -u (unset parent) and -f (remove children) together."));
        } else if (removeChildren) {
            List<ProtectedRegion> approved = new ArrayList<ProtectedRegion>();
            approved.add(existing);
            for (ProtectedRegion current : manager.getRegions().values()) {
                for (ProtectedRegion parent = current.getParent(); parent != null; parent = parent.getParent()) {
                    if (parent.getId().equalsIgnoreCase(existing.getId())) {
                        if (!permissions.mayDelete(current)) {
                            throw new CommandPermissionsException();
                        }
                        approved.add(current);
                        break;
                    }
                }
            }
            task.setApprovedTree(approved);
        } else if (unsetParent) {
            for (ProtectedRegion child : manager.getRegions().values()) {
                ProtectedRegion parent = child.getParent();
                if (parent != null && parent.getId().equalsIgnoreCase(existing.getId())
                        && !permissions.maySetParent(child, null)) {
                    throw new CommandPermissionsException();
                }
            }
            task.setRemovalStrategy(RemovalStrategy.UNSET_PARENT_IN_CHILDREN);
        }

        // Apply the authorized change on the command thread before queued work can change access.
        if (task.call().isEmpty()) {
            throw new CommandException(Messages.text("region.remove.failed", "The region named '%1%' could not be removed.", existing.getId()));
        }
        plugin.refreshRegionState();
        sender.sendMessage(Messages.prefixed(Messages.text("region.remove.success", "&eThe region named '%1%' has been removed.", existing.getId())));
    }

    /**
     * Reload the region database.
     * 
     * @param args the arguments
     * @param sender the sender
     * @throws CommandException any error
     */
    @Command(aliases = {"load", "reload"},
            usage = "<-w world> <world>",
            desc = "Reload regions from file",
            flags = "w:", max = 1)
    public void load(CommandContext args, final CommandSender sender) throws CommandException {
        warnAboutSaveFailures(sender);

        // Check permissions
        if (!getPermissionModel(sender).mayForceLoadRegions()) {
            throw new CommandPermissionsException();
        }

        World world = getDataCommandWorld(args, sender);
        List<World> worlds = new ArrayList<World>();
        if (world != null) {
            worlds.add(world);
        } else {
            for (World loaded : Bukkit.getWorlds()) {
                if (plugin.getGlobalStateManager().get(loaded).useRegions) {
                    worlds.add(loaded);
                }
            }
            if (worlds.isEmpty()) {
                throw new CommandException(Messages.text("region.load.no-enabled-worlds", "No loaded worlds have region support enabled."));
            }
        }
        try {
            plugin.getRegionContainer().reloadSelected(worlds);
        } catch (StorageException e) {
            log.log(Level.WARNING, Messages.text("region.load.log-failed", "Failed to load region data"), e);
            throw new CommandException(world == null
                    ? Messages.text("region.load.all-failed", "Failed to load regions for all worlds: %1%", e.getMessage())
                    : Messages.text("region.load.world-failed", "Failed to load regions for '%1%': %2%", world.getName(), e.getMessage()));
        }
        sender.sendMessage(Messages.prefixed(world == null
                ? Messages.text("region.load.all-success", "&eSuccessfully loaded the region data for all worlds.")
                : Messages.text("region.load.world-success", "&eLoaded region data for '%1%'", world.getName())));
    }

    /**
     * Re-save the region database.
     * 
     * @param args the arguments
     * @param sender the sender
     * @throws CommandException any error
     */
    @Command(aliases = {"save", "write"},
            usage = "<-w world> <world>",
            desc = "Re-save regions to file",
            flags = "w:", max = 1)
    public void save(CommandContext args, final CommandSender sender) throws CommandException {
        warnAboutSaveFailures(sender);

        // Check permissions
        if (!getPermissionModel(sender).mayForceSaveRegions()) {
            throw new CommandPermissionsException();
        }

        World world = getDataCommandWorld(args, sender);
        if (world != null) {
            RegionManager manager = checkRegionManager(plugin, world);

            ListenableFuture<?> future = plugin.getExecutorService().submit(
                    new RegionManagerSaver(plugin.getRegionContainer(), Collections.singletonList(manager)));

            AsyncCommandHelper.wrap(future, plugin, sender)
                    .forRegionDataSave(world, false);
        } else {
            // Save for all worlds
            List<RegionManager> managers = new ArrayList<RegionManager>();

            for (World w : Bukkit.getServer().getWorlds()) {
                RegionManager manager = plugin.getRegionContainer().get(w);
                if (manager != null) {
                    managers.add(manager);
                }
            }

            ListenableFuture<?> future = plugin.getExecutorService().submit(
                    new RegionManagerSaver(plugin.getRegionContainer(), managers));

            AsyncCommandHelper.wrap(future, plugin, sender)
                    .registerWithSupervisor(Messages.text("region.save.all-task", "Saving regions for all worlds"))
                    .sendMessageAfterDelay(Messages.text("region.save.all-progress", "(Please wait... saving region data for all worlds...)"))
                    .thenRespondWith(
                            Messages.text("region.save.all-success", "Successfully saved the region data for all worlds."),
                            Messages.text("region.save.all-failed", "Failed to save regions for all worlds"));
        }
    }

    private World getDataCommandWorld(CommandContext args, CommandSender sender) throws CommandException {
        if (args.argsLength() > 0) {
            if (args.hasFlag('w')) {
                throw new CommandException(Messages.text("region.world.specified-twice", "Specify a world once, either as an argument or with -w."));
            }
            return plugin.matchWorld(sender, args.getString(0));
        }
        return args.hasFlag('w') || sender instanceof Player ? checkWorld(args, sender, 'w') : null;
    }

    /**
     * Migrate the region database.
     * 
     * @param args the arguments
     * @param sender the sender
     * @throws CommandException any error
     */
    @Command(aliases = {"migratedb"}, usage = "<from> <to>",
             flags = "y",
             desc = "Migrate from one Protection Database to another.", min = 2, max = 2)
    public void migrateDB(CommandContext args, CommandSender sender) throws CommandException {
        // Check permissions
        if (!getPermissionModel(sender).mayMigrateRegionStore()) {
            throw new CommandPermissionsException();
        }

        DriverType from = Enums.findFuzzyByValue(DriverType.class, args.getString(0));
        DriverType to = Enums.findFuzzyByValue(DriverType.class, args.getString(1));

        if (from == null) {
            throw new CommandException(Messages.text("region.migrate.invalid-source", "The value of 'from' is not a recognized type of region data database."));
        }

        if (to == null) {
            throw new CommandException(Messages.text("region.migrate.invalid-target", "The value of 'to' is not a recognized type of region region data database."));
        }

        if (from.equals(to)) {
            throw new CommandException(Messages.text("region.migrate.same-driver", "It is not possible to migrate between the same types of region data databases."));
        }

        if (!args.hasFlag('y')) {
            throw new CommandException(Messages.text("region.migrate.confirm", "This command is potentially dangerous.\nPlease ensure you have made a backup of your data, and then re-enter the command with -y tacked on at the end to proceed."));
        }

        ConfigurationManager config = plugin.getGlobalStateManager();
        RegionDriver fromDriver = config.regionStoreDriverMap.get(from);
        RegionDriver toDriver = config.regionStoreDriverMap.get(to);

        if (fromDriver == null) {
            throw new CommandException(Messages.text("region.migrate.unsupported-source", "The driver specified as 'from' does not seem to be supported in your version of WorldGuard."));
        }

        if (toDriver == null) {
            throw new CommandException(Messages.text("region.migrate.unsupported-target", "The driver specified as 'to' does not seem to be supported in your version of WorldGuard."));
        }

        DriverMigration migration = new DriverMigration(fromDriver, toDriver, plugin.getFlagRegistry());

        LoggerToChatHandler handler = null;
        Logger minecraftLogger = null;

        if (sender instanceof Player) {
            handler = new LoggerToChatHandler(sender);
            handler.setLevel(Level.ALL);
            minecraftLogger = Logger.getLogger("com.sk89q.worldguard");
            minecraftLogger.addHandler(handler);
        }

        try {
            RegionContainer container = plugin.getRegionContainer();
            sender.sendMessage(Messages.prefixed(Messages.text("region.migrate.progress", "&eNow performing migration... this may take a while.")));
            container.migrate(migration);
            sender.sendMessage(Messages.prefixed(Messages.text("region.migrate.database-success", "&eMigration complete! This only migrated the data. If you already changed your settings to use the target driver, then WorldGuard is now using the new data. If not, you have to adjust your configuration to use the new driver and then restart your server.")));
        } catch (MigrationException e) {
            log.log(Level.WARNING, Messages.text("region.migrate.log-failed", "Failed to migrate"), e);
            throw new CommandException(Messages.text("region.migrate.failed", "Error encountered while migrating: %1%", e.getMessage()));
        } finally {
            if (minecraftLogger != null) {
                minecraftLogger.removeHandler(handler);
            }
        }
    }

    /**
     * Migrate the region databases to use UUIDs rather than name.
     *
     * @param args the arguments
     * @param sender the sender
     * @throws CommandException any error
     */
    @Command(aliases = {"migrateuuid"},
            desc = "Migrate loaded databases to use UUIDs", max = 0)
    public void migrateUuid(CommandContext args, CommandSender sender) throws CommandException {
        // Check permissions
        if (!getPermissionModel(sender).mayMigrateRegionNames()) {
            throw new CommandPermissionsException();
        }

        LoggerToChatHandler handler = null;
        Logger minecraftLogger = null;

        if (sender instanceof Player) {
            handler = new LoggerToChatHandler(sender);
            handler.setLevel(Level.ALL);
            minecraftLogger = Logger.getLogger("com.sk89q.worldguard");
            minecraftLogger.addHandler(handler);
        }

        try {
            ConfigurationManager config = plugin.getGlobalStateManager();
            RegionContainer container = plugin.getRegionContainer();
            RegionDriver driver = container.getDriver();
            UUIDMigration migration = new UUIDMigration(driver, plugin.getProfileService(), plugin.getFlagRegistry());
            migration.setKeepUnresolvedNames(config.keepUnresolvedNames);
            sender.sendMessage(Messages.prefixed(Messages.text("region.migrate.progress", "&eNow performing migration... this may take a while.")));
            container.migrate(migration);
            sender.sendMessage(Messages.prefixed(Messages.text("region.migrate.uuid-success", "&eMigration complete!")));
        } catch (MigrationException e) {
            log.log(Level.WARNING, Messages.text("region.migrate.log-failed", "Failed to migrate"), e);
            throw new CommandException(Messages.text("region.migrate.failed", "Error encountered while migrating: %1%", e.getMessage()));
        } finally {
            if (minecraftLogger != null) {
                minecraftLogger.removeHandler(handler);
            }
        }
    }

    /**
     * Teleport to a region
     * 
     * @param args the arguments
     * @param sender the sender
     * @throws CommandException any error
     */
    @Command(aliases = {"teleport", "tp"},
             usage = "<-c,-s> <id>",
             flags = "cs",
             desc = "Teleports you to the location associated with the region.",
             min = 1, max = 1)
    public void teleport(CommandContext args, CommandSender sender) throws CommandException {
        Player player = plugin.checkPlayer(sender);
        org.bukkit.Location destination;

        // Lookup the existing region
        RegionManager regionManager = checkRegionManager(plugin, player.getWorld());
        ProtectedRegion existing = checkExistingRegion(regionManager, args.getString(0), false);

        // Check permissions
        RegionPermissionModel permissions = getPermissionModel(sender);
        if (!permissions.mayTeleportTo(existing)) {
            throw new CommandPermissionsException();
        }

        if (args.hasFlag('c') && args.hasFlag('s')) {
            throw new CommandException(Messages.text("region.teleport.conflicting-flags", "Choose either the center (-c) or spawn point (-s)."));
        }
        if (args.hasFlag('c')) {
            if (!permissions.mayTeleportToCenter(existing)) {
                throw new CommandPermissionsException();
            }
            if (player.getGameMode() != GameMode.SPECTATOR) {
                throw new CommandException(Messages.text("region.teleport.center-spectator-required", "Center teleport is only available in Spectator mode."));
            }
            if (!existing.isPhysicalArea()) {
                throw new CommandException(Messages.text("region.teleport.no-center", "The region has no center point."));
            }
            Vector min = existing.getMinimumPoint();
            Vector max = existing.getMaximumPoint();
            destination = BukkitUtil.toLocation(player.getWorld(), min.add(max).multiply(0.5));
            if (!existing.contains(BukkitUtil.toVector(destination).floor())) {
                throw new CommandException(Messages.text("region.teleport.center-outside", "The center of the region's bounds lies outside its shape."));
            }
        } else {
            Location teleportLocation = existing.getFlag(args.hasFlag('s') ? DefaultFlag.SPAWN_LOC : DefaultFlag.TELE_LOC);
            if (teleportLocation == null) {
                throw new CommandException(args.hasFlag('s')
                        ? Messages.text("region.teleport.no-spawn-point", "The region has no spawn point associated.")
                        : Messages.text("region.teleport.no-teleport-point", "The region has no teleport point associated."));
            }
            destination = LocationFlag.toBukkitLocation(teleportLocation);
            if (destination == null) {
                throw new CommandException(Messages.text("region.teleport.destination-world-unloaded", "The world for this region's stored destination is not loaded."));
            }
        }

        if (!player.teleport(destination)) {
            throw new CommandException(Messages.text("region.teleport.failed", "Unable to teleport to region '%1%'.", existing.getId()));
        }
        FlagValueCalculator values = new FlagValueCalculator(Collections.singletonList(existing), null);
        String message = values.getEffectiveFlag(existing, DefaultFlag.TELE_MESSAGE, plugin.wrapPlayer(player));
        if (message == null) {
            message = Messages.text("region.teleport.success", "Teleported you to the region '%1%'.", existing.getId());
        }
        if (!message.isEmpty()) {
            message = CommandUtils.replaceColorMacros(message).replace("%id%", existing.getId());
            sender.sendMessage(Messages.prefixed(plugin.replaceMacros(sender, message)).split("\\n", -1));
        }
    }

    @Command(aliases = {"border"}, desc = "Toggle the current region's particle outline", max = 0)
    @CommandPermissions(BorderPreview.PERMISSION)
    public void border(CommandContext args, CommandSender sender) throws CommandException {
        Player player = plugin.checkPlayer(sender);
        if (!BorderParticle.isSupported()) {
            throw new CommandException(Messages.text("region.border.unsupported", "Region border particles require a supported 1.8.8 server."));
        }
        boolean enabled = plugin.getBorderPreview().toggle(player);
        player.sendMessage(Messages.prefixed(enabled
                ? Messages.text("region.border.enabled", "&aRegion border enabled.")
                : Messages.text("region.border.disabled", "&cRegion border disabled.")));
    }

    @Command(aliases = {"toggle-bypass", "bypass"}, usage = "<on,off>",
             desc = "Toggle your existing region bypass permission in this world", min = 0, max = 1)
    public void toggleBypass(CommandContext args, CommandSender sender) throws CommandException {
        Player player = plugin.checkPlayer(sender);
        World world = player.getWorld();
        SessionManager sessionManager = plugin.getSessionManager();
        if (!plugin.hasPermission(sender, "worldguard.region.toggle-bypass")
                || !sessionManager.hasBypassPermission(player, world)) {
            throw new CommandPermissionsException();
        }
        boolean enable = sessionManager.isBypassDisabled(player, world);
        if (args.argsLength() > 0) {
            String action = args.getString(0);
            if ("on".equalsIgnoreCase(action)) {
                enable = true;
            } else if ("off".equalsIgnoreCase(action)) {
                enable = false;
            } else {
                CommandUtils.sendIncorrectUsage(sender,
                        Messages.usage("invalid-bypass", "region.bypass.usage", "/rg toggle-bypass <on,off>"));
                return;
            }
        }
        sessionManager.setBypassDisabled(player, world, !enable);
        player.sendMessage(Messages.prefixed(enable
                ? Messages.text("region.bypass.enabled", "&eRegion bypass enabled in %1%.", world.getName())
                : Messages.text("region.bypass.disabled", "&eRegion bypass disabled in %1%.", world.getName())));
    }
}

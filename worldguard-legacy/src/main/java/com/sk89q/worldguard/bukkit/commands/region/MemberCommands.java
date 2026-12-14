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

import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.sk89q.minecraft.util.commands.Command;
import com.sk89q.minecraft.util.commands.CommandContext;
import com.sk89q.minecraft.util.commands.CommandException;
import com.sk89q.minecraft.util.commands.CommandPermissionsException;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.bukkit.commands.AsyncCommandHelper;
import com.sk89q.worldguard.bukkit.lang.Messages;
import com.sk89q.worldguard.bukkit.permission.RegionPermissionModel;
import com.sk89q.worldguard.domains.DefaultDomain;
import com.sk89q.worldguard.protection.util.DomainInputResolver;
import com.sk89q.worldguard.protection.util.DomainInputResolver.UserLocatorPolicy;
import com.sk89q.worldguard.protection.flags.DefaultFlag;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Locale;
import java.util.concurrent.Callable;

public class MemberCommands extends RegionCommandsBase {

    private enum Change {
        ADD_MEMBER(true, false), ADD_OWNER(true, true), REMOVE_MEMBER(false, false), REMOVE_OWNER(false, true);

        final boolean add;
        final boolean owners;

        Change(boolean add, boolean owners) {
            this.add = add;
            this.owners = owners;
        }
    }

    private final WorldGuardPlugin plugin;

    public MemberCommands(WorldGuardPlugin plugin) {
        this.plugin = plugin;
    }

    @Command(aliases = {"addmember", "addmem", "am"},
            usage = "<id> <members>",
            flags = "nw:",
            desc = "Add a member to a region",
            min = 2)
    public void addMember(CommandContext args, CommandSender sender) throws CommandException {
        changeDomain(args, sender, Change.ADD_MEMBER);
    }

    @Command(aliases = {"addowner", "ao"},
            usage = "<id> <owners>",
            flags = "nw:",
            desc = "Add an owner to a region",
            min = 2)
    public void addOwner(CommandContext args, CommandSender sender) throws CommandException {
        changeDomain(args, sender, Change.ADD_OWNER);
    }

    @Command(aliases = {"removemember", "remmember", "removemem", "remmem", "rm"},
            usage = "<id> <members>",
            flags = "naw:",
            desc = "Remove a member from a region",
            min = 1)
    public void removeMember(CommandContext args, CommandSender sender) throws CommandException {
        changeDomain(args, sender, Change.REMOVE_MEMBER);
    }

    @Command(aliases = {"removeowner", "remowner", "ro"},
            usage = "<id> <owners>",
            flags = "naw:",
            desc = "Remove an owner from a region",
            min = 1)
    public void removeOwner(CommandContext args, CommandSender sender) throws CommandException {
        changeDomain(args, sender, Change.REMOVE_OWNER);
    }

    private void changeDomain(CommandContext args, final CommandSender sender, final Change change)
            throws CommandException {
        warnAboutSaveFailures(sender);

        final World world = checkWorld(args, sender, 'w');
        final RegionManager manager = checkRegionManager(plugin, world);
        final ProtectedRegion region = checkExistingRegion(manager, args.getString(0), true);
        checkDomainPermission(sender, world, manager, region, change);

        ListenableFuture<?> future;
        if (!change.add && args.hasFlag('a')) {
            (change.owners ? region.getOwners() : region.getMembers()).removeAll();
            plugin.refreshRegionState();
            future = Futures.immediateFuture(null);
        } else {
            if (args.argsLength() < 2) {
                throw new CommandException(Messages.text("region.domain.names-required", "List some names to remove, or use -a to remove all."));
            }
            final DomainInputResolver resolver = new DomainInputResolver(plugin.getProfileService(), args.getParsedSlice(1));
            resolver.setLocatorPolicy(args.hasFlag('n') ? UserLocatorPolicy.NAME_ONLY
                    : change.add ? UserLocatorPolicy.UUID_ONLY : UserLocatorPolicy.UUID_AND_NAME);
            future = plugin.getExecutorService().submit(new Callable<Void>() {
                @Override
                public Void call() throws Exception {
                    final DefaultDomain resolved = resolver.call();
                    return AsyncCommandHelper.commitOnServer(plugin, new Callable<Void>() {
                        @Override
                        public Void call() throws CommandException {
                            checkCurrentRegionManager(plugin, world, manager);
                            if (manager.getRegion(region.getId()) != region) {
                                throw new CommandException(Messages.text("region.id.replaced", "Region '%1%' was replaced while the command was pending. Try again.", region.getId()));
                            }
                            checkDomainPermission(sender, world, manager, region, change);
                            DefaultDomain domain = change.owners ? region.getOwners() : region.getMembers();
                            if (change.add) {
                                domain.addAll(resolved);
                            } else {
                                domain.removeAll(resolved);
                            }
                            plugin.refreshRegionState();
                            return null;
                        }
                    });
                }
            });
        }

        String id = region.getId();
        String worldName = world.getName();
        String task;
        String success;
        String failure;
        switch (change) {
            case ADD_MEMBER:
                task = Messages.text("region.domain.add-member-task", "Adding members to the region '%1%' on '%2%'", id, worldName);
                success = Messages.text("region.domain.add-member-success", "Region '%1%' updated with new members.", id);
                failure = Messages.text("region.domain.add-member-failed", "Failed to add new members");
                break;
            case ADD_OWNER:
                task = Messages.text("region.domain.add-owner-task", "Adding owners to the region '%1%' on '%2%'", id, worldName);
                success = Messages.text("region.domain.add-owner-success", "Region '%1%' updated with new owners.", id);
                failure = Messages.text("region.domain.add-owner-failed", "Failed to add new owners");
                break;
            case REMOVE_MEMBER:
                task = Messages.text("region.domain.remove-member-task", "Removing members from the region '%1%' on '%2%'", id, worldName);
                success = Messages.text("region.domain.remove-member-success", "Region '%1%' updated with members removed.", id);
                failure = Messages.text("region.domain.remove-member-failed", "Failed to remove members");
                break;
            case REMOVE_OWNER:
                task = Messages.text("region.domain.remove-owner-task", "Removing owners from the region '%1%' on '%2%'", id, worldName);
                success = Messages.text("region.domain.remove-owner-success", "Region '%1%' updated with owners removed.", id);
                failure = Messages.text("region.domain.remove-owner-failed", "Failed to remove owners");
                break;
            default:
                throw new AssertionError(change);
        }
        AsyncCommandHelper.wrap(future, plugin, sender)
                .registerWithSupervisor(task)
                .sendMessageAfterDelay(Messages.text("region.domain.progress", "(Please wait... querying player names...)"))
                .thenRespondWith(success, failure);
    }

    private void checkDomainPermission(CommandSender sender, World world, RegionManager manager,
                                       ProtectedRegion region, Change change) throws CommandException {
        RegionPermissionModel permissions = getPermissionModel(sender);
        boolean allowed;
        switch (change) {
            case ADD_MEMBER:
                allowed = permissions.mayAddMembers(region);
                break;
            case ADD_OWNER:
                if (!(sender instanceof Player)) {
                    return;
                }
                if (Boolean.TRUE.equals(region.getFlag(DefaultFlag.BUYABLE)) && region.getOwners().size() == 0) {
                    Player player = (Player) sender;
                    if (!plugin.hasPermission(player, "worldguard.region.unlimited")) {
                        int limit = plugin.getGlobalStateManager().get(world).getMaxRegionCount(player);
                        if (limit >= 0 && manager.getRegionCountOfPlayer(plugin.wrapPlayer(player)) >= limit) {
                            throw new CommandException(Messages.text("region.domain.owner-limit", "You already own the maximum allowed amount of regions."));
                        }
                    }
                    plugin.checkPermission(sender, "worldguard.region.addowner.unclaimed."
                            + region.getId().toLowerCase(Locale.ROOT));
                    return;
                }
                allowed = permissions.mayAddOwners(region);
                break;
            case REMOVE_MEMBER:
                allowed = permissions.mayRemoveMembers(region);
                break;
            case REMOVE_OWNER:
                allowed = permissions.mayRemoveOwners(region);
                break;
            default:
                throw new AssertionError(change);
        }
        if (!allowed) {
            throw new CommandPermissionsException();
        }
    }
}

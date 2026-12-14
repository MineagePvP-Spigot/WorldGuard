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

package com.sk89q.worldguard.bukkit.commands.task;

import com.sk89q.minecraft.util.commands.CommandContext;
import com.sk89q.minecraft.util.commands.CommandException;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.bukkit.commands.AsyncCommandHelper;
import com.sk89q.worldguard.bukkit.lang.Messages;
import com.sk89q.worldguard.domains.DefaultDomain;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.util.DomainInputResolver;
import com.sk89q.worldguard.protection.util.DomainInputResolver.UserLocatorPolicy;

import javax.annotation.Nullable;
import java.util.concurrent.Callable;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * Creates a new region.
 */
public class RegionAdder implements Callable<ProtectedRegion> {

    private final WorldGuardPlugin plugin;
    private final RegionManager manager;
    private final ProtectedRegion region;
    @Nullable
    private String[] ownersInput;
    @Nullable
    private String parentOnClaim;
    @Nullable
    private Callable<Void> commitValidation;
    private UserLocatorPolicy locatorPolicy = UserLocatorPolicy.UUID_ONLY;

    /**
     * Create a new instance.
     *
     * @param plugin the plugin
     * @param manager the manage
     * @param region the region
     */
    public RegionAdder(WorldGuardPlugin plugin, RegionManager manager, ProtectedRegion region) {
        checkNotNull(plugin);
        checkNotNull(manager);
        checkNotNull(region);

        this.plugin = plugin;
        this.manager = manager;
        this.region = region;
    }

    /**
     * Add the owners from the command's arguments.
     *
     * @param args the arguments
     * @param namesIndex the position of the first name, counting the command token as index zero
     */
    public void addOwnersFromCommand(CommandContext args, int namesIndex) {
        if (namesIndex > 0 && args.argsLength() >= namesIndex) {
            setLocatorPolicy(args.hasFlag('n') ? UserLocatorPolicy.NAME_ONLY : UserLocatorPolicy.UUID_ONLY);
            setOwnersInput(args.getParsedSlice(namesIndex - 1));
        }
    }

    public void setCommitValidation(Callable<Void> commitValidation) {
        this.commitValidation = commitValidation;
    }

    @Override
    public ProtectedRegion call() throws Exception {
        if (ownersInput != null) {
            DomainInputResolver resolver = new DomainInputResolver(plugin.getProfileService(), ownersInput);
            resolver.setLocatorPolicy(locatorPolicy);
            DefaultDomain domain = resolver.call();
            region.getOwners().addAll(domain);
        }

        return AsyncCommandHelper.commitOnServer(plugin, new Callable<ProtectedRegion>() {
            @Override
            public ProtectedRegion call() throws Exception {
                if (commitValidation != null) {
                    commitValidation.call();
                }

                if (parentOnClaim != null) {
                    ProtectedRegion parent = manager.getRegion(parentOnClaim);
                    if (parent == null) {
                        throw new CommandException(Messages.text("region.claim.parent-missing", "The configured parent region '%1%' does not exist.", parentOnClaim));
                    }
                    try {
                        region.setParent(parent);
                    } catch (ProtectedRegion.CircularInheritanceException e) {
                        throw new CommandException(Messages.text("region.claim.parent-cycle", "The configured parent region would cause circular inheritance."));
                    }
                }

                manager.addRegion(region);
                plugin.refreshRegionState();
                return region;
            }
        });
    }

    @Nullable
    public String[] getOwnersInput() {
        return ownersInput;
    }

    public void setOwnersInput(@Nullable String[] ownersInput) {
        this.ownersInput = ownersInput;
    }

    public UserLocatorPolicy getLocatorPolicy() {
        return locatorPolicy;
    }

    public void setLocatorPolicy(UserLocatorPolicy locatorPolicy) {
        this.locatorPolicy = locatorPolicy;
    }

    public void setParentOnClaim(@Nullable String parentOnClaim) {
        this.parentOnClaim = parentOnClaim;
    }

}

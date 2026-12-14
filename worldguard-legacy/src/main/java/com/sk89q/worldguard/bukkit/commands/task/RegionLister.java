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

import com.sk89q.minecraft.util.commands.CommandException;
import com.sk89q.squirrelid.Profile;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.bukkit.lang.Messages;
import com.sk89q.worldguard.domains.DefaultDomain;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.google.common.base.Preconditions.checkNotNull;

public class RegionLister implements Callable<Integer> {

    private static final Logger log = Logger.getLogger(RegionLister.class.getCanonicalName());

    private final WorldGuardPlugin plugin;
    private final CommandSender sender;
    private final RegionManager manager;
    private OwnerMatcher ownerMatcher;
    private String idFilter;
    private ProtectedRegion selection;
    private int page;

    public RegionLister(WorldGuardPlugin plugin, RegionManager manager, CommandSender sender) {
        checkNotNull(plugin);
        checkNotNull(manager);
        checkNotNull(sender);

        this.plugin = plugin;
        this.manager = manager;
        this.sender = sender;
    }

    public int getPage() {
        return page;
    }

    public void setPage(int page) {
        this.page = page;
    }

    public void filterById(String query) {
        idFilter = query.toLowerCase(Locale.ROOT);
    }

    public void filterBySelection(ProtectedRegion selection) {
        this.selection = selection;
    }

    public void filterOwnedByPlayer(final Player player) {
        ownerMatcher = new OwnerMatcher() {
            @Override
            public String getName() {
                return player.getName();
            }

            @Override
            public boolean isContainedWithin(DefaultDomain domain) throws CommandException {
                return domain.contains(player.getUniqueId());
            }
        };
    }

    public void filterOwnedByName(String name, boolean nameOnly) {
        if (nameOnly) {
            filterOwnedByName(name);
        } else {
            filterOwnedByProfile(name);
        }
    }

    private void filterOwnedByName(final String name) {
        ownerMatcher = new OwnerMatcher() {
            @Override
            public String getName() {
                return name;
            }

            @Override
            public boolean isContainedWithin(DefaultDomain domain) throws CommandException {
                return domain.contains(name);
            }
        };
    }

    private void filterOwnedByProfile(final String name) {
        ownerMatcher = new OwnerMatcher() {
            private UUID uniqueId;

            @Override
            public String getName() {
                return name;
            }

            @Override
            public boolean isContainedWithin(DefaultDomain domain) throws CommandException {
                if (domain.contains(name)) {
                    return true;
                }

                if (uniqueId == null) {
                    Profile profile;

                    try {
                        profile = plugin.getProfileService().findByName(name);
                    } catch (IOException e) {
                        log.log(Level.WARNING, Messages.text("region.list.log-uuid-lookup-failed", "Failed UUID lookup of '%1%'", name), e);
                        throw new CommandException(Messages.text("region.list.uuid-lookup-failed", "Failed to lookup the UUID of '%1%'", name));
                    } catch (InterruptedException e) {
                        log.log(Level.WARNING, Messages.text("region.list.log-uuid-lookup-failed", "Failed UUID lookup of '%1%'", name), e);
                        throw new CommandException(Messages.text("region.list.uuid-lookup-interrupted", "The lookup the UUID of '%1%' was interrupted", name));
                    }

                    if (profile == null) {
                        throw new CommandException(Messages.text("region.list.user-not-found", "A user by the name of '%1%' does not seem to exist.", name));
                    }

                    uniqueId = profile.getUniqueId();
                }

                return domain.contains(uniqueId);
            }
        };
    }

    @Override
    public Integer call() throws Exception {
        Map<String, ProtectedRegion> regions = manager.getRegions();
        Collection<ProtectedRegion> candidates = regions.values();
        if (selection != null) {
            candidates = selection.getIntersectingRegions(candidates);
        }

        // Build a list of regions to show
        List<RegionListEntry> entries = new ArrayList<RegionListEntry>();

        for (ProtectedRegion region : candidates) {
            String id = region.getId();
            if (idFilter != null && !id.toLowerCase(Locale.ROOT).contains(idFilter)) {
                continue;
            }
            RegionListEntry entry = new RegionListEntry(id);

            // Filtering by owner?
            if (ownerMatcher != null) {
                entry.isOwner = ownerMatcher.isContainedWithin(region.getOwners());
                entry.isMember = ownerMatcher.isContainedWithin(region.getMembers());

                if (!entry.isOwner && !entry.isMember) {
                    continue; // Skip
                }
            }

            entries.add(entry);
        }

        Collections.sort(entries);

        final int totalSize = entries.size();
        final int pageSize = 10;
        final int pages = totalSize / pageSize + (totalSize % pageSize == 0 ? 0 : 1);

        if (pages == 0) {
            sender.sendMessage(Messages.prefixed(Messages.text("region.list.empty", "&eNo regions match your filters.")));
            return page;
        }
        if (page < 0 || page >= pages) {
            throw new CommandException(pages == 1
                    ? Messages.text("region.list.one-page", "Only page 1 is available.")
                    : Messages.text("region.list.page-out-of-bounds", "Choose a page from 1 to %1%.", pages));
        }

        sender.sendMessage(ownerMatcher == null
                ? Messages.text("region.list.heading", "&cRegions (page %1% of %2%):", page + 1, pages)
                : Messages.text("region.list.owner-heading", "&cRegions for %1% (page %2% of %3%):", ownerMatcher.getName(), page + 1, pages));

        int start = page * pageSize;
        int limit = start + Math.min(totalSize - start, pageSize);
        for (int i = start; i < limit; i++) {
            sender.sendMessage(Messages.text("region.list.entry", "&e%1%. %2%", i + 1, entries.get(i)));
        }

        return page;
    }

    private static interface OwnerMatcher {
        public String getName();

        public boolean isContainedWithin(DefaultDomain domain) throws CommandException;
    }

    private class RegionListEntry implements Comparable<RegionListEntry> {
        private final String id;
        boolean isOwner;
        boolean isMember;

        private RegionListEntry(String id) {
            this.id = id;
        }

        @Override
        public int compareTo(RegionListEntry o) {
            if (isOwner != o.isOwner) {
                return isOwner ? 1 : -1;
            }
            if (isMember != o.isMember) {
                return isMember ? 1 : -1;
            }
            return id.compareTo(o.id);
        }

        @Override
        public String toString() {
            if (isOwner) {
                return Messages.text("region.list.owner-entry", "+%1%", id);
            } else if (isMember) {
                return Messages.text("region.list.member-entry", "-%1%", id);
            } else {
                return id;
            }
        }
    }
}

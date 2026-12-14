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

import com.sk89q.squirrelid.cache.ProfileCache;
import com.sk89q.worldedit.BlockVector;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.bukkit.lang.Messages;
import com.sk89q.worldguard.domains.DefaultDomain;
import com.sk89q.worldguard.protection.flags.Flag;
import com.sk89q.worldguard.protection.flags.RegionGroupFlag;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.ListIterator;
import java.util.concurrent.Callable;

/**
 * Create a region printout, as used in /region info to show information about
 * a region.
 */
public class RegionPrintoutBuilder implements Callable<String> {
    
    private final ProtectedRegion region;
    @Nullable
    private final ProfileCache cache;
    private final StringBuilder builder = new StringBuilder();

    /**
     * Create a new instance with a region to report on.
     *
     * @param region the region
     * @param cache a profile cache, or {@code null}
     */
    public RegionPrintoutBuilder(ProtectedRegion region, @Nullable ProfileCache cache) {
        this.region = region;
        this.cache = cache;
    }

    /**
     * Add a new line.
     */
    private void newLine() {
        builder.append("\n");
    }
    
    /**
     * Add region name, type, and priority.
     */
    public void appendBasics() {
        builder.append(Messages.textWithLegacyKey("region-info.basics", "region.report.basics", "&9Region: &e%1%&7 (type=%2%&7, priority=%3%)",
                region.getId(), region.getType().getName(), region.getPriority()));

        newLine();
    }
    
    /**
     * Add information about flags.
     */
    public void appendFlags() {
        RegionPrintoutBuilder list = new RegionPrintoutBuilder(region, null);
        list.appendFlagsList(true);
        builder.append(Messages.textWithLegacyKey("region-info.flags", "region.report.flags", "&9Flags: %1%", list.getText()));
        
        newLine();
    }
    
    /**
     * Append just the list of flags (without "Flags:"), including colors.
     *
     * @param useColors true to use colors
     */
    public void appendFlagsList(boolean useColors) {
        boolean hasFlags = false;
        String flagNameColor = useColors ? Messages.text("region-info.flag-name-color", "&e") : "";
        
        for (Flag<?> flag : WorldGuardPlugin.inst().getFlagRegistry()) {
            Object val = region.getFlag(flag), group = null;
            
            // No value
            if (val == null) {
                continue;
            }

            if (hasFlags) {
                builder.append(Messages.textWithLegacyKey("region-info.flag-separator", "region.report.flag-separator", ", "));
            }

            RegionGroupFlag groupFlag = flag.getRegionGroupFlag();
            if (groupFlag != null) {
                group = region.getFlag(groupFlag);
            }

            builder.append(flagNameColor);
            String value = ChatColor.stripColor(String.valueOf(val));
            if (useColors && val == StateFlag.State.ALLOW) {
                value = Messages.text("region-info.flag-allowed-value", "&a%1%", value);
            } else if (useColors && val == StateFlag.State.DENY) {
                value = Messages.text("region-info.flag-denied-value", "&c%1%", value);
            }
            builder.append(group == null
                    ? Messages.textWithLegacyKey("region-info.flag-entry", "region.report.flag-entry", "%1%: %2%", flag.getName(), value)
                    : Messages.textWithLegacyKey("region-info.flag-group-entry", "region.report.flag-group-entry", "%1% -g %2%: %3%", flag.getName(), group, value));

            hasFlags = true;
        }
            
        if (!hasFlags) {
            if (useColors) {
                builder.append(Messages.text("region-info.none-color", "&c"));
            }
            builder.append(Messages.textWithLegacyKey("region-info.none", "region.report.none", "(none)"));
        }
    }
    
    /**
     * Add information about parents.
     */
    public void appendParents() {
        appendParentTree(true);
    }
    
    /**
     * Add information about parents.
     * 
     * @param useColors true to use colors
     */
    public void appendParentTree(boolean useColors) {
        if (region.getParent() == null) {
            return;
        }
        
        List<ProtectedRegion> inheritance = new ArrayList<ProtectedRegion>();

        ProtectedRegion r = region;
        inheritance.add(r);
        while (r.getParent() != null) {
            r = r.getParent();
            inheritance.add(r);
        }

        ListIterator<ProtectedRegion> it = inheritance.listIterator(
                inheritance.size());

        String indentation = Messages.text("region-info.parent-indent", "  ");
        String branch = Messages.text("region-info.parent-branch", "\u2517");
        String treeColor = useColors ? Messages.text("region-info.parent-tree-color", "&a") : "";
        String priorityColor = useColors ? Messages.text("region-info.parent-priority-color", "&7") : "";
        int indent = 0;
        while (it.hasPrevious()) {
            ProtectedRegion cur = it.previous();
            builder.append(treeColor);
            
            // Put symbol for child
            if (indent != 0) {
                for (int i = 0; i < indent; i++) {
                    builder.append(indentation);
                }
                builder.append(branch);
            }
            
            // Put name
            builder.append(cur.getId());
            
            // Put (parent)
            if (!cur.equals(region)) {
                builder.append(priorityColor);
                builder.append(Messages.textWithLegacyKey("region-info.parent-priority", "region.report.parent-priority", " (parent, priority=%1%)", cur.getPriority()));
            }
            
            indent++;
            newLine();
        }
    }
    
    /**
     * Add information about members.
     */
    public void appendDomain() {
        builder.append(Messages.textWithLegacyKey("region-info.owners", "region.report.owners", "&9Owners: %1%", formatDomain(region.getOwners())));
        newLine();

        builder.append(Messages.textWithLegacyKey("region-info.members", "region.report.members", "&9Members: %1%", formatDomain(region.getMembers())));
        newLine();
    }

    private String formatDomain(DefaultDomain domain) {
        if (domain.size() != 0) {
            return Messages.text("region-info.domain-color", "&e") + domain.toLocalizedString(cache);
        }
        return Messages.text("region-info.none-color", "&c")
                + Messages.textWithLegacyKey("region-info.none", "region.report.none", "(none)");
    }
    
    /**
     * Add information about coordinates.
     */
    public void appendBounds() {
        BlockVector min = region.getMinimumPoint();
        BlockVector max = region.getMaximumPoint();
        builder.append(Messages.textWithLegacyKey("region-info.bounds", "region.report.bounds", "&9Bounds:&e (%1%,%2%,%3%) -> (%4%,%5%,%6%)",
                min.getBlockX(), min.getBlockY(), min.getBlockZ(), max.getBlockX(), max.getBlockY(), max.getBlockZ()));
        
        newLine();
    }

    private void appendRegionInformation() {
        builder.append(Messages.textWithLegacyKey("region-info.heading", "region.report.heading", "&7\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550 Region Info \u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550\u2550"));
        newLine();
        appendBasics();
        appendFlags();
        appendParents();
        appendDomain();
        appendBounds();

        if (cache != null) {
            builder.append(Messages.textWithLegacyKey("region-info.last-seen-names", "region.report.last-seen-names",
                    "&7Any names suffixed by %1% are 'last seen names' and may not be up to date.",
                    Messages.text("region-info.domain-last-seen-marker", "*")));
            newLine();
        }
    }

    @Override
    public String call() throws Exception {
        appendRegionInformation();
        return builder.toString();
    }

    /**
     * Send the report to a {@link CommandSender}.
     *
     * @param sender the recipient
     */
    public void send(CommandSender sender) {
        sender.sendMessage(toString());
    }

    public StringBuilder append(boolean b) {
        return builder.append(b);
    }

    public StringBuilder append(char c) {
        return builder.append(c);
    }

    public StringBuilder append(char[] str, int offset, int len) {
        return builder.append(str, offset, len);
    }

    public StringBuilder append(char[] str) {
        return builder.append(str);
    }

    public StringBuilder append(CharSequence s, int start, int end) {
        return builder.append(s, start, end);
    }

    public StringBuilder append(CharSequence s) {
        return builder.append(s);
    }

    public StringBuilder append(double d) {
        return builder.append(d);
    }

    public StringBuilder append(float f) {
        return builder.append(f);
    }

    public StringBuilder append(int i) {
        return builder.append(i);
    }

    public StringBuilder append(long lng) {
        return builder.append(lng);
    }

    public StringBuilder append(Object obj) {
        return builder.append(obj);
    }

    public StringBuilder append(String str) {
        return builder.append(str);
    }

    public StringBuilder append(StringBuffer sb) {
        return builder.append(sb);
    }

    public StringBuilder appendCodePoint(int codePoint) {
        return builder.appendCodePoint(codePoint);
    }
    
    String getText() {
        return builder.toString();
    }

    @Override
    public String toString() {
        return getText().trim();
    }

}

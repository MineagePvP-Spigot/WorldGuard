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

package com.sk89q.worldguard.bukkit.util.report;

import com.sk89q.worldguard.blacklist.Blacklist;
import com.sk89q.worldguard.bukkit.WorldConfiguration;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.util.report.DataReport;
import com.sk89q.worldguard.util.report.RegionReport;
import com.sk89q.worldguard.util.report.ShallowObjectReport;
import com.sk89q.worldguard.bukkit.lang.Messages;
import org.bukkit.Bukkit;
import org.bukkit.World;

import java.util.List;

public class ConfigReport extends DataReport {

    public ConfigReport(WorldGuardPlugin plugin) {
        super(Messages.text("report.heading.worldguard-configuration", "WorldGuard Configuration"));

        List<World> worlds = Bukkit.getServer().getWorlds();

        append(Messages.text("report.label.configuration", "Configuration"), new ShallowObjectReport(Messages.text("report.heading.configuration", "Configuration"), plugin.getGlobalStateManager()));

        for (World world : worlds) {
            WorldConfiguration config = plugin.getGlobalStateManager().get(world);

            DataReport report = new DataReport(Messages.text("report.heading.world", "World: %1%", world.getName()));
            report.append(Messages.text("report.label.uuid", "UUID"), world.getUID());
            report.append(Messages.text("report.label.configuration", "Configuration"), new ShallowObjectReport(Messages.text("report.heading.configuration", "Configuration"), config));

            Blacklist blacklist = config.getBlacklist();
            if (blacklist != null) {
                DataReport section = new DataReport(Messages.text("report.heading.blacklist", "Blacklist"));
                section.append(Messages.text("report.label.rule-count", "Rule Count"), blacklist.getItemCount());
                section.append(Messages.text("report.label.whitelist-mode", "Whitelist Mode?"), blacklist.isWhitelist());
                report.append(section.getTitle(), section);
            } else {
                report.append(Messages.text("report.label.blacklist", "Blacklist"), Messages.text("report.value.disabled", "<Disabled>"));
            }

            RegionManager regions = plugin.getRegionContainer().get(world);
            if (regions != null) {
                DataReport section = new DataReport(Messages.text("report.heading.regions", "Regions"));
                section.append(Messages.text("report.label.region-count", "Region Count"), regions.size());

                ProtectedRegion global = regions.getRegion("__global__");
                if (global != null) {
                    section.append("__global__", new RegionReport(global));
                } else {
                    section.append("__global__", Messages.text("report.value.undefined", "<Undefined>"));
                }

                report.append(section.getTitle(), section);
            } else {
                report.append(Messages.text("report.label.regions", "Regions"), Messages.text("report.value.disabled", "<Disabled>"));
            }

            append(report.getTitle(), report);
        }
    }

}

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

import com.sk89q.worldguard.util.report.DataReport;
import com.sk89q.worldguard.bukkit.lang.Messages;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

public class PluginReport extends DataReport {

    public PluginReport() {
        super(Messages.text("report.heading.plugins", "Plugins"));

        Plugin[] plugins = Bukkit.getServer().getPluginManager().getPlugins();

        append(Messages.text("report.label.plugin-count", "Plugin Count"), plugins.length);

        for (Plugin plugin : plugins) {
            DataReport report = new DataReport(Messages.text("report.heading.plugin", "Plugin: %1%", plugin.getName()));
            report.append(Messages.text("report.label.enabled", "Enabled?"), plugin.isEnabled());
            report.append(Messages.text("report.label.full-name", "Full Name"), plugin.getDescription().getFullName());
            report.append(Messages.text("report.label.version", "Version"), plugin.getDescription().getVersion());
            report.append(Messages.text("report.label.website", "Website"), plugin.getDescription().getWebsite());
            report.append(Messages.text("report.label.description", "Description"), plugin.getDescription().getDescription());
            report.append(Messages.text("report.label.authors", "Authors"), plugin.getDescription().getAuthors());
            report.append(Messages.text("report.label.load-before", "Load Before"), plugin.getDescription().getLoadBefore());
            report.append(Messages.text("report.label.dependencies", "Dependencies"), plugin.getDescription().getDepend());
            report.append(Messages.text("report.label.soft-dependencies", "Soft Dependencies"), plugin.getDescription().getSoftDepend());
            report.append(Messages.text("report.label.folder", "Folder"), plugin.getDataFolder().getAbsoluteFile());
            report.append(Messages.text("report.label.entry-point", "Entry Point"), plugin.getDescription().getMain());
            report.append(Messages.text("report.label.class", "Class"), plugin.getClass().getName());
            report.append(Messages.text("report.label.class-source", "Class Source"), plugin.getClass().getProtectionDomain().getCodeSource().getLocation());
            append(report.getTitle(), report);
        }
    }

}

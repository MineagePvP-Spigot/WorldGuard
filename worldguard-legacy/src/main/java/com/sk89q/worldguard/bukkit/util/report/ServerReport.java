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

import com.sk89q.worldguard.bukkit.BukkitUtil;
import com.sk89q.worldguard.util.report.DataReport;
import com.sk89q.worldguard.bukkit.lang.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Server;

public class ServerReport extends DataReport {

    public ServerReport() {
        super(Messages.text("report.heading.server-information", "Server Information"));

        Server server = Bukkit.getServer();

        append(Messages.text("report.label.server-id", "Server ID"), server.getServerId());
        append(Messages.text("report.label.server-name", "Server Name"), server.getServerName());
        append(Messages.text("report.label.bukkit-version", "Bukkit Version"), server.getBukkitVersion());
        append(Messages.text("report.label.implementation", "Implementation"), server.getVersion());
        append(Messages.text("report.label.player-count", "Player Count"), "%d/%d", BukkitUtil.getOnlinePlayers().size(), server.getMaxPlayers());

        append(Messages.text("report.label.server-class-source", "Server Class Source"), server.getClass().getProtectionDomain().getCodeSource().getLocation());

        DataReport spawning = new DataReport(Messages.text("report.heading.spawning", "Spawning"));
        spawning.append(Messages.text("report.label.ambient-spawn-limit", "Ambient Spawn Limit"), server.getAmbientSpawnLimit());
        spawning.append(Messages.text("report.label.animal-spawn-limit", "Animal Spawn Limit"), server.getAnimalSpawnLimit());
        spawning.append(Messages.text("report.label.monster-spawn-limit", "Monster Spawn Limit"), server.getMonsterSpawnLimit());
        spawning.append(Messages.text("report.label.ticks-per-animal-spawn", "Ticks per Animal Spawn"), server.getTicksPerAnimalSpawns());
        spawning.append(Messages.text("report.label.ticks-per-monster-spawn", "Ticks per Monster Spawn"), server.getTicksPerMonsterSpawns());
        append(spawning.getTitle(), spawning);

        DataReport config = new DataReport(Messages.text("report.heading.configuration", "Configuration"));
        config.append(Messages.text("report.label.nether-enabled", "Nether Enabled?"), server.getAllowNether());
        config.append(Messages.text("report.label.the-end-enabled", "The End Enabled?"), server.getAllowEnd());
        config.append(Messages.text("report.label.generate-structures", "Generate Structures?"), server.getGenerateStructures());
        config.append(Messages.text("report.label.flight-allowed", "Flight Allowed?"), server.getAllowFlight());
        config.append(Messages.text("report.label.connection-throttle", "Connection Throttle"), server.getConnectionThrottle());
        config.append(Messages.text("report.label.idle-timeout", "Idle Timeout"), server.getIdleTimeout());
        config.append(Messages.text("report.label.shutdown-message", "Shutdown Message"), server.getShutdownMessage());
        config.append(Messages.text("report.label.default-game-mode", "Default Game Mode"), server.getDefaultGameMode());
        config.append(Messages.text("report.label.main-world-type", "Main World Type"), server.getWorldType());
        config.append(Messages.text("report.label.view-distance", "View Distance"), server.getViewDistance());
        append(config.getTitle(), config);

        DataReport protection = new DataReport(Messages.text("report.heading.protection", "Protection"));
        protection.append(Messages.text("report.label.spawn-radius", "Spawn Radius"), server.getSpawnRadius());
        append(protection.getTitle(), protection);
    }

}
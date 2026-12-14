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
import org.bukkit.World;
import org.bukkit.generator.ChunkGenerator;

import java.util.List;

public class WorldReport extends DataReport {

    public WorldReport() {
        super(Messages.text("report.heading.worlds", "Worlds"));

        List<World> worlds = Bukkit.getServer().getWorlds();

        append(Messages.text("report.label.world-count", "World Count"), worlds.size());

        for (World world : worlds) {
            DataReport report = new DataReport(Messages.text("report.heading.world", "World: %1%", world.getName()));
            report.append(Messages.text("report.label.uuid", "UUID"), world.getUID());
            report.append(Messages.text("report.label.world-type", "World Type"), world.getWorldType());
            report.append(Messages.text("report.label.environment", "Environment"), world.getEnvironment());
            ChunkGenerator generator = world.getGenerator();
            report.append(Messages.text("report.label.chunk-generator", "Chunk Generator"), generator != null ? generator.getClass().getName() : Messages.text("report.value.default", "<Default>"));

            DataReport spawning = new DataReport(Messages.text("report.heading.spawning", "Spawning"));
            spawning.append(Messages.text("report.label.animals", "Animals?"), world.getAllowAnimals());
            spawning.append(Messages.text("report.label.monsters", "Monsters?"), world.getAllowMonsters());
            spawning.append(Messages.text("report.label.ambient-spawn-limit", "Ambient Spawn Limit"), world.getAmbientSpawnLimit());
            spawning.append(Messages.text("report.label.animal-spawn-limit", "Animal Spawn Limit"), world.getAnimalSpawnLimit());
            spawning.append(Messages.text("report.label.monster-spawn-limit", "Monster Spawn Limit"), world.getMonsterSpawnLimit());
            spawning.append(Messages.text("report.label.water-creature-spawn-limit", "Water Creature Spawn Limit"), world.getWaterAnimalSpawnLimit());
            report.append(spawning.getTitle(), spawning);

            DataReport config = new DataReport(Messages.text("report.heading.configuration", "Configuration"));
            config.append(Messages.text("report.label.difficulty", "Difficulty"), world.getDifficulty());
            config.append(Messages.text("report.label.max-height", "Max Height"), world.getMaxHeight());
            config.append(Messages.text("report.label.sea-level", "Sea Level"), world.getSeaLevel());
            report.append(config.getTitle(), config);

            DataReport state = new DataReport(Messages.text("report.heading.state", "State"));
            state.append(Messages.text("report.label.spawn-location", "Spawn Location"), world.getSpawnLocation());
            state.append(Messages.text("report.label.full-time", "Full Time"), world.getFullTime());
            state.append(Messages.text("report.label.weather-duration", "Weather Duration"), world.getWeatherDuration());
            state.append(Messages.text("report.label.thunder-duration", "Thunder Duration"), world.getThunderDuration());
            report.append(state.getTitle(), state);

            DataReport protection = new DataReport(Messages.text("report.heading.protection", "Protection"));
            protection.append(Messages.text("report.label.pvp", "PVP?"), world.getPVP());
            protection.append(Messages.text("report.label.game-rules", "Game Rules"), world.getGameRules());
            report.append(protection.getTitle(), protection);

            append(report.getTitle(), report);
        }
    }
}

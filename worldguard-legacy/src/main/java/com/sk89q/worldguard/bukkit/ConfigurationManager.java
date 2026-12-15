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

package com.sk89q.worldguard.bukkit;

import com.sk89q.worldguard.bukkit.lang.Messages;

import com.google.common.collect.ImmutableMap;
import com.sk89q.util.yaml.YAMLNode;
import com.sk89q.util.yaml.YAMLProcessor;
import com.sk89q.worldguard.bukkit.border.BorderParticle;
import com.sk89q.worldguard.protection.managers.storage.DriverType;
import com.sk89q.worldguard.protection.managers.storage.RegionDriver;
import com.sk89q.worldguard.protection.managers.storage.StorageException;
import com.sk89q.worldguard.protection.managers.storage.file.DirectoryYamlDriver;
import com.sk89q.worldguard.protection.managers.storage.sql.SQLDriver;
import com.sk89q.worldguard.session.handler.WaterBreathing;
import com.sk89q.worldguard.util.report.Unreported;
import com.sk89q.worldguard.util.sql.DataSourceConfig;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.logging.Logger;

/**
 * Represents the global configuration and also delegates configuration
 * for individual worlds.
 *
 * @author sk89q
 * @author Michael
 */
public class ConfigurationManager {

    private static final Logger log = Logger.getLogger(ConfigurationManager.class.getCanonicalName());

    private static final String CONFIG_HEADER = "#\r\n" +
            "# WorldGuard's main configuration file\r\n" +
            "#\r\n" +
            "# This is the global configuration file. Anything placed into here will\r\n" +
            "# be applied to all worlds. However, each world has its own configuration\r\n" +
            "# file to allow you to replace most settings in here for that world only.\r\n" +
            "#\r\n" +
            "# About editing this file:\r\n" +
            "# - DO NOT USE TABS. You MUST use spaces or Bukkit will complain. If\r\n" +
            "#   you use an editor like Notepad++ (recommended for Windows users), you\r\n" +
            "#   must configure it to \"replace tabs with spaces.\" In Notepad++, this can\r\n" +
            "#   be changed in Settings > Preferences > Language Menu.\r\n" +
            "# - Don't get rid of the indents. They are indented so some entries are\r\n" +
            "#   in categories (like \"enforce-single-session\" is in the \"protection\"\r\n" +
            "#   category.\r\n" +
            "# - If you want to check the format of this file before putting it\r\n" +
            "#   into WorldGuard, paste it into http://yaml-online-parser.appspot.com/\r\n" +
            "#   and see if it gives \"ERROR:\".\r\n" +
            "# - Lines starting with # are comments and so they are ignored.\r\n" +
            "#\r\n";

    @Unreported private WorldGuardPlugin plugin;
    @Unreported private volatile ConcurrentMap<String, WorldConfiguration> worlds;
    @Unreported private YAMLProcessor config;
    @Unreported private DataSourceConfig sqlConfig;
    private boolean staging;

    private boolean hasCommandBookGodMode = false;

    public boolean useRegionsCreatureSpawnEvent;
    public boolean activityHaltToggle = false;
    public boolean useGodPermission;
    public boolean useGodGroup;
    public boolean useAmphibiousGroup;
    public boolean usePlayerMove;
    public boolean usePlayerTeleports;
    public boolean deopOnJoin;
    public boolean blockInGameOp;
    public boolean migrateRegionsToUuid;
    public boolean keepUnresolvedNames;
    @Unreported private BorderParticle borderParticle = BorderParticle.REDSTONE;

    @Unreported public Map<String, String> hostKeys = new HashMap<String, String>();

    /**
     * Region Storage Configuration method, and config values
     */
    @Unreported public RegionDriver selectedRegionStoreDriver;
    @Unreported public Map<DriverType, RegionDriver> regionStoreDriverMap;

    /**
     * Construct the object.
     *
     * @param plugin The plugin instance
     */
    public ConfigurationManager(WorldGuardPlugin plugin) {
        this.plugin = plugin;
        this.worlds = new ConcurrentHashMap<String, WorldConfiguration>();
    }

    /**
     * Get the folder for storing data files and configuration.
     *
     * @return the data folder
     */
    public File getDataFolder() {
        return plugin.getDataFolder();
    }

    /**
     * Get the folder for storing data files and configuration for each
     * world.
     *
     * @return the data folder
     */
    public File getWorldsDataFolder() {
        return new File(getDataFolder(), "worlds");
    }

    /**
     * Load the configuration.
     */
    public void load() {
        load(false);
    }

    private void load(boolean failOnReadError) {
        // Create the default configuration file
        staging = failOnReadError;
        File file = new File(plugin.getDataFolder(), "config.yml");
        if (!staging) {
            plugin.createDefaultConfiguration(file, "config.yml");
        } else if (!file.isFile()) {
            throw new IllegalStateException(Messages.text("console.configuration.missing", "WorldGuard config.yml is missing."));
        }
        config = new WorldGuardConfigurationFile(file, false);
        try {
            config.load();
        } catch (IOException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }

        config.removeProperty("suppress-tick-sync-warnings");
        migrateRegionsToUuid = config.getBoolean("regions.uuid-migration.perform-on-next-start", true);
        keepUnresolvedNames = config.getBoolean("regions.uuid-migration.keep-names-that-lack-uuids", true);
        try {
            borderParticle = readBorderParticle(config);
        } catch (IllegalArgumentException e) {
            String error = Messages.text("console.border.invalid-particle", "Invalid region border particle settings: %1%", e.getMessage());
            if (staging) {
                throw new IllegalStateException(error, e);
            }
            log.warning(Messages.text("console.border.using-default", "%1% Using REDSTONE.", error));
            borderParticle = BorderParticle.REDSTONE;
        }
        useRegionsCreatureSpawnEvent = config.getBoolean("regions.use-creature-spawn-event", true);
        useGodPermission = config.getBoolean("auto-invincible", config.getBoolean("auto-invincible-permission", false));
        useGodGroup = config.getBoolean("auto-invincible-group", false);
        useAmphibiousGroup = config.getBoolean("auto-no-drowning-group", false);
        config.removeProperty("auto-invincible-permission");
        usePlayerMove = config.getBoolean("use-player-move-event", true);
        usePlayerTeleports = config.getBoolean("use-player-teleports", true);

        deopOnJoin = config.getBoolean("security.deop-everyone-on-join", false);
        blockInGameOp = config.getBoolean("security.block-in-game-op-command", false);

        hostKeys = new HashMap<String, String>();
        YAMLNode hostKeyNode = config.getNode("host-keys");
        if (hostKeyNode == null) {
            config.setProperty("host-keys", new HashMap<String, String>());
        } else {
            Map<?, ?> keys = hostKeyNode.getMap();
            for (Map.Entry<?, ?> entry : keys.entrySet()) {
                String key = String.valueOf(entry.getKey());
                String value = String.valueOf(entry.getValue());
                hostKeys.put(key.toLowerCase(Locale.ROOT), value);
            }
        }

        // ====================================================================
        // Region store drivers
        // ====================================================================

        boolean useSqlDatabase = config.getBoolean("regions.sql.use", false);
        String sqlDsn = config.getString("regions.sql.dsn", "jdbc:mysql://localhost/worldguard");
        String sqlUsername = config.getString("regions.sql.username", "worldguard");
        String sqlPassword = config.getString("regions.sql.password", "worldguard");
        String sqlTablePrefix = config.getString("regions.sql.table-prefix", "");

        sqlConfig = new DataSourceConfig(sqlDsn, sqlUsername, sqlPassword, sqlTablePrefix);
        SQLDriver sqlDriver = new SQLDriver(sqlConfig);
        DirectoryYamlDriver yamlDriver = new DirectoryYamlDriver(getWorldsDataFolder(), "regions.yml");

        this.regionStoreDriverMap = ImmutableMap.<DriverType, RegionDriver>builder()
                .put(DriverType.MYSQL, sqlDriver)
                .put(DriverType.YAML, yamlDriver)
                .build();
        this.selectedRegionStoreDriver = useSqlDatabase ? sqlDriver : yamlDriver;

        // Load configurations for each world
        for (World world : plugin.getServer().getWorlds()) {
            get(world);
        }

        config.setHeader(CONFIG_HEADER);
    }

    /**
     * Validate the new configuration and region files before publishing the reload.
     * Keep this manager instance so integrations retain the live configuration reference.
     */
    public void reload() throws StorageException {
        Map<String, String> language;
        try {
            language = Messages.load(plugin);
        } catch (IOException e) {
            throw new IllegalStateException(Messages.text("console.language.reload-failed", "Could not load lang.yml: %1%", e.getMessage()), e);
        }
        ConfigurationManager replacement = new ConfigurationManager(plugin);
        boolean ready = false;
        try {
            replacement.load(true);
            if (selectedRegionStoreDriver.getClass() != replacement.selectedRegionStoreDriver.getClass()
                    || (selectedRegionStoreDriver instanceof SQLDriver && !sameSqlConfig(sqlConfig, replacement.sqlConfig))) {
                throw new StorageException(Messages.text("console.configuration.storage-restart-required", "Changing the active region storage settings requires a full server restart."));
            }
            plugin.getRegionContainer().reload(replacement);
            ready = true;
        } finally {
            if (!ready) {
                replacement.unload();
            }
        }

        ConcurrentMap<String, WorldConfiguration> retiredWorlds = worlds;
        config = replacement.config;
        migrateRegionsToUuid = replacement.migrateRegionsToUuid;
        keepUnresolvedNames = replacement.keepUnresolvedNames;
        borderParticle = replacement.borderParticle;
        useRegionsCreatureSpawnEvent = replacement.useRegionsCreatureSpawnEvent;
        useGodPermission = replacement.useGodPermission;
        useGodGroup = replacement.useGodGroup;
        useAmphibiousGroup = replacement.useAmphibiousGroup;
        usePlayerMove = replacement.usePlayerMove;
        usePlayerTeleports = replacement.usePlayerTeleports;
        deopOnJoin = replacement.deopOnJoin;
        blockInGameOp = replacement.blockInGameOp;
        hostKeys = replacement.hostKeys;
        regionStoreDriverMap = ImmutableMap.<DriverType, RegionDriver>builder()
                .put(DriverType.MYSQL, selectedRegionStoreDriver instanceof SQLDriver
                        ? selectedRegionStoreDriver : replacement.regionStoreDriverMap.get(DriverType.MYSQL))
                .put(DriverType.YAML, selectedRegionStoreDriver instanceof DirectoryYamlDriver
                        ? selectedRegionStoreDriver : replacement.regionStoreDriverMap.get(DriverType.YAML))
                .build();
        sqlConfig = replacement.sqlConfig;
        worlds = replacement.worlds;
        Messages.use(language);
        closeWorlds(retiredWorlds);
        plugin.getPlayerMoveListener().registerEvents();
        plugin.refreshRegionState();
    }

    private boolean sameSqlConfig(DataSourceConfig original, DataSourceConfig candidate) {
        return original.getDsn().equals(candidate.getDsn())
                && original.getUsername().equals(candidate.getUsername())
                && original.getPassword().equals(candidate.getPassword())
                && original.getTablePrefix().equals(candidate.getTablePrefix());
    }

    static BorderParticle readBorderParticle(YAMLProcessor settings) {
        // The defaulted YAML getters insert missing keys. Keep legacy material
        // overrides readable without putting them back on the next config save.
        String material = settings.getString("regions.border-preview.material");
        String dataKey = "regions.border-preview.material-data";
        int data = settings.getProperty(dataKey) == null ? 0 : settings.getInt(dataKey, 0);
        return BorderParticle.parse(settings.getString("regions.border-preview.particle", "REDSTONE"),
                material == null ? "STONE" : material, data);
    }

    public BorderParticle getBorderParticle() {
        return borderParticle;
    }

    /**
     * Unload the configuration.
     */
    public void unload() {
        closeWorlds(worlds);
    }

    void unload(World world) {
        WorldConfiguration retired = worlds.remove(world.getName());
        if (retired != null) {
            retired.close();
        }
    }

    private void closeWorlds(Map<String, WorldConfiguration> configurations) {
        for (WorldConfiguration configuration : configurations.values()) {
            configuration.close();
        }
        configurations.clear();
    }

    public void disableUuidMigration() {
        config.setProperty("regions.uuid-migration.perform-on-next-start", false);
        if (!config.save()) {
            log.severe(Messages.text("console.configuration.save-failed", "Error saving configuration!"));
        }
    }

    /**
     * Get the configuration for a world.
     *
     * @param world The world to get the configuration for
     * @return {@code world}'s configuration
     */
    public WorldConfiguration get(World world) {
        String worldName = world.getName();
        ConcurrentMap<String, WorldConfiguration> currentWorlds = worlds;
        WorldConfiguration config = currentWorlds.get(worldName);
        WorldConfiguration newConfig = null;

        while (config == null) {
            if (newConfig == null) {
                newConfig = new WorldConfiguration(plugin, worldName, this.config, staging);
            }
            config = currentWorlds.putIfAbsent(worldName, newConfig);
            if (config == null) {
                return newConfig;
            }
            newConfig.close();
        }

        return config;
    }

    /**
     * Check to see if god mode is enabled for a player.
     *
     * @param player The player to check
     * @return Whether the player has godmode through WorldGuard or CommandBook
     */
    public boolean hasGodMode(Player player) {
        return plugin.getSessionManager().get(player).isInvincible(player);
    }

    /**
     * Enable amphibious mode for a player.
     *
     * @param player The player to enable amphibious mode for
     */
    public void enableAmphibiousMode(Player player) {
        WaterBreathing handler = plugin.getSessionManager().get(player).getHandler(WaterBreathing.class);
        if (handler != null) {
            handler.setWaterBreathing(true);
        }
    }

    /**
     * Disable amphibious mode  for a player.
     *
     * @param player The player to disable amphibious mode for
     */
    public void disableAmphibiousMode(Player player) {
        WaterBreathing handler = plugin.getSessionManager().get(player).getHandler(WaterBreathing.class);
        if (handler != null) {
            handler.setWaterBreathing(false);
        }
    }

    /**
     * Check to see if amphibious mode is enabled for a player.
     *
     * @param player The player to check
     * @return Whether {@code player} has amphibious mode
     */
    public boolean hasAmphibiousMode(Player player) {
        WaterBreathing handler = plugin.getSessionManager().get(player).getHandler(WaterBreathing.class);
        return handler != null && handler.hasWaterBreathing();
    }

    public void updateCommandBookGodMode() {
        try {
            if (plugin.getServer().getPluginManager().isPluginEnabled("CommandBook")) {
                Class.forName("com.sk89q.commandbook.GodComponent");
                hasCommandBookGodMode = true;
                return;
            }
        } catch (ClassNotFoundException ignore) {}
        hasCommandBookGodMode = false;
    }

    public boolean hasCommandBookGodMode() {
        return hasCommandBookGodMode;
    }
}

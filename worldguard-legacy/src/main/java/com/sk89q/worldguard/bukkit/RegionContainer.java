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

import com.sk89q.worldedit.Vector2D;
import com.sk89q.worldguard.bukkit.lang.Messages;
import com.sk89q.worldguard.protection.managers.RegionContainerImpl;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.managers.migration.Migration;
import com.sk89q.worldguard.protection.managers.migration.MigrationException;
import com.sk89q.worldguard.protection.managers.migration.UUIDMigration;
import com.sk89q.worldguard.protection.managers.storage.RegionDriver;
import com.sk89q.worldguard.protection.managers.storage.StorageException;
import com.sk89q.worldguard.protection.managers.storage.file.YamlRegionFile;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * A region container creates {@link RegionManager}s for loaded worlds, which
 * allows access to the region data of a world. Generally, only data is
 * loaded for worlds that are loaded in the server.
 *
 * <p>This class is thread safe and its contents can be accessed from
 * multiple concurrent threads.</p>
 *
 * <p>An instance of this class can be retrieved using
 * {@link WorldGuardPlugin#getRegionContainer()}.</p>
 */
public class RegionContainer {

    private static final Logger log = Logger.getLogger(RegionContainer.class.getCanonicalName());

    /**
     * Invalidation frequency in ticks.
     */
    private static final int CACHE_INVALIDATION_INTERVAL = 2;

    private final Object lock = new Object();
    private final WorldGuardPlugin plugin;
    private final QueryCache cache = new QueryCache();
    private RegionContainerImpl container;

    /**
     * Create a new instance.
     *
     * @param plugin the plugin
     */
    RegionContainer(WorldGuardPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Initialize the region container.
     */
    void initialize() {
        ConfigurationManager config = plugin.getGlobalStateManager();
        container = new RegionContainerImpl(config.selectedRegionStoreDriver, plugin.getFlagRegistry());

        // Migrate to UUIDs
        autoMigrate();

        loadWorlds();

        Bukkit.getPluginManager().registerEvents(new Listener() {
            @EventHandler
            public void onWorldLoad(WorldLoadEvent event) {
                load(event.getWorld());
            }

            @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
            public void onWorldUnload(WorldUnloadEvent event) {
                unload(event.getWorld());
            }

            @EventHandler
            public void onChunkLoad(ChunkLoadEvent event) {
                RegionManager manager = get(event.getWorld());
                if (manager != null) {
                    Chunk chunk = event.getChunk();
                    manager.loadChunk(new Vector2D(chunk.getX(), chunk.getZ()));
                }
            }

            @EventHandler
            public void onChunkUnload(ChunkUnloadEvent event) {
                RegionManager manager = get(event.getWorld());
                if (manager != null) {
                    Chunk chunk = event.getChunk();
                    manager.unloadChunk(new Vector2D(chunk.getX(), chunk.getZ()));
                }
            }
        }, plugin);

        Bukkit.getScheduler().scheduleSyncRepeatingTask(plugin, new Runnable() {
            @Override
            public void run() {
                cache.invalidateAll();
            }
        }, CACHE_INVALIDATION_INTERVAL, CACHE_INVALIDATION_INTERVAL);
    }

    /**
     * Stop storage workers and flush region changes during plugin shutdown.
     */
    void shutdown() {
        synchronized (lock) {
            if (container != null && !container.shutdown()) {
                saveRecoveryCopies(container.getSaveFailures());
            }
            cache.invalidateAll();
        }
    }

    private void saveRecoveryCopies(Set<RegionManager> managers) {
        Path directory;
        try {
            Path recovery = plugin.getDataFolder().toPath().resolve("recovery");
            directory = Files.createTempDirectory(Files.createDirectories(recovery), "shutdown-");
        } catch (IOException e) {
            log.log(Level.SEVERE, Messages.text("region.storage.recovery.create-folder-failed", "Could not create a recovery folder for unsaved WorldGuard regions"), e);
            return;
        }

        for (RegionManager manager : managers) {
            String name = manager.getName();
            Path copy = null;
            try {
                copy = Files.createTempFile(directory, "regions-", ".yml");
                manager.saveRecovery(new YamlRegionFile(name, copy.toFile()));
                log.severe(Messages.text("region.storage.recovery.saved", "Region storage for '%1%' could not be saved. Recovery data was saved to '%2%'", name, copy));
            } catch (IOException | StorageException e) {
                log.log(Level.SEVERE, Messages.text("region.storage.recovery.save-failed", "Could not save a recovery copy of region data for '%1%'", name), e);
                if (copy != null) {
                    try {
                        Files.deleteIfExists(copy);
                    } catch (IOException cleanup) {
                        log.log(Level.WARNING, Messages.text("region.storage.recovery.cleanup-failed", "Could not remove incomplete recovery file '%1%'", copy), cleanup);
                    }
                }
            }
        }
    }

    /**
     * Get the region store driver.
     *
     * @return the driver
     */
    public RegionDriver getDriver() {
        return container.getDriver();
    }

    /**
     * Try loading the region managers for all currently loaded worlds.
     */
    private void loadWorlds() {
        synchronized (lock) {
            for (World world : Bukkit.getServer().getWorlds()) {
                load(world);
            }
        }
    }

    /**
     * Reload the region container.
     *
     * <p>This method may block until the data for all loaded worlds has been
     * unloaded and new data has been loaded.</p>
     */
    public void reload() {
        try {
            reload(plugin.getGlobalStateManager());
            plugin.refreshRegionState();
        } catch (StorageException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }

    void reload(ConfigurationManager configuration) throws StorageException {
        synchronized (lock) {
            List<World> enabled = new ArrayList<World>();
            List<String> names = new ArrayList<String>();
            for (World world : Bukkit.getServer().getWorlds()) {
                if (configuration.get(world).useRegions) {
                    enabled.add(world);
                    names.add(world.getName());
                }
            }
            container.reload(names);
            cache.invalidateAll();
            for (World world : enabled) {
                biasLoadedChunks(world, container.get(world.getName()));
            }
        }
    }

    /** Validate and reload only the requested worlds as one batch. */
    public void reloadSelected(Collection<World> worlds) throws StorageException {
        synchronized (lock) {
            List<String> names = new ArrayList<String>();
            for (World world : worlds) {
                if (Bukkit.getWorld(world.getUID()) != world) {
                    throw new StorageException(Messages.text("region.storage.world-unloaded", "World '%1%' is no longer loaded.", world.getName()));
                }
                if (!plugin.getGlobalStateManager().get(world).useRegions) {
                    throw new StorageException(Messages.text("region.storage.world-disabled", "Region support is disabled in the target world '%1%'.", world.getName()));
                }
                names.add(world.getName());
            }
            container.reloadSelected(names);
            cache.invalidateAll();
            for (World world : worlds) {
                RegionManager manager = container.get(world.getName());
                if (manager != null) {
                    biasLoadedChunks(world, manager);
                }
            }
        }
        plugin.refreshRegionState();
    }

    void invalidateQueries() {
        cache.invalidateAll();
    }

    /**
     * Load the region data for a world if it has not been loaded already.
     *
     * @param world the world
     * @return a region manager, either returned from the cache or newly loaded
     */
    @Nullable
    private RegionManager load(World world) {
        checkNotNull(world);

        WorldConfiguration config = plugin.getGlobalStateManager().get(world);
        if (!config.useRegions) {
            return null;
        }

        RegionManager manager;

        synchronized (lock) {
            manager = container.load(world.getName());

            if (manager != null) {
                biasLoadedChunks(world, manager);
            }
        }

        return manager;
    }

    private void biasLoadedChunks(World world, RegionManager manager) {
        List<Vector2D> positions = new ArrayList<Vector2D>();
        for (Chunk chunk : world.getLoadedChunks()) {
            positions.add(new Vector2D(chunk.getX(), chunk.getZ()));
        }
        manager.loadChunks(positions);
    }

    /**
     * Unload the region data for a world.
     *
     * @param world a world
     */
    void unload(World world) {
        checkNotNull(world);

        synchronized (lock) {
            container.unload(world.getName());
            cache.invalidateAll();
        }
        plugin.getGlobalStateManager().unload(world);
    }

    /**
     * Get the region manager for a world if one exists.
     *
     * <p>If you wish to make queries and performance is more important
     * than accuracy, use {@link #createQuery()} instead.</p>
     *
     * <p>This method may return {@code null} if region data for the given
     * world has not been loaded, has failed to load, or support for regions
     * has been disabled.</p>
     *
     * @param world the world
     * @return a region manager, or {@code null} if one is not available
     */
    @Nullable
    public RegionManager get(World world) {
        return container.get(world.getName());
    }

    /**
     * Get an immutable list of loaded {@link RegionManager}s.
     *
     * @return a list of managers
     */
    public List<RegionManager> getLoaded() {
        return Collections.unmodifiableList(container.getLoaded());
    }

    /**
     * Get the a set of region managers that are failing to save.
     *
     * @return a set of region managers
     */
    public Set<RegionManager> getSaveFailures() {
        return container.getSaveFailures();
    }

    /**
     * Create a new region query.
     *
     * @return a new query
     */
    public RegionQuery createQuery() {
        return new RegionQuery(plugin, cache);
    }

    /**
     * Execute a migration and block any loading of region data during
     * the migration.
     *
     * @param migration the migration
     * @throws MigrationException thrown by the migration on error
     */
    public void migrate(Migration migration) throws MigrationException {
        checkNotNull(migration);

        synchronized (lock) {
            log.info(Messages.text("region.migration.unload-progress", "Unloading and saving region data that is currently loaded..."));
            if (!container.flushAndUnloadAll()) {
                throw new MigrationException(Messages.text("region.migration.save-before-unload-failed", "Region data could not be saved. The current regions remain loaded."));
            }
            cache.invalidateAll();
            try {
                migration.migrate();
            } finally {
                log.info(Messages.text("region.migration.load-progress", "Loading region data for loaded worlds..."));
                loadWorlds();
            }
        }
    }

    /**
     * Execute auto-migration.
     */
    private void autoMigrate() {
        ConfigurationManager config = plugin.getGlobalStateManager();

        if (config.migrateRegionsToUuid) {
            RegionDriver driver = getDriver();
            UUIDMigration migrator = new UUIDMigration(driver, plugin.getProfileService(), plugin.getFlagRegistry());
            migrator.setKeepUnresolvedNames(config.keepUnresolvedNames);
            try {
                migrate(migrator);

                log.info(Messages.text("region.migration.uuid-startup-success", "Regions saved after UUID migration! This won't happen again unless you change the relevant configuration option in WorldGuard's config."));

                config.disableUuidMigration();
            } catch (MigrationException e) {
                log.log(Level.WARNING, Messages.text("region.migration.startup-failed", "Failed to execute the migration"), e);
            }
        }
    }

}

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

package com.sk89q.worldguard.protection.managers;

import com.google.common.base.Supplier;
import com.sk89q.worldguard.bukkit.lang.Messages;
import com.sk89q.worldguard.protection.flags.registry.FlagRegistry;
import com.sk89q.worldguard.protection.managers.index.ChunkHashTable;
import com.sk89q.worldguard.protection.managers.index.ConcurrentRegionIndex;
import com.sk89q.worldguard.protection.managers.index.PriorityRTreeIndex;
import com.sk89q.worldguard.protection.managers.storage.RegionDatabase;
import com.sk89q.worldguard.protection.managers.storage.RegionDriver;
import com.sk89q.worldguard.protection.managers.storage.StorageException;
import com.sk89q.worldguard.util.Normal;

import javax.annotation.Nullable;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * Manages different {@link RegionManager}s for different worlds or dimensions.
 *
 * <p>This is an internal class. Do not use it.</p>
 */
public class RegionContainerImpl {

    private static final Logger log = Logger.getLogger(RegionContainerImpl.class.getCanonicalName());
    private static final int LOAD_ATTEMPT_INTERVAL = 1000 * 30;
    private static final int SAVE_INTERVAL = 1000 * 30;

    private volatile ConcurrentMap<Normal, RegionManager> mapping = new ConcurrentHashMap<Normal, RegionManager>();
    private final Object lock = new Object();
    private final RegionDriver driver;
    private final Supplier<? extends ConcurrentRegionIndex> indexFactory = new ChunkHashTable.Factory(new PriorityRTreeIndex.Factory());
    private final Timer timer = new Timer("WorldGuard region storage", true);
    private final FlagRegistry flagRegistry;

    private final Set<Normal> failingLoads = new HashSet<Normal>();
    private final Set<Normal> pendingUnloads = new HashSet<Normal>();
    private final Set<RegionManager> failingSaves = Collections.synchronizedSet(
            Collections.newSetFromMap(new WeakHashMap<RegionManager, Boolean>()));

    /**
     * Create a new instance.
     *
     * @param driver the region store driver
     * @param flagRegistry the flag registry
     */
    public RegionContainerImpl(RegionDriver driver, FlagRegistry flagRegistry) {
        checkNotNull(driver);
        checkNotNull(flagRegistry, "flagRegistry");
        this.driver = driver;
        timer.schedule(new BackgroundLoader(), LOAD_ATTEMPT_INTERVAL, LOAD_ATTEMPT_INTERVAL);
        timer.schedule(new BackgroundSaver(), SAVE_INTERVAL, SAVE_INTERVAL);
        this.flagRegistry = flagRegistry;
    }

    /**
     * Get the region store driver.
     *
     * @return the driver
     */
    public RegionDriver getDriver() {
        return driver;
    }

    /**
     * Load the {@code RegionManager} for the world with the given name,
     * creating a new instance for the world if one does not exist yet.
     *
     * @param name the name of the world
     * @return a region manager, or {@code null} if loading failed
     */
    @Nullable
    public RegionManager load(String name) {
        checkNotNull(name);

        Normal normal = Normal.normal(name);

        synchronized (lock) {
            RegionManager manager = mapping.get(normal);
            if (manager != null) {
                pendingUnloads.remove(normal);
                return manager;
            } else {
                try {
                    manager = createAndLoad(name);
                    mapping.put(normal, manager);
                    failingLoads.remove(normal);
                    return manager;
                } catch (StorageException e) {
                    log.log(Level.WARNING, Messages.text("region.storage.retry.load-failed", "Failed to load the region data for '%1%' (periodic attempts will be made to load the data until success)", name), e);
                    failingLoads.add(normal);
                    return null;
                }
            }
        }
    }

    /**
     * Create a new region manager and load the data.
     *
     * @param name the name of the world
     * @return a region manager
     * @throws StorageException thrown if loading fails
     */
    private RegionManager createAndLoad(String name) throws StorageException {
        return createAndLoad(name, false);
    }

    private RegionManager createAndLoad(String name, boolean requireRegionsMap) throws StorageException {
        RegionDatabase store = driver.get(name);
        RegionManager manager = new RegionManager(store, indexFactory, flagRegistry);
        try {
            manager.load(requireRegionsMap);
            return manager;
        } catch (StorageException | RuntimeException e) {
            manager.close();
            throw e;
        }
    }

    /**
     * Unload the region manager associated with the given world name.
     *
     * <p>If no region manager has been loaded for the given name, then
     * nothing will happen.</p>
     *
     * @param name the name of the world
     */
    public void unload(String name) {
        checkNotNull(name);

        Normal normal = Normal.normal(name);

        synchronized (lock) {
            RegionManager manager = mapping.get(normal);
            if (manager != null) {
                try {
                    manager.saveChanges();
                    if (manager.hasPendingChanges()) {
                        pendingUnloads.add(normal);
                        return;
                    }
                    manager.prepareRetirement();
                } catch (StorageException e) {
                    pendingUnloads.add(normal);
                    failingSaves.add(manager);
                    log.log(Level.WARNING, Messages.text("region.storage.retry.unload-save-failed", "Failed to save region data for '%1%' during unload; pending edits will be retried", name), e);
                    return;
                }

                mapping.remove(normal);
                manager.close();
                failingSaves.remove(manager);
                pendingUnloads.remove(normal);
            }

            failingLoads.remove(normal);
        }
    }

    /**
     * Unload all region managers and save their contents before returning.
     * This message may block for an extended period of time.
     */
    public void unloadAll() {
        flushAndUnloadAll();
    }

    /**
     * Save all worlds before discarding their in-memory indexes.
     *
     * @return whether every save succeeded and the indexes were unloaded
     */
    public boolean flushAndUnloadAll() {
        synchronized (lock) {
            if (!saveLoadedWorlds()) {
                return false;
            }

            List<RegionManager> previous = new ArrayList<RegionManager>(mapping.values());
            List<RegionManager> prepared = new ArrayList<RegionManager>();
            for (RegionManager manager : previous) {
                try {
                    manager.prepareRetirement();
                    prepared.add(manager);
                } catch (StorageException e) {
                    for (RegionManager other : prepared) {
                        other.cancelRetirement();
                    }
                    failingSaves.add(manager);
                    log.log(Level.WARNING, Messages.text("region.storage.unload.concurrent-edits", "Region edits arrived while unloading the region managers"), e);
                    return false;
                }
            }
            mapping = new ConcurrentHashMap<Normal, RegionManager>();
            for (RegionManager manager : previous) {
                manager.close();
            }
            failingLoads.clear();
            failingSaves.clear();
            pendingUnloads.clear();
            return true;
        }
    }

    /**
     * Apply the new enabled world set after all replacements validate.
     */
    public void reload(Collection<String> worlds) throws StorageException {
        reload(worlds, true);
    }

    /**
     * Reload the requested worlds together, leaving all other worlds loaded.
     */
    public void reloadSelected(Collection<String> worlds) throws StorageException {
        reload(worlds, false);
    }

    private void reload(Collection<String> worlds, boolean replaceAll) throws StorageException {
        synchronized (lock) {
            ConcurrentMap<Normal, RegionManager> previous = mapping;
            ConcurrentMap<Normal, RegionManager> replacement = replaceAll
                    ? new ConcurrentHashMap<Normal, RegionManager>()
                    : new ConcurrentHashMap<Normal, RegionManager>(previous);
            Map<Normal, RegionManager> validated = new LinkedHashMap<Normal, RegionManager>();
            List<RegionManager> staged = new ArrayList<RegionManager>();
            List<RegionManager> retired = new ArrayList<RegionManager>();
            boolean committed = false;

            try {
                for (String name : worlds) {
                    Normal key = Normal.normal(name);
                    if (validated.containsKey(key)) {
                        continue;
                    }
                    RegionManager active = previous.get(key);
                    RegionManager proposed;
                    if (active != null && active.canRetainOnReload()) {
                        // Keep unchanged managers and any in-flight or pending edits on their active objects.
                        proposed = active;
                    } else {
                        proposed = loadForReload(name, active != null && active.requiresRegionDocument());
                        staged.add(proposed);
                        rejectPendingChanges(active);
                    }
                    validated.put(key, proposed);
                    replacement.put(key, proposed);
                }

                for (Map.Entry<Normal, RegionManager> entry : previous.entrySet()) {
                    if (!replacement.containsKey(entry.getKey())) {
                        // Disabled worlds are retired only after their normal guarded save succeeds.
                        entry.getValue().saveChanges();
                    }
                }
                for (Map.Entry<Normal, RegionManager> entry : previous.entrySet()) {
                    RegionManager active = entry.getValue();
                    RegionManager candidate = replacement.get(entry.getKey());
                    if (active != candidate) {
                        // Fence queued manager writes before staging its temporary regions.
                        active.prepareRetirement();
                        retired.add(active);
                        if (candidate != null) {
                            candidate.retainTransientRegions(active);
                        }
                    }
                }
                for (RegionManager candidate : validated.values()) {
                    candidate.verifyStorageCurrent();
                }
                // Region handles can be edited directly during file validation.
                for (RegionManager manager : retired) {
                    manager.verifyNoPendingChanges();
                }

                mapping = replacement;
                committed = true;
                for (RegionManager manager : retired) {
                    manager.close();
                    failingSaves.remove(manager);
                }
                if (replaceAll) {
                    failingLoads.clear();
                    pendingUnloads.clear();
                } else {
                    failingLoads.removeAll(validated.keySet());
                    pendingUnloads.removeAll(validated.keySet());
                }
            } finally {
                if (!committed) {
                    for (RegionManager manager : retired) {
                        manager.cancelRetirement();
                    }
                    for (RegionManager manager : staged) {
                        manager.close();
                    }
                }
            }
        }
    }

    private static void rejectPendingChanges(@Nullable RegionManager active) throws StorageException {
        if (active != null) {
            active.verifyNoPendingChanges();
        }
    }

    private RegionManager loadForReload(String name, boolean requireRegionsMap) throws StorageException {
        try {
            return createAndLoad(name, requireRegionsMap);
        } catch (StorageException e) {
            throw new StorageException(Messages.text("region.storage.reload.world-failed", "Could not reload regions for '%1%': %2%. The current regions remain loaded.", name, e.getMessage()), e);
        }
    }

    /**
     * Flush dirty indexes under the container lock.
     */
    private boolean saveLoadedWorlds() {
        boolean saved = true;
        for (Map.Entry<Normal, RegionManager> entry : mapping.entrySet()) {
            RegionManager manager = entry.getValue();
            try {
                manager.saveChanges();
                manager.verifyNoPendingChanges();
                failingSaves.remove(manager);
            } catch (StorageException e) {
                saved = false;
                failingSaves.add(manager);
                log.log(Level.WARNING, Messages.text("region.storage.save.world-failed", "Failed to save the region data for '%1%'", entry.getKey()), e);
            }
        }
        return saved;
    }

    public boolean shutdown() {
        timer.cancel();
        synchronized (lock) {
            if (flushAndUnloadAll()) {
                return true;
            }
            // Keep failing managers available for a recovery export, but retire their workers.
            for (RegionManager manager : mapping.values()) {
                manager.close();
            }
            return false;
        }
    }

    /**
     * Get the region manager for the given world name.
     *
     * @param name the name of the world
     * @return a region manager, or {@code null} if one was never loaded
     */
    @Nullable
    public RegionManager get(String name) {
        checkNotNull(name);
        return mapping.get(Normal.normal(name));
    }

    /**
     * Get an immutable list of loaded region managers.
     *
     * @return an immutable list
     */
    public List<RegionManager> getLoaded() {
        return Collections.unmodifiableList(new ArrayList<RegionManager>(mapping.values()));
    }

    /**
     * Get the a set of region managers that are failing to save.
     *
     * @return a set of region managers
     */
    public Set<RegionManager> getSaveFailures() {
        synchronized (failingSaves) {
            return new HashSet<RegionManager>(failingSaves);
        }
    }

    /**
     * A task to save managers in the background.
     */
    private class BackgroundSaver extends TimerTask {
        @Override
        public void run() {
            synchronized (lock) {
                // Block loading of new region managers

                for (Map.Entry<Normal, RegionManager> entry : mapping.entrySet()) {
                    String name = entry.getKey().toString();
                    RegionManager manager = entry.getValue();
                    try {
                        if (manager.saveChanges()) {
                            log.info(Messages.text("region.storage.autosave.success", "Region data changes made in '%1%' have been background saved", name));
                        }
                        failingSaves.remove(manager);
                        if (pendingUnloads.contains(entry.getKey()) && !manager.hasPendingChanges()) {
                            manager.prepareRetirement();
                            pendingUnloads.remove(entry.getKey());
                            mapping.remove(entry.getKey(), manager);
                            manager.close();
                        }
                    } catch (StorageException e) {
                        failingSaves.add(manager);
                        log.log(Level.WARNING, Messages.text("region.storage.autosave.world-failed", "Failed to save the region data for '%1%' during a periodical save", name), e);
                    } catch (Exception e) {
                        failingSaves.add(manager);
                        log.log(Level.WARNING, Messages.text("region.storage.autosave.error", "An expected error occurred during a periodical save"), e);
                    }
                }
            }
        }
    }

    /**
     * A task to re-try loading region data that has not yet been
     * successfully loaded.
     */
    private class BackgroundLoader extends TimerTask {
        @Override
        public void run() {
            synchronized (lock) {
                if (!failingLoads.isEmpty()) {
                    log.info(Messages.text("region.storage.retry.load-progress", "Attempting to load region data that has previously failed to load..."));

                    Iterator<Normal> it = failingLoads.iterator();
                    while (it.hasNext()) {
                        Normal normal = it.next();
                        try {
                            RegionManager manager = createAndLoad(normal.toString());
                            mapping.put(normal, manager);
                            it.remove();
                            log.info(Messages.text("region.storage.retry.load-success", "Successfully loaded region data for '%1%'", normal.toString()));
                        } catch (StorageException e) {
                            log.log(Level.WARNING, Messages.text("region.storage.retry.load-still-failing", "Region data is still failing to load, at least for the world named '%1%'", normal.toString()), e);
                        }
                    }
                }
            }
        }
    }

}

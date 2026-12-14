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

package com.sk89q.worldguard.protection.managers.migration;

import com.google.common.base.Preconditions;
import com.sk89q.worldguard.bukkit.lang.Messages;
import com.sk89q.worldguard.protection.flags.registry.FlagRegistry;
import com.sk89q.worldguard.protection.managers.storage.RegionDatabase;
import com.sk89q.worldguard.protection.managers.storage.RegionDriver;
import com.sk89q.worldguard.protection.managers.storage.StorageException;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;

import java.util.Set;
import java.util.logging.Logger;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * Handles migration from one region store driver to another.
 */
public class DriverMigration extends AbstractMigration {

    private static final Logger log = Logger.getLogger(DriverMigration.class.getCanonicalName());
    private final RegionDriver target;
    private final FlagRegistry flagRegistry;

    /**
     * Create a new instance.
     *
     * @param driver the source storage driver
     * @param target the target storage driver
     * @param flagRegistry the flag registry
     */
    public DriverMigration(RegionDriver driver, RegionDriver target, FlagRegistry flagRegistry) {
        super(driver);
        checkNotNull(target);
        Preconditions.checkNotNull(flagRegistry, "flagRegistry");
        this.target = target;
        this.flagRegistry = flagRegistry;
    }

    @Override
    protected void migrate(RegionDatabase store) throws MigrationException {
        Set<ProtectedRegion> regions;

        log.info(Messages.text("region.migration.driver.load-progress", "Loading the regions for '%1%' with the old driver...", store.getName()));

        try {
            regions = store.loadAll(flagRegistry);
        } catch (StorageException e) {
            throw new MigrationException(Messages.text("region.migration.load-source-failed", "Failed to load region data for the world '%1%'", store.getName()), e);
        }

        write(store.getName(), regions);
    }

    private void write(String name, Set<ProtectedRegion> regions) throws MigrationException {
        log.info(Messages.text("region.migration.driver.save-progress", "Saving the data for '%1%' with the new driver...", name));

        RegionDatabase store = target.get(name);

        try {
            store.saveAll(regions);
        } catch (StorageException e) {
            throw new MigrationException(Messages.text("region.migration.driver.save-failed", "Failed to save region data for '%1%' to the new driver", store.getName()), e);
        }
    }

    @Override
    protected void postMigration() {
    }

}

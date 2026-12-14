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

import com.sk89q.worldguard.bukkit.RegionContainer;
import com.sk89q.worldguard.bukkit.lang.Messages;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.managers.storage.StorageException;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.concurrent.Callable;

import static com.google.common.base.Preconditions.checkNotNull;

public class RegionManagerSaver implements Callable<Collection<RegionManager>> {

    private final Collection<RegionManager> managers;
    @Nullable
    private final RegionContainer container;

    public RegionManagerSaver(Collection<RegionManager> managers) {
        this(null, managers);
    }

    public RegionManagerSaver(RegionManager... manager) {
        this(Arrays.asList(manager));
    }

    public RegionManagerSaver(@Nullable RegionContainer container, Collection<RegionManager> managers) {
        this.container = container;
        this.managers = new ArrayList<RegionManager>(checkNotNull(managers));
    }

    @Override
    public Collection<RegionManager> call() throws StorageException {
        if (container != null) {
            Set<RegionManager> current = Collections.newSetFromMap(new IdentityHashMap<RegionManager, Boolean>());
            current.addAll(container.getLoaded());
            for (RegionManager manager : managers) {
                if (!current.contains(manager)) {
                    throw new StorageException(Messages.text("region.save.data-changed", "Region data for '%1%' changed while the save was queued. Try again.", manager.getName()));
                }
            }
        }
        for (RegionManager manager : managers) {
            manager.save();
        }

        return managers;
    }

}

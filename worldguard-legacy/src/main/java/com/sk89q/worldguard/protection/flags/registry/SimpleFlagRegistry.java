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

package com.sk89q.worldguard.protection.flags.registry;

import com.google.common.collect.Iterators;
import com.google.common.collect.Maps;
import com.sk89q.worldguard.protection.flags.Flag;
import com.sk89q.worldguard.protection.flags.RegionGroupFlag;

import com.sk89q.worldguard.bukkit.lang.Messages;
import javax.annotation.Nullable;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentMap;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.google.common.base.Preconditions.checkNotNull;

public class SimpleFlagRegistry implements FlagRegistry {

    private static final Logger log = Logger.getLogger(SimpleFlagRegistry.class.getCanonicalName());

    private final Object lock = new Object();
    private final ConcurrentMap<String, Flag<?>> flags = Maps.newConcurrentMap();
    private boolean initialized;

    public boolean isInitialized() {
        return initialized;
    }

    public void setInitialized(boolean initialized) {
        this.initialized = initialized;
    }

    @Override
    public void register(Flag<?> flag) throws FlagConflictException {
        synchronized (lock) {
            if (initialized) {
                throw new IllegalStateException(Messages.text("flag-error.registry-closed", "New flags cannot be registered at this time"));
            }

            forceRegister(flag);
        }
    }

    @Override
    public void registerAll(Collection<Flag<?>> flags) {
        synchronized (lock) {
            for (Flag<?> flag : flags) {
                try {
                    register(flag);
                } catch (FlagConflictException e) {
                    log.log(Level.WARNING, e.getMessage());
                }
            }
        }
    }

    private Flag<?> forceRegister(Flag<?> flag) throws FlagConflictException {
        checkNotNull(flag, "flag");
        checkNotNull(flag.getName(), "flag.getName()");

        synchronized (lock) {
            String name = flag.getName().toLowerCase(Locale.ROOT);
            if (flags.containsKey(name)) {
                throw new FlagConflictException(Messages.text("flag-error.registry-conflict", "A flag already exists by the name %1%", name));
            }

            flags.put(name, flag);
        }

        return flag;
    }

    @Override
    @Nullable
    public Flag<?> get(String name) {
        checkNotNull(name, "name");
        return flags.get(name.toLowerCase(Locale.ROOT));
    }

    private Flag<?> getOrCreate(String name) {
        Flag<?> flag = get(name);

        if (flag != null) {
            return flag;
        }

        synchronized (lock) {
            flag = get(name); // Load again because the previous load was not synchronized
            return flag != null ? flag : forceRegister(new UnknownFlag(name));
        }
    }

    @Override
    public Map<Flag<?>, Object> unmarshal(Map<String, Object> rawValues, boolean createUnknown) {
        checkNotNull(rawValues, "rawValues");

        ConcurrentMap<Flag<?>, Object> values = Maps.newConcurrentMap();
        Map<String, Object> regionFlags = new HashMap<String, Object>();

        for (Entry<String, Object> entry : rawValues.entrySet()) {
            if (entry.getKey().toLowerCase(Locale.ROOT).endsWith("-group")) {
                regionFlags.put(entry.getKey(), entry.getValue());
                continue;
            }
            Flag<?> flag = createUnknown ? getOrCreate(entry.getKey()) : get(entry.getKey());

            if (flag != null) {
                unmarshalValue(values, flag, entry.getValue(), createUnknown);
            }
        }
        for (Entry<String, Object> entry : regionFlags.entrySet()) {
            String name = entry.getKey();
            String parentName = name.substring(0, name.length() - "-group".length());
            Flag<?> parent = get(parentName);
            if (parent == null || parent instanceof UnknownFlag) {
                Flag<?> unknown = createUnknown ? getOrCreate(name) : get(name);
                if (unknown instanceof UnknownFlag && entry.getValue() != null) {
                    values.put(unknown, entry.getValue());
                }
                continue;
            }

            try {
                RegionGroupFlag group = parent.getRegionGroupFlag();
                if (group == null) {
                    log.warning(Messages.text("flag-error.unsupported-group", "Preserving unsupported region group for '%1%'", parent.getName()));
                    preserveRawValue(values, name, entry.getValue(), createUnknown);
                } else {
                    unmarshalValue(values, group, entry.getValue(), createUnknown);
                }
            } catch (LinkageError e) {
                log.log(Level.WARNING, Messages.text("flag-error.missing-dependency", "Failed to load flag '%1%' due to a missing or incompatible dependency", name), e);
                preserveRawValue(values, name, entry.getValue(), createUnknown);
            }
        }

        return values;
    }

    private void unmarshalValue(Map<Flag<?>, Object> values, Flag<?> flag, Object rawValue,
                                boolean createUnknown) {
        try {
            Object unmarshalled = flag.unmarshal(rawValue);
            if (unmarshalled != null) {
                values.put(flag, unmarshalled);
            } else {
                log.warning(Messages.text("flag-error.parse", "Failed to parse flag '%1%' with value '%2%'", flag.getName(), rawValue));
                preserveRawValue(values, flag.getName(), rawValue, createUnknown);
            }
        } catch (LinkageError e) {
            log.log(Level.WARNING, Messages.text("flag-error.missing-dependency", "Failed to load flag '%1%' due to a missing or incompatible dependency", flag.getName()), e);
            preserveRawValue(values, flag.getName(), rawValue, createUnknown);
        } catch (Exception e) {
            log.log(Level.WARNING, Messages.text("flag-error.unmarshal", "Failed to unmarshal flag value for %1%", flag), e);
            preserveRawValue(values, flag.getName(), rawValue, createUnknown);
        }
    }

    private void preserveRawValue(Map<Flag<?>, Object> values, String name, Object rawValue,
                                  boolean createUnknown) {
        if (createUnknown && rawValue != null) {
            // Keep the stored value without replacing the actual flag in the registry.
            values.put(new UnknownFlag(name), rawValue);
        }
    }

    @Override
    public int size() {
        return flags.size();
    }

    @Override
    public Iterator<Flag<?>> iterator() {
        return Iterators.unmodifiableIterator(flags.values().iterator());
    }
}

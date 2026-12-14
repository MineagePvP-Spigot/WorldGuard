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

package com.sk89q.worldguard.protection.flags;

import com.google.common.collect.Maps;

import com.sk89q.worldguard.bukkit.lang.Messages;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.google.common.base.Preconditions.checkNotNull;

public final class Flags {

    private static final Logger log = Logger.getLogger(Flags.class.getCanonicalName());

    private Flags() {
    }

    /**
     * Marshal a value of flag values into a map of raw values.
     *
     * @param values The unmarshalled flag values map
     * @return The raw values map
     */
    public static Map<String, Object> marshal(Map<Flag<?>, Object> values) {
        checkNotNull(values, "values");

        Map<String, Object> rawValues = Maps.newHashMap();
        for (Entry<Flag<?>, Object> entry : values.entrySet()) {
            try {
                rawValues.put(entry.getKey().getName(), marshal(entry.getKey(), entry.getValue()));
            } catch (Exception e) {
                log.log(Level.WARNING, Messages.text("flag-error.marshal", "Failed to marshal flag value for %1%; value is %2%", entry.getKey(), entry.getValue()), e);
            }
        }

        return rawValues;
    }

    /**
     * Serialize the complete map before committing region data to storage.
     *
     * @param values the flag values
     * @return the serialized values
     * @throws SerializationException if any value cannot be encoded
     */
    public static Map<String, Object> marshalForStorage(Map<Flag<?>, Object> values) {
        checkNotNull(values, "values");
        Map<String, Object> rawValues = Maps.newHashMap();
        Set<String> names = new HashSet<String>();
        for (Entry<Flag<?>, Object> entry : values.entrySet()) {
            String name = entry.getKey().getName();
            try {
                if (!names.add(name.toLowerCase(Locale.ROOT))) {
                    throw new IllegalArgumentException(Messages.text("flag-error.duplicate-name", "Duplicate flag name '%1%'", name));
                }
                Object value = marshal(entry.getKey(), entry.getValue());
                if (value == null) {
                    throw new IllegalArgumentException(Messages.text("flag-error.no-serialized-value", "The flag produced no serialized value"));
                }
                rawValues.put(name, value);
            } catch (Exception | LinkageError e) {
                throw new SerializationException(name, e);
            }
        }
        return rawValues;
    }

    public static final class SerializationException extends IllegalStateException {
        private SerializationException(String flag, Throwable cause) {
            super(Messages.text("flag-error.serialize", "Could not serialize flag '%1%'", flag), cause);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> Object marshal(Flag<T> flag, Object value) {
        return flag.marshal((T) value);
    }

}

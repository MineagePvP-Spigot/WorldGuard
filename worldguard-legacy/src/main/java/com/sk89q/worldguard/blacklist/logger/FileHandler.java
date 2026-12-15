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

package com.sk89q.worldguard.blacklist.logger;

import com.sk89q.worldedit.Vector;
import com.sk89q.worldguard.blacklist.event.BlacklistEvent;
import com.sk89q.worldguard.blacklist.target.Target;
import com.sk89q.worldguard.bukkit.lang.Messages;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.Iterator;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class FileHandler implements LoggerHandler {

    private static final Pattern pattern = Pattern.compile("%.");
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT);

    private int cacheSize = 10;
    private String pathPattern;
    private String worldName;
    private final Map<String, LogFileWriter> writers = new LinkedHashMap<String, LogFileWriter>(16, 0.75f, true);
    
    private final Logger logger;

    /**
     * Construct the object.
     *
     * @param pathPattern The pattern for the log file path
     * @param worldName The name of the world
     * @param logger The logger used to log errors
     */
    public FileHandler(String pathPattern, String worldName, Logger logger) {
        this.pathPattern = pathPattern;
        this.worldName = worldName;
        this.logger = logger;
    }

    /**
     * Construct the object.
     *
     * @param pathPattern The pattern for logfile paths
     * @param cacheSize The size of the file cache
     * @param worldName The name of the associated world
     * @param logger The logger to log errors with
     */
    public FileHandler(String pathPattern, int cacheSize, String worldName, Logger logger) {
        if (cacheSize < 1) {
            throw new IllegalArgumentException(Messages.text("blacklist.logs.invalid-file-cache-size", "Cache size cannot be less than 1"));
        }
        this.pathPattern = pathPattern;
        this.cacheSize = cacheSize;
        this.worldName = worldName;
        this.logger = logger;
    }

    /**
     * Build the path.
     *
     * @param playerName The name of the player
     * @return The path for the logfile
     */
    private String buildPath(String playerName) {
        GregorianCalendar calendar = new GregorianCalendar();

        Matcher m = pattern.matcher(pathPattern);
        StringBuffer buffer = new StringBuffer();

        // Pattern replacements
        while (m.find()) {
            String group = m.group();
            String rep = "?";

            if (group.equals("%%")) {
                rep = "%";
            } else if (group.equals("%u")) {
                rep = playerName.toLowerCase(Locale.ROOT).replaceAll("[^A-Za-z0-9_]", "_");
                if (rep.length() > 32) { // Actual max length is 16
                    rep = rep.substring(0, 32);
                }

            } else if (group.equals("%w")) {
                rep = worldName.toLowerCase(Locale.ROOT).replaceAll("[^A-Za-z0-9_]", "_");
                if (rep.length() > 32) { // Actual max length is 16
                    rep = rep.substring(0, 32);
                }

            // Date and time
            } else if (group.equals("%Y")) {
                rep = String.valueOf(calendar.get(Calendar.YEAR));
            } else if (group.equals("%m")) {
                rep = String.format(Locale.ROOT, "%02d", calendar.get(Calendar.MONTH) + 1);
            } else if (group.equals("%d")) {
                rep = String.format(Locale.ROOT, "%02d", calendar.get(Calendar.DAY_OF_MONTH));
            } else if (group.equals("%W")) {
                rep = String.format(Locale.ROOT, "%02d", calendar.get(Calendar.WEEK_OF_YEAR));
            } else if (group.equals("%H")) {
                rep = String.format(Locale.ROOT, "%02d", calendar.get(Calendar.HOUR_OF_DAY));
            } else if (group.equals("%h")) {
                rep = String.format(Locale.ROOT, "%02d", (calendar.get(Calendar.HOUR) + 11) % 12 + 1);
            } else if (group.equals("%i")) {
                rep = String.format(Locale.ROOT, "%02d", calendar.get(Calendar.MINUTE));
            } else if (group.equals("%s")) {
                rep = String.format(Locale.ROOT, "%02d", calendar.get(Calendar.SECOND));
            }

            m.appendReplacement(buffer, rep);
        }

        m.appendTail(buffer);

        return buffer.toString();
    }

    /**
     * Log a message.
     *
     * @param causeName The player or other cause to log
     * @param message The message to log
     * @param comment The comment associated with the logged event
     */
    private synchronized void log(String causeName, String message, String comment) {
        String path = buildPath(causeName);
        try {
            String date = dateFormat.format(new Date());
            String line = comment == null
                    ? Messages.text("blacklist.logs.file-entry", "[%1%] %2%: %3%", date, causeName, message)
                    : Messages.text("blacklist.logs.file-entry-with-comment", "[%1%] %2%: %3% (%4%)", date, causeName, message, comment);
            line += "\r\n";

            LogFileWriter writer = writers.get(path);

            // Writer already exists!
            if (writer != null) {
                try {
                    BufferedWriter out = writer.getWriter();
                    out.write(line);
                    out.flush();
                    writer.updateLastUse();
                    return;
                } catch (IOException e) {
                    writers.remove(path);
                    closeWriter(writer);
                }
            }

            // Make parent directory
            File file = new File(path);
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }

            BufferedWriter out = new BufferedWriter(new FileWriter(file, true));
            writer = new LogFileWriter(path, out);
            try {
                out.write(line);
                out.flush();
            } catch (IOException e) {
                closeWriter(writer);
                throw e;
            }
            writers.put(path, writer);
            if (writers.size() > cacheSize) {
                Iterator<LogFileWriter> entries = writers.values().iterator();
                closeWriter(entries.next());
                entries.remove();
            }
        } catch (IOException e) {
            logger.log(Level.WARNING, Messages.text("blacklist.logs.file-write-error", "Failed to log blacklist event to '%1%': %2%", path, e.getMessage()));
        }
    }

    /**
     * Gets the coordinates in text form for the log.
     *
     * @param pos The position to get coordinates for
     * @return The position's coordinates in human-readable form
     */
    private String getCoordinates(Vector pos) {
        return Messages.text("blacklist.logs.coordinates", "@%1%,%2%,%3%", pos.getBlockX(), pos.getBlockY(), pos.getBlockZ());
    }

    private void logEvent(BlacklistEvent event, String text, Target target, Vector pos, String comment) {
        log(event.getCauseName(), Messages.text("blacklist.logs.file-action", "Tried to %1% %2% %3%",
                text, target.getFriendlyName(), getCoordinates(pos)), comment);
    }

    @Override
    public void logEvent(BlacklistEvent event, String comment) {
        logEvent(event, event.getDescription(), event.getTarget(), event.getPosition(), comment);
    }

    private static void closeWriter(LogFileWriter writer) {
        try {
            writer.getWriter().close();
        } catch (IOException ignored) {
        }
    }

    @Override
    public synchronized void close() {
        for (LogFileWriter writer : writers.values()) {
            closeWriter(writer);
        }
        writers.clear();
    }
}

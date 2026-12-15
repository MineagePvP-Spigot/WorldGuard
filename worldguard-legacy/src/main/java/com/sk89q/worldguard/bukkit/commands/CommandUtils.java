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

package com.sk89q.worldguard.bukkit.commands;

import com.google.common.base.Function;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.bukkit.lang.Messages;
import com.sk89q.worldguard.util.paste.EngineHubPaste;
import org.bukkit.ChatColor;
import org.bukkit.command.BlockCommandSender;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.IllegalPluginAccessException;

import javax.annotation.Nullable;
import java.net.URL;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * Command-related utility methods.
 */
public final class CommandUtils {

    private static final Logger log = Logger.getLogger(CommandUtils.class.getCanonicalName());
    private static final Pattern USAGE_SEPARATOR = Pattern.compile("[ \\t]*(?:[,|]|:(?=[ \\t]))[ \\t]*");
    private static final Pattern BRACKETED_USAGE_ARGUMENT = Pattern.compile("\\[<([^<>\\[\\]\\r\\n]+)>");

    private CommandUtils() {
    }

    /** Formats the displayed command syntax, including older templates. */
    public static String formatUsage(String usage) {
        String compact = USAGE_SEPARATOR.matcher(usage).replaceAll(",");
        return BRACKETED_USAGE_ARGUMENT.matcher(compact).replaceAll("[$1")
                .replace('[', '<').replace(']', '>');
    }

    public static void sendIncorrectUsage(CommandSender sender, String usage) {
        if (!usage.trim().isEmpty()) {
            String message = Messages.text("IncorrectUsage", "&cUSAGE: %usage%").replace("%usage%", formatUsage(usage));
            if (!message.isEmpty()) {
                sender.sendMessage(message);
            }
        }
    }

    /**
     * Replace color macros in a string.
     *
     * @param str the string
     * @return the new string
     */
    public static String replaceColorMacros(String str) {
        StringBuilder result = null;
        int copied = 0;
        for (int i = 0; i + 1 < str.length(); i++) {
            char marker = str.charAt(i);
            if (marker != '&' && marker != '`') {
                continue;
            }
            char code = str.charAt(i + 1);
            ChatColor color = marker == '`' ? legacyColor(code)
                    : code == 'x' ? ChatColor.RESET : ChatColor.getByChar(code);
            if (color == null) {
                continue;
            }
            if (result == null) {
                result = new StringBuilder(str.length());
            }
            result.append(str, copied, i).append(color);
            copied = i + 2;
            i++;
        }
        return result == null ? str : result.append(str, copied, str.length()).toString();
    }

    private static ChatColor legacyColor(char code) {
        switch (code) {
            case 'r': return ChatColor.RED;
            case 'R': return ChatColor.DARK_RED;
            case 'y': return ChatColor.YELLOW;
            case 'Y': return ChatColor.GOLD;
            case 'g': return ChatColor.GREEN;
            case 'G': return ChatColor.DARK_GREEN;
            case 'c': return ChatColor.AQUA;
            case 'C': return ChatColor.DARK_AQUA;
            case 'b': return ChatColor.BLUE;
            case 'B': return ChatColor.DARK_BLUE;
            case 'p': return ChatColor.LIGHT_PURPLE;
            case 'P': return ChatColor.DARK_PURPLE;
            case '0': return ChatColor.BLACK;
            case '1': return ChatColor.DARK_GRAY;
            case '2': return ChatColor.GRAY;
            case 'w': return ChatColor.WHITE;
            case 'k': return ChatColor.MAGIC;
            case 'l': return ChatColor.BOLD;
            case 'm': return ChatColor.STRIKETHROUGH;
            case 'n': return ChatColor.UNDERLINE;
            case 'o': return ChatColor.ITALIC;
            case 'x': return ChatColor.RESET;
            default: return null;
        }
    }

    /**
     * Get the name of the given owner object.
     *
     * @param owner the owner object
     * @return a name
     */
    public static String getOwnerName(@Nullable Object owner) {
        if (owner == null) {
            return Messages.text("command.running.unknown-owner", "?");
        } else if (owner instanceof Player) {
            return ((Player) owner).getName();
        } else if (owner instanceof ConsoleCommandSender) {
            return Messages.text("command.running.console-owner", "*CONSOLE*");
        } else if (owner instanceof BlockCommandSender) {
            return ((BlockCommandSender) owner).getBlock().getLocation().toString();
        } else {
            return Messages.text("command.running.unknown-owner", "?");
        }
    }

    /**
     * Return a function that accepts a string to send a message to the
     * given sender.
     *
     * @param sender the sender
     * @return a function
     */
    public static Function<String, ?> messageFunction(final CommandSender sender) {
        return messageFunction(sender, true);
    }

    public static Function<String, ?> messageFunction(final CommandSender sender, final boolean applyPrefix) {
        return new Function<String, Object>() {
            @Override
            public Object apply(@Nullable String s) {
                sender.sendMessage(applyPrefix ? Messages.prefixed(s) : s);
                return null;
            }
        };
    }

    /**
     * Submit data to a pastebin service and inform the sender of
     * success or failure.
     *
     * @param plugin The plugin
     * @param sender The sender
     * @param content The content
     * @param successMessage The message, formatted with {@link String#format(String, Object...)} on success
     */
    public static void pastebin(WorldGuardPlugin plugin, final CommandSender sender, String content, final String successMessage) {
        pastebin(plugin, sender, content, new Function<URL, String>() {
            @Override
            public String apply(URL url) {
                return ChatColor.YELLOW + String.format(successMessage, url);
            }
        });
    }

    public static void pastebin(WorldGuardPlugin plugin, CommandSender sender, String content, final String key, final String defaultMessage) {
        pastebin(plugin, sender, content, new Function<URL, String>() {
            @Override
            public String apply(URL url) {
                return Messages.text(key, defaultMessage, url);
            }
        });
    }

    /** Return asynchronous command feedback to Bukkit without blocking the worker during shutdown. */
    static void sendOnServer(WorldGuardPlugin plugin, CommandSender sender, String message) {
        if (plugin.isStopping() || !plugin.isEnabled()) {
            return;
        }
        try {
            plugin.getServer().getScheduler().runTask(plugin, new MessageTimerTask(sender, message));
        } catch (IllegalPluginAccessException e) {
            // The plugin can be disabled between the guard above and the scheduler call.
            if (!plugin.isStopping() && plugin.isEnabled()) {
                throw e;
            }
        }
    }

    private static void pastebin(final WorldGuardPlugin plugin, final CommandSender sender, String content, final Function<URL, String> response) {
        ListenableFuture<URL> future = new EngineHubPaste().paste(content);

        AsyncCommandHelper.wrap(future, plugin, sender)
                .registerWithSupervisor(Messages.text("command.pastebin.task", "Submitting content to a pastebin service..."))
                .sendMessageAfterDelay(Messages.text("command.pastebin.wait", "(Please wait... sending output to pastebin...)"));

        Futures.addCallback(future, new FutureCallback<URL>() {
            @Override
            public void onSuccess(URL url) {
                sendOnServer(plugin, sender, response.apply(url));
            }

            @Override
            public void onFailure(Throwable throwable) {
                log.log(Level.WARNING, Messages.text("command.pastebin.log-failed", "Failed to submit pastebin"), throwable);
                sendOnServer(plugin, sender, Messages.text("command.pastebin.failed", "&cFailed to submit to a pastebin. Please see console for the error."));
            }
        });
    }

}

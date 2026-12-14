/*
 * WorldGuard, a suite of tools for Minecraft
 * Copyright (C) sk89q <http://www.sk89q.com>
 * Copyright (C) WorldGuard team and contributors
 *
 * This program is free software: you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.sk89q.worldguard.bukkit.commands;

import com.sk89q.bukkit.util.CommandInspector;
import com.sk89q.bukkit.util.DynamicPluginCommand;
import com.sk89q.bukkit.util.DynamicPluginCommandHelpTopic;
import com.sk89q.minecraft.util.commands.CommandsManager;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.bukkit.lang.Messages;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.help.HelpMap;
import org.bukkit.help.HelpTopic;

import java.lang.reflect.Method;
import java.util.Map;

/** Connects the legacy WorldEdit command map to Bukkit's tab-completion hook. */
public final class WorldGuardCommandManager extends CommandsManager<CommandSender> implements CommandInspector {

    private final WorldGuardPlugin plugin;

    public WorldGuardCommandManager(WorldGuardPlugin plugin) {
        this.plugin = plugin;
    }

    public static void registerHelpTopics(HelpMap helpMap) {
        helpMap.registerHelpTopicFactory(DynamicPluginCommand.class, new DynamicPluginCommandHelpTopic.Factory() {
            @Override
            public HelpTopic createTopic(DynamicPluginCommand command) {
                Object manager = command.getRegisteredWith();
                return manager instanceof WorldGuardCommandManager
                        ? new LocalizedHelpTopic(command, (WorldGuardCommandManager) manager)
                        : super.createTopic(command);
            }
        });
    }

    @Override
    public boolean hasPermission(CommandSender sender, String permission) {
        return plugin.hasPermission(sender, permission);
    }

    @Override
    public boolean testPermission(CommandSender sender, Command command) {
        String[] permissions = ((DynamicPluginCommand) command).getPermissions();
        if (permissions == null || permissions.length == 0) {
            return true;
        }
        for (String permission : permissions) {
            if (hasPermission(sender, permission)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String getShortText(Command command) {
        return Messages.text("help." + command.getName() + ".description", command.getDescription());
    }

    @Override
    public String getFullText(Command command) {
        String name = command.getName();
        Map<String, Method> roots = commands.get(null);
        Method method = roots != null ? roots.get(name) : null;
        if (method != null) {
            com.sk89q.minecraft.util.commands.Command annotation =
                    method.getAnnotation(com.sk89q.minecraft.util.commands.Command.class);
            String details = annotation.help().isEmpty() ? getShortText(command) : annotation.help();
            return formatHelpUsage(Messages.usage("help-format", "command.help.full-entry", "/%1% %2%\n\n%3%",
                    name, getArguments(annotation), details));
        }
        String help = getHelpMessages().get(name.replace("/", ""));
        if (help != null) {
            return formatHelpUsage(help);
        }
        String usage = Messages.usage(name, "help." + name + ".arguments", command.getUsage());
        return formatHelpUsage(Messages.usage("compact-help-format", "command.help.entry", "/%1% %2%\n%3%",
                name, CommandUtils.formatUsage(usage), getShortText(command)));
    }

    private String formatHelpUsage(String help) {
        int lineEnd = help.indexOf('\n');
        if (lineEnd < 0) {
            return CommandUtils.formatUsage(help);
        }
        return CommandUtils.formatUsage(help.substring(0, lineEnd)) + help.substring(lineEnd);
    }

    @Override
    protected CharSequence getArguments(com.sk89q.minecraft.util.commands.Command command) {
        String stock = super.getArguments(command).toString();
        String usage = command.usage();
        int flagsEnd = stock.length() - usage.length();
        String name = command.aliases()[0];
        String arguments = Messages.usage(name, "help." + name + ".arguments", usage);
        return CommandUtils.formatUsage(stock.substring(0, flagsEnd) + arguments);
    }

    /** Adapts the legacy command parser's own errors to the WorldGuard language file. */
    public String localizeCommandError(String message) {
        if (message == null) {
            return null;
        }
        switch (message) {
            case "Too few arguments.":
                return Messages.text("command.syntax.too-few-arguments", "Too few arguments.");
            case "Too many arguments.":
                return Messages.text("command.syntax.too-many-arguments", "Too many arguments.");
            default:
                break;
        }
        String unknownCommand = "Unknown command: ";
        if (message.startsWith(unknownCommand)) {
            return Messages.text("command.syntax.unknown-command", "Unknown command: %1%", message.substring(unknownCommand.length()));
        }
        String unknownFlag = "Unknown flag: ";
        if (message.startsWith(unknownFlag)) {
            return Messages.text("command.syntax.unknown-flag", "Unknown flag: %1%", message.substring(unknownFlag.length()));
        }
        String repeatedFlag = "Value flag '";
        String repeatedSuffix = "' already given";
        if (message.startsWith(repeatedFlag) && message.endsWith(repeatedSuffix)) {
            String flag = message.substring(repeatedFlag.length(), message.length() - repeatedSuffix.length());
            return Messages.text("command.syntax.repeated-flag", "Value flag '%1%' already given", flag);
        }
        String missingFlagValue = "No value specified for the '-";
        String missingSuffix = "' flag.";
        if (message.startsWith(missingFlagValue) && message.endsWith(missingSuffix)) {
            String flag = message.substring(missingFlagValue.length(), message.length() - missingSuffix.length());
            return Messages.text("command.syntax.missing-flag-value", "No value specified for the '-%1%' flag.", flag);
        }
        return message;
    }

    /** Resolve messages when read so Bukkit's cached topics follow /wg reload. */
    private static final class LocalizedHelpTopic extends DynamicPluginCommandHelpTopic {
        private final DynamicPluginCommand command;
        private final WorldGuardCommandManager manager;
        private String shortAmendment;
        private String fullAmendment;

        LocalizedHelpTopic(DynamicPluginCommand command, WorldGuardCommandManager manager) {
            super(command);
            this.command = command;
            this.manager = manager;
        }

        @Override
        public String getShortText() {
            String message = manager.getShortText(command);
            return shortAmendment != null ? shortAmendment.replace("<text>", message) : message;
        }

        @Override
        public String getFullText(CommandSender sender) {
            String message = manager.getFullText(command);
            return fullAmendment != null ? fullAmendment.replace("<text>", message) : message;
        }

        @Override
        public void amendTopic(String shortText, String fullText) {
            if (shortText != null) {
                shortAmendment = shortText;
            }
            if (fullText != null) {
                fullAmendment = fullText;
            }
        }
    }
}

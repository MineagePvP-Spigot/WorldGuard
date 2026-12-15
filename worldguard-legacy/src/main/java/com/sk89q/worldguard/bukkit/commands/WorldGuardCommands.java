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

import com.google.common.base.Predicate;
import com.google.common.base.Predicates;
import com.google.common.io.Files;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.MoreExecutors;
import com.sk89q.minecraft.util.commands.*;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.bukkit.lang.Messages;
import com.sk89q.worldguard.bukkit.permission.RegionPermissionModel;
import com.sk89q.worldguard.bukkit.util.logging.LoggerToChatHandler;
import com.sk89q.worldguard.bukkit.util.report.*;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.util.profiler.SamplerBuilder;
import com.sk89q.worldguard.util.profiler.SamplerBuilder.Sampler;
import com.sk89q.worldguard.util.profiler.ThreadIdFilter;
import com.sk89q.worldguard.util.profiler.ThreadNameFilter;
import com.sk89q.worldguard.util.report.ReportList;
import com.sk89q.worldguard.util.report.DataReport;
import com.sk89q.worldguard.util.report.SystemInfoReport;
import com.sk89q.worldguard.util.task.Task;
import com.sk89q.worldguard.util.task.TaskStateComparator;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import javax.annotation.Nullable;
import java.io.File;
import java.io.IOException;
import java.lang.management.ThreadInfo;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

public class WorldGuardCommands {

    private static final Logger log = Logger.getLogger(WorldGuardCommands.class.getCanonicalName());

    private final WorldGuardPlugin plugin;
    @Nullable
    private Sampler activeSampler;

    public WorldGuardCommands(WorldGuardPlugin plugin) {
        this.plugin = plugin;
    }

    @Command(aliases = {"version"}, desc = "Get the WorldGuard version", max = 0)
    public void version(CommandContext args, CommandSender sender) throws CommandException {
        sender.sendMessage(Messages.prefixed(Messages.text("command.version.plugin-version", "&eWorldGuard %1%", plugin.getDescription().getVersion())));
        sender.sendMessage(Messages.prefixed(Messages.text("command.version.website", "&ehttp://www.sk89q.com")));
    }

    @Command(aliases = {"reload"}, desc = "Reload WorldGuard configuration", max = 0)
    @CommandPermissions({"worldguard.reload"})
    public void reload(CommandContext args, CommandSender sender) throws CommandException {
        // TODO: This is subject to a race condition, but at least other commands are not being processed concurrently
        List<Task<?>> tasks = plugin.getSupervisor().getTasks();
        if (!tasks.isEmpty()) {
            throw new CommandException(Messages.text("command.reload.pending-tasks",
                    "There are currently pending tasks. Use /wg running to monitor these tasks first."));
        }
        
        LoggerToChatHandler handler = null;
        Logger minecraftLogger = null;
        
        if (sender instanceof Player) {
            handler = new LoggerToChatHandler(sender);
            handler.setLevel(Level.ALL);
            minecraftLogger = Logger.getLogger("com.sk89q.worldguard");
            minecraftLogger.addHandler(handler);
        }

        try {
            plugin.getGlobalStateManager().reload();
            sender.sendMessage(Messages.prefixed(Messages.text("command.reload.success", "WorldGuard configuration reloaded.")));
        } catch (Exception e) {
            log.log(Level.WARNING, Messages.text("command.reload.log-failed", "WorldGuard reload failed"), e);
            sender.sendMessage(Messages.prefixed(Messages.text("command.reload.failure", "Error while reloading: %1%", e.getMessage())));
        } finally {
            if (minecraftLogger != null) {
                minecraftLogger.removeHandler(handler);
            }
        }
    }
    
    @Command(aliases = {"report"}, desc = "Writes a report on WorldGuard", flags = "p", max = 0)
    @CommandPermissions({"worldguard.report"})
    public void report(CommandContext args, final CommandSender sender) throws CommandException {
        ReportList report = new ReportList(Messages.text("report.heading.report", "Report"));
        report.add(new SystemInfoReport());
        report.add(new ServerReport());
        report.add(new PluginReport());
        report.add(new SchedulerReport());
        report.add(new ServicesReport());
        report.add(new WorldReport());
        report.add(new PerformanceReport());
        report.add(new ConfigReport(plugin));
        if (sender instanceof Player) {
            Player player = (Player) sender;
            RegionManager manager = plugin.getRegionContainer().get(player.getWorld());
            if (manager != null) {
                RegionPermissionModel permissions = new RegionPermissionModel(plugin, sender);
                List<String> names = new ArrayList<String>();
                for (ProtectedRegion region : manager.getApplicableRegions(player.getLocation())) {
                    if (permissions.mayLookup(region)) {
                        names.add(region.getId());
                    }
                }
                Collections.sort(names);
                DataReport location = new DataReport(Messages.text("report.heading.player-regions", "Regions at the reporting player"));
                location.append(Messages.text("report.label.world", "World"), player.getWorld().getName());
                location.append(Messages.text("report.label.regions", "Regions"), names);
                report.add(location);
            }
        }
        String result = report.toString();

        try {
            File dest = new File(plugin.getDataFolder(), "report.txt");
            Files.write(result, dest, Charset.forName("UTF-8"));
            sender.sendMessage(Messages.prefixed(Messages.text("command.report.saved", "&eWorldGuard report written to %1%", dest.getAbsolutePath())));
        } catch (IOException e) {
            throw new CommandException(Messages.text("command.report.write-failed", "Failed to write report: %1%", e.getMessage()));
        }
        
        if (args.hasFlag('p')) {
            plugin.checkPermission(sender, "worldguard.report.pastebin");
            CommandUtils.pastebin(plugin, sender, result, "command.report.link", "&eWorldGuard report: %1%.report");
        }
    }

    @Command(aliases = {"profile"}, usage = "<minutes>",
            desc = "Profile the CPU usage of the server", min = 0, max = 1,
            flags = "t:p")
    @CommandPermissions("worldguard.profile")
    public void profile(final CommandContext args, final CommandSender sender) throws CommandException {
        Predicate<ThreadInfo> threadFilter;
        String threadName = args.getFlag('t');
        final boolean pastebin;

        if (args.hasFlag('p')) {
            plugin.checkPermission(sender, "worldguard.report.pastebin");
            pastebin = true;
        } else {
            pastebin = false;
        }

        if (threadName == null) {
            threadFilter = new ThreadIdFilter(Thread.currentThread().getId());
        } else if (threadName.equals("*")) {
            threadFilter = Predicates.alwaysTrue();
        } else {
            threadFilter = new ThreadNameFilter(threadName);
        }

        int minutes;
        if (args.argsLength() == 0) {
            minutes = 5;
        } else {
            minutes = args.getInteger(0);
            if (minutes < 1) {
                throw new CommandException(Messages.text("command.profile.too-short", "You must run the profile for at least 1 minute."));
            } else if (minutes > 10) {
                throw new CommandException(Messages.text("command.profile.too-long", "You can profile for, at maximum, 10 minutes."));
            }
        }

        final Sampler sampler;

        synchronized (this) {
            if (activeSampler != null) {
                throw new CommandException(Messages.text("command.profile.already-running",
                        "A profile is currently in progress! Please use /wg stopprofile to stop the current profile."));
            }

            SamplerBuilder builder = new SamplerBuilder();
            builder.setThreadFilter(threadFilter);
            builder.setRunTime(minutes, TimeUnit.MINUTES);
            sampler = activeSampler = builder.start();
        }

        AsyncCommandHelper.wrap(sampler.getFuture(), plugin, sender)
                .registerWithSupervisor(Messages.text("command.profile.task", "Running CPU profiler for %1% minute(s)...", minutes))
                .sendMessageAfterDelay(Messages.text("command.profile.wait", "(Please wait... profiling for %1% minute(s)...)", minutes));

        sampler.getFuture().addListener(new Runnable() {
            @Override
            public void run() {
                if (sampler.getFuture().isCancelled()) {
                    sampler.cancel();
                }
                synchronized (WorldGuardCommands.this) {
                    if (activeSampler == sampler) {
                        activeSampler = null;
                    }
                }
            }
        }, MoreExecutors.sameThreadExecutor());

        Futures.addCallback(sampler.getFuture(), new FutureCallback<Sampler>() {
            @Override
            public void onSuccess(Sampler result) {
                String output = result.toString();

                try {
                    File dest = new File(plugin.getDataFolder(), "profile.txt");
                    Files.write(output, dest, Charset.forName("UTF-8"));
                    CommandUtils.sendOnServer(plugin, sender, Messages.text("command.profile.saved", "&eCPU profiling data written to %1%", dest.getAbsolutePath()));
                } catch (IOException e) {
                    CommandUtils.sendOnServer(plugin, sender, Messages.text("command.profile.write-failed", "&cFailed to write CPU profiling data: %1%", e.getMessage()));
                }

                if (pastebin && !plugin.isStopping()) {
                    CommandUtils.pastebin(plugin, sender, output, "command.profile.link", "&eProfile result: %1%.profile");
                }
            }

            @Override
            public void onFailure(Throwable throwable) {
                if (!sampler.getFuture().isCancelled()) {
                    String failure = Messages.text("command.profile.failed", "CPU profiling failed.");
                    CommandUtils.sendOnServer(plugin, sender, Messages.text("command.async.failure-format", "&c%1%: %2%",
                            failure, plugin.convertThrowable(throwable)));
                }
            }
        });
    }

    @Command(aliases = {"stopprofile"}, usage = "",desc = "Stop a running profile", min = 0, max = 0)
    @CommandPermissions("worldguard.profile")
    public void stopProfile(CommandContext args, final CommandSender sender) throws CommandException {
        if (!cancelProfile()) {
            throw new CommandException(Messages.text("command.stopprofile.none-running", "No CPU profile is currently running."));
        }

        sender.sendMessage(Messages.prefixed(Messages.text("command.stopprofile.stopped", "The running CPU profile has been stopped.")));
    }

    synchronized boolean cancelProfile() {
        // Cancelling the timer alone would leave the supervisor waiting on the future.
        Sampler sampler = activeSampler;
        if (sampler == null || !sampler.getFuture().cancel(false)) {
            return false;
        }
        sampler.cancel();
        activeSampler = null;
        return true;
    }

    @Command(aliases = {"flushstates", "clearstates"},
            usage = "<player>", desc = "Flush the state manager", max = 1)
    @CommandPermissions("worldguard.flushstates")
    public void flushStates(CommandContext args, CommandSender sender) throws CommandException {
        if (args.argsLength() == 0) {
            plugin.getSessionManager().resetAllStates();
            sender.sendMessage(Messages.prefixed(Messages.text("command.flushstates.cleared-all", "Cleared all states.")));
        } else {
            Player player = plugin.getServer().getPlayer(args.getString(0));
            if (player == null) {
                throw new CommandException(Messages.text("command.error.no-matching-player", "No players matched query."));
            }
            plugin.getSessionManager().resetState(player);
            sender.sendMessage(Messages.prefixed(Messages.text("command.flushstates.cleared-player", "Cleared states for player \"%1%\".", player.getName())));
        }
    }

    @Command(aliases = {"running", "queue"}, desc = "List running tasks", max = 0)
    @CommandPermissions("worldguard.running")
    public void listRunningTasks(CommandContext args, CommandSender sender) throws CommandException {
        List<Task<?>> tasks = plugin.getSupervisor().getTasks();

        if (!tasks.isEmpty()) {
            Collections.sort(tasks, new TaskStateComparator());
            StringBuilder builder = new StringBuilder();
            builder.append(Messages.text("command.running.heading", "&7═══════════ Running tasks ═══════════"));
            builder.append("\n").append(Messages.text("command.running.note", "&7Note: Some 'running' tasks may be waiting to start."));
            for (Task<?> task : tasks) {
                builder.append("\n");
                builder.append(Messages.text("command.running.task-line", "&9(%1%) &e%2%: &f%3%",
                        getStateName(task.getState()), CommandUtils.getOwnerName(task.getOwner()), task.getName()));
            }
            sender.sendMessage(builder.toString());
        } else {
            sender.sendMessage(Messages.prefixed(Messages.text("command.running.none", "&eThere are currently no running tasks.")));
        }
    }

    private static String getStateName(Task.State state) {
        switch (state) {
            case SCHEDULED:
                return Messages.text("command.running.state-scheduled", "SCHEDULED");
            case CANCELLED:
                return Messages.text("command.running.state-cancelled", "CANCELLED");
            case RUNNING:
                return Messages.text("command.running.state-running", "RUNNING");
            case FAILED:
                return Messages.text("command.running.state-failed", "FAILED");
            case SUCCEEDED:
                return Messages.text("command.running.state-succeeded", "SUCCEEDED");
            default:
                return state.name();
        }
    }

    @Command(aliases = {"debug"}, desc = "Debugging commands")
    @NestedCommand({DebuggingCommands.class})
    public void debug(CommandContext args, CommandSender sender) {}

}

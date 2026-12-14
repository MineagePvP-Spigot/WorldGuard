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

import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.sk89q.minecraft.util.commands.CommandException;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.bukkit.lang.Messages;
import com.sk89q.worldguard.util.task.FutureForwardingTask;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.CommandSender;

import javax.annotation.Nullable;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static com.google.common.base.Preconditions.checkNotNull;

public class AsyncCommandHelper {

    private final ListenableFuture<?> future;
    private final WorldGuardPlugin plugin;
    private final CommandSender sender;
    @Nullable
    private Object[] formatArgs;

    private AsyncCommandHelper(ListenableFuture<?> future, WorldGuardPlugin plugin, CommandSender sender) {
        checkNotNull(future);
        checkNotNull(plugin);
        checkNotNull(sender);

        this.future = future;
        this.plugin = plugin;
        this.sender = sender;
    }

    public AsyncCommandHelper formatUsing(Object... args) {
        this.formatArgs = args;
        return this;
    }

    private String format(String message) {
        if (formatArgs != null && formatArgs.length > 0) {
            return String.format(message, formatArgs);
        } else {
            return message;
        }
    }

    public AsyncCommandHelper registerWithSupervisor(String description) {
        plugin.getSupervisor().monitor(
                FutureForwardingTask.create(
                        future, format(description), sender));
        return this;
    }

    public AsyncCommandHelper sendMessageAfterDelay(String message) {
        FutureProgressListener.addProgressListener(future, sender, format(message));
        return this;
    }

    public AsyncCommandHelper thenRespondWith(String success, String failure) {
        // Send a response message
        Futures.addCallback(
                future,
                new MessageFutureCallback.Builder(plugin, sender)
                        .onSuccess(format(success))
                        .onFailure(format(failure))
                        .build());
        return this;
    }

    public AsyncCommandHelper thenTellErrorsOnly(String failure) {
        // Send a response message
        Futures.addCallback(
                future,
                new MessageFutureCallback.Builder(plugin, sender)
                        .onFailure(format(failure))
                        .build());
        return this;
    }

    public AsyncCommandHelper forRegionDataLoad(World world, boolean silent) {
        checkNotNull(world);

        formatArgs = null;
        String worldName = world.getName();
        String failure = Messages.text("command.region.load-failed", "Failed to load regions '%1%'", worldName);
        registerWithSupervisor(Messages.text("command.region.load-task", "Loading region data for '%1%'", worldName));
        if (silent) {
            thenTellErrorsOnly(failure);
        } else {
            sendMessageAfterDelay(Messages.text("command.region.load-wait", "(Please wait... loading the region data for '%1%')", worldName));
            thenRespondWith(
                    Messages.text("command.region.loaded", "Loaded region data for '%1%'", worldName),
                    failure);
        }

        return this;
    }

    public AsyncCommandHelper forRegionDataSave(World world, boolean silent) {
        checkNotNull(world);

        formatArgs = null;
        String worldName = world.getName();
        String failure = Messages.text("command.region.save-failed", "Failed to save regions '%1%'", worldName);
        registerWithSupervisor(Messages.text("command.region.save-task", "Saving region data for '%1%'", worldName));
        if (silent) {
            thenTellErrorsOnly(failure);
        } else {
            sendMessageAfterDelay(Messages.text("command.region.save-wait", "(Please wait... saving the region data for '%1%')", worldName));
            thenRespondWith(
                    Messages.text("command.region.saved", "Saved region data for '%1%'", worldName),
                    failure);
        }

        return this;
    }

    public static AsyncCommandHelper wrap(ListenableFuture<?> future, WorldGuardPlugin plugin, CommandSender sender) {
        return new AsyncCommandHelper(future, plugin, sender);
    }

    /**
     * Finish an asynchronous command with a short Bukkit-thread commit.
     */
    public static <T> T commitOnServer(WorldGuardPlugin plugin, Callable<T> commit) throws Exception {
        if (plugin.isStopping()) {
            throw new CommandException(Messages.text("command.region.stopping", "The region change was canceled because WorldGuard is stopping."));
        }
        if (Bukkit.isPrimaryThread()) {
            return commit.call();
        }
        Future<T> future = Bukkit.getScheduler().callSyncMethod(plugin, commit);
        try {
            for (;;) {
                if (plugin.isStopping() && future.cancel(false)) {
                    throw new CommandException(Messages.text("command.region.stopping", "The region change was canceled because WorldGuard is stopping."));
                }
                try {
                    return future.get(100, TimeUnit.MILLISECONDS);
                } catch (TimeoutException ignored) {
                    // Shutdown waits for the worker on the server thread, so abort a queued commit then.
                }
            }
        } catch (InterruptedException e) {
            future.cancel(false);
            Thread.currentThread().interrupt();
            throw e;
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception) {
                throw (Exception) cause;
            }
            throw e;
        }
    }

}

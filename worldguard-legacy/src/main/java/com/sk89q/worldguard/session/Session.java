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

package com.sk89q.worldguard.session;

import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import com.sk89q.worldguard.bukkit.RegionQuery;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.bukkit.util.Locations;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.flags.StateFlag.State;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.session.handler.GameModeFlag;
import com.sk89q.worldguard.session.handler.Handler;
import com.sk89q.worldguard.session.handler.TimeLockFlag;
import com.sk89q.worldguard.session.handler.WeatherLockFlag;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * Keeps session information on a player.
 */
public class Session {

    private final SessionManager manager;
    private final HashMap<Class<?>, Handler> handlers = Maps.newLinkedHashMap();
    private final Set<Class<?>> deferredHandlers = new HashSet<Class<?>>();
    private Location lastValid;
    private Set<ProtectedRegion> lastRegionSet;
    private final AtomicBoolean needRefresh = new AtomicBoolean(false);
    @Nullable
    private Location pendingMove;
    private boolean moveConfirmationScheduled;

    /**
     * Create a new session.
     *
     * @param manager The session manager
     */
    public Session(SessionManager manager) {
        checkNotNull(manager, "manager");
        this.manager = manager;
    }

    /**
     * Register a new handler.
     *
     * @param handler A new handler
     */
    void register(Handler handler, boolean deferBoundaryEffects) {
        Class<?> type = handler.getClass();
        handlers.put(type, handler);
        if (deferBoundaryEffects) {
            deferredHandlers.add(type);
        } else {
            deferredHandlers.remove(type);
        }
    }

    /**
     * Get the plugin.
     *
     * @return The plugin
     */
    public WorldGuardPlugin getPlugin() {
        return getManager().getPlugin();
    }

    /**
     * Get the session manager.
     *
     * @return The session manager
     */
    public SessionManager getManager() {
        return manager;
    }

    /**
     * Get a handler by class, if has been registered.
     *
     * @param type The type of handler
     * @param <T> The type of handler
     * @return A handler instance, otherwise null
     */
    @Nullable
    @SuppressWarnings("unchecked")
    public <T extends Handler> T getHandler(Class<T> type) {
        return (T) handlers.get(type);
    }

    /**
     * Initialize the session.
     *
     * @param player The player
     */
    void initialize(Player player) {
        pendingMove = null;
        RegionQuery query = getManager().getPlugin().getRegionContainer().createQuery();
        Location location = player.getLocation();
        ApplicableRegionSet set = query.getApplicableRegions(location);

        lastValid = location.clone();
        lastRegionSet = set.getRegions();

        for (Handler handler : handlers.values()) {
            handler.initialize(player, location, set);
        }
    }

    /**
     * Tick the session.
     *
     * @param player The player
     */
    void tick(Player player) {
        RegionQuery query = getManager().getPlugin().getRegionContainer().createQuery();
        Location location = player.getLocation();
        ApplicableRegionSet set = query.getApplicableRegions(location);

        for (Handler handler : handlers.values()) {
            handler.tick(player, set);
        }
    }

    /**
     * Re-initialize the session.
     *
     * @param player The player
     */
    void resetState(Player player) {
        initialize(player);
        needRefresh.set(true);
    }

    void onDisconnect(Player player) {
        GameModeFlag mode = getHandler(GameModeFlag.class);
        if (mode != null) {
            mode.restoreGameMode(player);
        }
        TimeLockFlag time = getHandler(TimeLockFlag.class);
        if (time != null) {
            time.restorePlayerTime(player);
        }
        WeatherLockFlag weather = getHandler(WeatherLockFlag.class);
        if (weather != null) {
            weather.restorePlayerWeather(player);
        }
        lastValid = null;
        lastRegionSet = null;
        pendingMove = null;
    }

    /**
     * Test whether the session has invincibility enabled.
     *
     * @return Whether invincibility is enabled
     */
    public boolean isInvincible(Player player) {
        boolean invincible = false;

        for (Handler handler : handlers.values()) {
            State state = handler.getInvincibility(player);
            if (state != null) {
                switch (state) {
                    case DENY: return false;
                    case ALLOW: invincible = true;
                }
            }
        }

        return invincible;
    }

    /**
     * Test movement to the given location.
     *
     * @param player The player
     * @param to The new location
     * @param moveType The type of move
     * @return The overridden location, if the location is being overridden
     * @see #testMoveTo(Player, Location, MoveType, boolean) For an explanation
     */
    @Nullable
    public Location testMoveTo(Player player, Location to, MoveType moveType) {
        return testMoveTo(player, to, moveType, false);
    }

    /**
     * Test movement to the given location.
     *
     * <p>If a non-null {@link Location} is returned, the player should be
     * at that location instead of where the player has tried to move to.</p>
     *
     * <p>If the {@code moveType} is cancellable
     * ({@link MoveType#isCancellable()}, then the last valid location will
     * be set to the given one.</p>
     *
     * @param player The player
     * @param to The new location
     * @param moveType The type of move
     * @param forced Whether to force a check
     * @return The overridden location, if the location is being overridden
     */
    @Nullable
    public Location testMoveTo(Player player, Location to, MoveType moveType, boolean forced) {
        Location override = checkMoveTo(player, to, moveType, forced);
        if (override == null) {
            recordMoveTo(player, to, moveType, forced);
        }
        return override;
    }

    /**
     * Check a proposed move before Bukkit can decide to cancel it. Existing
     * custom handlers may veto a move through either of their movement hooks.
     */
    @Nullable
    public Location checkMoveTo(Player player, Location to, MoveType moveType, boolean forced) {
        if (lastValid == null) initialize(player);
        confirmPendingMove(player);
        if (!forced && !needsTransition(to)) return null;

        ApplicableRegionSet toSet = getPlugin().getRegionContainer().createQuery().getApplicableRegions(to);
        for (Handler handler : handlers.values()) {
            if (!handler.testMoveTo(player, lastValid, to, toSet, moveType) && moveType.isCancellable()) {
                return lastValid.clone();
            }
        }

        if (deferredHandlers.size() < handlers.size()) {
            Set<ProtectedRegion> entered = Sets.difference(toSet.getRegions(), lastRegionSet);
            Set<ProtectedRegion> exited = Sets.difference(lastRegionSet, toSet.getRegions());
            for (Handler handler : handlers.values()) {
                if (!deferredHandlers.contains(handler.getClass())
                        && !handler.onCrossBoundary(player, lastValid, to, toSet, entered, exited, moveType)
                        && moveType.isCancellable()) {
                    return lastValid.clone();
                }
            }
        }
        return null;
    }

    /**
     * A PlayerMoveEvent destination change can trigger a second, cancellable teleport.
     * Apply effects only after the player's actual position reaches the observed block.
     */
    public void observePlayerMove(final Player player, Location to) {
        if (lastValid == null) initialize(player);
        if (!needsTransition(to)) return;

        pendingMove = to.clone();
        if (!moveConfirmationScheduled) {
            moveConfirmationScheduled = true;
            getPlugin().getServer().getScheduler().runTask(getPlugin(), new Runnable() {
                @Override
                public void run() {
                    moveConfirmationScheduled = false;
                    if (player.isOnline()) {
                        confirmPendingMove(player);
                    }
                    pendingMove = null;
                }
            });
        }
    }

    private void confirmPendingMove(Player player) {
        Location destination = pendingMove;
        if (destination != null) {
            Location actual = player.getLocation();
            if (!Locations.isDifferentBlock(actual, destination)) {
                pendingMove = null;
                recordMoveTo(player, actual, MoveType.MOVE, false);
            }
        }
    }

    /**
     * Apply mount boundary effects after Bukkit has attached the player.
     */
    public void observeEmbark(final Player player, final Entity mount) {
        getPlugin().getServer().getScheduler().runTask(getPlugin(), new Runnable() {
            @Override
            public void run() {
                if (player.isOnline() && mount.equals(player.getVehicle())) {
                    recordMoveTo(player, mount.getLocation(), MoveType.EMBARK, true);
                }
            }
        });
    }

    /**
     * Record an accepted move and apply the built-in region flag effects.
     */
    public void recordMoveTo(Player player, Location to, MoveType moveType, boolean forced) {
        if (lastValid == null) initialize(player);
        if (!forced && !needsTransition(to)) return;

        ApplicableRegionSet toSet = getPlugin().getRegionContainer().createQuery().getApplicableRegions(to);
        Set<ProtectedRegion> entered = Sets.difference(toSet.getRegions(), lastRegionSet);
        Set<ProtectedRegion> exited = Sets.difference(lastRegionSet, toSet.getRegions());
        for (Handler handler : handlers.values()) {
            if (deferredHandlers.contains(handler.getClass())) {
                handler.onCrossBoundary(player, lastValid, to, toSet, entered, exited, moveType);
            }
        }
        lastValid = to.clone();
        lastRegionSet = toSet.getRegions();
        needRefresh.set(false);
    }

    private boolean needsTransition(Location to) {
        return needRefresh.get() || Locations.isDifferentBlock(lastValid, to);
    }
}

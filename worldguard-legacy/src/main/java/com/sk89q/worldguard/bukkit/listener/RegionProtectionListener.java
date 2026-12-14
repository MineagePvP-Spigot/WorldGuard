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

package com.sk89q.worldguard.bukkit.listener;

import com.google.common.base.Predicate;
import com.sk89q.worldguard.bukkit.RegionQuery;
import com.sk89q.worldguard.bukkit.WorldConfiguration;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.bukkit.cause.Cause;
import com.sk89q.worldguard.bukkit.event.DelegateEvent;
import com.sk89q.worldguard.bukkit.event.block.BreakBlockEvent;
import com.sk89q.worldguard.bukkit.event.block.PlaceBlockEvent;
import com.sk89q.worldguard.bukkit.event.block.UseBlockEvent;
import com.sk89q.worldguard.bukkit.event.entity.DamageEntityEvent;
import com.sk89q.worldguard.bukkit.event.entity.DestroyEntityEvent;
import com.sk89q.worldguard.bukkit.event.entity.SpawnEntityEvent;
import com.sk89q.worldguard.bukkit.event.entity.UseEntityEvent;
import com.sk89q.worldguard.bukkit.internal.WGMetadata;
import com.sk89q.worldguard.bukkit.lang.Messages;
import com.sk89q.worldguard.bukkit.permission.RegionPermissionModel;
import com.sk89q.worldguard.bukkit.protection.DelayedRegionOverlapAssociation;
import com.sk89q.worldguard.bukkit.util.Entities;
import com.sk89q.worldguard.bukkit.util.Events;
import com.sk89q.worldguard.bukkit.util.InteropUtils;
import com.sk89q.worldguard.bukkit.util.Materials;
import com.sk89q.worldguard.domains.Association;
import com.sk89q.worldguard.protection.association.Associables;
import com.sk89q.worldguard.protection.association.RegionAssociable;
import com.sk89q.worldguard.protection.events.DisallowedPVPEvent;
import com.sk89q.worldguard.protection.flags.DefaultFlag;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.flags.StateFlag.State;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Vehicle;
import org.bukkit.entity.minecart.HopperMinecart;
import org.bukkit.event.Event;
import org.bukkit.event.Event.Result;
import org.bukkit.event.EventHandler;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.vehicle.VehicleExitEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Handle events that need to be processed by region protection.
 */
public class RegionProtectionListener extends AbstractListener {

    private static final String DENY_MESSAGE_KEY = "worldguard.region.lastMessage";
    private static final String DISEMBARK_MESSAGE_KEY = "worldguard.region.disembarkMessage";
    private static final int LAST_MESSAGE_DELAY = 500;

    private enum DeniedAction {
        PLACE_FIRE,
        PLACE_THAT_BLOCK,
        USE_THAT,
        OPEN_THAT,
        SLEEP,
        USE_EXPLOSIVES,
        TRAMPLE_THAT,
        PLACE_VEHICLES,
        DROP_ITEMS,
        DROP_XP,
        USE_LINGERING_POTIONS,
        PLACE_THINGS,
        BREAK_VEHICLES,
        PICK_UP_ITEMS,
        BREAK_THINGS,
        MOVE_THAT_VEHICLE,
        CHANGE_THAT,
        RIDE_THAT,
        HIT_THAT,
        PVP,
        DAMAGE_THAT,
        HARM_THAT,
        USE_DYNAMITE,
        BREAK_THAT_BLOCK;

        String describe() {
            switch (this) {
                case PLACE_FIRE:
                    return Messages.text("protection.actions.place-fire", "place fire");
                case PLACE_THAT_BLOCK:
                    return Messages.text("protection.actions.place-that-block", "place that block");
                case USE_THAT:
                    return Messages.text("protection.actions.use-that", "use that");
                case OPEN_THAT:
                    return Messages.text("protection.actions.open-that", "open that");
                case SLEEP:
                    return Messages.text("protection.actions.sleep", "sleep");
                case USE_EXPLOSIVES:
                    return Messages.text("protection.actions.use-explosives", "use explosives");
                case TRAMPLE_THAT:
                    return Messages.text("protection.actions.trample-that", "trample that");
                case PLACE_VEHICLES:
                    return Messages.text("protection.actions.place-vehicles", "place vehicles");
                case DROP_ITEMS:
                    return Messages.text("protection.actions.drop-items", "drop items");
                case DROP_XP:
                    return Messages.text("protection.actions.drop-xp", "drop XP");
                case USE_LINGERING_POTIONS:
                    return Messages.text("protection.actions.use-lingering-potions", "use lingering potions");
                case PLACE_THINGS:
                    return Messages.text("protection.actions.place-things", "place things");
                case BREAK_VEHICLES:
                    return Messages.text("protection.actions.break-vehicles", "break vehicles");
                case PICK_UP_ITEMS:
                    return Messages.text("protection.actions.pick-up-items", "pick up items");
                case BREAK_THINGS:
                    return Messages.text("protection.actions.break-things", "break things");
                case MOVE_THAT_VEHICLE:
                    return Messages.text("protection.actions.move-that-vehicle", "move that vehicle");
                case CHANGE_THAT:
                    return Messages.text("protection.actions.change-that", "change that");
                case RIDE_THAT:
                    return Messages.text("protection.actions.ride-that", "ride that");
                case HIT_THAT:
                    return Messages.text("protection.actions.hit-that", "hit that");
                case PVP:
                    return Messages.text("protection.actions.pvp", "PvP");
                case DAMAGE_THAT:
                    return Messages.text("protection.actions.damage-that", "damage that");
                case HARM_THAT:
                    return Messages.text("protection.actions.harm-that", "harm that");
                case USE_DYNAMITE:
                    return Messages.text("protection.actions.use-dynamite", "use dynamite");
                case BREAK_THAT_BLOCK:
                    return Messages.text("protection.actions.break-that-block", "break that block");
                default:
                    throw new AssertionError(this);
            }
        }
    }

    /**
     * Construct the listener.
     *
     * @param plugin an instance of WorldGuardPlugin
     */
    public RegionProtectionListener(WorldGuardPlugin plugin) {
        super(plugin);
    }

    /**
     * Tell a sender that s/he cannot do something 'here'.
     *
     * @param event the event
     * @param cause the cause
     * @param location the location
     * @param action what was done
     */
    private void tellErrorMessage(DelegateEvent event, Cause cause, Location location, DeniedAction action) {
        if (event.isSilent() || cause.isIndirect()) {
            return;
        }

        Object rootCause = cause.getRootCause();

        if (rootCause instanceof Player) {
            Player player = (Player) rootCause;

            long now = System.currentTimeMillis();
            Long lastTime = WGMetadata.getIfPresent(player, DENY_MESSAGE_KEY, Long.class);
            if (lastTime == null || now - lastTime >= LAST_MESSAGE_DELAY) {
                RegionQuery query = getPlugin().getRegionContainer().createQuery();
                String message = query.queryValue(location, player, DefaultFlag.DENY_MESSAGE);
                if (message != null && !message.isEmpty()) {
                    String rendered = message.contains("%what%") ? message.replace("%what%", action.describe()) : message;
                    player.sendMessage(Messages.prefixed(rendered));
                }
                WGMetadata.put(player, DENY_MESSAGE_KEY, now);
            }
        }
    }

    /**
     * Return whether the given cause is whitelist (should be ignored).
     *
     * @param cause the cause
     * @param world the world
     * @param pvp whether the event in question is PvP combat
     * @return true if whitelisted
     */
    private boolean isWhitelisted(Cause cause, World world, boolean pvp) {
        Object rootCause = cause.getRootCause();

        if (rootCause instanceof Block) {
            Material type = ((Block) rootCause).getType();
            return type == Material.HOPPER || type == Material.DROPPER;
        } else if (rootCause instanceof Player) {
            Player player = (Player) rootCause;
            WorldConfiguration config = getWorldConfig(world);

            if (config.fakePlayerBuildOverride && InteropUtils.isFakePlayer(player)) {
                return true;
            }

            return !pvp && new RegionPermissionModel(getPlugin(), player).mayIgnoreRegionProtection(world);
        } else {
            return false;
        }
    }

    private RegionAssociable createRegionAssociable(Cause cause) {
        Object rootCause = cause.getRootCause();

        if (!cause.isKnown()) {
            return Associables.constant(Association.NON_MEMBER);
        } else if (rootCause instanceof Player) {
            return getPlugin().wrapPlayer((Player) rootCause);
        } else if (rootCause instanceof OfflinePlayer) {
            return getPlugin().wrapOfflinePlayer((OfflinePlayer) rootCause);
        } else if (rootCause instanceof Entity) {
            RegionQuery query = getPlugin().getRegionContainer().createQuery();
            Entity entity = (Entity) rootCause;
            return new DelayedRegionOverlapAssociation(query, entity.getLocation(), getWorldConfig(entity.getWorld()).useMaxPriorityAssociation);
        } else if (rootCause instanceof Block) {
            RegionQuery query = getPlugin().getRegionContainer().createQuery();
            Block block = (Block) rootCause;
            return new DelayedRegionOverlapAssociation(query, block.getLocation(), getWorldConfig(block.getWorld()).useMaxPriorityAssociation);
        } else {
            return Associables.constant(Association.NON_MEMBER);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlaceBlock(final PlaceBlockEvent event) {
        if (event.getResult() == Result.ALLOW) return; // Don't care about events that have been pre-allowed
        WorldConfiguration config = getWorldConfig(event.getWorld());
        if (!config.useRegions) return; // Region support disabled
        if (isWhitelisted(event.getCause(), event.getWorld(), false)) return; // Whitelisted cause

        final Material type = event.getEffectiveMaterial();
        if (event.getCause().getRootCause() instanceof Block
                && Materials.isLiquid(type)
                && !config.checkLiquidFlow
                && !(config.protectDispenserBoundaries && event.getOriginalEvent() instanceof BlockDispenseEvent)) {
            return;
        }

        final RegionQuery query = getPlugin().getRegionContainer().createQuery();
        final RegionAssociable associable = createRegionAssociable(event.getCause());

        event.filter(new Predicate<Location>() {
            @Override
            public boolean apply(Location target) {
                boolean canPlace;
                DeniedAction what;

                /* Flint and steel, fire charge, etc. */
                if (type == Material.FIRE) {
                    Block block = event.getCause().getFirstBlock();
                    boolean fire = block != null && block.getType() == Material.FIRE;
                    boolean lava = block != null && Materials.isLava(block.getType());
                    List<StateFlag> flags = new ArrayList<StateFlag>();
                    flags.add(DefaultFlag.BLOCK_PLACE);
                    flags.add(DefaultFlag.LIGHTER);
                    if (fire) flags.add(DefaultFlag.FIRE_SPREAD);
                    if (lava) flags.add(DefaultFlag.LAVA_FIRE);
                    canPlace = query.testBuild(target, associable, combine(event, flags.toArray(new StateFlag[flags.size()])));
                    what = DeniedAction.PLACE_FIRE;

                /* Everything else */
                } else {
                    canPlace = query.testBuild(target, associable, combine(event, DefaultFlag.BLOCK_PLACE));
                    try {
                        event.setSilent(type == Material.FROSTED_ICE);
                    } catch (NoSuchFieldError ignored) {} // back compat
                    what = DeniedAction.PLACE_THAT_BLOCK;
                }

                if (!canPlace) {
                    tellErrorMessage(event, event.getCause(), target, what);
                    return false;
                }

                return true;
            }
        });
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreakBlock(final BreakBlockEvent event) {
        if (event.getResult() == Result.ALLOW) return; // Don't care about events that have been pre-allowed
        if (!isRegionSupportEnabled(event.getWorld())) return; // Region support disabled
        if (isWhitelisted(event.getCause(), event.getWorld(), false)) return; // Whitelisted cause

        final RegionQuery query = getPlugin().getRegionContainer().createQuery();

        if (!event.isCancelled()) {
            final RegionAssociable associable = createRegionAssociable(event.getCause());
            final boolean tnt = event.getCause().find(EntityType.PRIMED_TNT, EntityType.MINECART_TNT) != null;
            final StateFlag[] flags = tnt
                    ? combine(event, DefaultFlag.BLOCK_BREAK, DefaultFlag.TNT)
                    : combine(event, DefaultFlag.BLOCK_BREAK);
            final DeniedAction action = tnt ? DeniedAction.USE_DYNAMITE : DeniedAction.BREAK_THAT_BLOCK;

            event.filter(new Predicate<Location>() {
                @Override
                public boolean apply(Location target) {
                    if (!query.testBuild(target, associable, flags)) {
                        tellErrorMessage(event, event.getCause(), target, action);
                        return false;
                    }

                    return true;
                }
            });
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onUseBlock(final UseBlockEvent event) {
        if (event.getResult() == Result.ALLOW) return; // Don't care about events that have been pre-allowed
        if (!isRegionSupportEnabled(event.getWorld())) return; // Region support disabled
        if (isWhitelisted(event.getCause(), event.getWorld(), false)) return; // Whitelisted cause

        final Material type = event.getEffectiveMaterial();
        final RegionQuery query = getPlugin().getRegionContainer().createQuery();
        final RegionAssociable associable = createRegionAssociable(event.getCause());

        event.filter(new Predicate<Location>() {
            @Override
            public boolean apply(Location target) {
                boolean canUse;
                DeniedAction what;

                /* Saplings, etc. */
                if (Materials.isConsideredBuildingIfUsed(type)) {
                    canUse = query.testBuild(target, associable, combine(event));
                    what = DeniedAction.USE_THAT;

                /* Inventory */
                } else if (Materials.isInventoryBlock(type)) {
                    canUse = query.testBuild(target, associable, combine(event, DefaultFlag.INTERACT, DefaultFlag.CHEST_ACCESS));
                    what = DeniedAction.OPEN_THAT;

                /* Beds */
                } else if (type == Material.BED_BLOCK) {
                    canUse = query.testBuild(target, associable, combine(event, DefaultFlag.INTERACT, DefaultFlag.SLEEP));
                    what = DeniedAction.SLEEP;

                /* TNT */
                } else if (type == Material.TNT) {
                    canUse = query.testBuild(target, associable, combine(event, DefaultFlag.INTERACT, DefaultFlag.TNT));
                    what = DeniedAction.USE_EXPLOSIVES;

                /* Explicit flags for legacy anvils and farmland. */
                } else if (type == Material.ANVIL && query.queryState(target, associable, DefaultFlag.USE_ANVIL) != null) {
                    canUse = query.testBuild(target, associable, combine(event, DefaultFlag.USE_ANVIL));
                    what = DeniedAction.USE_THAT;
                } else if (type == Material.SOIL && isTrampling(event.getOriginalEvent())
                        && query.queryState(target, associable, DefaultFlag.BLOCK_TRAMPLING) != null) {
                    canUse = query.testBuild(target, associable, combine(event, DefaultFlag.BLOCK_TRAMPLING));
                    what = DeniedAction.TRAMPLE_THAT;

                /* Legacy USE flag */
                } else if (Materials.isUseFlagApplicable(type)) {
                    canUse = query.testBuild(target, associable, combine(event, DefaultFlag.INTERACT, DefaultFlag.USE));
                    what = DeniedAction.USE_THAT;

                /* Everything else */
                } else {
                    canUse = query.testBuild(target, associable, combine(event, DefaultFlag.INTERACT));
                    what = DeniedAction.USE_THAT;
                }

                if (!canUse) {
                    tellErrorMessage(event, event.getCause(), target, what);
                    return false;
                }

                return true;
            }
        });
    }

    private static boolean isTrampling(Event event) {
        return event instanceof EntityInteractEvent
                || event instanceof PlayerInteractEvent && ((PlayerInteractEvent) event).getAction() == Action.PHYSICAL;
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpawnEntity(SpawnEntityEvent event) {
        if (event.getResult() == Result.ALLOW) return; // Don't care about events that have been pre-allowed
        if (!isRegionSupportEnabled(event.getWorld())) return; // Region support disabled
        if (isWhitelisted(event.getCause(), event.getWorld(), false)) return; // Whitelisted cause

        Location target = event.getTarget();
        EntityType type = event.getEffectiveType();

        RegionQuery query = getPlugin().getRegionContainer().createQuery();
        RegionAssociable associable = createRegionAssociable(event.getCause());

        boolean canSpawn;
        DeniedAction what;

        /* Vehicles */
        if (Entities.isVehicle(type)) {
            canSpawn = query.testBuild(target, associable, combine(event, DefaultFlag.PLACE_VEHICLE));
            what = DeniedAction.PLACE_VEHICLES;

        /* Item pickup */
        } else if (event.getEntity() instanceof Item) {
            canSpawn = query.testBuild(target, associable, combine(event, DefaultFlag.ITEM_DROP));
            what = DeniedAction.DROP_ITEMS;

        /* XP drops */
        } else if (type == EntityType.EXPERIENCE_ORB) {
            canSpawn = query.testBuild(target, associable, combine(event, DefaultFlag.EXP_DROPS));
            what = DeniedAction.DROP_XP;

        } else if (Entities.isAoECloud(type)) {
            canSpawn = query.testBuild(target, associable, combine(event, DefaultFlag.POTION_SPLASH));
            what = DeniedAction.USE_LINGERING_POTIONS;

        /* Everything else */
        } else {
            canSpawn = query.testBuild(target, associable, combine(event));

            if (event.getEntity() instanceof Item) {
                what = DeniedAction.DROP_ITEMS;
            } else {
                what = DeniedAction.PLACE_THINGS;
            }
        }

        if (!canSpawn) {
            tellErrorMessage(event, event.getCause(), target, what);
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDestroyEntity(DestroyEntityEvent event) {
        if (event.getResult() == Result.ALLOW) return; // Don't care about events that have been pre-allowed
        if (!isRegionSupportEnabled(event.getWorld())) return; // Region support disabled
        if (isWhitelisted(event.getCause(), event.getWorld(), false)) return; // Whitelisted cause

        Location target = event.getTarget();
        EntityType type = event.getEntity().getType();
        RegionAssociable associable = createRegionAssociable(event.getCause());

        RegionQuery query = getPlugin().getRegionContainer().createQuery();
        boolean canDestroy;
        DeniedAction what;

        /* Vehicles */
        if (Entities.isVehicle(type)) {
            canDestroy = query.testBuild(target, associable, combine(event, DefaultFlag.DESTROY_VEHICLE));
            what = DeniedAction.BREAK_VEHICLES;

        /* Item pickup */
        } else if (event.getEntity() instanceof Item || event.getEntity() instanceof ExperienceOrb) {
            canDestroy = query.testBuild(target, associable, combine(event, DefaultFlag.ITEM_PICKUP));
            what = DeniedAction.PICK_UP_ITEMS;

        /* Everything else */
        } else {
            canDestroy = query.testBuild(target, associable, combine(event));
            what = DeniedAction.BREAK_THINGS;
        }

        if (!canDestroy) {
            tellErrorMessage(event, event.getCause(), target, what);
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onUseEntity(UseEntityEvent event) {
        if (event.getResult() == Result.ALLOW) return; // Don't care about events that have been pre-allowed
        if (!isRegionSupportEnabled(event.getWorld())) return; // Region support disabled

        boolean checkHopperMinecart = event.getEntity() instanceof HopperMinecart
                && event.getOriginalEvent() instanceof InventoryMoveItemEvent
                && getWorldConfig(event.getWorld()).improveHopperMinecartChecks;
        if (!checkHopperMinecart && isWhitelisted(event.getCause(), event.getWorld(), false)) return; // Whitelisted cause

        Location target = event.getTarget();
        RegionAssociable associable = createRegionAssociable(event.getCause());

        RegionQuery query = getPlugin().getRegionContainer().createQuery();
        boolean canUse;
        DeniedAction what;

        if (checkHopperMinecart) {
            canUse = query.testBuild(target, associable, combine(event, DefaultFlag.INTERACT, DefaultFlag.CHEST_ACCESS));
            what = DeniedAction.OPEN_THAT;
        } else if (event.getEntity() instanceof Vehicle && event.getOriginalEvent() instanceof PlayerFishEvent) {
            canUse = query.testBuild(target, associable, combine(event, DefaultFlag.DESTROY_VEHICLE));
            what = DeniedAction.MOVE_THAT_VEHICLE;
        /* Hostile / ambient mob override */
        } else if (Entities.isHostile(event.getEntity()) || Entities.isAmbient(event.getEntity())
                || Entities.isNPC(event.getEntity()) || Entities.isVehicle(event.getEntity().getType())) {
            canUse = event.getRelevantFlags().isEmpty() || query.queryState(target, associable, combine(event)) != State.DENY;
            what = DeniedAction.USE_THAT;

        /* Paintings, item frames, etc. */
        } else if (Entities.isConsideredBuildingIfUsed(event.getEntity())) {
            ItemStack framedItem = event.getEntity() instanceof ItemFrame
                    && event.getOriginalEvent() instanceof PlayerInteractEntityEvent
                    ? ((ItemFrame) event.getEntity()).getItem() : null;
            if (framedItem != null && framedItem.getType() != Material.AIR
                    && query.queryState(target, associable, DefaultFlag.ITEM_FRAME_ROTATE) != null) {
                canUse = query.testBuild(target, associable, combine(event, DefaultFlag.ITEM_FRAME_ROTATE));
            } else {
                canUse = query.testBuild(target, associable, combine(event));
            }
            what = DeniedAction.CHANGE_THAT;

        /* Ridden on use */
        } else if (Entities.isRiddenOnUse(event.getEntity())) {
            canUse = query.testBuild(target, associable, combine(event, DefaultFlag.RIDE, DefaultFlag.INTERACT));
            what = DeniedAction.RIDE_THAT;

        /* Everything else */
        } else {
            canUse = query.testBuild(target, associable, combine(event, DefaultFlag.INTERACT));
            what = DeniedAction.USE_THAT;
        }

        if (!canUse) {
            tellErrorMessage(event, event.getCause(), target, what);
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamageEntity(DamageEntityEvent event) {
        if (event.getResult() == Result.ALLOW) return; // Don't care about events that have been pre-allowed
        if (!isRegionSupportEnabled(event.getWorld())) return; // Region support disabled
        // Whitelist check is below

        Location target = event.getTarget();
        RegionAssociable associable = createRegionAssociable(event.getCause());

        RegionQuery query = getPlugin().getRegionContainer().createQuery();
        Player playerAttacker = event.getCause().getFirstPlayer();
        boolean canDamage;
        DeniedAction what;

        // Block PvP like normal even if the player has an override permission
        // because (1) this is a frequent source of confusion and
        // (2) some users want to block PvP even with the bypass permission
        boolean pvp = event.getEntity() instanceof Player && playerAttacker != null && !playerAttacker.equals(event.getEntity());
        if (isWhitelisted(event.getCause(), event.getWorld(), pvp)) {
            return;
        }

        /* Hostile / ambient mob override */
        if (Entities.isHostile(event.getEntity()) || Entities.isAmbient(event.getEntity())
                || Entities.isVehicle(event.getEntity().getType())) {
            canDamage = event.getRelevantFlags().isEmpty() || query.queryState(target, associable, combine(event)) != State.DENY;
            what = DeniedAction.HIT_THAT;

        /* Paintings, item frames, etc. */
        } else if (Entities.isConsideredBuildingIfUsed(event.getEntity())) {
            canDamage = query.testBuild(target, associable, combine(event));
            what = DeniedAction.CHANGE_THAT;

        /* PVP */
        } else if (pvp) {
            Player defender = (Player) event.getEntity();

            canDamage = query.testBuild(target, associable, combine(event, DefaultFlag.PVP))
                    && query.queryState(playerAttacker.getLocation(), playerAttacker, combine(event, DefaultFlag.PVP)) != State.DENY
                    && query.queryState(target, playerAttacker, combine(event, DefaultFlag.PVP)) != State.DENY;

            // Fire the disallow PVP event
            if (!canDamage && Events.fireAndTestCancel(new DisallowedPVPEvent(playerAttacker, defender, event.getOriginalEvent()))) {
                canDamage = true;
            }

            what = DeniedAction.PVP;

        /* Player damage not caused  by another player */
        } else if (event.getEntity() instanceof Player) {
            canDamage = event.getRelevantFlags().isEmpty() || query.queryState(target, associable, combine(event)) != State.DENY;
            what = DeniedAction.DAMAGE_THAT;

        /* damage to non-hostile mobs (e.g. animals) */
        } else if (Entities.isNonHostile(event.getEntity())) {
            canDamage = query.testBuild(target, associable, combine(event, DefaultFlag.DAMAGE_ANIMALS));
            what = DeniedAction.HARM_THAT;

        /* Everything else */
        } else {
            canDamage = query.testBuild(target, associable, combine(event, DefaultFlag.INTERACT));
            what = DeniedAction.HIT_THAT;
        }

        if (!canDamage) {
            tellErrorMessage(event, event.getCause(), target, what);
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onVehicleExit(VehicleExitEvent event) {
        Entity vehicle = event.getVehicle();
        Entity exited = event.getExited();

        if (vehicle instanceof Tameable && exited instanceof Player) {
            Player player = (Player) exited;
            if (!isWhitelisted(Cause.create(player), vehicle.getWorld(), false)) {
                RegionQuery query = getPlugin().getRegionContainer().createQuery();
                Location location = vehicle.getLocation();
                if (!query.testBuild(location, player, DefaultFlag.RIDE, DefaultFlag.INTERACT)) {
                    long now = System.currentTimeMillis();
                    Long lastTime = WGMetadata.getIfPresent(player, DISEMBARK_MESSAGE_KEY, Long.class);
                    if (lastTime == null || now - lastTime >= LAST_MESSAGE_DELAY) {
                        player.sendMessage(Messages.prefixed(Messages.text("protection.prevent-disembark", "&6Don't disembark here!&7 You can't get back on.")));
                        WGMetadata.put(player, DISEMBARK_MESSAGE_KEY, now);
                    }

                    event.setCancelled(true);
                }
            }
        }
    }

    private boolean isWhitelistedEntity(Entity entity) {
        return Entities.isNonPlayerCreature(entity);
    }

    /**
     * Combine the flags from a delegate event with an array of flags.
     *
     * <p>The delegate event's flags appear at the end.</p>
     *
     * @param event The event
     * @param flag An array of flags
     * @return An array of flags
     */
    private static StateFlag[] combine(DelegateEvent event, StateFlag... flag) {
        List<StateFlag> extra = event.getRelevantFlags();
        StateFlag[] flags = Arrays.copyOf(flag, flag.length + extra.size());
        for (int i = 0; i < extra.size(); i++) {
            flags[flag.length + i] = extra.get(i);
        }
        return flags;
    }

}

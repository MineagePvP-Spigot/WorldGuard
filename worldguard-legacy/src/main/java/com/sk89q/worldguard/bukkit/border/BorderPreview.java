package com.sk89q.worldguard.bukkit.border;

import com.sk89q.worldedit.Vector;
import com.sk89q.worldguard.bukkit.BukkitUtil;
import com.sk89q.worldguard.bukkit.RegionQuery;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.bukkit.lang.Messages;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/** Draws nearby region borders for players who have opted in. */
public final class BorderPreview implements Listener, Runnable {
    public static final String PERMISSION = "worldguard.region.border";
    private static final long REFRESH_TICKS = 5L;

    private final WorldGuardPlugin plugin;
    private final RegionQuery query;
    private final Set<UUID> viewers = new HashSet<UUID>();
    private BukkitTask task;

    public BorderPreview(WorldGuardPlugin plugin) {
        this.plugin = plugin;
        this.query = plugin.getRegionContainer().createQuery();
    }

    public boolean toggle(Player player) {
        UUID viewer = player.getUniqueId();
        if (viewers.remove(viewer)) {
            stopIfIdle();
            return false;
        }

        viewers.add(viewer);
        if (task == null) {
            task = plugin.getServer().getScheduler().runTaskTimer(plugin, this, 0L, REFRESH_TICKS);
        }
        return true;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        viewers.remove(event.getPlayer().getUniqueId());
        stopIfIdle();
    }

    @Override
    public void run() {
        BorderParticle particle = plugin.getGlobalStateManager().getBorderParticle();
        for (Iterator<UUID> iterator = viewers.iterator(); iterator.hasNext();) {
            Player player = plugin.getServer().getPlayer(iterator.next());
            if (player == null || !player.isOnline() || !plugin.hasPermission(player, PERMISSION)) {
                iterator.remove();
                continue;
            }

            Location position = player.getLocation();
            Vector blockPosition = BukkitUtil.toVector(position).floor();
            ProtectedRegion region = BorderRegionSelector.select(query.getApplicableRegions(position).getRegions(), blockPosition);
            if (region != null) {
                try {
                    BorderRenderer.render(player, position, region, particle);
                } catch (IllegalStateException e) {
                    iterator.remove();
                    plugin.getLogger().log(Level.WARNING, Messages.text("console.border.render-failed",
                            "Region border rendering failed for %1%: %2%", player.getName(), e.getMessage()), e);
                    player.sendMessage(Messages.prefixed(Messages.text("region.border.render-failed",
                            "&cThe region border preview stopped. See the server console.")));
                }
            }
        }
        stopIfIdle();
    }

    public void stop() {
        viewers.clear();
        stopIfIdle();
    }

    private void stopIfIdle() {
        if (viewers.isEmpty() && task != null) {
            task.cancel();
            task = null;
        }
    }
}

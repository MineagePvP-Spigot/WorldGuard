package com.sk89q.worldguard.bukkit.border;

import com.sk89q.worldedit.BlockVector2D;
import com.sk89q.worldedit.Vector;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedPolygonalRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Samples only the nearby perimeter and sends it to one player. */
public final class BorderRenderer {

    private static final double RADIUS = 28.0;
    private static final double SPACING = 0.75;
    private static final int MAX_PARTICLES = 64;

    private BorderRenderer() {
    }

    public static void render(Player viewer, Location position, ProtectedRegion region, BorderParticle particle) {
        if (position.getWorld() == null || !position.getWorld().equals(viewer.getWorld())) {
            return;
        }
        Object connection = particle.getConnection(viewer);
        if (connection != null) {
            for (Vector point : sample(position, region)) {
                particle.send(connection, point.getX(), point.getY(), point.getZ());
            }
        }
    }

    static List<Vector> sample(Location position, ProtectedRegion region) {
        List<Segment> nearby = new ArrayList<Segment>();
        Vector min = region.getMinimumPoint();
        Vector max = region.getMaximumPoint();
        if (region instanceof ProtectedCuboidRegion) {
            double minX = min.getBlockX();
            double minZ = min.getBlockZ();
            double maxX = max.getBlockX() + 1.0;
            double maxZ = max.getBlockZ() + 1.0;
            clip(nearby, position, minX, minZ, maxX, minZ);
            clip(nearby, position, maxX, minZ, maxX, maxZ);
            clip(nearby, position, maxX, maxZ, minX, maxZ);
            clip(nearby, position, minX, maxZ, minX, minZ);
        } else if (region instanceof ProtectedPolygonalRegion) {
            List<BlockVector2D> vertices = region.getPoints();
            if (!vertices.isEmpty()) {
                BlockVector2D previous = vertices.get(vertices.size() - 1);
                for (BlockVector2D vertex : vertices) {
                    // WorldGuard's polygon vertices are block coordinates, so trace their centers.
                    clip(nearby, position, previous.getBlockX() + 0.5, previous.getBlockZ() + 0.5,
                            vertex.getBlockX() + 0.5, vertex.getBlockZ() + 0.5);
                    previous = vertex;
                }
            }
        }
        if (nearby.isEmpty()) {
            return Collections.emptyList();
        }

        double y = Math.max(min.getBlockY() + 0.125, Math.min(max.getBlockY() + 0.875, position.getY() + 0.25));
        double total = 0;
        for (Segment segment : nearby) {
            total += segment.weight;
        }

        // Space samples across all clipped edges so the first long edge cannot exhaust the budget.
        int count = Math.min(MAX_PARTICLES, (int) Math.ceil(total / SPACING));
        double stride = total / count;
        List<Vector> particles = new ArrayList<Vector>(count);
        int edge = 0;
        double edgeStart = 0;
        for (int n = 0; n < count; n++) {
            double distance = (n + 0.5) * stride;
            Segment segment = nearby.get(edge);
            while (edge < nearby.size() - 1 && distance >= edgeStart + segment.weight) {
                edgeStart += segment.weight;
                segment = nearby.get(++edge);
            }
            particles.add(segment.pointAt(y, (distance - edgeStart) / segment.weight));
        }
        return particles;
    }

    /** Intersects one edge with the horizontal view circle before any samples are allocated. */
    private static void clip(List<Segment> nearby, Location position, double startX, double startZ, double endX, double endZ) {
        double x = endX - startX;
        double z = endZ - startZ;
        double length = Math.hypot(x, z);
        if (length == 0) {
            return;
        }
        double unitX = x / length;
        double unitZ = z / length;
        double toViewerX = position.getX() - startX;
        double toViewerZ = position.getZ() - startZ;
        double perpendicular = toViewerX * unitZ - toViewerZ * unitX;
        double inside = RADIUS * RADIUS - perpendicular * perpendicular;
        if (inside < 0) {
            return;
        }
        double along = toViewerX * unitX + toViewerZ * unitZ;
        double reach = Math.sqrt(inside);
        double from = Math.max(0, along - reach);
        double to = Math.min(length, along + reach);
        if (from <= to) {
            nearby.add(new Segment(startX + unitX * from, startZ + unitZ * from, unitX * (to - from),
                    unitZ * (to - from), Math.max(SPACING, to - from)));
        }
    }

    private static final class Segment {
        private final double x;
        private final double z;
        private final double deltaX;
        private final double deltaZ;
        private final double weight;

        Segment(double x, double z, double deltaX, double deltaZ, double weight) {
            this.x = x;
            this.z = z;
            this.deltaX = deltaX;
            this.deltaZ = deltaZ;
            this.weight = weight;
        }

        Vector pointAt(double y, double fraction) {
            return new Vector(x + deltaX * fraction, y, z + deltaZ * fraction);
        }
    }
}

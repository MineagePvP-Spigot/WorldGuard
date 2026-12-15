import com.sk89q.worldedit.BlockVector;
import com.sk89q.worldedit.BlockVector2D;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedPolygonalRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

public final class PolygonMatrix {
    private static final int HEIGHT = 64;

    public static void main(String[] args) {
        long seed = args.length > 0 ? Long.parseLong(args[0]) : 62880812L;
        Random random = new Random(seed);
        int cases = args.length > 1 ? Integer.parseInt(args[1]) : 3600;
        for (int i = 0; i < cases; i++) {
            int offset = i % 5 == 0 ? 29999900 : i % 5 == 1 ? -29999900 : 0;
            ProtectedRegion first = polygon(random, "first", offset);
            ProtectedRegion second = i % 3 == 0 ? polygon(random, "second", offset) : selection(random, i % 3 == 1, offset);
            int volume = 0;
            for (int x = first.getMinimumPoint().getBlockX(); x <= first.getMaximumPoint().getBlockX(); x++) {
                for (int z = first.getMinimumPoint().getBlockZ(); z <= first.getMaximumPoint().getBlockZ(); z++) {
                    if (first.contains(x, HEIGHT, z)) volume++;
                }
            }
            if (first.volume() != volume || first.volume() != volume) {
                throw new AssertionError("Seed " + seed + " case " + i + " volume " + first.volume()
                        + " differed from block count " + volume + ", vertices=" + first.getPoints());
            }
            boolean expected = shareBlock(first, second);
            boolean forward = !first.getIntersectingRegions(Collections.singleton(second)).isEmpty();
            boolean reverse = !second.getIntersectingRegions(Collections.singleton(first)).isEmpty();
            if (forward != expected || reverse != expected) {
                throw new AssertionError("Seed " + seed + ", case " + i + ", expected " + expected
                        + ", forward " + forward + ", reverse " + reverse
                        + ", first " + first.getPoints() + ", second " + second.getPoints());
            }
        }
        System.out.println("PASS " + cases + " polygon volumes and overlap cases match exhaustive block checks in both directions (seed " + seed + ")");
    }

    private static ProtectedPolygonalRegion polygon(Random random, String id, int offset) {
        int centerX = offset + random.nextInt(65) - 32;
        int centerZ = -offset + random.nextInt(65) - 32;
        int corners = 3 + random.nextInt(7);
        double rotation = random.nextDouble() * Math.PI;
        List<BlockVector2D> points = new ArrayList<BlockVector2D>();
        for (int vertex = 0; vertex < corners; vertex++) {
            double angle = rotation + vertex * 2 * Math.PI / corners;
            int radius = 6 + random.nextInt(30);
            int x = centerX + (int) Math.round(radius * Math.cos(angle));
            int z = centerZ + (int) Math.round(radius * Math.sin(angle));
            points.add(new BlockVector2D(x, z));
        }
        return new ProtectedPolygonalRegion(id, points, HEIGHT, HEIGHT);
    }

    private static ProtectedCuboidRegion selection(Random random, boolean narrow, int offset) {
        int x = offset + random.nextInt(100) - 50;
        int z = -offset + random.nextInt(100) - 50;
        int width = random.nextInt(narrow ? 2 : 42);
        int depth = random.nextInt(42);
        return new ProtectedCuboidRegion("selection", new BlockVector(x, HEIGHT, z),
                new BlockVector(x + width, HEIGHT, z + depth));
    }

    private static boolean shareBlock(ProtectedRegion first, ProtectedRegion second) {
        int minX = Math.max(first.getMinimumPoint().getBlockX(), second.getMinimumPoint().getBlockX());
        int minZ = Math.max(first.getMinimumPoint().getBlockZ(), second.getMinimumPoint().getBlockZ());
        int maxX = Math.min(first.getMaximumPoint().getBlockX(), second.getMaximumPoint().getBlockX());
        int maxZ = Math.min(first.getMaximumPoint().getBlockZ(), second.getMaximumPoint().getBlockZ());
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (first.contains(x, HEIGHT, z) && second.contains(x, HEIGHT, z)) {
                    return true;
                }
            }
        }
        return false;
    }
}

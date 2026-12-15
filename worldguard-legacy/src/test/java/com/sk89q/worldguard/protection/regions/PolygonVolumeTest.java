package com.sk89q.worldguard.protection.regions;

import com.sk89q.worldedit.BlockVector2D;
import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import static org.junit.Assert.assertEquals;

public class PolygonVolumeTest {
    private static ProtectedPolygonalRegion poly(int bottom, int top, int... coords) {
        List<BlockVector2D> vertices = new ArrayList<BlockVector2D>();
        for (int i = 0; i < coords.length; i += 2) {
            vertices.add(new BlockVector2D(coords[i], coords[i + 1]));
        }
        return new ProtectedPolygonalRegion("poly", vertices, bottom, top);
    }

    @Test public void inMemorySingleVertexRetainsBothHeightLimits() {
        ProtectedPolygonalRegion line = poly(99, 0, 1, 1);
        assertEquals(0, line.getMinimumPoint().getBlockY());
        assertEquals(99, line.getMaximumPoint().getBlockY());
        assertEquals(100, line.volume());
        org.junit.Assert.assertTrue(line.contains(1, 99, 1));
        org.junit.Assert.assertFalse(line.contains(1, 100, 1));
    }

    @Test(expected=IllegalArgumentException.class) public void emptyPolygonHasNoBounds() {
        poly(0, 99);
    }

    @Test public void includesCornersEdgesAndBothYLevels() {
        assertEquals(30, poly(5, 4, 1, 2, 5, 2, 5, 4, 1, 4).volume());
        assertEquals(6, poly(1, 1, -2, 0, 0, 0, 0, 2).volume());
        assertEquals(3, poly(1, 1, 0, 0, 1, 0, 2, 0).volume());
    }

    @Test public void matchesContainsEvenWithCrossingsAndRepeatedVertices() {
        Random random = new Random(0x1a88);
        for (int t = 0; t < 250; t++) {
            int[] coords = new int[6 + 2 * random.nextInt(7)];
            for (int j = 0; j < coords.length; j++) coords[j] = random.nextInt(51) - 25;
            ProtectedPolygonalRegion shape = poly(-1, 1, coords);
            int blocks = 0;
            for (int x = -25; x <= 25; x++) {
                for (int z = -25; z <= 25; z++) {
                    if (shape.contains(x, 0, z)) blocks += 3;
                }
            }
            assertEquals(java.util.Arrays.toString(coords), blocks, shape.volume());
        }
    }

    @Test(timeout = 5000) public void countsLongThinAndOversizePolygonsWithoutEnumeratingBlocks() {
        int n = 30000000;
        // One block per interior column and two blocks at each end.
        assertEquals(n + 3, poly(0, 0, 0, 0, n, 1, n, 2, 0, 1).volume());
        assertEquals(Integer.MAX_VALUE, poly(0, 255, -n, -n, n, -n, 0, n).volume());
        assertEquals(Integer.MAX_VALUE, poly(Integer.MIN_VALUE, Integer.MAX_VALUE, 0, 0, 0, 1, 1, 0).volume());
    }
}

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

package com.sk89q.worldguard.protection;

import com.google.common.base.Predicate;
import com.sk89q.worldedit.BlockVector;
import com.sk89q.worldedit.BlockVector2D;
import com.sk89q.worldedit.Vector;
import com.sk89q.worldedit.Vector2D;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.managers.index.ChunkHashTable;
import com.sk89q.worldguard.protection.managers.index.PriorityRTreeIndex;
import com.sk89q.worldguard.protection.managers.storage.MemoryRegionDatabase;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedPolygonalRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class PriorityRTreeIndexTest extends RegionOverlapTest {

    @Override
    protected RegionManager createRegionManager() throws Exception {
        return new RegionManager(new MemoryRegionDatabase(), new PriorityRTreeIndex.Factory(), getFlagRegistry());
    }

    @Test
    public void testCachedPolygonQueriesUseTheSameBlockAsColdQueries() throws Exception {
        ChunkHashTable index = new ChunkHashTable(new PriorityRTreeIndex());
        ProtectedRegion polygon = new ProtectedPolygonalRegion("polygon", Arrays.asList(
                new BlockVector2D(12, 3), new BlockVector2D(16, 3),
                new BlockVector2D(16, 7), new BlockVector2D(12, 7)), 60, 70);
        ProtectedRegion adjacent = new ProtectedCuboidRegion("adjacent",
                new BlockVector(12, 60, 3), new BlockVector(15, 70, 7));
        Vector boundary = new Vector(16, 64, 5);
        Vector fractional = new Vector(15.8, 64.2, 5.6);

        try {
            index.addAll(Arrays.asList(polygon, adjacent));
            assertEquals(Collections.singleton(polygon), containing(index, boundary));
            assertEquals(new HashSet<ProtectedRegion>(Arrays.asList(polygon, adjacent)), containing(index, fractional));

            index.bias(new Vector2D(0, 0));
            index.bias(new Vector2D(1, 0));
            assertTrue(index.awaitCompletion(5, TimeUnit.SECONDS));
            assertEquals(Collections.singleton(polygon), containing(index, boundary));
            assertEquals(new HashSet<ProtectedRegion>(Arrays.asList(polygon, adjacent)), containing(index, fractional));

            final AtomicInteger visits = new AtomicInteger();
            index.applyContaining(fractional, new Predicate<ProtectedRegion>() {
                @Override
                public boolean apply(ProtectedRegion region) {
                    visits.incrementAndGet();
                    return false;
                }
            });
            assertEquals(1, visits.get());
        } finally {
            index.close();
        }
        index.bias(new Vector2D(1, 0));
        assertEquals(Collections.singleton(polygon), containing(index, boundary));
    }

    @Test
    public void testResultSetIsAnImmutableSnapshot() {
        Set<ProtectedRegion> input = new HashSet<ProtectedRegion>(Arrays.asList(courtyard, fountain));
        RegionResultSet result = new RegionResultSet(input, null);
        input.clear();

        assertEquals(2, result.getRegions().size());
        assertEquals(result.size(), result.getRegions().size());
        try {
            result.getRegions().clear();
            fail("A caller could clear the shared result");
        } catch (UnsupportedOperationException expected) {
            assertEquals(2, result.size());
        }
    }

    @Test
    public void testChangingIndexedBoundsRefreshesTreeAndChunkLookup() throws Exception {
        ChunkHashTable index = new ChunkHashTable(new PriorityRTreeIndex());
        ProtectedCuboidRegion cuboid = new ProtectedCuboidRegion("resized",
                new BlockVector(2, 60, 2), new BlockVector(4, 70, 4));
        Vector outsideOriginal = new Vector(25, 64, 3);
        try {
            index.add(cuboid);
            for (int i = 0; i < 40; i++) {
                index.add(new ProtectedCuboidRegion("far-" + i, new BlockVector(-80 - i, 60, 0),
                        new BlockVector(-80 - i, 70, 2)));
            }
            index.bias(new Vector2D(1, 0));
            assertTrue(index.awaitCompletion(5, TimeUnit.SECONDS));
            assertTrue(containing(index, outsideOriginal).isEmpty());

            cuboid.setMaximumPoint(new BlockVector(30, 70, 4));
            assertEquals(Collections.singleton(cuboid), containing(index, outsideOriginal));
            assertTrue(index.awaitCompletion(5, TimeUnit.SECONDS));
            assertEquals(Collections.singleton(cuboid), containing(index, outsideOriginal));
        } finally {
            index.close();
        }
    }

    private static Set<ProtectedRegion> containing(ChunkHashTable index, Vector position) {
        final Set<ProtectedRegion> result = new HashSet<ProtectedRegion>();
        index.applyContaining(position, new Predicate<ProtectedRegion>() {
            @Override
            public boolean apply(ProtectedRegion region) {
                result.add(region);
                return true;
            }
        });
        return result;
    }

}

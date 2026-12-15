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

package com.sk89q.worldguard.protection.managers.storage.sql;

import com.sk89q.worldedit.BlockVector;
import com.sk89q.worldedit.BlockVector2D;
import com.sk89q.worldguard.protection.flags.registry.SimpleFlagRegistry;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.managers.index.HashMapIndex;
import com.sk89q.worldguard.protection.managers.storage.StorageException;
import com.sk89q.worldguard.protection.regions.GlobalProtectedRegion;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedPolygonalRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.util.sql.DataSourceConfig;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.InputStream;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.List;
import java.util.Scanner;
import java.util.UUID;

import static org.junit.Assert.*;

/** Exercises storage queries locally with the bundled SQLite schema and a private fixture. */
public class SqlStorageTest {
    @Rule public TemporaryFolder directory = new TemporaryFolder();

    private SQLDriver driver;
    private final List<BlockVector2D> points = Arrays.asList(
            new BlockVector2D(0, 0), new BlockVector2D(3, 0), new BlockVector2D(1, 3));

    @Before public void setUp() throws Exception {
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException missing) {
            Assume.assumeNoException(missing);
        }
        final String url = "jdbc:sqlite:" + directory.newFile().getAbsolutePath();
        driver = new SQLDriver(new DataSourceConfig(url, "", "", "test_")) {
            @Override synchronized void initialize() {
                // The fixture loads the schema directly, bypassing MySQL migrations.
            }

            @Override Connection getConnection() throws SQLException {
                Connection connection = DriverManager.getConnection(url);
                try (Statement statement = connection.createStatement()) {
                    statement.execute("PRAGMA foreign_keys = ON");
                    statement.execute("PRAGMA reverse_unordered_selects = ON");
                }
                return connection;
            }
        };
        try (InputStream script = getClass().getResourceAsStream("/migrations/region/sqlite/V1__Initial.sql");
             Scanner scanner = new Scanner(script, "UTF-8").useDelimiter(";");
             Connection connection = driver.getConnection();
             Statement statement = connection.createStatement()) {
            while (scanner.hasNext()) {
                String sql = scanner.next().trim().replace("${tablePrefix}", "test_");
                if (!sql.isEmpty()) {
                    statement.execute(sql);
                }
            }
        }
    }

    private void execute(String sql) throws SQLException {
        try (Connection connection = driver.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private RegionManager load() throws StorageException {
        RegionManager manager = new RegionManager(driver.get("world"), new HashMapIndex.Factory(),
                new SimpleFlagRegistry());
        manager.load();
        return manager;
    }

    private RegionManager savedPolygon() throws StorageException {
        RegionManager manager = load();
        manager.addRegion(new ProtectedPolygonalRegion("town", points, 2, 3));
        manager.save();
        return manager;
    }

    @Test public void vertexOrderSurvivesAnUnorderedDatabaseScan() throws Exception {
        savedPolygon();
        assertEquals(points, load().getRegion("town").getPoints());
    }

    @Test public void badPolygonCannotReplaceLiveRegions() throws Exception {
        RegionManager manager = savedPolygon();
        ProtectedRegion previous = manager.getRegion("town");
        execute("DELETE FROM test_region_poly2d_point WHERE id = 2");
        try {
            manager.load();
            fail("Reloaded an incomplete polygon");
        } catch (StorageException expected) {
            assertSame(previous, manager.getRegion("town"));
        }
    }

    @Test public void failedQueryReportsLoadFailure() throws Exception {
        RegionManager manager = savedPolygon();
        execute("DROP TABLE test_region_flag");
        try {
            manager.load();
            fail("Reloaded with missing flag table");
        } catch (StorageException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("load"));
            assertTrue(manager.hasRegion("town"));
        }
    }

    @Test public void invalidPolygonSaveRollsBack() throws Exception {
        RegionManager manager = savedPolygon();
        manager.addRegion(new ProtectedPolygonalRegion("town", points.subList(0, 2), 2, 3));
        try {
            manager.saveChanges();
            fail("Saved an incomplete polygon");
        } catch (StorageException expected) {
            assertEquals(3, load().getRegion("town").getPoints().size());
        }
    }

    @Test public void preserveOwnerUuidOnFailedReload() throws Exception {
        RegionManager manager = load();
        ProtectedRegion region = new GlobalProtectedRegion("home");
        region.getOwners().addPlayer(UUID.fromString("4e8f6205-aed1-4bda-a25e-2dc7346bc923"));
        manager.addRegion(region);
        manager.save();
        manager = load();
        assertEquals(region.getOwners().getUniqueIds(), manager.getRegion("home").getOwners().getUniqueIds());
        execute("UPDATE test_user SET uuid = '1-2-3-4-5'");
        try {
            manager.load();
            fail("Loaded an invalid UUID");
        } catch (StorageException expected) {
            assertEquals(region.getOwners().getUniqueIds(), manager.getRegion("home").getOwners().getUniqueIds());
        }
    }

    @Test public void missingCuboidDataCannotClearAPreviousLoad() throws Exception {
        RegionManager manager = load();
        ProtectedRegion region = new ProtectedCuboidRegion("town",
                new BlockVector(-5, 60, 2), new BlockVector(5, 80, 8));
        manager.addRegion(region);
        manager.save();
        assertEquals(region.getMinimumPoint(), load().getRegion("town").getMinimumPoint());
        execute("DELETE FROM test_region_cuboid");
        try {
            manager.load();
            fail("Lost a cuboid with a missing geometry row");
        } catch (StorageException expected) {
            assertSame(region, manager.getRegion("town"));
        }
    }

    @Test public void missingPolygonDataCannotClearAPreviousLoad() throws Exception {
        RegionManager manager = savedPolygon();
        ProtectedRegion region = manager.getRegion("town");
        execute("DELETE FROM test_region_poly2d");
        try {
            manager.load();
            fail("Lost a polygon with a missing geometry row");
        } catch (StorageException expected) {
            assertSame(region, manager.getRegion("town"));
        }
    }

    @Test public void deleteLegacyMixedCaseId() throws Exception {
        savedPolygon();
        execute("UPDATE test_region SET id = 'Town' WHERE id = 'town'");
        RegionManager manager = load();
        assertTrue(manager.hasRegion("town"));
        manager.removeRegion("town");
        assertTrue(manager.saveChanges());
        assertFalse(load().hasRegion("town"));
    }

    @Test public void mixedCaseUpdateKeepsGeometryDomainsAndParent() throws Exception {
        savedPolygon();
        execute("UPDATE test_region SET id = 'Town' WHERE id = 'town'");
        RegionManager manager = load();
        ProtectedRegion town = manager.getRegion("town");
        town.setPriority(42);
        town.getOwners().addGroup("builders");
        ProtectedRegion child = new GlobalProtectedRegion("child");
        child.setParent(town);
        manager.addRegion(child);
        assertTrue(manager.saveChanges());
        manager = load();
        assertEquals(2, manager.size());
        assertEquals(42, manager.getRegion("town").getPriority());
        assertEquals(points, manager.getRegion("town").getPoints());
        assertTrue(manager.getRegion("town").getOwners().getGroups().contains("builders"));
        assertSame(manager.getRegion("town"), manager.getRegion("child").getParent());

        manager.addRegion(new ProtectedCuboidRegion("town",
                new BlockVector(3, 4, 5), new BlockVector(10, 11, 12)));
        manager.save();
        manager = load();
        assertEquals(new BlockVector(3, 4, 5), manager.getRegion("town").getMinimumPoint());
        assertSame(manager.getRegion("town"), manager.getRegion("child").getParent());
    }

    private void assertFailedReload(RegionManager manager) throws StorageException {
        ProtectedRegion previous = manager.getRegion("town");
        try {
            manager.load();
            fail("Expected invalid SQL data to stop the reload");
        } catch (StorageException expected) {
            assertSame(previous, manager.getRegion("town"));
        }
    }

    @Test public void conflictingNamesPreservedOnLoadAndSave() throws Exception {
        RegionManager manager = savedPolygon();
        execute("INSERT INTO test_region (id, world_id, type, priority) " +
                "SELECT 'Town', world_id, 'global', 12 FROM test_region WHERE id = 'town'");
        assertFailedReload(manager);
        manager.getRegion("town").setPriority(4);
        try {
            manager.save();
            fail("Overwrote a conflicting SQL region");
        } catch (StorageException expected) {
            assertTrue(manager.getRegion("town").isDirty());
        }
        execute("DELETE FROM test_region WHERE id = 'town'");
        assertEquals(12, load().getRegion("town").getPriority());
    }

    @Test public void unsupportedTypeBlocksReload() throws Exception {
        RegionManager manager = savedPolygon();
        execute("UPDATE test_region SET type = 'broken' WHERE id = 'town'");
        assertFailedReload(manager);
    }

    @Test public void missingParentBlocksReload() throws Exception {
        RegionManager manager = savedPolygon();
        execute("UPDATE test_region SET parent = 'absent' WHERE id = 'town'");
        assertFailedReload(manager);
    }

    @Test public void circularParentBlocksReload() throws Exception {
        RegionManager manager = savedPolygon();
        execute("UPDATE test_region SET parent = 'town' WHERE id = 'town'");
        assertFailedReload(manager);
    }

    @Test public void bulkFailureCanBeCorrectedAndRetried() throws Exception {
        RegionManager manager = savedPolygon();
        manager.setRegions(Arrays.<ProtectedRegion>asList(
                new ProtectedPolygonalRegion("bad", points.subList(0, 2), 2, 3)));
        try {
            manager.saveChanges();
            fail("Expected a failed bulk save");
        } catch (StorageException expected) {
            assertTrue(load().hasRegion("town"));
        }
        manager.removeRegion("bad");
        manager.addRegion(new GlobalProtectedRegion("next"));
        assertTrue(manager.saveChanges());
        assertFalse(load().hasRegion("town"));
        assertTrue(load().hasRegion("next"));
        assertFalse(manager.saveChanges());
    }

    @Test public void temporaryReplacementDeletesSqlRow() throws Exception {
        RegionManager manager = savedPolygon();
        manager.addRegion(new ProtectedCuboidRegion("town", true,
                new BlockVector(0, 0, 0), new BlockVector(1, 1, 1)));
        assertTrue(manager.saveChanges());
        assertFalse(load().hasRegion("town"));
        manager.removeRegion("town");
        assertFalse(manager.saveChanges());
    }

    private static ProtectedRegion temporary(String id) {
        return new ProtectedCuboidRegion(id, true, new BlockVector(1, 1, 1), new BlockVector(3, 3, 3));
    }

    @Test public void replacingIndirectParentCannotLeaveAnOrphanOnDisk() throws Exception {
        RegionManager manager = load();
        ProtectedRegion former = new GlobalProtectedRegion("former");
        ProtectedRegion bridge = temporary("bridge");
        ProtectedRegion child = new GlobalProtectedRegion("child");
        ProtectedRegion next = new GlobalProtectedRegion("next");
        bridge.setParent(former);
        child.setParent(bridge);
        manager.addRegion(child);
        manager.addRegion(next);
        assertTrue(manager.saveChanges());
        assertEquals("former", load().getRegion("child").getParent().getId());
        ProtectedRegion replacement = temporary("former");
        replacement.setParent(next);
        manager.addRegion(replacement);
        assertSame(replacement, bridge.getParent());
        assertTrue(manager.saveChanges());
        RegionManager restored = load();
        assertFalse(restored.hasRegion("former"));
        assertEquals("next", restored.getRegion("child").getParent().getId());
        assertFalse(manager.saveChanges());
    }

    @Test public void reparentingOnlyATemporaryAncestorUpdatesEveryPersistentChild() throws Exception {
        RegionManager manager = load();
        ProtectedRegion first = new GlobalProtectedRegion("first");
        ProtectedRegion second = new GlobalProtectedRegion("second");
        ProtectedRegion bridge = temporary("bridge");
        ProtectedRegion nested = temporary("nested");
        bridge.setParent(first);
        nested.setParent(bridge);
        manager.addRegion(second);
        for (String id : Arrays.asList("child", "sibling")) {
            ProtectedRegion child = new GlobalProtectedRegion(id);
            child.setParent(nested);
            manager.addRegion(child);
        }
        manager.save();
        assertFalse(manager.saveChanges());
        bridge.setParent(second);
        assertTrue(manager.getRegion("child").isDirty());
        assertTrue(manager.saveChanges());
        RegionManager restored = load();
        assertSame(restored.getRegion("second"), restored.getRegion("child").getParent());
        assertSame(restored.getRegion("second"), restored.getRegion("sibling").getParent());
        bridge.clearParent();
        assertTrue(manager.saveChanges());
        assertNull(load().getRegion("child").getParent());
        assertFalse(manager.saveChanges());
    }
}

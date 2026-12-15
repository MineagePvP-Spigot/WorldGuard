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

package com.sk89q.worldguard.protection.managers;

import com.sk89q.worldedit.BlockVector;
import com.sk89q.worldedit.BlockVector2D;
import com.sk89q.worldguard.protection.flags.registry.SimpleFlagRegistry;
import com.sk89q.worldguard.protection.managers.index.HashMapIndex;
import com.sk89q.worldguard.protection.managers.storage.StorageException;
import com.sk89q.worldguard.protection.managers.storage.file.YamlRegionFile;
import com.sk89q.worldguard.protection.regions.GlobalProtectedRegion;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedPolygonalRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.Locale;
import java.util.UUID;

import static org.junit.Assert.*;

public class RegionStorageTest {
    @Rule public TemporaryFolder directory = new TemporaryFolder();

    private File file() {
        return new File(directory.getRoot(), "regions.yml");
    }

    private RegionManager load() throws StorageException {
        RegionManager manager = new RegionManager(new YamlRegionFile("world", file()),
                new HashMapIndex.Factory(), new SimpleFlagRegistry());
        manager.load();
        return manager;
    }

    private RegionManager withRegion() throws StorageException {
        RegionManager manager = load();
        manager.addRegion(new GlobalProtectedRegion("first"));
        assertTrue(manager.saveChanges());
        return manager;
    }

    private ProtectedRegion temporary(String id) {
        return new ProtectedCuboidRegion(id, true, new BlockVector(0, 0, 0), new BlockVector(1, 1, 1));
    }

    @Test public void regionIdRoundTripsUnderTurkishLocale() throws Exception {
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(new Locale("tr", "TR"));
            RegionManager manager = load();
            manager.addRegion(new GlobalProtectedRegion("CITY"));
            assertTrue(manager.saveChanges());
            assertTrue(load().hasRegion("city"));
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test public void temporaryRegionCannotUndoPendingDeletion() throws Exception {
        RegionManager manager = withRegion();
        manager.removeRegion("first");
        manager.addRegion(temporary("first"));
        assertTrue(manager.saveChanges());
        assertTrue(manager.getRegion("first").isTransient());
        assertFalse(load().hasRegion("first"));
    }

    @Test public void replacingSavedRegionWithTemporaryMatchesFullSave() throws Exception {
        RegionManager manager = withRegion();
        manager.addRegion(temporary("first"));
        assertTrue(manager.saveChanges());
        assertFalse(load().hasRegion("first"));
    }

    @Test public void temporaryRemovalAloneDoesNotTouchStorage() throws Exception {
        RegionManager manager = load();
        manager.addRegion(temporary("preview"));
        manager.removeRegion("preview");
        assertFalse(manager.saveChanges());
        assertFalse(file().exists());
    }

    @Test public void bulkReplacementAndClearSurviveReload() throws Exception {
        RegionManager manager = withRegion();
        manager.setRegions(Collections.<String, ProtectedRegion>singletonMap("second", new GlobalProtectedRegion("second")));
        assertTrue(manager.saveChanges());
        manager = load();
        assertTrue(manager.hasRegion("second"));
        assertFalse(manager.hasRegion("first"));
        assertFalse(manager.saveChanges());
        manager.setRegions(Collections.<ProtectedRegion>emptyList());
        assertTrue(manager.saveChanges());
        assertEquals(0, load().size());
    }

    @Test public void invalidPolygonCannotReplaceLastReadableFile() throws Exception {
        RegionManager manager = withRegion();
        byte[] previous = Files.readAllBytes(file().toPath());
        manager.addRegion(new ProtectedPolygonalRegion("broken", Arrays.asList(
                new BlockVector2D(0, 0), new BlockVector2D(1, 1)), 0, 10));
        try {
            manager.saveChanges();
            fail("Saved a polygon that cannot be loaded");
        } catch (StorageException expected) {
            assertArrayEquals(previous, Files.readAllBytes(file().toPath()));
            assertTrue(manager.hasPendingChanges());
        }
        assertTrue(load().hasRegion("first"));
        manager.removeRegion("broken");
        assertTrue(manager.saveChanges());
        assertFalse(manager.hasPendingChanges());
    }

    @Test public void bulkClearCanRetryAfterConflict() throws Exception {
        RegionManager manager = withRegion();
        byte[] original = Files.readAllBytes(file().toPath());
        manager.setRegions(Collections.<ProtectedRegion>emptyList());
        byte[] other = "regions: {}\n".getBytes(StandardCharsets.UTF_8);
        Files.write(file().toPath(), other);
        try {
            manager.saveChanges();
            fail("Overwrote external changes");
        } catch (StorageException expected) {
            assertArrayEquals(other, Files.readAllBytes(file().toPath()));
            assertTrue(manager.hasPendingChanges());
        }
        Files.write(file().toPath(), original);
        assertTrue(manager.saveChanges());
        assertFalse(manager.saveChanges());
        assertEquals(0, load().size());
    }

    private void rejectDomain(String value) throws Exception {
        RegionManager manager = withRegion();
        ProtectedRegion first = manager.getRegion("first");
        String yaml = "regions:\n  second:\n    type: global\n    priority: 0\n    " + value + "\n";
        Files.write(file().toPath(), yaml.getBytes(StandardCharsets.UTF_8));
        try {
            manager.load();
            fail("Loaded a malformed region domain: " + value);
        } catch (StorageException expected) {
            assertSame(first, manager.getRegion("first"));
        }
    }

    @Test public void shortUuidDoesNotSilentlyTurnIntoDifferentPlayer() throws Exception {
        rejectDomain("owners: {unique-ids: ['1-2-3-4-5']}");
    }

    @Test public void nestedGroupDataCannotTurnIntoNames() throws Exception {
        rejectDomain("members: {groups: [[builders, moderators]]}");
    }

    @Test public void nestedPlayerDataCannotTurnIntoNames() throws Exception {
        rejectDomain("owners: {players: [{name: Alice}]}");
    }

    @Test public void validUuidAndQuotedNumericNameRoundTrip() throws Exception {
        String id = "4E8F6205-AED1-4BDA-A25E-2DC7346BC923";
        String yaml = "regions:\n  first:\n    type: global\n    priority: 0\n"
                + "    owners: {unique-ids: ['" + id + "'], players: ['007']}\n";
        Files.write(file().toPath(), yaml.getBytes(StandardCharsets.UTF_8));
        load().save();
        ProtectedRegion region = load().getRegion("first");
        assertTrue(region.getOwners().getUniqueIds().contains(UUID.fromString(id)));
        assertTrue(region.getOwners().getPlayers().contains("007"));
    }
}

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

import com.google.common.collect.ArrayListMultimap;
import com.google.common.collect.HashBasedTable;
import com.google.common.collect.ListMultimap;
import com.google.common.collect.Table;
import com.sk89q.worldedit.BlockVector;
import com.sk89q.worldedit.BlockVector2D;
import com.sk89q.worldedit.Vector;
import com.sk89q.worldguard.bukkit.lang.Messages;
import com.sk89q.worldguard.domains.DefaultDomain;
import com.sk89q.worldguard.protection.flags.registry.FlagRegistry;
import com.sk89q.worldguard.protection.managers.storage.RegionDatabaseUtils;
import com.sk89q.worldguard.protection.regions.GlobalProtectedRegion;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedPolygonalRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.util.io.Closer;
import com.sk89q.worldguard.util.sql.DataSourceConfig;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.YAMLException;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;

import static com.google.common.base.Preconditions.checkNotNull;

class DataLoader {

    final Connection conn;
    final DataSourceConfig config;
    final int worldId;
    final FlagRegistry flagRegistry;

    private final Map<String, ProtectedRegion> loaded = new HashMap<String, ProtectedRegion>();
    private final Map<ProtectedRegion, String> parentSets = new HashMap<ProtectedRegion, String>();
    private final Yaml yaml = SQLRegionDatabase.createYaml();

    DataLoader(SQLRegionDatabase regionStore, Connection conn, FlagRegistry flagRegistry) throws SQLException {
        checkNotNull(regionStore);

        this.conn = conn;
        this.config = regionStore.getDataSourceConfig();
        this.worldId = regionStore.getWorldId();
        this.flagRegistry = flagRegistry;
    }

    public Set<ProtectedRegion> load() throws SQLException {
        Set<ProtectedRegion> regions = loadRegions(loadPoints());
        for (Entry<ProtectedRegion, String> entry : parentSets.entrySet()) {
            ProtectedRegion child = entry.getKey();
            ProtectedRegion parent = loaded.get(entry.getValue());
            if (parent == null) {
                throw new SQLException(Messages.text("region.storage.parents.unknown", "Unknown region parent: %1%", entry.getValue()));
            }
            try {
                child.setParent(parent);
            } catch (ProtectedRegion.CircularInheritanceException e) {
                throw new SQLException(Messages.text("region.storage.parents.cycle", "Circular inheritance detected! Can't set the parent of '%1%' to parent '%2%'", child.getId(), parent.getId()), e);
            }
        }

        loadFlags();
        loadDomainUsers();
        loadDomainGroups();
        return regions;
    }

    private ListMultimap<String, BlockVector2D> loadPoints() throws SQLException {
        ListMultimap<String, BlockVector2D> points = ArrayListMultimap.create();
        Closer closer = Closer.create();
        try {
            PreparedStatement stmt = closer.register(conn.prepareStatement(
                    "SELECT region_id, x, z FROM " + config.getTablePrefix() + "region_poly2d_point " +
                    "WHERE world_id = " + worldId + " ORDER BY id"));
            ResultSet rs = closer.register(stmt.executeQuery());
            while (rs.next()) {
                points.put(rs.getString("region_id"), new BlockVector2D(rs.getInt("x"), rs.getInt("z")));
            }
            return points;
        } finally {
            closer.closeQuietly();
        }
    }

    // Read every region, including rows with unrecognized types or missing geometry.
    // The raw parent field also lets us distinguish a missing parent from no parent.
    private Set<ProtectedRegion> loadRegions(ListMultimap<String, BlockVector2D> points) throws SQLException {
        Set<ProtectedRegion> regions = new HashSet<ProtectedRegion>();
        String prefix = config.getTablePrefix();
        Closer closer = Closer.create();
        try {
            PreparedStatement stmt = closer.register(conn.prepareStatement(
                    "SELECT r.id, r.type, r.priority, r.parent, " +
                    "       c.region_id AS cuboid_id, c.min_x, c.min_y, c.min_z, c.max_x, c.max_y, c.max_z, " +
                    "       p.region_id AS polygon_id, p.min_y AS poly_min_y, p.max_y AS poly_max_y " +
                    "FROM " + prefix + "region AS r " +
                    "LEFT JOIN " + prefix + "region_cuboid AS c ON c.region_id = r.id AND c.world_id = r.world_id " +
                    "LEFT JOIN " + prefix + "region_poly2d AS p ON p.region_id = r.id AND p.world_id = r.world_id " +
                    "WHERE r.world_id = " + worldId));
            ResultSet rs = closer.register(stmt.executeQuery());
            while (rs.next()) {
                String id = rs.getString("id");
                ProtectedRegion region = readRegion(rs, id, points);
                region.setPriority(rs.getInt("priority"));
                // ProtectedRegion normalizes IDs, but SQL references use the stored spelling.
                if (!regions.add(region)) {
                    throw SQLRegionDatabase.duplicateId(id);
                }
                loaded.put(id, region);
                String parentId = rs.getString("parent");
                if (parentId != null) {
                    parentSets.put(region, parentId);
                }
            }
            return regions;
        } finally {
            closer.closeQuietly();
        }
    }

    private ProtectedRegion readRegion(ResultSet row, String id, ListMultimap<String, BlockVector2D> points) throws SQLException {
        String type = row.getString("type");
        if ("global".equals(type)) {
            return new GlobalProtectedRegion(id);
        }
        if ("cuboid".equals(type)) {
            requireGeometry(row, "cuboid_id", id);
            Vector pt1 = new Vector(row.getInt("min_x"), row.getInt("min_y"), row.getInt("min_z"));
            Vector pt2 = new Vector(row.getInt("max_x"), row.getInt("max_y"), row.getInt("max_z"));
            BlockVector min = Vector.getMinimum(pt1, pt2).toBlockVector();
            BlockVector max = Vector.getMaximum(pt1, pt2).toBlockVector();
            return new ProtectedCuboidRegion(id, min, max);
        }
        if ("poly2d".equals(type)) {
            requireGeometry(row, "polygon_id", id);
            List<BlockVector2D> vertices = points.get(id);
            if (vertices.size() < 3) {
                throw new SQLException(Messages.text("region.storage.sql.bad-polygon", "Region '%1%' has %2% points. A polygon needs at least three.", id, vertices.size()));
            }
            return new ProtectedPolygonalRegion(id, vertices, row.getInt("poly_min_y"), row.getInt("poly_max_y"));
        }
        throw new SQLException(Messages.text("region.storage.sql.unknown-region-type", "Unknown type of region in the database: %1%", type));
    }

    private void requireGeometry(ResultSet row, String column, String id) throws SQLException {
        if (row.getString(column) == null) {
            throw new SQLException(Messages.text("region.storage.sql.missing-geometry", "Missing geometry for region '%1%'", id));
        }
    }

    private void loadFlags() throws SQLException {
        Closer closer = Closer.create();
        try {
            PreparedStatement stmt = closer.register(conn.prepareStatement(
                    "SELECT region_id, flag, value " +
                    "FROM " + config.getTablePrefix() + "region_flag " +
                    "WHERE world_id = " + worldId +
                    " AND region_id IN " +
                        "(SELECT id FROM " +
                        config.getTablePrefix() + "region " +
                        "WHERE world_id = " + worldId + ")"));

            ResultSet rs = closer.register(stmt.executeQuery());

            Table<String, String, Object> data = HashBasedTable.create();
            while (rs.next()) {
                data.put(
                        rs.getString("region_id"),
                        rs.getString("flag"),
                        unmarshalFlagValue(rs.getString("value")));
            }

            for (Entry<String, Map<String, Object>> entry : data.rowMap().entrySet()) {
                ProtectedRegion region = loaded.get(entry.getKey());
                region.setFlags(flagRegistry.unmarshal(entry.getValue(), true));
            }
        } finally {
            closer.closeQuietly();
        }
    }

    private void loadDomainUsers() throws SQLException {
        Closer closer = Closer.create();
        try {
            PreparedStatement stmt = closer.register(conn.prepareStatement(
                    "SELECT p.region_id, u.name, u.uuid, p.owner " +
                    "FROM " + config.getTablePrefix() + "region_players AS p " +
                    "LEFT JOIN " + config.getTablePrefix() + "user AS u " +
                    "          ON (p.user_id = u.id) " +
                    "WHERE p.world_id = " + worldId));

            ResultSet rs = closer.register(stmt.executeQuery());

            while (rs.next()) {
                ProtectedRegion region = loaded.get(rs.getString("region_id"));

                if (region != null) {
                    DefaultDomain domain;

                    if (rs.getBoolean("owner")) {
                        domain = region.getOwners();
                    } else {
                        domain = region.getMembers();
                    }

                    String name = rs.getString("name");
                    String uuid = rs.getString("uuid");

                    if (name != null) {
                        //noinspection deprecation
                        domain.addPlayer(name);
                    } else if (uuid != null) {
                        try {
                            domain.addPlayer(RegionDatabaseUtils.parseStoredUuid(uuid));
                        } catch (IllegalArgumentException e) {
                            throw new SQLException(Messages.text("region.storage.sql.invalid-uuid", "Invalid UUID '%1%' for region '%2%'", uuid, region.getId()), e);
                        }
                    }
                }
            }
        } finally {
            closer.closeQuietly();
        }
    }

    private void loadDomainGroups() throws SQLException {
        Closer closer = Closer.create();
        try {
            PreparedStatement stmt = closer.register(conn.prepareStatement(
                    "SELECT rg.region_id, g.name, rg.owner " +
                    "FROM `" + config.getTablePrefix() + "region_groups` AS rg " +
                    "INNER JOIN `" + config.getTablePrefix() + "group` AS g ON (rg.group_id = g.id) " +
                    // LEFT JOIN is returning NULLS for reasons unknown
                    "AND rg.world_id = " + this.worldId));

            ResultSet rs = closer.register(stmt.executeQuery());

            while (rs.next()) {
                ProtectedRegion region = loaded.get(rs.getString("region_id"));

                if (region != null) {
                    DefaultDomain domain;

                    if (rs.getBoolean("owner")) {
                        domain = region.getOwners();
                    } else {
                        domain = region.getMembers();
                    }

                    domain.addGroup(rs.getString("name"));
                }
            }
        } finally {
            closer.closeQuietly();
        }
    }

    private Object unmarshalFlagValue(String rawValue) {
        try {
            return yaml.load(rawValue);
        } catch (YAMLException e) {
            return String.valueOf(rawValue);
        }
    }

}

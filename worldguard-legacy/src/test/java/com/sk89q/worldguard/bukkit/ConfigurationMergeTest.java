package com.sk89q.worldguard.bukkit;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import java.nio.file.Files;
import java.util.Map;
import static org.junit.Assert.*;

public class ConfigurationMergeTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private WorldGuardConfigurationFile load(String lines) throws Exception {
        File file = tmp.newFile();
        Files.write(file.toPath(), ("regions:\n  " + lines + "\n").getBytes("UTF-8"));
        WorldGuardConfigurationFile cfg = new WorldGuardConfigurationFile(file, false);
        cfg.load();
        return cfg;
    }

    @Test public void doNotGenerateMaterialKeysOnMigration() throws Exception {
        WorldGuardConfigurationFile cfg = load("border-preview: {particle: REDSTONE}");
        ConfigurationManager.readBorderParticle(cfg);
        assertNull(cfg.getProperty("regions.border-preview.material"));
        assertNull(cfg.getProperty("regions.border-preview.material-data"));
    }

    @Test public void limitsInheritAndOverrideIndividually() throws Exception {
        WorldGuardConfigurationFile global = load("max-region-count-per-player: {default: 7, donor: 10, base: 15}");
        WorldGuardConfigurationFile local = load("max-region-count-per-player: {default: 6, donor: 25, vip: 30, local.vip: 9}");
        Map<String, Integer> counts = WorldConfiguration.regionLimits(global, local, 6);
        assertEquals(Integer.valueOf(6), counts.get(null));
        assertEquals(Integer.valueOf(25), counts.get("donor"));
        assertEquals(Integer.valueOf(15), counts.get("base"));
        assertEquals(Integer.valueOf(30), counts.get("vip"));
        assertEquals(Integer.valueOf(9), counts.get("local.vip"));
    }

    @Test(expected=IllegalArgumentException.class) public void rejectInvalidRankLimit() throws Exception {
        WorldConfiguration.regionLimits(load("max-region-count-per-player: {default: 7}"),
                load("max-region-count-per-player: {vip: 4294967295}"), 7);
    }
}

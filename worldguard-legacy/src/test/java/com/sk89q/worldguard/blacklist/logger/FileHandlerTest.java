package com.sk89q.worldguard.blacklist.logger;

import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;
import static org.junit.Assert.*;

public class FileHandlerTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void monthAndPlayerMatchLogEntry() throws Exception {
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(new Locale("tr", "TR"));
            FileHandler handler = new FileHandler("%Y-%m-%d/%w/%u/%%", "ISLAND", Logger.getAnonymousLogger());
            Method method = FileHandler.class.getDeclaredMethod("buildPath", String.class);
            method.setAccessible(true);
            String actual = (String) method.invoke(handler, "IVY");
            String date = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date());
            assertEquals(date + "/island/ivy/%", actual);
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test public void writerCacheKeepsRecentlyUsedFilesAndClosesOnShutdown() throws Exception {
        FileHandler handler = new FileHandler(new File(tmp.getRoot(), "%u.log").getPath(), 2,
                "world", Logger.getAnonymousLogger());
        Method log = FileHandler.class.getDeclaredMethod("log", String.class, String.class, String.class);
        log.setAccessible(true);
        Field writers = FileHandler.class.getDeclaredField("writers");
        writers.setAccessible(true);
        Map<?, ?> cache = (Map<?, ?>) writers.get(handler);
        try {
            for (String name : new String[]{"alice", "bob", "alice", "zara"}) {
                log.invoke(handler, name, "log", null);
            }
            assertEquals(2, cache.size());
            assertTrue(cache.containsKey(new File(tmp.getRoot(), "alice.log").getPath()));
            assertFalse(cache.containsKey(new File(tmp.getRoot(), "bob.log").getPath()));
        } finally {
            handler.close();
        }
        assertTrue(cache.isEmpty());
    }
}

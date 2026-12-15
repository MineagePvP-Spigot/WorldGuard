package com.sk89q.worldguard.blacklist;

import org.junit.Test;
import static org.junit.Assert.*;

public class BlacklistEntryTest {
    @Test public void blankRuleHasNoIgnoredGroups() {
        assertArrayEquals(new String[0], new BlacklistEntry(null).getIgnoreGroups());
    }

    @Test public void blankRuleHasNoIgnoredPermissions() {
        assertArrayEquals(new String[0], new BlacklistEntry(null).getIgnorePermissions());
    }
}

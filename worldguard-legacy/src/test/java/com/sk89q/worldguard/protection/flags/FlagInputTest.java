package com.sk89q.worldguard.protection.flags;

import org.bukkit.command.CommandSender;
import org.junit.Test;
import java.lang.reflect.Constructor;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import static org.junit.Assert.*;

public class FlagInputTest {
    private FlagContext input(String text) throws Exception {
        Constructor<FlagContext> ctor = FlagContext.class.getDeclaredConstructor(CommandSender.class, String.class, Map.class);
        ctor.setAccessible(true);
        return ctor.newInstance(null, text, Collections.emptyMap());
    }

    @Test public void finiteNumbersRespectTypeAndBounds() {
        IntegerFlag integer = new IntegerFlag("count");
        assertEquals(Integer.valueOf(-4), integer.unmarshal(-4L));
        assertEquals(Integer.valueOf(4), integer.unmarshal(4.0));
        assertNull(integer.unmarshal(7.5));
        assertNull(integer.unmarshal(2147483648L));
        assertNull(integer.unmarshal(Double.NaN));
    }

    @Test public void decimalFlagsIgnoreNonFiniteData() {
        DoubleFlag decimal = new DoubleFlag("health");
        assertNull(decimal.unmarshal(Double.NaN));
        assertNull(decimal.unmarshal(Double.POSITIVE_INFINITY));
        assertEquals(Double.valueOf(1.75), decimal.unmarshal(1.75));
    }

    @Test(expected=InvalidFlagFormat.class) public void rejectOverflowAtInput() throws Exception {
        new DoubleFlag("health").parseInput(input("1e400"));
    }

    @Test public void vectorDoesNotReplaceInvalidPositionsWithZero() {
        VectorFlag vector = new VectorFlag("point");
        Map<String, Object> point = new HashMap<String, Object>();
        point.put("x", 1); point.put("y", 2); point.put("z", "unknown");
        assertNull(vector.unmarshal(point));
        point.put("z", Double.NEGATIVE_INFINITY);
        assertNull(vector.unmarshal(point));
        point.put("z", -2.75);
        assertEquals(-2.75, vector.unmarshal(point).getZ(), 0);
    }

    @Test(expected=InvalidFlagFormat.class) public void rejectTrailingSeparator() throws Exception {
        new VectorFlag("point").parseInput(input("1,2,3,"));
    }

    @Test(expected=InvalidFlagFormat.class) public void rejectNonFiniteVector() throws Exception {
        new VectorFlag("point").parseInput(input("1,NaN,3"));
    }

    @Test public void newlineEscapeCanBeQuoted() throws Exception {
        StringFlag text = new StringFlag("greeting");
        assertEquals("a\nb", text.parseInput(input("a\\nb")));
        assertEquals("a\\nb", text.parseInput(input("a\\\\nb")));
        assertEquals("one\\two", text.parseInput(input("one\\two")));
    }
}

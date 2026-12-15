package com.sk89q.worldguard.domains;
import java.util.Locale;
import org.junit.Test;
import static org.junit.Assert.*;
public class LocaleTest {
    @Test public void canonicalNamesDoNotDependOnServerLanguage() {
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(new Locale("tr", "TR"));
            DefaultDomain domain = new DefaultDomain();
            domain.addGroup("VIP");
            domain.addPlayer("IVY");
            assertTrue(domain.getGroups().contains("vip"));
            assertTrue(domain.contains("ivy"));
            domain.removeGroup("vip");
            domain.removePlayer("ivy");
            assertEquals(0, domain.size());
        } finally {
            Locale.setDefault(original);
        }
    }
}

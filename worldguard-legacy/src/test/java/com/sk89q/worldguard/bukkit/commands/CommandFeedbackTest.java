package com.sk89q.worldguard.bukkit.commands;

import com.sk89q.minecraft.util.commands.Command;
import com.sk89q.minecraft.util.commands.CommandException;
import com.sk89q.worldguard.bukkit.commands.region.RegionCommands;
import com.sk89q.worldguard.bukkit.lang.Messages;
import com.sk89q.worldguard.util.profiler.SamplerBuilder;
import com.sk89q.worldguard.util.task.FutureForwardingTask;
import com.sk89q.worldguard.util.task.SimpleSupervisor;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.junit.After;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class CommandFeedbackTest {

    @After
    public void restoreMessages() {
        Messages.use(Collections.<String, String>emptyMap());
    }

    private static String arguments(String name) {
        WorldGuardCommandManager manager = new WorldGuardCommandManager(null);
        for (Method method : RegionCommands.class.getDeclaredMethods()) {
            Command command = method.getAnnotation(Command.class);
            if (command != null && name.equals(command.aliases()[0])) {
                return manager.getArguments(command).toString();
            }
        }
        throw new AssertionError(name);
    }

    @Test
    public void defaultUsageShowsEachSwitchOnce() {
        assertEquals("<-ng> <id> <owners>", arguments("define"));
        assertEquals("<-c,-s> <id>", arguments("teleport"));
        assertEquals("<-w world> <-p owner <-n>> <-i id-filter> <-s> <page>", arguments("list"));
    }

    @Test
    public void legacyUsagePreservesCustomTextAndMissingSwitches() {
        Messages.use(Collections.singletonMap("command-usage.define", "<id> <owner1 <owner2 <owners>"));
        assertEquals("<-ng> <id> <owners>", arguments("define"));
        Messages.use(Collections.singletonMap("help.define.arguments", "[-g] <zone> <owner>"));
        assertEquals("<-n> <-g> <zone> <owner>", arguments("define"));
        Messages.use(Collections.singletonMap("command-usage.teleport", "[-c | -s] <region>"));
        assertEquals("<-c,-s> <region>", arguments("teleport"));
    }

    @Test
    public void coloredUsagePreservesFormattingWithoutDuplicatingSwitches() {
        Messages.use(Collections.singletonMap("command-usage.teleport", "<&e-c&r,&e-s&r> <zone>"));
        assertEquals("<\u00a7e-c\u00a7r,\u00a7e-s\u00a7r> <zone>", arguments("teleport"));
        Messages.use(Collections.singletonMap("help.define.arguments", "[&a-g&r] <zone>"));
        assertEquals("<-n> <\u00a7a-g\u00a7r> <zone>", arguments("define"));
    }

    @Test
    public void macroFormattingPreservesBothAlphabetsAndUnknownCodes() {
        String legacy = "rRyYgGcCbBpP012wklmnox";
        String codes = "c4e6a2b391d5087fklmnor";
        for (int i = 0; i < legacy.length(); i++) {
            assertEquals("\u00a7" + codes.charAt(i), CommandUtils.replaceColorMacros("`" + legacy.charAt(i)));
        }
        for (ChatColor color : ChatColor.values()) {
            assertEquals(color.toString(), CommandUtils.replaceColorMacros("&" + color.getChar()));
        }
        assertEquals("A\u00a7cB\u00a7r\u00a7r&Z`q&", CommandUtils.replaceColorMacros("A`rB&x`x&Z`q&"));
        String plain = "plain text";
        assertSame(plain, CommandUtils.replaceColorMacros(plain));
    }

    @Test
    public void stoppedProfileReleasesSupervisorBeforeReload() throws Exception {
        WorldGuardCommands commands = new WorldGuardCommands(null);
        SimpleSupervisor supervisor = new SimpleSupervisor();
        SamplerBuilder.Sampler sampler = new SamplerBuilder().start();
        try {
            supervisor.monitor(FutureForwardingTask.create(sampler.getFuture(), "profile", null));
            Field active = WorldGuardCommands.class.getDeclaredField("activeSampler");
            active.setAccessible(true);
            active.set(commands, sampler);
            final List<String> output = new ArrayList<String>();
            CommandSender sender = (CommandSender) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{CommandSender.class}, new InvocationHandler() {
                        @Override
                        public Object invoke(Object proxy, Method method, Object[] args) {
                            if ("sendMessage".equals(method.getName())) {
                                output.add((String) args[0]);
                            }
                            return null;
                        }
                    });
            commands.stopProfile(null, sender);
            assertTrue(sampler.getFuture().isCancelled());
            assertTrue(supervisor.getTasks().isEmpty());
            assertEquals(1, output.size());
            try {
                commands.stopProfile(null, sender);
                fail("A stopped profile must not be stopped again");
            } catch (CommandException expected) {
                assertEquals("No CPU profile is currently running.", expected.getMessage());
            }
        } finally {
            sampler.cancel();
        }
    }
}

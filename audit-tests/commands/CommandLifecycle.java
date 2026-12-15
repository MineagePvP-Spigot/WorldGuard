import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.ListeningExecutorService;
import com.google.common.util.concurrent.MoreExecutors;
import com.google.common.util.concurrent.SettableFuture;
import com.sk89q.minecraft.util.commands.CommandContext;
import com.sk89q.minecraft.util.commands.CommandException;
import com.sk89q.minecraft.util.commands.SimpleInjector;
import com.sk89q.worldguard.bukkit.ConfigurationManager;
import com.sk89q.worldguard.bukkit.RegionContainer;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.bukkit.border.BorderPreview;
import com.sk89q.worldguard.bukkit.commands.ProtectionCommands;
import com.sk89q.worldguard.bukkit.commands.WorldGuardCommandManager;
import com.sk89q.worldguard.bukkit.commands.WorldGuardCommands;
import com.sk89q.worldguard.bukkit.commands.task.RegionManagerSaver;
import com.sk89q.worldguard.bukkit.lang.Messages;
import com.sk89q.worldguard.protection.flags.registry.SimpleFlagRegistry;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.managers.index.HashMapIndex;
import com.sk89q.worldguard.protection.managers.storage.file.YamlRegionFile;
import com.sk89q.worldguard.protection.regions.GlobalProtectedRegion;
import com.sk89q.worldguard.util.profiler.SamplerBuilder.Sampler;
import com.sk89q.worldguard.util.task.FutureForwardingTask;
import com.sk89q.worldguard.util.task.SimpleSupervisor;
import com.sk89q.worldguard.util.task.Task;
import org.bukkit.Server;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import sun.reflect.ReflectionFactory;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Standalone JDK 8 check of real command handlers with an empty server and a recording scheduler. */
public final class CommandLifecycle {
    private int scheduled;
    private int cancelled;
    private final List<String> sent = new ArrayList<>();
    private final BlockingQueue<Runnable> feedback = new LinkedBlockingQueue<>();

    private static <T> T stub(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    private static void set(Object target, Class<?> owner, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private void check() throws Exception {
        // JavaPlugin's normal constructor requires a running Bukkit plugin loader.
        WorldGuardPlugin plugin = (WorldGuardPlugin) ReflectionFactory.getReflectionFactory()
                .newConstructorForSerialization(WorldGuardPlugin.class, Object.class.getConstructor()).newInstance();
        SimpleSupervisor supervisor = new SimpleSupervisor();
        set(plugin, WorldGuardPlugin.class, "supervisor", supervisor);
        set(null, WorldGuardPlugin.class, "inst", plugin);
        set(plugin, JavaPlugin.class, "isEnabled", true);
        Thread serverThread = Thread.currentThread();

        BukkitScheduler scheduler = stub(BukkitScheduler.class, (proxy, method, args) -> {
            if (method.getName().equals("cancelTasks") && args[0] == plugin) return null;
            if (method.getName().equals("runTask") && args[0] == plugin) {
                feedback.add((Runnable) args[1]);
                return null;
            }
            require(method.getName().equals("runTaskLater"), "Progress must run on the main server thread");
            require(args[0] == plugin && args[2].equals(20L), "Unexpected progress task owner or delay");
            scheduled++;
            return stub(BukkitTask.class, (task, action, unused) -> {
                if (action.getName().equals("cancel")) {
                    cancelled++;
                }
                return null;
            });
        });
        Server server = stub(Server.class, (proxy, method, args) -> {
            if (method.getName().equals("getScheduler")) return scheduler;
            if (method.getName().equals("getPlayer") && "Missing".equals(args[0])) return null;
            throw new AssertionError("Unexpected server call " + method);
        });
        set(plugin, JavaPlugin.class, "server", server);
        CommandSender sender = stub(CommandSender.class, (proxy, method, args) -> {
            if (method.getName().equals("isOp")) return true;
            require(Thread.currentThread() == serverThread, "Command feedback ran outside the server thread");
            require(method.getName().equals("sendMessage"), "Unexpected sender call " + method);
            sent.add((String) args[0]);
            return null;
        });
        Map<String, String> language = new HashMap<>();
        language.put("Prefix", "WG");
        language.put("command.error.no-matching-player", "Missing player");
        language.put("command.stopprofile.stopped", "Stopped");
        Messages.use(language);

        WorldGuardCommands commands = new WorldGuardCommands(plugin);
        try {
            commands.flushStates(new CommandContext("flushstates Missing"), sender);
            throw new AssertionError("Missing player accepted silently");
        } catch (CommandException expected) {
            require("Missing player".equals(expected.getMessage()), "Missing player did not use lang.yml");
        }
        require(sent.isEmpty(), "Unexpected flushstates success message");

        for (int attempt = 1; attempt <= 3; attempt++) {
            commands.profile(new CommandContext("profile 1"), sender);
            require(supervisor.getTasks().size() == 1, "Expected one monitored profile");
            commands.stopProfile(new CommandContext("stopprofile"), sender);
            require(supervisor.getTasks().isEmpty(), "A stopped profile still blocks reload");
            require(scheduled == attempt && cancelled == attempt, "Profile progress message still pending");
            require(sent.size() == attempt && "WG\u00a7r Stopped".equals(sent.get(attempt - 1)),
                    "Unexpected profile feedback " + sent);
        }
        checkCompletion(commands, plugin, sender);
        checkShutdown(plugin, sender);
    }

    private void checkCompletion(WorldGuardCommands commands, WorldGuardPlugin plugin, CommandSender sender) throws Exception {
        File directory = Files.createTempDirectory("worldguard-profile-").toFile();
        directory.deleteOnExit();
        File output = new File(directory, "profile.txt");
        output.deleteOnExit();
        set(plugin, JavaPlugin.class, "dataFolder", directory);
        Field active = WorldGuardCommands.class.getDeclaredField("activeSampler");
        active.setAccessible(true);
        for (String expected : new String[]{"CPU profiling data written", "Failed to write CPU profiling data", "CPU profiling failed."}) {
            commands.profile(new CommandContext("profile 1"), sender);
            Sampler sampler = (Sampler) active.get(commands);
            if (expected.equals("CPU profiling failed.")) {
                Thread worker = new Thread(() -> {
                    ((SettableFuture<Sampler>) sampler.getFuture()).setException(new CommandException("test"));
                    sampler.cancel();
                });
                worker.start();
                worker.join();
            } else {
                // Skip the one-minute wait while retaining the real timer thread and file writer.
                synchronized (sampler) {
                    set(sampler, Sampler.class, "endTime", 0L);
                }
            }
            Runnable response = feedback.poll(3, TimeUnit.SECONDS);
            require(response != null && sent.size() == 3, "Missing scheduled response for " + expected);
            response.run();
            require(sent.remove(3).contains(expected), "Wrong profile message for " + expected);
            // Using a regular file as the data directory makes the next write fail.
            require(output.isFile(), "Profile file missing when success was delivered");
            set(plugin, JavaPlugin.class, "dataFolder", output);
        }
    }

    private void checkShutdown(WorldGuardPlugin plugin, CommandSender sender) throws Exception {
        WorldGuardCommandManager manager = new WorldGuardCommandManager(plugin);
        manager.setInjector(new SimpleInjector(plugin));
        manager.register(ProtectionCommands.class);
        set(plugin, WorldGuardPlugin.class, "commands", manager);
        Constructor<RegionContainer> constructor = RegionContainer.class.getDeclaredConstructor(WorldGuardPlugin.class);
        constructor.setAccessible(true);
        set(plugin, WorldGuardPlugin.class, "regionContainer", constructor.newInstance(plugin));
        set(plugin, WorldGuardPlugin.class, "configuration", new ConfigurationManager(plugin));
        set(plugin, WorldGuardPlugin.class, "borderPreview", new BorderPreview(plugin));
        ListeningExecutorService worker = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor());
        set(plugin, WorldGuardPlugin.class, "executorService", worker);

        manager.execute("wg", new String[]{"profile", "10"}, sender, sender);
        Task<?> profile = plugin.getSupervisor().getTasks().get(0);
        CountDownLatch profileDone = new CountDownLatch(1);
        profile.addListener(profileDone::countDown, MoreExecutors.sameThreadExecutor());

        File directory = Files.createTempDirectory("worldguard-shutdown-").toFile();
        directory.deleteOnExit();
        File file = new File(directory, "regions.yml");
        file.deleteOnExit();
        RegionManager regions = new RegionManager(new YamlRegionFile("world", file),
                new HashMapIndex.Factory(), new SimpleFlagRegistry());
        regions.addRegion(new GlobalProtectedRegion("saved"));
        CountDownLatch releaseSave = new CountDownLatch(1);
        ListenableFuture<?> save = worker.submit(() -> {
            releaseSave.await();
            return new RegionManagerSaver(regions).call();
        });
        // Even two tasks with identical localized names must be treated independently.
        plugin.getSupervisor().monitor(FutureForwardingTask.create(save, profile.getName(), sender));
        FutureTask<Void> shutdown = new FutureTask<>(plugin::onDisable, null);
        new Thread(shutdown).start();
        try {
            require(profileDone.await(3, TimeUnit.SECONDS) && profile.isCancelled(), "Shutdown waited for the profile");
            require(!save.isDone() && !shutdown.isDone(), "Shutdown did not wait for the region save");
        } finally {
            releaseSave.countDown();
        }
        shutdown.get(3, TimeUnit.SECONDS);
        save.get(3, TimeUnit.SECONDS);
        require(plugin.getSupervisor().getTasks().isEmpty(), "Unfinished tasks after shutdown");
        require(cancelled == scheduled && sent.size() == 3, "Unexpected profile progress or feedback during shutdown");
        RegionManager reloaded = new RegionManager(new YamlRegionFile("world", file),
                new HashMapIndex.Factory(), new SimpleFlagRegistry());
        reloaded.load();
        require(reloaded.hasRegion("saved"), "Pending region save was lost during shutdown");
    }

    public static void main(String[] args) {
        try {
            new CommandLifecycle().check();
            System.out.println("Passed missing-player feedback, three profile cycles, main-thread profile responses, and shutdown with a pending region save");
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}

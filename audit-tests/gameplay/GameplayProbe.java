package com.sk89q.worldguard.bukkit;

import com.sk89q.worldedit.BlockVector;
import com.sk89q.worldguard.session.*;
import com.sk89q.commandbook.CommandBook;
import com.sk89q.commandbook.GodComponent;
import com.zachsthings.libcomponents.bukkit.BasePlugin;
import com.zachsthings.libcomponents.bukkit.BukkitComponent;
import com.zachsthings.libcomponents.ComponentManager;
import com.sk89q.worldguard.session.handler.*;
import com.sk89q.worldguard.LocalPlayer;
import com.sk89q.worldguard.blacklist.Blacklist;
import com.sk89q.worldguard.blacklist.BlacklistEntry;
import com.sk89q.worldguard.blacklist.action.TellAction;
import com.sk89q.worldguard.blacklist.action.KickAction;
import com.sk89q.worldguard.blacklist.action.BanAction;
import com.sk89q.worldguard.blacklist.event.BlockBreakBlacklistEvent;
import com.sk89q.worldguard.blacklist.event.BlacklistEvent;
import com.sk89q.worldguard.blacklist.target.MaterialTarget;
import com.sk89q.worldguard.bukkit.event.DelegateEvent;
import com.sk89q.worldguard.bukkit.cause.Cause;
import com.sk89q.worldguard.bukkit.event.block.BreakBlockEvent;
import com.sk89q.worldguard.bukkit.lang.Messages;
import com.sk89q.worldguard.bukkit.listener.BuildPermissionListener;
import com.sk89q.worldguard.protection.FailedLoadRegionSet;
import org.bukkit.plugin.java.JavaPlugin;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import com.sk89q.worldguard.bukkit.event.block.UseBlockEvent;
import com.sk89q.worldguard.bukkit.event.entity.UseEntityEvent;
import com.sk89q.worldguard.bukkit.internal.TargetMatcherSet;
import com.sk89q.worldguard.bukkit.listener.EventAbstractionListener;
import com.sk89q.worldguard.bukkit.listener.RegionProtectionListener;
import com.sk89q.worldguard.bukkit.listener.WorldGuardBlockListener;
import com.sk89q.worldguard.bukkit.listener.WorldGuardEntityListener;
import com.sk89q.worldguard.bukkit.listener.WorldGuardVehicleListener;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.GlobalRegionManager;
import com.sk89q.worldguard.protection.RegionResultSet;
import com.sk89q.worldguard.protection.flags.DefaultFlag;
import com.sk89q.worldguard.protection.flags.StateFlag.State;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.session.handler.GreetingFlag;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.command.CommandSender;
import org.bukkit.craftbukkit.v1_8_R3.CraftServer;
import org.bukkit.craftbukkit.v1_8_R3.entity.CraftArmorStand;
import org.bukkit.craftbukkit.v1_8_R3.entity.CraftLivingEntity;
import org.bukkit.craftbukkit.v1_8_R3.entity.CraftPlayer;
import org.bukkit.craftbukkit.v1_8_R3.entity.CraftSnowman;
import org.bukkit.craftbukkit.v1_8_R3.entity.CraftWitch;
import org.bukkit.craftbukkit.v1_8_R3.entity.CraftZombie;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Boat;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Fish;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.ThrownPotion;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.event.block.EntityBlockFormEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent.RegainReason;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.plugin.PluginManager;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

public final class GameplayProbe {
    private final ProtectedRegion region = new ProtectedCuboidRegion(
            "fixture", new BlockVector(-8, 40, -8), new BlockVector(8, 100, 8));
    private final World world = mock(World.class, (self, method, args) -> {
        if (method.getName().equals("getName")) return "world";
        return null;
    });
    private final Location location = new Location(world, 0, 64, 0);
    private final TestPlayer player;
    private final TestPlugin plugin;
    private final WorldConfiguration config;
    private final EventAbstractionListener delegate;
    private final WorldGuardBlockListener blocks;
    private final WorldGuardEntityListener entities;
    private final WorldGuardVehicleListener vehicles;

    public static void main(String[] args) throws Exception {
        GameplayProbe probe = new GameplayProbe();
        probe.crops();
        probe.snow();
        probe.trampling();
        probe.naturalVitals();
        probe.frames();
        probe.mobInteractions();
        probe.messages(Paths.get(args[0]));
        probe.blacklistMessages(Paths.get(args[0]));
        probe.messagePrefixes(Paths.get(args[0]));
        probe.sessions();
    }

    private GameplayProbe() throws Exception {
        RegionProtectionListener[] rules = new RegionProtectionListener[1];
        PluginManager manager = mock(PluginManager.class, (self, method, args) -> {
            if (method.getName().equals("getDefaultPermissions")) return Collections.emptySet();
            if (method.getName().equals("callEvent")) {
                Event event = (Event) args[0];
                if (event instanceof DelegateEvent) ((DelegateEvent) event).setSilent(true);
                if (event instanceof UseBlockEvent) rules[0].onUseBlock((UseBlockEvent) event);
                if (event instanceof UseEntityEvent) rules[0].onUseEntity((UseEntityEvent) event);
            }
            return null;
        });
        CraftServer server = allocate(CraftServer.class);
        Field pluginManager = CraftServer.class.getDeclaredField("pluginManager");
        pluginManager.setAccessible(true);
        pluginManager.set(server, manager);
        Field logger = CraftServer.class.getDeclaredField("logger");
        logger.setAccessible(true);
        logger.set(server, Logger.getLogger("GameplayProbe"));
        Field singleton = Bukkit.class.getDeclaredField("server");
        singleton.setAccessible(true);
        singleton.set(null, server);
        this.player = allocate(TestPlayer.class);
        player.location = location;
        player.id = UUID.randomUUID();
        plugin = allocate(TestPlugin.class);
        plugin.settings = allocate(TestConfig.class);
        config = allocate(WorldConfiguration.class);
        config.useRegions = true;
        config.allowAllInteract = new TargetMatcherSet();
        plugin.settings.world = config;
        plugin.container = new TestContainer(plugin, new RegionResultSet(Collections.singleton(region), null));
        plugin.global = new GlobalRegionManager(plugin, plugin.container);
        rules[0] = new RegionProtectionListener(plugin);
        delegate = new EventAbstractionListener(plugin);
        blocks = new WorldGuardBlockListener(plugin);
        entities = new WorldGuardEntityListener(plugin);
        vehicles = new WorldGuardVehicleListener(plugin);
    }

    private static class TestLogger extends org.bukkit.plugin.PluginLogger {
        private TestLogger() { super(null); }
        @Override public void log(java.util.logging.Level level, String msg) {}
    }
    private static class InnerFactory extends Handler.Factory<Handler> {
        public Handler create(Session session) { return new Handler(session) {}; }
    }
    private int failures;
    private void verify(boolean verdict, String name) {
        if (!verdict) { ++failures; System.out.println("FAILED " + name); }
        else check(verdict, name);
    }
    private void sessions() throws Exception {
        Field log = JavaPlugin.class.getDeclaredField("logger");
        log.setAccessible(true);
        log.set(plugin, allocate(TestLogger.class));
        SessionManager manager = new SessionManager(plugin);
        InnerFactory inner = new InnerFactory();
        Field handlers = SessionManager.class.getDeclaredField("handlers");
        handlers.setAccessible(true);
        List<?> order = (List<?>) handlers.get(manager);
        verify(manager.registerHandler(inner, ExitFlag.FACTORY) && order.indexOf(inner) == order.indexOf(ExitFlag.FACTORY) + 1, "registerHandler places factory immediately after anchor");
        verify(manager.unregisterHandler(inner) && !order.contains(inner), "unregisterHandler removes the registered factory");
        verify(!manager.registerHandler(inner, new InnerFactory()) && !order.contains(inner), "missing anchor leaves factory list unchanged");
        StandaloneFactory standalone = new StandaloneFactory();
        try {
            verify(manager.registerHandler(standalone,null) && order.get(order.size()-1) == standalone, "top-level factory registers");
            verify(manager.unregisterHandler(standalone), "top-level factory unregisters");
        } catch (Exception ex) { ex.printStackTrace(); verify(false,"top-level factory registration"); }
        try {
            verify(!manager.unregisterHandler(null), "null factory not registered");
        } catch (Exception ex) { ex.printStackTrace(); verify(false,"null factory not registered"); }
        int[][] expected={{0,0,0},{0,0,0},{1,1,0}};
        Boolean[] flags={null,Boolean.FALSE,Boolean.TRUE};
        for(int i=0;i<3;i++) for(int j=0;j<3;j++) {
            Session session = new Session(manager);
            NotifyExitFlag flag = new NotifyExitFlag(session);
            region.setFlag(DefaultFlag.NOTIFY_LEAVE,flags[i]);
            flag.initialize(player, location, new RegionResultSet(Collections.singleton(region), null));
            plugin.notifications = 0;
            region.setFlag(DefaultFlag.NOTIFY_LEAVE,flags[j]);
            ApplicableRegionSet next = new RegionResultSet(Collections.singleton(region), null);
            flag.onCrossBoundary(player, location, location, next, Collections.<ProtectedRegion>emptySet(), Collections.<ProtectedRegion>emptySet(), MoveType.MOVE);
            flag.onCrossBoundary(player, location, location, next, Collections.<ProtectedRegion>emptySet(), Collections.<ProtectedRegion>emptySet(), MoveType.MOVE);
            verify(plugin.notifications == expected[i][j], "notify-leave " + flags[i] + " -> " + flags[j] + " (twice) expected " + expected[i][j] + ", got " + plugin.notifications);
        }
        GodMode mode = new GodMode(new Session(manager));
        mode.setGodMode(player, true);
        verify(mode.hasGodMode(player), "standalone god mode enabled");
        mode.setGodMode(player, false);
        verify(!mode.hasGodMode(player), "standalone god mode disabled");
        CommandBook book = allocate(CommandBook.class);
        Field instance = CommandBook.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null,book);
        Field components = BasePlugin.class.getDeclaredField("componentManager");
        components.setAccessible(true);
        components.set(book, new ComponentManager<BukkitComponent>(Logger.getLogger("GameplayProbe"), BukkitComponent.class) {
            { registeredComponents.put("god", new GodComponent()); }
            protected void setUpComponent(BukkitComponent ignored) {}
        });
        Field hasGod = ConfigurationManager.class.getDeclaredField("hasCommandBookGodMode");
        hasGod.setAccessible(true);
        hasGod.set(plugin.settings,true);
        mode.setGodMode(player,true);
        verify(mode.hasGodMode(player) && player.god != null, "CommandBook 2.3 GodComponent enabled");
        mode.setGodMode(player,false);
        verify(!mode.hasGodMode(player) && player.god == null, "CommandBook 2.3 GodComponent disabled");
        mode.setGodMode(player,false);
        verify(!mode.hasGodMode(player) && player.god == null, "CommandBook 2.3 GodComponent repeated disable");
        hasGod.set(plugin.settings,false);
        verify(!mode.hasGodMode(player), "WorldGuard state after CommandBook is disabled");
        ride();
        if(failures > 0) throw new AssertionError(failures + " failures");
    }

    private static class TestScheduler extends org.bukkit.craftbukkit.v1_8_R3.scheduler.CraftScheduler {
        Runnable later;
        @Override public org.bukkit.scheduler.BukkitTask runTaskLater(org.bukkit.plugin.Plugin owner,Runnable job,long delay) {
            later=job;
            return null;
        }
    }
    private void ride() throws Exception {
        TestScheduler scheduler = allocate(TestScheduler.class);
        Field task = CraftServer.class.getDeclaredField("scheduler");
        task.setAccessible(true);
        task.set(Bukkit.getServer(), scheduler);
        plugin.manager = new SessionManager(plugin) {
            @Override public Session get(Player who) {
                return new Session(this) {
                    @Override public Location checkMoveTo(Player actor, Location next, MoveType cause, boolean force) { return location.clone(); }
                };
            }
        };
        org.bukkit.entity.Entity[] chain = new org.bukkit.entity.Entity[3];
        int[] stops={0,0}, returns={0,0}, ejections={0,0};
        for(int n=0;n<2;n++) {
            final int i=n;
            chain[n]=mock(Boat.class, (self, method, args)->{
                switch(method.getName()){
                    case "getVehicle": return chain[i+1];
                    case "eject": ejections[i]++; return true;
                    case "setVelocity": stops[i]++; return null;
                    case "teleport": returns[i]++; chain[i+1]=null; return true;
                    default: return null;
                }
            });
        }
        player.vehicle=chain[0];
        org.bukkit.event.player.PlayerMoveEvent move = new org.bukkit.event.player.PlayerMoveEvent(player,location,location.clone().add(1,0,0));
        new com.sk89q.worldguard.bukkit.listener.PlayerMoveListener(plugin).onPlayerMove(move);
        verify(stops[0]==1 && stops[1]==1 && returns[0]==1 && returns[1]==1,"both nested vehicles corrected once");
        verify(ejections[0]==1 && ejections[1]==1,"both nested vehicles ejected once");
        verify(player.moves==1 && scheduler.later!=null,"first rider correction and one scheduled correction");
        player.online=false;
        int before=player.moves;
        scheduler.later.run();
        verify(player.moves==before,"scheduled rider correction ignored after quit");
        before=player.moves;
        player.online=true;
        player.dead=true;
        scheduler.later.run();
        verify(player.moves==before,"scheduled rider correction ignored after death");
        before=player.moves;
        player.dead=false;
        player.location=new Location(mock(World.class,(self,method,args)->null),3,66,0);
        scheduler.later.run();
        verify(player.moves==before,"scheduled rider correction ignored after changing worlds");
        before=player.moves;
        player.location=location;
        scheduler.later.run();
        verify(player.moves==before+1,"scheduled rider correction retained for an online rider");
        player.vehicle=null;
    }

    private void messages(Path fixtureDirectory) throws Exception {
        Field dataFolder = JavaPlugin.class.getDeclaredField("dataFolder");
        dataFolder.setAccessible(true);
        dataFolder.set(plugin, fixtureDirectory.toFile());
        Field singleton = WorldGuardPlugin.class.getDeclaredField("inst");
        singleton.setAccessible(true);
        singleton.set(null, plugin);

        Messages.use(Collections.singletonMap("Prefix", ""));
        RegionProtectionListener protection = new RegionProtectionListener(plugin);
        region.setFlag(DefaultFlag.BLOCK_BREAK, State.DENY);
        check(denyBreak(protection).equals("§c§lHey!§7 Sorry, but you can't break that block here."),
                "stock colored protection denial reaches the player's message");
        String first = "Prefix: ''\nprotection:\n"
                + "  deny-message: '&bPlease stop: %what%.'\n"
                + "  entry-deny-message: '&cEntry barred'\n"
                + "  exit-deny-message: '&cExit barred'\n"
                + "  region-data-unavailable: '&5Unavailable now'\n"
                + "  actions:\n"
                + "    break-that-block: 'mining'\n";
        Path lang = fixtureDirectory.resolve("lang.yml");
        Files.write(lang, first.getBytes(StandardCharsets.UTF_8));
        Messages.use(Messages.load(plugin));
        check(denyBreak(protection).equals("§bPlease stop: mining."),
                "lang.yml changes default denial and %what% at the existing listener");
        check(plugin.container.createQuery().getApplicableRegions(location).queryValue(null, DefaultFlag.ENTRY_DENY_MESSAGE).equals("§cEntry barred"),
                "entry denial regional lookup uses lang.yml");
        check(plugin.container.createQuery().getApplicableRegions(location).queryValue(null, DefaultFlag.EXIT_DENY_MESSAGE).equals("§cExit barred"),
                "exit denial regional lookup uses lang.yml");
        check(FailedLoadRegionSet.getInstance().queryValue(null, DefaultFlag.DENY_MESSAGE).equals("§5Unavailable now"),
                "pre-existing fail-closed region set uses lang.yml dynamically");

        region.setFlag(DefaultFlag.DENY_MESSAGE, "Custom regional: %what%. User-specified: &c");
        check(denyBreak(protection).equals("Custom regional: mining. User-specified: &c"),
                "explicit deny-message keeps regional formatting and the supported action placeholder");
        Files.write(lang, first.replace("Please stop: %what%.", "Updated %what%.")
                .replace("mining", "breaking").getBytes(StandardCharsets.UTF_8));
        Messages.use(Messages.load(plugin));
        check(denyBreak(protection).equals("Custom regional: breaking. User-specified: &c"),
                "reload preserves an explicit regional override with updated action text");
        region.setFlag(DefaultFlag.DENY_MESSAGE, null);
        check(denyBreak(protection).equals("§bUpdated breaking."),
                "reloaded fallback immediately takes effect on the existing listener");

        BuildPermissionListener build = new BuildPermissionListener(plugin);
        config.buildPermissions = true;
        config.buildPermissionDenyMessage = "Legacy world configuration";
        check(denyBreak(build).equals("Legacy world configuration"),
                "existing per-world build-permission text still works");
        Files.write(lang, (first + "  build-permission-deny: '&eSorry, but you are not permitted to do that here.'\n").getBytes(StandardCharsets.UTF_8));
        Messages.use(Messages.load(plugin));
        check(denyBreak(build).equals("Legacy world configuration"),
                "stock lang.yml does not override existing per-world build-permission text");
        Files.write(lang, (first + "  build-permission-deny: '&cCustomized server-wide build denial'\n").getBytes(StandardCharsets.UTF_8));
        Messages.use(Messages.load(plugin));
        check(denyBreak(build).equals("§cCustomized server-wide build denial"),
                "explicit lang.yml build-permission text supersedes per-world text");
    }

    private BreakBlockEvent breakEvent() {
        return new BreakBlockEvent(null, Cause.create(player), block(Material.STONE));
    }

    private String denyBreak(RegionProtectionListener listener) {
        player.lastMessage = null;
        BreakBlockEvent event = breakEvent();
        listener.onBreakBlock(event);
        if (!event.isCancelled()) throw new AssertionError("Region protection did not cancel block destruction");
        return player.lastMessage;
    }

    private String denyBreak(BuildPermissionListener listener) {
        player.lastMessage = null;
        BreakBlockEvent event = breakEvent();
        listener.onBreakBlock(event);
        if (!event.isCancelled()) throw new AssertionError("Build permission check did not cancel block destruction");
        return player.lastMessage;
    }

    private void blacklistMessages(Path fixtureDirectory) throws Exception {
        Messages.use(Collections.singletonMap("Prefix", ""));
        final String[] notification = { "" };
        Blacklist blacklist = new Blacklist(false) {
            @Override public void broadcastNotification(String message) { notification[0] = message; }
        };
        BlacklistEntry entry = new BlacklistEntry(blacklist);
        TellAction tell = new TellAction(entry);
        KickAction kick = new KickAction(entry);
        BanAction ban = new BanAction(entry);
        MaterialTarget target = new MaterialTarget(Material.STONE.getId(), (short) 0);
        BlacklistEvent block = new BlockBreakBlacklistEvent(plugin.wrapPlayer(player), new BlockVector(0,64,0), target);
        String name = target.getFriendlyName();
        tell.apply(block, false, false, true);
        check(player.lastMessage.equals("§eYou're not allowed to break " + name + "."),
                "stock blacklist tell retains color, action, and block name");
        blacklist.notify(block, "configured note");
        check(notification[0].equals("§dGameplayFixture§6 (break) §f" + name + " (configured note)."),
                "stock blacklist notification retains formatting and configured comment");

        Path lang = fixtureDirectory.resolve("lang.yml");
        Files.write(lang, ("Prefix: ''\nblacklist:\n"
                + "  tell: '&c%2% -- %1%'\n"
                + "  kick: 'Kick: %1% %2%'\n"
                + "  ban: 'Ban: %2% %1%'\n"
                + "  ban-custom: 'Rule ban: %1%'\n"
                + "  notification-with-comment: '%4% -- %3% -- %2% -- %1%'\n"
                + "  actions:\n"
                + "    break: 'destroy'\n").getBytes(StandardCharsets.UTF_8));
        Messages.use(Messages.load(plugin));
        tell.apply(block, false, false, true);
        check(player.lastMessage.equals("§c" + name + " -- destroy"),
                "lang.yml can reorder blacklist tell placeholders");
        kick.apply(block, false, false, true);
        check(player.lastMessage.equals("Kick: destroy " + name),
                "lang.yml formats blacklist kick reason");
        ban.apply(block, false, false, true);
        check(player.lastMessage.equals("Ban: " + name + " destroy") && player.banned,
                "lang.yml formats blacklist ban reason and still bans");
        blacklist.notify(block, "configured note");
        check(notification[0].equals("configured note -- " + name + " -- destroy -- GameplayFixture"),
                "lang.yml formats notification without changing comments");
        entry.setMessage("100% blocked: %s / %s.");
        tell.apply(block, false, false, true);
        check(player.lastMessage.equals("§e100% blocked: " + name + " / " + name + "."),
                "a literal percent and multiple item names render in the same rule");
        entry.setMessage("Custom rule for %s.");
        tell.apply(block, false, false, true);
        check(player.lastMessage.equals("§eCustom rule for " + name + "."),
                "blacklist tell preserves rule-defined text and its %s placeholder");
        kick.apply(block, false, false, true);
        check(player.lastMessage.equals("Custom rule for " + name + "."),
                "blacklist kick respects rule-defined reason");
        ban.apply(block, false, false, true);
        check(player.lastMessage.equals("Rule ban: Custom rule for " + name + "."),
                "blacklist ban renders custom prefix and preserves rule-defined reason");
    }

    private void messagePrefixes(Path fixtureDirectory) throws Exception {
        Path lang = fixtureDirectory.resolve("lang.yml");
        RegionProtectionListener protection = new RegionProtectionListener(plugin);
        String stock = "§8[§3World§6Guard§8]§r ";
        Files.write(lang, "Prefix: \"&8[&3World&6Guard&8]\"\n".getBytes(StandardCharsets.UTF_8));
        Messages.use(Messages.load(plugin));
        check(denyBreak(protection).equals(stock + "§c§lHey!§7 Sorry, but you can't break that block here."),
                "default prefix keeps its colors and leaves one space before the colored protection message");

        String override = "§6[MyGuard]§r ";
        Files.write(lang, ("Prefix: \" &6[MyGuard]   \"\nprotection:\n"
                + "  deny-message: '   &eNo %what%.'\n").getBytes(StandardCharsets.UTF_8));
        Messages.use(Messages.load(plugin));
        check(denyBreak(protection).equals(override + "§eNo break that block."),
                "a changed prefix takes effect at an existing listener and surrounding whitespace cannot double the separator");
        region.setFlag(DefaultFlag.DENY_MESSAGE, "Local custom: %what%.");
        check(denyBreak(protection).equals(override + "Local custom: break that block."),
                "custom regional denial receives one prefix while keeping %what%");
        region.setFlag(DefaultFlag.DENY_MESSAGE, null);

        Method greet = GreetingFlag.class.getDeclaredMethod("sendMessage",
                WorldGuardPlugin.class, Player.class, String.class);
        greet.setAccessible(true);
        greet.invoke(null, plugin, player, "&aWelcome\nback");
        check(player.lastLines.length == 2 && player.lastLines[0].equals(override + "§aWelcome")
                        && player.lastLines[1].equals("§aback"),
                "a multiline greeting receives one prefix and continues with the greeting color");
        greet.invoke(null, plugin, player, "\n&aWelcome\nback");
        check(player.lastLines.length == 3 && player.lastLines[0].isEmpty()
                        && player.lastLines[1].equals(override + "§aWelcome") && player.lastLines[2].equals("§aback"),
                "a greeting with a leading blank line places the prefix on the first message line");
        check(Messages.prefixed("\n  Message").equals("\n" + override + "Message"),
                "a grouped message with a leading blank line places the prefix next to the message");

        Blacklist blacklist = new Blacklist(false) {
            @Override public void broadcastNotification(String message) { }
        };
        BlacklistEntry rule = new BlacklistEntry(blacklist);
        MaterialTarget target = new MaterialTarget(Material.STONE.getId(), (short) 0);
        BlacklistEvent block = new BlockBreakBlacklistEvent(plugin.wrapPlayer(player), new BlockVector(0, 64, 0), target);
        String name = target.getFriendlyName();
        new TellAction(rule).apply(block, false, false, true);
        check(player.lastMessage.equals(override + "§eYou're not allowed to break " + name + "."),
                "blacklist tell receives the changed colorized prefix");
        rule.setMessage("Blocked %s.");
        new KickAction(rule).apply(block, false, false, true);
        check(player.lastMessage.equals(override + "Blocked " + name + "."),
                "custom blacklist kick reason receives one prefix");
        new BanAction(rule).apply(block, false, false, true);
        check(player.lastMessage.equals(override + "Banned: Blocked " + name + ".") && player.banned,
                "custom blacklist ban reason receives one prefix and still bans");

        Files.write(lang, "Prefix: \"\"\n".getBytes(StandardCharsets.UTF_8));
        Messages.use(Messages.load(plugin));
        check(denyBreak(protection).equals("§c§lHey!§7 Sorry, but you can't break that block here."),
                "an empty Prefix disables the prefix and removes the separator");
    }

    private void crops() {
        Material[] supported = {
                Material.CROPS, Material.CARROT, Material.POTATO, Material.NETHER_WARTS,
                Material.COCOA, Material.MELON_STEM, Material.PUMPKIN_STEM, Material.MELON_BLOCK,
                Material.PUMPKIN, Material.CACTUS, Material.SUGAR_CANE_BLOCK
        };
        region.setFlag(DefaultFlag.CROP_GROWTH, State.DENY);
        for (Material crop : supported) {
            check(cancelledGrowth(crop), "growth deny reaches " + crop);
        }
        check(!cancelledGrowth(Material.SAPLING), "crop flag does not alter sapling growth");
        region.setFlag(DefaultFlag.CROP_GROWTH, null);
        check(!cancelledGrowth(Material.CROPS), "unset growth preserves crop behavior");
        region.setFlag(DefaultFlag.CROP_GROWTH, State.DENY);
        config.useRegions = false;
        check(!cancelledGrowth(Material.CROPS), "region-disabled world ignores crop flag");
        config.useRegions = true;
        region.setFlag(DefaultFlag.CROP_GROWTH, null);
    }

    private boolean cancelledGrowth(Material material) {
        Block block = block(material);
        BlockGrowEvent event = new BlockGrowEvent(block, block.getState());
        blocks.onBlockGrow(event);
        return event.isCancelled();
    }

    private void snow() {
        Block snow = block(Material.SNOW);
        CraftSnowman golem = new CraftSnowman(null, null);
        region.setFlag(DefaultFlag.SNOWMAN_TRAILS, State.DENY);
        EntityBlockFormEvent trail = new EntityBlockFormEvent(golem, snow, snow.getState());
        blocks.onBlockForm(trail);
        check(trail.isCancelled(), "snowman trail deny is enforced");
        check(trail.getHandlers() == BlockFormEvent.getHandlerList(),
                "1.8 native snow event dispatches to registered block-form listener");
        region.setFlag(DefaultFlag.SNOWMAN_TRAILS, State.ALLOW);
        config.disableSnowmanTrails = true;
        trail = new EntityBlockFormEvent(golem, snow, snow.getState());
        blocks.onBlockForm(trail);
        check(trail.isCancelled(), "world-wide snowman setting takes precedence over region allow");
        config.disableSnowmanTrails = false;
        region.setFlag(DefaultFlag.SNOWMAN_TRAILS, null);
    }

    private void trampling() {
        Block soil = block(Material.SOIL);
        region.setFlag(DefaultFlag.BLOCK_TRAMPLING, State.ALLOW);
        PlayerInteractEvent initial = trample(soil);
        delegate.onPlayerInteract(initial);
        check(!initial.isCancelled(), "initial physical interaction follows explicit trampling allow");
        region.setFlag(DefaultFlag.BLOCK_TRAMPLING, State.DENY);
        PlayerInteractEvent cached = trample(soil);
        delegate.onPlayerInteract(cached);
        PlayerInteractEvent fresh = trample(soil);
        new EventAbstractionListener(plugin).onPlayerInteract(fresh);
        check(cached.isCancelled() && fresh.isCancelled(),
                "existing physical-interaction listener uses the new trampling decision immediately");
        EntityInteractEvent mob = new EntityInteractEvent(zombie(), soil);
        new EventAbstractionListener(plugin).onEntityInteract(mob);
        check(mob.isCancelled(), "fresh mob trampling event follows deny");
        region.setFlag(DefaultFlag.BLOCK_TRAMPLING, null);
    }

    private PlayerInteractEvent trample(Block soil) {
        return new PlayerInteractEvent(player, Action.PHYSICAL, null, soil, BlockFace.UP);
    }

    private void naturalVitals() {
        region.setFlag(DefaultFlag.NATURAL_HEALTH_REGEN, State.DENY);
        for (RegainReason reason : new RegainReason[]{RegainReason.SATIATED, RegainReason.REGEN,
                RegainReason.MAGIC, RegainReason.MAGIC_REGEN, RegainReason.CUSTOM}) {
            EntityRegainHealthEvent event = new EntityRegainHealthEvent(player, 1.0, reason);
            entities.onEntityRegainHealth(event);
            check(event.isCancelled() == (reason == RegainReason.SATIATED || reason == RegainReason.REGEN),
                    "natural-regen deny filters " + reason);
        }
        region.setFlag(DefaultFlag.NATURAL_HEALTH_REGEN, null);
        region.setFlag(DefaultFlag.NATURAL_HUNGER_DRAIN, State.DENY);
        FoodLevelChangeEvent event = new FoodLevelChangeEvent(player, 9);
        entities.onNaturalHungerDrain(event);
        check(event.isCancelled(), "natural-hunger-drain deny blocks a food decrease");
        event = new FoodLevelChangeEvent(player, 11);
        entities.onNaturalHungerDrain(event);
        check(!event.isCancelled(), "natural-hunger-drain deny permits eating");
        region.setFlag(DefaultFlag.NATURAL_HUNGER_DRAIN, null);
    }

    private void frames() {
        ItemFrame full = mock(ItemFrame.class, (self, method, args) -> {
            if (method.getName().equals("getItem")) return new ItemStack(Material.STONE);
            return entityProperty(method.getName(), EntityType.ITEM_FRAME);
        });
        ItemFrame empty = entity(ItemFrame.class, EntityType.ITEM_FRAME);
        region.setFlag(DefaultFlag.BUILD, State.DENY);
        region.setFlag(DefaultFlag.ITEM_FRAME_ROTATE, State.ALLOW);
        PlayerInteractEntityEvent rotate = new PlayerInteractEntityEvent(player, full);
        PlayerInteractEntityEvent attach = new PlayerInteractEntityEvent(player, empty);
        delegate.onPlayerInteractEntity(rotate);
        delegate.onPlayerInteractEntity(attach);
        check(!rotate.isCancelled() && attach.isCancelled(), "frame-rotation allow leaves empty-frame build protection in place");
        region.setFlag(DefaultFlag.BUILD, null);
        region.setFlag(DefaultFlag.ITEM_FRAME_ROTATE, State.DENY);
        rotate = new PlayerInteractEntityEvent(player, full);
        delegate.onPlayerInteractEntity(rotate);
        check(rotate.isCancelled(), "filled frame rotation follows explicit deny");
        region.setFlag(DefaultFlag.ITEM_FRAME_ROTATE, null);
    }

    private void mobInteractions() {
        Boat boat = entity(Boat.class, EntityType.BOAT);
        CraftZombie zombie = zombie();
        config.blockMobVehicleEntry = true;
        VehicleEnterEvent mobEntry = new VehicleEnterEvent(boat, zombie);
        VehicleEnterEvent playerEntry = new VehicleEnterEvent(boat, player);
        vehicles.onMobEnterVehicle(mobEntry);
        vehicles.onMobEnterVehicle(playerEntry);
        check(mobEntry.isCancelled() && !playerEntry.isCancelled(), "mob vehicle option blocks mob only");
        config.blockMobVehicleEntry = false;

        config.protectVehiclesFromFishing = true;
        Fish hook = entity(Fish.class, EntityType.FISHING_HOOK);
        region.setFlag(DefaultFlag.DESTROY_VEHICLE, State.DENY);
        PlayerFishEvent hooked = new PlayerFishEvent(player, boat, hook, PlayerFishEvent.State.CAUGHT_ENTITY);
        delegate.onVehicleFished(hooked);
        check(hooked.isCancelled(), "fishing option applies vehicle protection");
        config.protectVehiclesFromFishing = false;
        hooked = new PlayerFishEvent(player, boat, hook, PlayerFishEvent.State.CAUGHT_ENTITY);
        delegate.onVehicleFished(hooked);
        check(!hooked.isCancelled(), "fishing option defaults off");
        region.setFlag(DefaultFlag.DESTROY_VEHICLE, null);

        config.blockArmorStandMobDamage = true;
        ArmorStand stand = new CraftArmorStand(null, null) {
            @Override public World getWorld() { return world; }
            @Override public Location getLocation() { return location.clone(); }
        };
        EntityDamageByEntityEvent melee = new EntityDamageByEntityEvent(zombie, stand, DamageCause.ENTITY_ATTACK, 2.0);
        entities.onEntityDamage(melee);
        check(melee.isCancelled(), "armor stand mob protection covers direct mob damage");
        Arrow arrow = mock(Arrow.class, (self, method, args) -> method.getName().equals("getShooter")
                ? zombie : entityProperty(method.getName(), EntityType.ARROW));
        EntityDamageByEntityEvent projectile = new EntityDamageByEntityEvent(arrow, stand, DamageCause.PROJECTILE, 2.0);
        entities.onEntityDamage(projectile);
        check(projectile.isCancelled(), "armor stand mob protection covers mob projectiles");
        config.blockArmorStandMobDamage = false;

        CraftWitch witch = new CraftWitch(null, null) {
            @Override public World getWorld() { return world; }
            @Override public Location getLocation() { return location.clone(); }
            @Override public CraftLivingEntity getTarget() { return null; }
            @Override public List<MetadataValue> getMetadata(String name) {
            return Collections.emptyList();
        }
            @Override public int hashCode() { return System.identityHashCode(this); }
            @Override public boolean equals(Object other) { return this == other; }
        };
        PotionEffectType[] effect = {PotionEffectType.HEAL};
        ThrownPotion healing = mock(ThrownPotion.class, (self, method, args) -> {
            if (method.getName().equals("getShooter")) return witch;
            if (method.getName().equals("getItem")) return new ItemStack(Material.POTION);
            if (method.getName().equals("getEffects")) {
                return Collections.singleton(new PotionEffect(effect[0], 1, 0));
            }
            return entityProperty(method.getName(), EntityType.SPLASH_POTION);
        });
        region.setFlag(DefaultFlag.MOB_DAMAGE, State.DENY);
        region.setFlag(DefaultFlag.POTION_SPLASH, State.ALLOW);
        config.applyMobDamageToPotions = true;
        PotionSplashEvent potion = potion(healing);
        delegate.onPotionSplash(potion);
        check(!potion.isCancelled() && potion.getIntensity(player) == 1.0,
                "mob-damage splash option preserves a beneficial healing potion");
        effect[0] = PotionEffectType.HARM;
        potion = potion(healing);
        delegate.onPotionSplash(potion);
        check(potion.isCancelled() && potion.getIntensity(player) == 0.0,
                "mob-damage splash option still cancels harmful potions");
        effect[0] = PotionEffectType.HEAL;
        config.applyMobDamageToPotions = false;
        potion = potion(healing);
        delegate.onPotionSplash(potion);
        check(!potion.isCancelled(), "beneficial mob potion is accepted with the optional gate disabled");
    }

    private PotionSplashEvent potion(ThrownPotion source) {
        for (java.lang.reflect.Constructor<?> c : PotionSplashEvent.class.getConstructors()) {
            Class<?>[] types = c.getParameterTypes();
            if (types.length >= 2 && types[0] == ThrownPotion.class && types[1] == java.util.Map.class) {
                Object[] values = new Object[types.length];
                values[0] = source;
                values[1] = new HashMap<LivingEntity,Double>(Collections.singletonMap(player, 1.0));
                try { return (PotionSplashEvent) c.newInstance(values); }
                catch (ReflectiveOperationException ex) { throw new AssertionError(ex); }
            }
        }
        throw new AssertionError("No compatible splash potion constructor");
    }

    private Block block(Material type) {
        BlockState state = mock(BlockState.class, (self, method, args) -> {
            if (method.getName().equals("getType")) return type;
            if (method.getName().equals("getTypeId")) return type.getId();
            return null;
        });
        return mock(Block.class, (self, method, args) -> {
            switch (method.getName()) {
                case "getWorld": return world;
                case "getLocation": return location.clone();
                case "getType": return type;
                case "getTypeId": return type.getId();
                case "getData": return (byte) 0;
                case "getState": return state;
                default: return null;
            }
        });
    }

    private CraftZombie zombie() {
        return new CraftZombie(null, null) {
            @Override public World getWorld() { return world; }
            @Override public Location getLocation() { return location.clone(); }
            @Override public CraftLivingEntity getTarget() { return null; }
            @Override public List<MetadataValue> getMetadata(String name) {
            return Collections.emptyList();
        }
            @Override public int hashCode() { return System.identityHashCode(this); }
            @Override public boolean equals(Object other) { return this == other; }
        };
    }

    private <T> T entity(Class<T> kind, EntityType type) {
        return mock(kind, (self, method, args) -> entityProperty(method.getName(), type));
    }

    private Object entityProperty(String name, EntityType type) {
        switch (name) {
            case "getWorld": return world;
            case "getLocation": return location.clone();
            case "getType": return type;
            case "hasMetadata": return false;
            case "getMetadata": return Collections.emptyList();
            default: return null;
        }
    }

    private static <T> T mock(Class<T> kind, InvocationHandler handler) {
        return kind.cast(Proxy.newProxyInstance(kind.getClassLoader(), new Class<?>[]{kind}, (self, method, args) -> {
            switch (method.getName()) {
                case "hashCode": return System.identityHashCode(self);
                case "equals": return self == args[0];
                case "toString": return "Probe " + kind.getSimpleName();
                default: return handler.invoke(self, method, args);
            }
        }));
    }

    private static <T> T allocate(Class<T> type) throws Exception {
        Field field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return type.cast(((Unsafe) field.get(null)).allocateInstance(type));
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        System.out.println("CONFIRMED " + label);
    }

    private static final class TestPlugin extends WorldGuardPlugin {
        private int notifications;
        private SessionManager manager;
        @Override public SessionManager getSessionManager(){return manager;}
        @Override public void broadcastNotification(String message) { notifications++; }
        private TestConfig settings;
        private RegionContainer container;
        private GlobalRegionManager global;
        @Override public ConfigurationManager getGlobalStateManager() { return settings; }
        @Override public RegionContainer getRegionContainer() { return container; }
        @Override public GlobalRegionManager getGlobalRegionManager() { return global; }
        @Override public LocalPlayer wrapPlayer(Player player) { return new BukkitPlayer(this, player); }
        @Override public boolean hasPermission(CommandSender sender, String permission) { return false; }
        @Override public String replaceMacros(CommandSender sender, String message) { return message; }
        @Override public String[] getGroups(Player player) { return new String[0]; }
    }

    private static final class TestPlayer extends CraftPlayer {
        private Location location;
        private UUID id;
        private String lastMessage;
        private String[] lastLines;
        private boolean banned;
        @Override public void kickPlayer(String message) { lastMessage = message; }
        @Override public void setBanned(boolean banned) { this.banned = banned; }
        @Override public void sendMessage(String message) { lastMessage = message; }
        @Override public void sendMessage(String[] messages) { lastLines = messages.clone(); }
        private MetadataValue god;
        int moves;
        private boolean online, dead;
        @Override public boolean isDead(){return dead;}
        private org.bukkit.entity.Entity vehicle;
        @Override public boolean isOnline(){return online;}
        @Override public org.bukkit.entity.Entity getVehicle(){return vehicle;}
        @Override public boolean teleport(Location target){moves++;return true;}
        @Override public void setMetadata(String key, MetadataValue value) { if ("god".equals(key)) god = value; }
        @Override public void removeMetadata(String key, org.bukkit.plugin.Plugin owner) {
            if ("god".equals(key) && god != null && god.getOwningPlugin() == owner) god = null;
        }
        TestPlayer() { super(null, null); }
        @Override public World getWorld() { return location.getWorld(); }
        @Override public Location getLocation() { return location.clone(); }
        @Override public UUID getUniqueId() { return id; }
        @Override public String getName() { return "GameplayFixture"; }
        @Override public ItemStack getItemInHand() { return new ItemStack(Material.AIR); }
        @Override public int getFoodLevel() { return 10; }
        @Override public List<MetadataValue> getMetadata(String name) {
            if ("god".equals(name) && god != null) return Collections.singletonList(god);
            return Collections.emptyList();
        }
        @Override public boolean hasMetadata(String name) { return false; }
        @Override public int hashCode() { return System.identityHashCode(this); }
        @Override public boolean equals(Object other) { return other == this; }
    }

    private static final class TestConfig extends ConfigurationManager {
        private WorldConfiguration world;
        TestConfig() { super(null); }
        @Override public WorldConfiguration get(World ignored) { return world; }
    }

    private static final class TestContainer extends RegionContainer {
        private final TestPlugin plugin;
        private final ApplicableRegionSet result;
        TestContainer(TestPlugin plugin, ApplicableRegionSet result) {
            super(plugin);
            this.plugin = plugin;
            this.result = result;
        }
        @Override public RegionQuery createQuery() {
            return new RegionQuery(plugin, new QueryCache()) {
                @Override public ApplicableRegionSet getApplicableRegions(Location ignored) { return result; }
            };
        }
    }
}

class StandaloneFactory extends Handler.Factory<Handler> {
    public Handler create(Session session) { return new Handler(session) {}; }
}

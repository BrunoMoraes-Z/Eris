// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.wgdrive;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (M4): when {@code ErisBot} joins it defines two WorldGuard regions with WorldEdit
 * selections as an operator, sets flags, drops the operator status and then, as a plain non-member,
 * tries what the flags guard: break, place, open a chest, use a door, a button and a lever, enter
 * and leave a region, walk into a greeting region, hit another player, spawn a mob. Every outcome
 * is a console line {@code wg: ...} that carries the event's cancel state and what WorldGuard told
 * the player; the last lines carry the normalised {@code regions.yml}.
 *
 * <p>Only one real client exists, so the driver calls the Bukkit events itself (as the {@code
 * protdrive} fixture does): the game-side firing is covered by the platform's GameTests, and a real
 * client move is a known difference listed in the roadmap (Eris fires no {@code PlayerMoveEvent}).
 * The PvP step has the proxy hit the real bot (WorldGuard needs attacker and victim to differ).
 */
@SuppressWarnings({"deprecation", "removal"})
public final class WgDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    // WorldGuard sends one denial message per 500 ms (RegionProtectionListener), so a step is
    // longer.
    private static final long GAP = 20L;
    private static final int Y = 208;

    private Player bot;
    private Player actor;
    private long clock;
    private final List<String> heard = new ArrayList<>();
    private int notices;
    private final List<String> spawnReasons = new ArrayList<>();

    private final Player.Spigot recorder =
            new Player.Spigot() {
                @Override
                public void sendMessage(net.md_5.bungee.api.chat.BaseComponent component) {
                    heard.add(net.md_5.bungee.api.chat.TextComponent.toLegacyText(component));
                }

                @Override
                public void sendMessage(net.md_5.bungee.api.chat.BaseComponent... components) {
                    heard.add(net.md_5.bungee.api.chat.TextComponent.toLegacyText(components));
                }
            };

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("wg: " + text);
    }

    /** What WorldGuard's own listeners decided about a creature spawn, seen last. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onSpawn(CreatureSpawnEvent event) {
        if (event.getEntityType() == EntityType.ZOMBIE) {
            spawnReasons.add(
                    event.getSpawnReason() + (event.isCancelled() ? ":cancelled" : ":kept"));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!event.getPlayer().getName().equals(BOT)) {
            return;
        }
        bot = event.getPlayer();
        actor = proxy(bot, null);
        bot.sendMessage("wg: welcome");
        clock = 20L;
        World world = bot.getWorld();

        // ---- Stage: the platform, the regions and their flags, as an operator ----------------
        at(() -> {
            bot.setGameMode(GameMode.SURVIVAL);
            buildPlatform(world);
            bot.setOp(true);
            say("ready op=" + bot.isOp() + " world=" + world.getName());
        });
        at(() -> {
            bot.teleport(new Location(world, 95.5, Y + 1, 105.5));
            say("stand at=" + blockOf(bot.getLocation()));
        });
        command("pos1 test", "/pos1 100,208,100");
        command("pos2 test", "/pos2 110,214,110");
        command("define test", "rg define test");
        command("flag build", "rg flag test build deny");
        command("flag use", "rg flag test use deny");
        command("flag pvp", "rg flag test pvp deny");
        command("flag entry", "rg flag test entry deny");
        command("flag exit", "rg flag test exit deny");
        command("flag mob-spawning", "rg flag test mob-spawning deny");
        command("flag chest-access", "rg flag test chest-access deny");
        command("pos1 hall", "/pos1 120,208,100");
        command("pos2 hall", "/pos2 130,214,110");
        command("define hall", "rg define hall");
        command("flag greeting", "rg flag hall greeting Welcome to the hall");
        command("flag farewell", "rg flag hall farewell Goodbye from the hall");
        command("info test", "rg info test");
        command("list", "rg list");

        // ---- Stage: a plain player. WorldGuard caches the bypass permission for two seconds ---
        at(() -> {
            bot.setOp(false);
            say("deopped op=" + bot.isOp());
        });
        clock += 50L;
        at(() ->
                say(
                        "permissions bypass="
                                + bot.hasPermission("worldguard.region.bypass.world")
                                + " define="
                                + bot.hasPermission("worldguard.region.define")));

        // ---- Build, use, containers -----------------------------------------------------------
        at(() -> {
            BlockBreakEvent inside = new BlockBreakEvent(block(102, Y + 1, 108), actor);
            call(inside);
            report("break inside", inside.isCancelled(), "");
        });
        at(() -> {
            BlockBreakEvent outside = new BlockBreakEvent(block(90, Y + 1, 108), actor);
            call(outside);
            report("break outside", outside.isCancelled(), "");
        });
        at(() -> {
            Block target = block(104, Y + 1, 108);
            BlockPlaceEvent place =
                    new BlockPlaceEvent(
                            target,
                            target.getState(),
                            block(104, Y, 108),
                            new ItemStack(Material.DIRT),
                            actor,
                            true,
                            EquipmentSlot.HAND);
            call(place);
            report("place inside", place.isCancelled(), " canBuild=" + place.canBuild());
        });
        at(() -> {
            Block target = block(91, Y + 1, 108);
            BlockPlaceEvent place =
                    new BlockPlaceEvent(
                            target,
                            target.getState(),
                            block(91, Y, 108),
                            new ItemStack(Material.DIRT),
                            actor,
                            true,
                            EquipmentSlot.HAND);
            call(place);
            report("place outside", place.isCancelled(), " canBuild=" + place.canBuild());
        });
        at(() -> click("chest inside", block(102, Y + 1, 102)));
        at(() -> click("chest outside", block(90, Y + 1, 102)));
        at(() -> click("door inside", block(104, Y + 1, 102)));
        at(() -> click("button inside", block(106, Y + 1, 102)));
        at(() -> click("lever inside", block(108, Y + 1, 102)));
        at(() -> click("button outside", block(92, Y + 1, 102)));

        // ---- PvP: the attacker and the victim stand inside, then outside --------------------
        at(() -> bot.teleport(new Location(world, 106.5, Y + 1, 106.5)));
        at(() -> {
            EntityDamageByEntityEvent hit =
                    new EntityDamageByEntityEvent(
                            actor, bot, EntityDamageEvent.DamageCause.ENTITY_ATTACK, 2.0);
            call(hit);
            report("hit player inside", hit.isCancelled(), "");
        });
        at(() -> bot.teleport(new Location(world, 92.5, Y + 1, 106.5)));
        at(() -> {
            EntityDamageByEntityEvent hit =
                    new EntityDamageByEntityEvent(
                            actor, bot, EntityDamageEvent.DamageCause.ENTITY_ATTACK, 2.0);
            call(hit);
            report("hit player outside", hit.isCancelled(), "");
        });

        at(() -> {
            // Diagnostics for the PvP rows: identity as WorldGuard compares it, and a plain
            // animal hit inside (build deny covers it), which shows the damage path works.
            say(
                    "pvp identity actorEqualsBot="
                            + actor.equals(bot)
                            + " botEqualsActor="
                            + bot.equals(actor)
                            + " sameName="
                            + actor.getName().equals(bot.getName()));
            bot.teleport(new Location(world, 106.5, Y + 1, 106.5));
        });
        at(() -> {
            Entity cow = world.spawnEntity(new Location(world, 93.5, Y + 1, 93.5), EntityType.COW);
            cow.teleport(new Location(world, 106.5, Y + 1, 107.5));
            EntityDamageByEntityEvent hit =
                    new EntityDamageByEntityEvent(
                            actor, cow, EntityDamageEvent.DamageCause.ENTITY_ATTACK, 2.0);
            call(hit);
            report("hit cow inside", hit.isCancelled(), "");
            cow.remove();
        });
        // ---- Mob spawning ---------------------------------------------------------------------
        at(() -> spawn("spawn inside", new Location(world, 105.5, Y + 1, 105.5)));
        at(() -> spawn("spawn outside", new Location(world, 93.5, Y + 1, 105.5)));
        at(() -> {
            // A natural spawn: the entity is made outside, moved in and then offered to the
            // event, because only the listeners can be driven with a synthesised reason.
            Entity zombie =
                    world.spawnEntity(new Location(world, 93.5, Y + 1, 93.5), EntityType.ZOMBIE);
            zombie.teleport(new Location(world, 106.5, Y + 1, 106.5));
            CreatureSpawnEvent natural =
                    new CreatureSpawnEvent(
                            (LivingEntity) zombie, CreatureSpawnEvent.SpawnReason.NATURAL);
            call(natural);
            report("natural spawn inside", natural.isCancelled(), "");
            zombie.remove();
        });

        // ---- Greeting and farewell first, from outside. WorldGuard's exit handler keeps the flag
        // value it saw on entering, so exit is tested last and never "allowed" from inside. -----
        at(() -> move("settle outside", 95.5, 105.5, 96.5, 105.5));
        at(() -> move("walk to hall edge", 96.5, 105.5, 118.5, 105.5));
        at(() -> move("enter hall (greeting)", 118.5, 105.5, 121.5, 105.5));
        at(() -> move("inside hall", 121.5, 105.5, 123.5, 105.5));
        at(() -> move("leave hall (farewell)", 123.5, 105.5, 118.5, 105.5));
        at(() -> move("back to the start", 118.5, 105.5, 96.5, 105.5));
        // ---- Entry deny, then entry allowed, then exit deny ----------------------------------
        at(() -> move("enter test (entry deny)", 96.5, 105.5, 105.5, 105.5));
        flagAsOperator("allow entry", "rg flag test entry");
        at(() -> move("enter test (entry allowed)", 96.5, 105.5, 105.5, 105.5));
        at(() -> move("leave test (exit deny)", 105.5, 105.5, 96.5, 105.5));
        at(() -> {
            // A real teleport into the denied region: WorldGuard checks teleports through the
            // session only for ender pearls and chorus fruit, so the player simply arrives.
            bot.teleport(new Location(world, 105.5, Y + 1, 105.5));
            say("teleport into test at=" + blockOf(bot.getLocation()));
        });

        // ---- The stored regions ---------------------------------------------------------------
        at(() -> {
            bot.setOp(true);
        });
        command("save", "rg save");
        clock += 40L;
        at(this::reportRegionsFile);
        at(() -> say("adapter notices=" + notices));
        at(() -> bot.sendMessage("wg: scenario done"));
        say("scheduled until tick " + clock);
    }

    private void buildPlatform(World world) {
        // The sky at this height is air; only the floor is laid.
        for (int x = 88; x <= 132; x++) {
            for (int z = 98; z <= 110; z++) {
                block(x, Y, z).setType(Material.STONE, false);
            }
        }
        for (int x : new int[] {102, 90}) {
            block(x, Y + 1, 102)
                    .setBlockData(Bukkit.createBlockData("minecraft:chest[facing=north]"), false);
        }
        block(102, Y + 1, 108).setType(Material.STONE, false);
        block(90, Y + 1, 108).setType(Material.STONE, false);
        block(104, Y + 1, 102)
                .setBlockData(
                        Bukkit.createBlockData(
                                "minecraft:oak_door[half=lower,facing=north,open=false,hinge=left,powered=false]"),
                        false);
        block(104, Y + 2, 102)
                .setBlockData(
                        Bukkit.createBlockData(
                                "minecraft:oak_door[half=upper,facing=north,open=false,hinge=left,powered=false]"),
                        false);
        for (int x : new int[] {106, 92}) {
            block(x, Y + 1, 102)
                    .setBlockData(
                            Bukkit.createBlockData("minecraft:oak_button[face=floor,facing=north]"),
                            false);
        }
        block(108, Y + 1, 102)
                .setBlockData(
                        Bukkit.createBlockData("minecraft:lever[face=floor,facing=north]"), false);
        say(
                "platform chest="
                        + block(102, Y + 1, 102).getType()
                        + " door="
                        + block(104, Y + 1, 102).getType()
                        + " button="
                        + block(106, Y + 1, 102).getType()
                        + " lever="
                        + block(108, Y + 1, 102).getType());
    }

    // ---- probes ------------------------------------------------------------------------------

    private void click(String label, Block clicked) {
        PlayerInteractEvent event =
                new PlayerInteractEvent(
                        actor,
                        Action.RIGHT_CLICK_BLOCK,
                        null,
                        clicked,
                        BlockFace.UP,
                        EquipmentSlot.HAND);
        call(event);
        report(
                label,
                event.isCancelled(),
                " useBlock=" + event.useInteractedBlock() + " useItem=" + event.useItemInHand());
    }

    private void move(String label, double fromX, double fromZ, double toX, double toZ) {
        World world = bot.getWorld();
        Location from = new Location(world, fromX, Y + 1, fromZ);
        Location to = new Location(world, toX, Y + 1, toZ);
        PlayerMoveEvent event = new PlayerMoveEvent(actor, from, to);
        call(event);
        Location landed = event.getTo();
        report(
                label,
                event.isCancelled(),
                " to="
                        + (landed == null ? "null" : blockOf(landed))
                        + " stayedOutside="
                        + (landed != null
                                && (landed.getBlockX() < 100 || landed.getBlockX() > 110)));
    }

    private void spawn(String label, Location where) {
        spawnReasons.clear();
        String outcome;
        try {
            Entity spawned = where.getWorld().spawnEntity(where, EntityType.ZOMBIE);
            outcome =
                    "entity="
                            + (spawned != null)
                            + (spawned != null ? " valid=" + spawned.isValid() : "");
            if (spawned != null) {
                spawned.remove();
            }
        } catch (Throwable t) {
            outcome = "threw " + t.getClass().getSimpleName();
        }
        say(label + " " + outcome + " events=" + spawnReasons);
    }

    private void reportRegionsFile() {
        Path file =
                getServer()
                        .getPluginsFolder()
                        .toPath()
                        .resolve("WorldGuard/worlds/world/regions.yml");
        if (!Files.isRegularFile(file)) {
            say("regions.yml absent");
            return;
        }
        try {
            List<String> lines = new ArrayList<>();
            for (String line : Files.readAllLines(file)) {
                String trimmed = line.stripTrailing();
                if (!trimmed.isEmpty() && !trimmed.stripLeading().startsWith("#")) {
                    lines.add(trimmed);
                }
            }
            // The flag map is a hash map: its order is not stable even on Paper from run to run,
            // so the entries of every flags: {...} are sorted before comparing.
            String joined = String.join(" ", lines).replaceAll("\\s+", " ");
            java.util.regex.Matcher flags =
                    java.util.regex.Pattern.compile("flags: \\{([^}]*)\\}").matcher(joined);
            StringBuilder out = new StringBuilder();
            while (flags.find()) {
                List<String> entries = new ArrayList<>(List.of(flags.group(1).split(", ")));
                java.util.Collections.sort(entries);
                flags.appendReplacement(
                        out,
                        java.util.regex.Matcher.quoteReplacement(
                                "flags: {" + String.join(", ", entries) + "}"));
            }
            flags.appendTail(out);
            say("regions.yml lines=" + lines.size() + " " + out);
        } catch (IOException e) {
            say("regions.yml unreadable " + e);
        }
    }

    // ---- plumbing ----------------------------------------------------------------------------

    private void report(String label, boolean cancelled, String extra) {
        say(label + " cancelled=" + cancelled + extra + " heard=" + heardNow());
    }

    private List<String> heardNow() {
        List<String> out = new ArrayList<>();
        for (String line : heard) {
            String plain = line.replaceAll("\u00a7.", "");
            // WorldEdit tells an operator once that it runs without its version adapter: a
            // documented difference of the adapter-less path, counted apart (see the wedrive
            // fixture) so the other lines compare like for like.
            if (plain.startsWith("This WorldEdit version does not fully support your version")) {
                notices++;
                continue;
            }
            out.add(plain);
        }
        return out;
    }

    private void call(Event event) {
        heard.clear();
        Bukkit.getPluginManager().callEvent(event);
    }

    private Block block(int x, int y, int z) {
        return bot.getWorld().getBlockAt(x, y, z);
    }

    private static String blockOf(Location location) {
        return location.getBlockX() + "," + location.getBlockY() + "," + location.getBlockZ();
    }

    /**
     * A view of the bot that records what plugins tell it. With {@code identity} set it is a
     * different player: its own id and name, equal only to itself, standing where the bot stands.
     */
    private Player proxy(Player target, UUID identity) {
        Object[] self = new Object[1];
        Player made =
                (Player)
                        java.lang.reflect.Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {Player.class},
                                (proxy, method, args) -> {
                                    String name = method.getName();
                                    if (name.equals("sendMessage")
                                            && args != null
                                            && args.length > 0) {
                                        if (identity == null) {
                                            heard.add(text(args));
                                        }
                                        return null;
                                    }
                                    if (name.equals("spigot") && identity == null) {
                                        return recorder;
                                    }
                                    if (name.equals("equals") && args != null && args.length == 1) {
                                        return proxy == args[0];
                                    }
                                    if (name.equals("hashCode")) {
                                        return System.identityHashCode(proxy);
                                    }
                                    if (identity != null && name.equals("getUniqueId")) {
                                        return identity;
                                    }
                                    if (identity != null
                                            && (name.equals("getName")
                                                    || name.equals("getDisplayName")
                                                    || name.equals("getPlayerListName"))) {
                                        return "Victim";
                                    }
                                    try {
                                        return method.invoke(target, args);
                                    } catch (java.lang.reflect.InvocationTargetException e) {
                                        throw e.getCause();
                                    }
                                });
        self[0] = made;
        return made;
    }

    private static String text(Object[] args) {
        for (Object arg : args) {
            if (arg instanceof Component component) {
                return LegacyComponentSerializer.legacySection().serialize(component);
            }
        }
        Object last = args[args.length - 1];
        if (last instanceof String[] many) {
            return String.join("|", many);
        }
        return String.valueOf(last);
    }

    private void at(Runnable action) {
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            try {
                                action.run();
                            } catch (Throwable t) {
                                say(
                                        "step threw "
                                                + t.getClass().getSimpleName()
                                                + " "
                                                + t.getMessage());
                            }
                        },
                        clock);
        clock += GAP;
    }

    /** Runs a flag command as an operator, then drops the status and outwaits the bypass cache. */
    private void flagAsOperator(String label, String line) {
        at(() -> bot.setOp(true));
        command(label, line);
        at(() -> bot.setOp(false));
        clock += 50L;
    }

    private void command(String label, String line) {
        long start = clock;
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            heard.clear();
                            boolean ok;
                            try {
                                ok = Bukkit.dispatchCommand(actor, line);
                            } catch (Throwable t) {
                                ok = false;
                                say(label + " threw " + t.getClass().getSimpleName());
                            }
                            boolean ran = ok;
                            Bukkit.getScheduler()
                                    .runTaskLater(
                                            this,
                                            () ->
                                                    say(
                                                            label
                                                                    + " ran="
                                                                    + ran
                                                                    + " heard="
                                                                    + heardNow()),
                                            GAP / 2);
                        },
                        start);
        clock += GAP + GAP / 2;
    }
}

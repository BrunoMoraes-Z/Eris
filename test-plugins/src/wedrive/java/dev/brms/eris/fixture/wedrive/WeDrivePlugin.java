// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.wedrive;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.GZIPInputStream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (M4): when {@code ErisBot} joins it runs WorldEdit's editing commands as that player (an
 * operator) over a region of empty air high above the terrain, and after each reports what
 * WorldEdit told the player and what the world holds in the two regions, as a console line {@code
 * we: ...}. The bot is wrapped in a proxy that records every message plugins send it. The schematic
 * step parses the written file itself (a gzip NBT file), so the comparison is of the palette and
 * the counts, never of raw bytes. Nothing printed depends on a UUID or a time, except the edit
 * times of the {@code watchdog} mode, which only {@code WorldEditWatchdogTest} reads.
 *
 * <p>The data folder file {@code mode} picks the scenario: {@code common} (default), {@code
 * adapter}, {@code prototype}, {@code cart}, {@code move}, {@code worldsetup} or {@code watchdog}.
 */
@SuppressWarnings("deprecation")
public final class WeDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final long GAP = 10L;
    private static final int Y = 210;

    private Player bot;
    private Player actor;
    private long clock;
    private final List<String> heard = new ArrayList<>();
    private int notices;

    /** WorldEdit sends through {@code Player#spigot} when the Spigot chat API is there. */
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

    private String mode() {
        Path mode = getDataFolder().toPath().resolve("mode");
        try {
            return Files.isRegularFile(mode) ? Files.readString(mode).trim() : "common";
        } catch (IOException e) {
            return "common";
        }
    }

    private final Map<String, List<String>> worldEvents = new TreeMap<>();

    @EventHandler
    public void onWorldInit(org.bukkit.event.world.WorldInitEvent event) {
        worldEvents.computeIfAbsent(event.getWorld().getName(), k -> new ArrayList<>()).add("init");
    }

    @EventHandler
    public void onWorldLoad(org.bukkit.event.world.WorldLoadEvent event) {
        worldEvents.computeIfAbsent(event.getWorld().getName(), k -> new ArrayList<>()).add("load");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("we: " + text);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!event.getPlayer().getName().equals(BOT)) {
            return;
        }
        bot = event.getPlayer();
        actor =
                (Player)
                        java.lang.reflect.Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {Player.class},
                                (proxy, method, args) -> {
                                    if (method.getName().equals("sendMessage")
                                            && args != null
                                            && args.length > 0) {
                                        heard.add(text(args));
                                        return null;
                                    }
                                    if (method.getName().equals("spigot")) {
                                        return recorder;
                                    }
                                    try {
                                        return method.invoke(bot, args);
                                    } catch (java.lang.reflect.InvocationTargetException e) {
                                        throw e.getCause();
                                    }
                                });
        bot.sendMessage("we: welcome");
        clock = 20L;
        World world = bot.getWorld();
        // The two regions and the standing places are air at this height; the standing places get
        // a platform so the player's block position is the same on both servers.
        at(() -> {
            bot.setOp(true);
            say("ready op=" + bot.isOp() + " world=" + world.getName());
        });
        at(() -> stand(120, 120));
        switch (mode()) {
            case "prototype" -> prototype();
            case "cart" -> cart();
            case "move" -> move();
            case "worldsetup" -> worldSetup();
            case "watchdog" -> watchdog();
            case "regen" -> regen();
            default -> editing(mode().equals("adapter"));
        }
        at(() -> say("notices=" + notices));
        at(() -> bot.sendMessage("we: scenario done"));
        say("scheduled until tick " + clock);
    }

    private void editing(boolean adapterMode) {
        command("pos1", "/pos1 100,210,100");
        command("pos2", "/pos2 104,212,104");
        command("size", "/size");
        command("set stone", "/set stone");
        command("count stone", "/count stone");
        command("undo", "/undo");
        command("redo", "/redo");
        command("copy", "/copy");
        at(() -> stand(140, 140));
        command("paste", "/paste");
        if (adapterMode) {
            // What needs WorldEdit's version adapter: block properties and the schematic format.
            command("set stairs properties", "/set oak_stairs[facing=east,half=top]");
            command("schem save", "/schem save wedrive");
            at(() -> reportSchematic("wedrive"));
        } else {
            command("replace", "/replace stone dirt");
            command("set stairs", "/set oak_stairs");
            command("distr", "/distr");
            command("undo replace", "/undo");
        }
    }

    /**
     * Block entities, entities, biomes, a tag pattern and a feature: a sign with text, a filled
     * chest and a named armor stand are copied, pasted, undone and redone, then overwritten and
     * restored.
     */
    private void prototype() {
        approach();
        vanilla(
                "setblock 100 210 100 oak_sign[rotation=4]{front_text:{messages:"
                        + "['\"hello\"','\"\"','\"\"','\"\"']}}");
        vanilla("setblock 102 210 102 chest{Items:[{Slot:0b,id:\"minecraft:diamond\",count:5}]}");
        vanilla("summon armor_stand 103.5 210 103.5 {NoGravity:1b,CustomName:'\"stand\"'}");
        command("pos1", "/pos1 100,210,100");
        command("pos2", "/pos2 104,212,104");
        at(() -> stand(100, 100));
        command("copy -e", "/copy -e");
        at(() -> stand(140, 140));
        command("paste -e", "/paste -e");
        contents("after paste", 140);
        command("undo paste", "/undo");
        contents("after undo paste", 140);
        command("redo paste", "/redo");
        contents("after redo paste", 140);
        command("set over chest", "/set glass");
        contents("source after set", 100);
        command("undo set", "/undo");
        contents("source after undo set", 100);
        command("replace", "/replace chest stone");
        command("undo replace", "/undo");
        contents("source after undo replace", 100);
        command("pos1 empty", "/pos1 100,220,100");
        command("pos2 empty", "/pos2 104,222,104");
        command("setbiome", "/setbiome desert");
        at(() -> say("biome=" + bot.getWorld().getBiome(102, 220, 102).getKey()));
        command("set logs", "/set ##logs");
        at(() -> say("logs placed=" + logs(100, 104, 220, 222, 100, 104)));
        command("undo logs", "/undo");
        at(() -> say("logs placed=" + logs(100, 104, 220, 222, 100, 104)));
        command("schem save", "/schem save wedrive");
        at(() -> reportSchematic("wedrive"));
        at(() -> {
            bot.getWorld().getBlockAt(160, Y - 1, 160).setType(Material.GRASS_BLOCK);
            bot.teleport(new Location(bot.getWorld(), 160.5, Y, 160.5));
        });
        command("feature", "/feature minecraft:oak");
        at(() -> say("tree=" + (logs(156, 164, Y, Y + 8, 156, 164) > 0)));
        command("undo feature", "/undo");
        at(() -> say("tree=" + (logs(156, 164, Y, Y + 8, 156, 164) > 0)));
        dropped("end");
    }

    /**
     * A filled chest minecart is pasted, a garbage collection clears every weak reference, and the
     * paste is undone, redone and undone again (ADR-059 decision 8).
     */
    private void cart() {
        approach();
        vanilla("setblock 102 209 102 stone");
        vanilla("setblock 102 210 102 rail");
        vanilla(
                "summon chest_minecart 102.5 210.0625 102.5 {Items:["
                        + "{Slot:0b,id:\"minecraft:diamond\",count:5},"
                        + "{Slot:1b,id:\"minecraft:emerald\",count:3}]}");
        command("pos1", "/pos1 100,209,100");
        command("pos2", "/pos2 104,212,104");
        at(() -> stand(100, 100));
        command("copy -e", "/copy -e");
        at(() -> stand(140, 140));
        command("paste -e", "/paste -e");
        entities("after paste", 140);
        dropped("after paste");
        collect();
        command("undo", "/undo");
        entities("after undo", 140);
        dropped("after undo");
        collect();
        command("redo", "/redo");
        entities("after redo", 140);
        dropped("after redo");
        collect();
        command("undo again", "/undo");
        entities("after second undo", 140);
        dropped("after second undo");
        entities("source", 100);
    }

    /** The selection of the regen scenario in each dimension: two chunks square. */
    private record Selection(World.Environment environment, int x, int z, int y1, int y2) {}

    private static final List<Selection> SELECTIONS =
            List.of(
                    new Selection(World.Environment.NORMAL, 160, 160, 40, 103),
                    new Selection(World.Environment.NETHER, 64, 64, 30, 93),
                    new Selection(World.Environment.THE_END, 32, 32, 40, 87));

    private static final int SIDE = 32;
    private static final long SEED = 123456789L;

    /**
     * {@code //regen} in the three dimensions (ADR-059 track F). Features that cross chunk borders
     * can depend on the generation order, so each seed is run twice with the selection and twice
     * with a larger one, and a position that differs between those runs is written as {@code ?}.
     * The states go to {@code regen-<dimension>-<run>.txt} in the data folder, one per line in x,
     * y, z order.
     */
    private void regen() {
        vanilla("gamerule randomTickSpeed 0");
        vanilla("gamerule doMobSpawning false");
        vanilla("gamerule doFireTick false");
        for (Selection selection : SELECTIONS) {
            regen(selection);
        }
    }

    private void regen(Selection selection) {
        String dimension = selection.environment().name().toLowerCase(java.util.Locale.ROOT);
        Map<String, List<String>> shots = new TreeMap<>();
        at(() -> {
            World world = world(selection);
            for (int x = (selection.x() >> 4) - 1; x <= (selection.x() + SIDE) >> 4; x++) {
                for (int z = (selection.z() >> 4) - 1; z <= (selection.z() + SIDE) >> 4; z++) {
                    world.setChunkForceLoaded(x, z, true);
                }
            }
        });
        clock += 200L;
        at(() -> command("/world " + world(selection).getName()));
        at(() -> select(selection, 0));
        for (String seed : List.of("", " " + SEED)) {
            String run = seed.isEmpty() ? "world" : "seeded";
            for (int i = 1; i <= 2; i++) {
                String shot = run + i;
                at(() -> command("/set glass"));
                at(() -> shots.put("before", snapshot(selection)));
                at(() -> command("/regen" + seed));
                at(() -> shots.put(shot, snapshot(selection)));
                at(() -> command("/undo"));
                at(() ->
                        say(
                                dimension
                                        + " "
                                        + shot
                                        + " undo differences="
                                        + differences(shots.get("before"), snapshot(selection))));
                // The glass of this round and the set before it are undone too.
                at(() -> command("/undo"));
            }
            // Two more runs that generate in another order: the selection is a chunk larger to
            // the north-west, then to the south-east, so other chunks are generated first. What
            // is compared stays the same box.
            for (int i = 3; i <= 4; i++) {
                String shot = run + i;
                int grow = i == 3 ? -16 : 16;
                at(() -> select(selection, grow));
                at(() -> command("/set glass"));
                at(() -> command("/regen" + seed));
                at(() -> shots.put(shot, snapshot(selection)));
                at(() -> command("/undo"));
                at(() -> command("/undo"));
                at(() -> select(selection, 0));
            }
            at(() ->
                    write(
                            dimension + "-" + run,
                            shots.get(run + 1),
                            shots.get(run + 2),
                            shots.get(run + 3),
                            shots.get(run + 4)));
        }
        at(() ->
                say(
                        dimension
                                + " seed changes positions="
                                + (differences(shots.get("world2"), shots.get("seeded2")) > 0)));
        at(() -> {
            long glass = shots.get("world2").stream().filter("minecraft:glass"::equals).count();
            say(dimension + " left as glass=" + glass);
        });
    }

    /** Selects the box, grown by {@code grow} blocks to one side when it is not zero. */
    private void select(Selection selection, int grow) {
        int low = Math.min(grow, 0);
        int high = Math.max(grow, 0);
        command(
                "/pos1 "
                        + (selection.x() + low)
                        + ","
                        + selection.y1()
                        + ","
                        + (selection.z() + low));
        command(
                "/pos2 "
                        + (selection.x() + SIDE - 1 + high)
                        + ","
                        + selection.y2()
                        + ","
                        + (selection.z() + SIDE - 1 + high));
    }

    private World world(Selection selection) {
        return Bukkit.getWorlds().stream()
                .filter(world -> world.getEnvironment() == selection.environment())
                .findFirst()
                .orElseThrow();
    }

    private void command(String line) {
        heard.clear();
        long start = System.nanoTime();
        boolean ran = Bukkit.dispatchCommand(actor, line);
        List<String> said = heardNow();
        if (line.startsWith("/regen")) {
            say("command " + line + " ran=" + ran + " heard=" + said);
            getLogger().info("regen took ms=" + (System.nanoTime() - start) / 1_000_000);
        }
    }

    private List<String> snapshot(Selection selection) {
        World world = world(selection);
        List<String> states = new ArrayList<>();
        for (int x = selection.x(); x < selection.x() + SIDE; x++) {
            for (int y = selection.y1(); y <= selection.y2(); y++) {
                for (int z = selection.z(); z < selection.z() + SIDE; z++) {
                    states.add(world.getBlockAt(x, y, z).getBlockData().getAsString());
                }
            }
        }
        return states;
    }

    private static int differences(List<String> one, List<String> other) {
        int count = 0;
        for (int i = 0; i < one.size(); i++) {
            if (!one.get(i).equals(other.get(i))) {
                count++;
            }
        }
        return count;
    }

    /** The states of the second run; {@code ?} where any run of the server differs from it. */
    @SafeVarargs
    private void write(String name, List<String>... runs) {
        List<String> second = runs[1];
        List<String> lines = new ArrayList<>(second.size());
        int[] varies = new int[2];
        for (int i = 0; i < second.size(); i++) {
            boolean repeat = !second.get(i).equals(runs[0].get(i));
            boolean order =
                    !second.get(i).equals(runs[2].get(i)) || !second.get(i).equals(runs[3].get(i));
            varies[0] += repeat ? 1 : 0;
            varies[1] += !repeat && order ? 1 : 0;
            lines.add(repeat || order ? "?" : second.get(i));
        }
        getLogger()
                .info(name + " varies between runs=" + varies[0] + " with order=" + varies[1]);
        try {
            Files.createDirectories(getDataFolder().toPath());
            Files.write(getDataFolder().toPath().resolve("regen-" + name + ".txt"), lines);
            Files.write(getDataFolder().toPath().resolve("regen-" + name + "-second.txt"), second);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /**
     * Force-loads the source region, so the vanilla commands that stage it find it loaded, and puts
     * the bot next to it.
     */
    private void approach() {
        load(100, true);
        at(() -> stand(100, 90));
    }

    /** {@code //move -e} of blocks and entities into chunks that are not loaded, and its undo. */
    private void move() {
        approach();
        vanilla("setblock 102 209 102 stone");
        vanilla("setblock 102 210 102 rail");
        vanilla("setblock 100 210 100 chest{Items:[{Slot:0b,id:\"minecraft:diamond\",count:5}]}");
        vanilla(
                "summon chest_minecart 102.5 210.0625 102.5 {Items:["
                        + "{Slot:0b,id:\"minecraft:emerald\",count:3}]}");
        vanilla("summon armor_stand 103.5 210 103.5 {NoGravity:1b,CustomName:'\"stand\"'}");
        vanilla("summon cow 101.5 210 103.5 {NoAI:1b,NoGravity:1b,CustomName:'\"cow\"'}");
        command("pos1", "/pos1 100,209,100");
        command("pos2", "/pos2 104,212,104");
        entities("before", 100);
        at(() ->
                say(
                        "target loaded before move="
                                + bot.getWorld().isChunkLoaded(2100 >> 4, 100 >> 4)));
        command("move", "/move 2000 east -e");
        entities("source after move", 100);
        dropped("after move");
        load(2100, true);
        contents("target after move", 2100);
        load(2100, false);
        // Long enough for the released chunks to unload on either server.
        clock += 600L;
        at(() ->
                say(
                        "target loaded after release="
                                + bot.getWorld().isChunkLoaded(2100 >> 4, 100 >> 4)));
        load(2100, true);
        contents("target after reload", 2100);
        command("undo", "/undo");
        contents("source after undo", 100);
        contents("target after undo", 2100);
        dropped("after undo");
        // The same move, undone while the target was never loaded by anything but the edit.
        command("move far", "/move 4000 east -e");
        command("undo far", "/undo");
        contents("source after far undo", 100);
        load(4100, true);
        contents("far target after undo", 4100);
        dropped("after far undo");
        // And kept: a move whose target is looked at only long after the edit.
        command("move kept", "/move 6000 east -e");
        clock += 600L;
        load(6100, true);
        contents("kept target", 6100);
        entities("source after kept move", 100);
        dropped("end");
    }

    /** What the world setup of ADR-059 decisions 2 and 3 gives a plugin. */
    private void worldSetup() {
        at(() -> worldEvents.forEach((world, events) -> say("events " + world + "=" + events)));
        at(() -> tags("blocks"));
        at(() -> tags("items"));
    }

    private void tags(String registry) {
        Map<String, String> vanillaTags = new TreeMap<>();
        int other = 0;
        for (org.bukkit.Tag<Material> tag : Bukkit.getTags(registry, Material.class)) {
            if (!tag.getKey().getNamespace().equals("minecraft")) {
                other++;
                continue;
            }
            List<String> values = new ArrayList<>();
            tag.getValues().forEach(m -> values.add(m.getKey().getKey()));
            java.util.Collections.sort(values);
            vanillaTags.put(tag.getKey().getKey(), String.join(",", values));
        }
        say("tags " + registry + " count=" + vanillaTags.size());
        vanillaTags.forEach((key, values) -> say("tag " + registry + " " + key + "=" + values));
        say("tags " + registry + " other namespaces=" + other);
    }

    /**
     * One edit and its undo, each large enough to hold the tick for longer than {@code
     * max-tick-time}, timed; then a hang that no plugin reports to the watchdog.
     */
    private void watchdog() {
        command("limit", "/limit -1");
        command("pos1", "/pos1 0,100,0");
        command("pos2", "/pos2 255,199,255");
        timed("long set", "/set stone");
        at(() -> say("corner=" + bot.getWorld().getBlockAt(255, 199, 255).getType()));
        timed("long undo", "/undo");
        at(() -> say("corner=" + bot.getWorld().getBlockAt(255, 199, 255).getType()));
        clock += 100L;
        at(() -> {
            say("survived");
            try {
                Thread.sleep(120_000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            say("the hang ended");
        });
    }

    private void timed(String label, String line) {
        at(() -> {
            long start = System.nanoTime();
            Bukkit.dispatchCommand(actor, line);
            say(label + " millis=" + (System.nanoTime() - start) / 1_000_000L);
        });
    }

    private void vanilla(String line) {
        at(() -> {
            if (!Bukkit.dispatchCommand(Bukkit.getConsoleSender(), line)) {
                say("vanilla command failed: " + line);
            }
        });
    }

    /** The column the two regions start at, for {@code x} and {@code z}: z follows x up to 140. */
    private static int zOf(int x) {
        return x > 1000 ? 100 : x;
    }

    /** The non-air blocks of the region at column x, with sign text and container contents. */
    private void contents(String label, int x) {
        at(() -> {
            World world = bot.getWorld();
            int z = zOf(x);
            List<String> blocks = new ArrayList<>();
            for (int dx = 0; dx <= 4; dx++) {
                for (int y = Y - 1; y <= Y + 2; y++) {
                    for (int dz = 0; dz <= 4; dz++) {
                        org.bukkit.block.Block block = world.getBlockAt(x + dx, y, z + dz);
                        Material type = block.getType();
                        if (type == Material.AIR || type == Material.STONE && y == Y - 1) {
                            continue;
                        }
                        String text =
                                dx
                                        + "/"
                                        + (y - Y)
                                        + "/"
                                        + dz
                                        + "="
                                        + block.getBlockData().getAsString();
                        org.bukkit.block.BlockState state = block.getState();
                        if (state instanceof org.bukkit.block.Sign sign) {
                            text += " text=" + String.join("|", sign.getLines());
                        }
                        if (state instanceof org.bukkit.block.Container container) {
                            text += " items=" + items(container.getInventory());
                        }
                        blocks.add(text);
                    }
                }
            }
            // A paste is relative to where the player copied, so look a few blocks around.
            say(label + " blocks=" + blocks);
        });
        entities(label, x);
    }

    private void entities(String label, int x) {
        at(() -> {
            int z = zOf(x);
            List<String> found = new ArrayList<>();
            for (org.bukkit.entity.Entity entity : bot.getWorld().getEntities()) {
                Location at = entity.getLocation();
                if (entity instanceof Player
                        || entity instanceof org.bukkit.entity.Item
                        || at.getY() < Y - 2
                        || Math.abs(at.getBlockX() - x - 2) > 10
                        || Math.abs(at.getBlockZ() - z - 2) > 10) {
                    continue;
                }
                String text =
                        entity.getType()
                                + "@"
                                + (at.getBlockX() - x)
                                + "/"
                                + (at.getBlockY() - Y)
                                + "/"
                                + (at.getBlockZ() - z);
                if (entity.getCustomName() != null) {
                    text += " name=" + entity.getCustomName();
                }
                found.add(text);
            }
            java.util.Collections.sort(found);
            say(label + " entities=" + found);
            // The contents of the chest minecarts there, as the game reports them.
            Bukkit.dispatchCommand(
                    Bukkit.getConsoleSender(),
                    "execute positioned "
                            + (x + 2)
                            + " "
                            + Y
                            + " "
                            + (z + 2)
                            + " as @e[type=minecraft:chest_minecart,distance=..12]"
                            + " run data get entity @s Items");
        });
    }

    private static Map<String, Integer> items(org.bukkit.inventory.Inventory inventory) {
        Map<String, Integer> counts = new TreeMap<>();
        for (org.bukkit.inventory.ItemStack stack : inventory.getStorageContents()) {
            if (stack != null && stack.getType() != Material.AIR) {
                counts.merge(stack.getType().name(), stack.getAmount(), Integer::sum);
            }
        }
        return counts;
    }

    /** The dropped diamonds, emeralds and rails in the loaded part of the world. */
    private void dropped(String label) {
        at(() -> {
            Map<String, Integer> counts = new TreeMap<>();
            for (org.bukkit.entity.Item item :
                    bot.getWorld().getEntitiesByClass(org.bukkit.entity.Item.class)) {
                Material type = item.getItemStack().getType();
                // Only what the scenarios put there: the world drops items of its own.
                if (type == Material.DIAMOND || type == Material.EMERALD || type == Material.RAIL) {
                    counts.merge(type.name(), item.getItemStack().getAmount(), Integer::sum);
                }
            }
            say(label + " dropped=" + counts);
        });
    }

    /** Collects garbage until an unreferenced object is gone, as WorldEdit's weak references do. */
    private void collect() {
        at(() -> {
            java.lang.ref.WeakReference<Object> canary =
                    new java.lang.ref.WeakReference<>(new Object());
            for (int i = 0; i < 50 && canary.get() != null; i++) {
                System.gc();
            }
            say("collected=" + (canary.get() == null));
        });
    }

    /** Force-loads, or releases, the chunks around the region at column x. */
    private void load(int x, boolean loaded) {
        int z = zOf(x);
        vanilla(
                "forceload "
                        + (loaded ? "add " : "remove ")
                        + (x - 16)
                        + " "
                        + (z - 16)
                        + " "
                        + (x + 20)
                        + " "
                        + (z + 20));
        clock += loaded ? 60L : 0L;
    }

    private int logs(int x1, int x2, int y1, int y2, int z1, int z2) {
        int count = 0;
        for (int x = x1; x <= x2; x++) {
            for (int y = y1; y <= y2; y++) {
                for (int z = z1; z <= z2; z++) {
                    if (bot.getWorld().getBlockAt(x, y, z).getType().name().endsWith("_LOG")
                            || bot.getWorld().getBlockAt(x, y, z).getType().name().endsWith("_WOOD")
                            || bot.getWorld().getBlockAt(x, y, z).getType().name().endsWith("_STEM")
                            || bot.getWorld()
                                    .getBlockAt(x, y, z)
                                    .getType()
                                    .name()
                                    .endsWith("_HYPHAE")) {
                        count++;
                    }
                }
            }
        }
        return count;
    }

    /** Puts the bot on a one-block platform at the given column, in the middle of the block. */
    private void stand(int x, int z) {
        World world = bot.getWorld();
        world.getBlockAt(x, Y - 1, z).setType(Material.STONE);
        bot.teleport(new Location(world, x + 0.5, Y, z + 0.5));
        say(
                "stand at="
                        + bot.getLocation().getBlockX()
                        + ","
                        + bot.getLocation().getBlockY()
                        + ","
                        + bot.getLocation().getBlockZ());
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
                                                                    + heardNow()
                                                                    + " "
                                                                    + regions()),
                                            GAP / 2);
                        },
                        start);
        clock += GAP + GAP / 2;
    }

    private List<String> heardNow() {
        List<String> out = new ArrayList<>();
        for (String line : heard) {
            String plain = line.replaceAll("\u00a7.", "");
            // WorldEdit tells an operator once that it runs without its version adapter. That
            // message is the documented difference of the adapter-less path: it is counted and
            // reported on its own line (notices=) so the other lines compare like for like.
            if (plain.startsWith("This WorldEdit version does not fully support your version")) {
                notices++;
                continue;
            }
            out.add(plain);
        }
        return out;
    }

    private static String text(Object[] args) {
        Object last = args[args.length - 1];
        if (last instanceof Component component) {
            return LegacyComponentSerializer.legacySection().serialize(component);
        }
        for (Object arg : args) {
            if (arg instanceof Component component) {
                return LegacyComponentSerializer.legacySection().serialize(component);
            }
        }
        if (last instanceof String[] many) {
            return String.join("|", many);
        }
        return String.valueOf(last);
    }

    /**
     * What the two regions hold: the source region A (x 100..104) and the paste target B (x
     * 120..124).
     */
    private String regions() {
        return "A="
                + count(100, 104, Y, Y + 2, 100, 104)
                + " B="
                + count(120, 124, Y, Y + 2, 120, 124);
    }

    private String count(int x1, int x2, int y1, int y2, int z1, int z2) {
        World world = bot.getWorld();
        Map<String, Integer> counts = new TreeMap<>();
        for (int x = x1; x <= x2; x++) {
            for (int y = y1; y <= y2; y++) {
                for (int z = z1; z <= z2; z++) {
                    counts.merge(
                            world.getBlockAt(x, y, z).getBlockData().getAsString(),
                            1,
                            Integer::sum);
                }
            }
        }
        return counts.toString();
    }

    // ---- schematic --------------------------------------------------------------------------

    private void reportSchematic(String name) {
        Path dir = getServer().getPluginsFolder().toPath().resolve("WorldEdit/schematics");
        Path file = dir.resolve(name + ".schem");
        if (!Files.isRegularFile(file)) {
            say("schematic file=absent");
            return;
        }
        try (InputStream in = new GZIPInputStream(Files.newInputStream(file));
                DataInputStream data = new DataInputStream(in)) {
            data.readByte();
            data.readUTF();
            Object root = readPayload(data, (byte) 10);
            @SuppressWarnings("unchecked")
            Map<String, Object> top = (Map<String, Object>) root;
            @SuppressWarnings("unchecked")
            Map<String, Object> schematic =
                    top.containsKey("Schematic") ? (Map<String, Object>) top.get("Schematic") : top;
            say("schematic " + describe(schematic));
        } catch (IOException | RuntimeException e) {
            say("schematic unreadable " + e);
        }
    }

    @SuppressWarnings("unchecked")
    private static String describe(Map<String, Object> schematic) {
        Map<String, Object> blocks = (Map<String, Object>) schematic.get("Blocks");
        Map<String, Object> palette =
                blocks != null
                        ? (Map<String, Object>) blocks.get("Palette")
                        : (Map<String, Object>) schematic.get("Palette");
        byte[] raw =
                blocks != null ? (byte[]) blocks.get("Data") : (byte[]) schematic.get("BlockData");
        Map<Integer, String> byId = new TreeMap<>();
        for (Map.Entry<String, Object> entry : palette.entrySet()) {
            byId.put(((Number) entry.getValue()).intValue(), entry.getKey());
        }
        Map<String, Integer> counts = new TreeMap<>();
        int index = 0;
        while (index < raw.length) {
            int value = 0;
            int shift = 0;
            int b;
            do {
                b = raw[index++] & 0xff;
                value |= (b & 0x7f) << shift;
                shift += 7;
            } while ((b & 0x80) != 0);
            counts.merge(byId.get(value), 1, Integer::sum);
        }
        int[] offset = (int[]) schematic.get("Offset");
        return "version="
                + schematic.get("Version")
                + " dimensions="
                + schematic.get("Width")
                + "x"
                + schematic.get("Height")
                + "x"
                + schematic.get("Length")
                + " offset="
                + (offset == null ? "none" : java.util.Arrays.toString(offset))
                + " palette="
                + counts;
    }

    /** A just-enough NBT reader: compounds, lists, strings, numbers, byte and int arrays. */
    private static Object readPayload(DataInputStream in, byte type) throws IOException {
        switch (type) {
            case 1:
                return in.readByte();
            case 2:
                return in.readShort();
            case 3:
                return in.readInt();
            case 4:
                return in.readLong();
            case 5:
                return in.readFloat();
            case 6:
                return in.readDouble();
            case 7:
                {
                    byte[] bytes = new byte[in.readInt()];
                    in.readFully(bytes);
                    return bytes;
                }
            case 8:
                return in.readUTF();
            case 9:
                {
                    byte inner = in.readByte();
                    int size = in.readInt();
                    List<Object> list = new ArrayList<>();
                    for (int i = 0; i < size; i++) {
                        list.add(readPayload(in, inner));
                    }
                    return list;
                }
            case 10:
                {
                    Map<String, Object> map = new TreeMap<>();
                    while (true) {
                        byte child = in.readByte();
                        if (child == 0) {
                            return map;
                        }
                        String key = in.readUTF();
                        map.put(key, readPayload(in, child));
                    }
                }
            case 11:
                {
                    int[] ints = new int[in.readInt()];
                    for (int i = 0; i < ints.length; i++) {
                        ints[i] = in.readInt();
                    }
                    return ints;
                }
            case 12:
                {
                    long[] longs = new long[in.readInt()];
                    for (int i = 0; i < longs.length; i++) {
                        longs[i] = in.readLong();
                    }
                    return longs;
                }
            default:
                throw new IOException("NBT tag " + type);
        }
    }
}

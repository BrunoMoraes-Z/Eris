// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.fluiddrive;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-039): when {@code ErisBot} joins it stages fluids and buckets on a stone platform in
 * the sky and reports what is left. It calls no event. Fluid sources are placed with the console
 * {@code /setblock}; buckets, block items and the GriefPrevention claim corners are real right
 * clicks of the client, asked of the harness through chat cues ({@code wg: console}, {@code wg:
 * bucket}, {@code wg: use}). The stage itself is built with the API. The {@code fluidprobe} fixture
 * records the events.
 *
 * <p>The scenario is read from {@code plugins/FluidDrive/scenario.txt}: {@code worldguard}, {@code
 * griefprevention} or {@code fields}.
 */
public final class FluidDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;

    /** Long enough for water (5 ticks a block) and lava (30 ticks a block) to settle. */
    private static final int SETTLE = 300;

    private final Deque<Consumer<Runnable>> steps = new ArrayDeque<>();
    private Player bot;
    private World world;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("fluid: " + text);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!event.getPlayer().getName().equals(BOT)) {
            return;
        }
        bot = event.getPlayer();
        world = bot.getWorld();
        bot.sendMessage("wg: welcome");
        String scenario;
        try {
            scenario = Files.readString(Path.of(getDataFolder().getPath(), "scenario.txt")).trim();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        then(
                20,
                () -> {
                    bot.setGameMode(GameMode.SURVIVAL);
                    floor();
                    bot.teleport(new Location(world, 260.5, Y + 1, 216.5));
                    bot.setOp(true);
                });
        // One real step of the client, so that the chunks around the stages count as loaded.
        then(40, () -> bot.sendMessage("wg: walk 261.5 216.5 fluiddone"));
        for (String command :
                new String[] {
                    "gamerule logAdminCommands false",
                    "gamerule doFireTick false",
                    "gamerule doWeatherCycle false",
                    "gamerule doDaylightCycle false",
                    "gamerule doMobSpawning false",
                    "gamerule randomTickSpeed 0",
                    "weather clear",
                    "time set noon",
                    "difficulty hard"
                }) {
            console(command);
        }
        switch (scenario) {
            case "worldguard" -> worldGuard();
            case "griefprevention" -> griefPrevention();
            default -> fields();
        }
        then(1, () -> bot.sendMessage("wg: scenario done"));
        // Not from inside the join event: the stage starts once the player is settled.
        later(40, this::run);
    }

    /** The walking client reports that its step ended. */
    @Override
    public boolean onCommand(
            org.bukkit.command.CommandSender sender,
            org.bukkit.command.Command command,
            String label,
            String[] args) {
        return true;
    }

    // ---- the step queue -----------------------------------------------------------------------

    private void later(int ticks, Runnable action) {
        Bukkit.getScheduler().runTaskLater(this, action, ticks);
    }

    private void run() {
        Consumer<Runnable> step = steps.poll();
        if (step != null) {
            step.accept(this::run);
        }
    }

    private void then(int ticksAfter, Runnable action) {
        steps.add(next -> {
            try {
                action.run();
            } catch (Throwable t) {
                say("step threw " + t);
                getLogger().log(java.util.logging.Level.WARNING, "step", t);
            }
            later(ticksAfter, next);
        });
    }

    private void console(String command) {
        then(6, () -> bot.sendMessage("wg: console " + command));
    }

    private void command(String line) {
        then(10, () -> bot.performCommand(line));
    }

    private void probe(String line) {
        then(2, () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "fluidprobe " + line));
    }

    private void zone(String name, int x1, int z1, int x2, int z2) {
        probe("zone " + name + " " + x1 + " " + z1 + " " + x2 + " " + z2);
    }

    private void dump(String label, String kinds, String zones) {
        // The probe splits its arguments at spaces.
        probe("dump " + label.replace(' ', '_') + " " + kinds + " " + zones);
    }

    // ---- blocks -------------------------------------------------------------------------------

    private Block block(int x, int y, int z) {
        return world.getBlockAt(x, y, z);
    }

    private void set(int x, int y, int z, Material material) {
        block(x, y, z).setType(material);
    }

    private void floor() {
        for (int x = 194; x <= 345; x++) {
            for (int z = 192; z <= 262; z++) {
                set(x, Y - 1, z, Material.STONE);
                set(x, Y, z, Material.STONE);
            }
        }
    }

    private static String data(Block block) {
        return block.getBlockData().getAsString().replace("minecraft:", "");
    }

    /** {@code .} for air, {@code w3} and {@code l0} for fluids by level, else the block data. */
    private static String cell(Block block) {
        String data = data(block);
        if (data.equals("air")) {
            return ".";
        }
        if (data.startsWith("water[level=") || data.startsWith("lava[level=")) {
            return data.charAt(0) + data.substring(data.indexOf('=') + 1, data.length() - 1);
        }
        return data;
    }

    /** Stone walls along a channel of {@code length} cells from {@code x} towards east. */
    private void channel(int x, int z, int length) {
        then(
                2,
                () -> {
                    for (int i = -1; i <= length; i++) {
                        set(x + i, Y + 1, z - 1, Material.STONE);
                        set(x + i, Y + 1, z + 1, Material.STONE);
                    }
                    set(x - 1, Y + 1, z, Material.STONE);
                    set(x + length, Y + 1, z, Material.STONE);
                });
    }

    /** A shaft one block wide from {@code Y + 1} to {@code top}. */
    private void shaft(int x, int z, int top) {
        then(
                2,
                () -> {
                    for (int y = Y + 1; y <= top; y++) {
                        set(x - 1, y, z, Material.STONE);
                        set(x + 1, y, z, Material.STONE);
                        set(x, y, z - 1, Material.STONE);
                        set(x, y, z + 1, Material.STONE);
                    }
                });
    }

    private void source(int x, int y, int z, String fluid) {
        console("setblock " + x + " " + y + " " + z + " " + fluid);
    }

    private void cells(String label, int x, int z, int length) {
        then(
                1,
                () -> {
                    List<String> found = new ArrayList<>();
                    for (int i = 0; i < length; i++) {
                        found.add(cell(block(x + i, Y + 1, z)));
                    }
                    say(label + ": " + String.join(" ", found));
                });
    }

    private void column(String label, int x, int z, int top) {
        then(
                1,
                () -> {
                    List<String> found = new ArrayList<>();
                    for (int y = Y + 1; y <= top; y++) {
                        found.add(cell(block(x, y, z)));
                    }
                    say(label + ": " + String.join(" ", found));
                });
    }

    // ---- flows ----------------------------------------------------------------------------------

    /**
     * Water and lava placed outside at {@code x = 208} flowing towards {@code x = 210}, inside at
     * {@code x = 214}, into a second area, and a control beside them.
     */
    private void flows() {
        channel(208, 200, 9);
        channel(208, 204, 5);
        channel(214, 208, 9);
        channel(214, 212, 5);
        channel(208, 230, 9);
        channel(208, 233, 5);
        channel(208, 237, 9);
        channel(208, 241, 5);
        source(208, Y + 1, 200, "water");
        source(208, Y + 1, 204, "lava");
        source(214, Y + 1, 208, "water");
        source(214, Y + 1, 212, "lava");
        source(208, Y + 1, 230, "water");
        source(208, Y + 1, 233, "lava");
        source(208, Y + 1, 237, "water");
        source(208, Y + 1, 241, "lava");
        then(SETTLE, () -> {});
        cells("water into", 208, 200, 9);
        cells("lava into", 208, 204, 5);
        cells("water inside", 214, 208, 9);
        cells("lava inside", 214, 212, 5);
        cells("water into plain", 208, 230, 9);
        cells("lava into plain", 208, 233, 5);
        cells("water control", 208, 237, 9);
        cells("lava control", 208, 241, 5);
    }

    /** Sources above an area that ends at {@code Y + 2}, and the same outside every area. */
    private void fromAbove() {
        for (int x : new int[] {213, 240}) {
            shaft(x, 246, Y + 5);
            shaft(x, 252, Y + 5);
            source(x, Y + 5, 246, "water");
            source(x, Y + 5, 252, "lava");
        }
        then(SETTLE, () -> {});
        column("water from above", 213, 246, Y + 5);
        column("lava from above", 213, 252, Y + 5);
        column("water from above control", 240, 246, Y + 5);
        column("lava from above control", 240, 252, Y + 5);
    }

    // ---- formations -----------------------------------------------------------------------------

    private void obsidian(String label, int x, int z) {
        channel(x, z, 3);
        source(x, Y + 1, z, "lava");
        then(100, () -> {});
        source(x + 1, Y + 1, z, "water");
        then(100, () -> {});
        cells(label + " obsidian", x, z, 3);
    }

    private void cobblestone(String label, int x, int z) {
        channel(x, z, 6);
        source(x, Y + 1, z, "lava");
        then(150, () -> {});
        source(x + 4, Y + 1, z, "water");
        then(100, () -> {});
        cells(label + " cobblestone", x, z, 6);
    }

    /** Lava falling onto water. */
    private void stone(String label, int x, int z) {
        shaft(x, z, Y + 2);
        source(x, Y + 1, z, "water");
        source(x, Y + 2, z, "lava");
        then(150, () -> {});
        column(label + " stone", x, z, Y + 2);
    }

    /** Lava over soul soil beside blue ice. */
    private void basalt(String label, int x, int z) {
        channel(x, z, 2);
        then(
                2,
                () -> {
                    set(x, Y, z, Material.SOUL_SOIL);
                    set(x + 1, Y + 1, z, Material.BLUE_ICE);
                });
        source(x, Y + 1, z, "lava");
        then(100, () -> {});
        cells(label + " basalt", x, z, 2);
    }

    private void formations(String label, int x) {
        obsidian(label, x, 198);
        cobblestone(label, x, 204);
        stone(label, x, 210);
        basalt(label, x, 216);
    }

    /** Lava from outside meets water placed inside. */
    private void border() {
        channel(208, 220, 6);
        source(208, Y + 1, 220, "lava");
        then(150, () -> {});
        source(212, Y + 1, 220, "water");
        then(200, () -> {});
        cells("border", 208, 220, 6);
    }

    // ---- buckets and block items ---------------------------------------------------------------

    private static String item(ItemStack stack) {
        return stack == null || stack.getType().isAir()
                ? "-"
                : stack.getType() + "x" + stack.getAmount();
    }

    private String inventory() {
        List<String> rest = new ArrayList<>();
        for (int slot = 1; slot < 36; slot++) {
            String found = item(bot.getInventory().getItem(slot));
            if (!found.equals("-")) {
                rest.add(slot + ":" + found);
            }
        }
        return "main="
                + item(bot.getInventory().getItem(0))
                + " off="
                + item(bot.getInventory().getItemInOffHand())
                + " rest="
                + rest;
    }

    private int takeCod(int x, int z) {
        int found = 0;
        for (Entity entity : world.getEntities()) {
            Location at = entity.getLocation();
            if (entity.getType() == EntityType.COD
                    && Math.abs(at.getX() - x) < 8
                    && Math.abs(at.getZ() - z) < 8) {
                found++;
                entity.remove();
            }
        }
        return found;
    }

    /**
     * One right click in the pit at {@code (x, Y, z)}, the bot standing west of it.
     *
     * @param pit the block data of the pit before the click
     * @param clickY the block the client has under its crosshair
     * @param aimY the height the look direction aims at
     * @param places the item places a block: only {@code use_item_on} is sent
     */
    private void click(
            String label,
            int x,
            int z,
            String pit,
            GameMode mode,
            Material main,
            Material off,
            int offAmount,
            int clickY,
            double aimY,
            boolean offHand,
            boolean places) {
        click(label, x, z, pit, mode, main, off, offAmount, clickY, aimY, offHand, places, 1);
    }

    /** As the other {@code click}, naming the side a placing click hits. */
    private void click(
            String label,
            int x,
            int z,
            String pit,
            GameMode mode,
            Material main,
            Material off,
            int offAmount,
            int clickY,
            double aimY,
            boolean offHand,
            boolean places,
            int face) {
        then(
                5,
                () -> {
                    bot.setGameMode(mode);
                    bot.getInventory().clear();
                    bot.getInventory().setHeldItemSlot(0);
                    block(x, Y, z).setBlockData(Bukkit.createBlockData(pit), false);
                    if (main != null) {
                        bot.getInventory().setItemInMainHand(new ItemStack(main));
                    }
                    if (off != null) {
                        bot.getInventory().setItemInOffHand(new ItemStack(off, offAmount));
                    }
                });
        float pitch = (float) Math.toDegrees(Math.atan2(Y + 2.62 - aimY, 1.0));
        then(20, () -> bot.teleport(new Location(world, x - 0.5, Y + 1, z + 0.5, -90f, pitch)));
        probe("clear");
        then(
                30,
                () ->
                        bot.sendMessage(
                                places
                                        ? "wg: use "
                                                + x
                                                + " "
                                                + clickY
                                                + " "
                                                + z
                                                + " "
                                                + face
                                                + (offHand ? " off" : "")
                                        : "wg: bucket "
                                                + x
                                                + " "
                                                + clickY
                                                + " "
                                                + z
                                                + " 1 "
                                                + (offHand ? "off" : "main")
                                                + " -90 "
                                                + String.format(Locale.ROOT, "%.2f", pitch)));
        then(
                1,
                () ->
                        say(
                                label
                                        + ": pit="
                                        + cell(block(x, Y, z))
                                        + " above="
                                        + cell(block(x, Y + 1, z))
                                        + " "
                                        + inventory()
                                        + " cod="
                                        + takeCod(x, z)));
    }

    /** Every bucket action once in the pit of one area. */
    private void buckets(String area, int x, int z) {
        GameMode survival = GameMode.SURVIVAL;
        GameMode creative = GameMode.CREATIVE;
        double floor = Y;
        double middle = Y + 0.5;
        String[] names = {
            "pour water",
            "pour lava off hand",
            "fill lava",
            "fill water from a stack off hand",
            "creative pour water",
            "creative fill water",
            "waterlog a slab",
            "empty a waterlogged slab",
            "pour a fish",
            "place powder snow",
            "place powder snow off hand",
            "fill powder snow"
        };
        Material water = Material.WATER_BUCKET;
        Material empty = Material.BUCKET;
        click(
                area + " " + names[0],
                x,
                z,
                "air",
                survival,
                water,
                null,
                0,
                Y - 1,
                floor,
                false,
                false);
        after(area, names[0]);
        click(
                area + " " + names[1],
                x,
                z,
                "air",
                survival,
                null,
                Material.LAVA_BUCKET,
                1,
                Y - 1,
                floor,
                true,
                false);
        after(area, names[1]);
        click(
                area + " " + names[2],
                x,
                z,
                "lava",
                survival,
                empty,
                null,
                0,
                Y - 1,
                middle,
                false,
                false);
        after(area, names[2]);
        click(
                area + " " + names[3],
                x,
                z,
                "water",
                survival,
                null,
                empty,
                16,
                Y - 1,
                middle,
                true,
                false);
        after(area, names[3]);
        click(
                area + " " + names[4],
                x,
                z,
                "air",
                creative,
                water,
                null,
                0,
                Y - 1,
                floor,
                false,
                false);
        after(area, names[4]);
        click(
                area + " " + names[5],
                x,
                z,
                "water",
                creative,
                empty,
                null,
                0,
                Y - 1,
                middle,
                false,
                false);
        after(area, names[5]);
        click(
                area + " " + names[6],
                x,
                z,
                "oak_slab[type=bottom]",
                survival,
                water,
                null,
                0,
                Y,
                middle,
                false,
                false);
        after(area, names[6]);
        click(
                area + " " + names[7],
                x,
                z,
                "oak_slab[type=bottom,waterlogged=true]",
                survival,
                empty,
                null,
                0,
                Y,
                middle,
                false,
                false);
        after(area, names[7]);
        click(
                area + " " + names[8],
                x,
                z,
                "air",
                survival,
                Material.COD_BUCKET,
                null,
                0,
                Y - 1,
                floor,
                false,
                false);
        after(area, names[8]);
        click(
                area + " " + names[9],
                x,
                z,
                "air",
                survival,
                Material.POWDER_SNOW_BUCKET,
                null,
                0,
                Y - 1,
                floor,
                false,
                true);
        after(area, names[9]);
        click(
                area + " " + names[10],
                x,
                z,
                "air",
                survival,
                null,
                Material.POWDER_SNOW_BUCKET,
                1,
                Y - 1,
                floor,
                true,
                true);
        after(area, names[10]);
        click(
                area + " " + names[11],
                x,
                z,
                "powder_snow",
                survival,
                empty,
                null,
                0,
                Y,
                middle,
                false,
                false);
        after(area, names[11]);
        then(
                10,
                () -> {
                    block(x, Y, z).setType(Material.STONE);
                    bot.setGameMode(GameMode.SURVIVAL);
                    bot.getInventory().clear();
                });
    }

    private void after(String area, String name) {
        dump(area + " " + name, "bucket,place", area);
    }

    private void safeSpot() {
        then(10, () -> bot.teleport(new Location(world, 260.5, Y + 1, 216.5)));
    }

    // ---- WorldGuard -----------------------------------------------------------------------------

    private void region(String name, int x1, int z1, int x2, int z2, int top) {
        command("/pos1 " + x1 + "," + (Y - 1) + "," + z1);
        command("/pos2 " + x2 + "," + top + "," + z2);
        command("rg define " + name);
    }

    private void zones() {
        zone("walled", 210, 196, 230, 224);
        zone("plain", 210, 228, 230, 235);
        zone("control", 205, 236, 230, 243);
        zone("low", 209, 244, 217, 256);
        zone("above-control", 236, 244, 244, 256);
        zone("formed-inside", 250, 196, 262, 219);
        zone("formed-outside", 280, 196, 292, 219);
        // The first two cells of the channels into an area are outside it.
        zone("edge", 205, 196, 209, 243);
    }

    private static final String ALL_ZONES =
            "walled plain control low above-control formed-inside formed-outside edge";

    private void worldStages() {
        flows();
        fromAbove();
        dump("flows", "flow", ALL_ZONES);
        dump("flow forms", "form", ALL_ZONES);
        probe("clear");
        formations("inside", 252);
        dump("formed inside", "form", "formed-inside");
        formations("outside", 282);
        dump("formed outside", "form", "formed-outside");
        probe("clear");
        border();
        dump("border forms", "form", "walled edge");
    }

    private void bucketStages() {
        zone("stranger", 270, 200, 276, 206);
        zone("member", 300, 200, 309, 209);
        zone("outside", 336, 200, 344, 208);
        buckets("stranger", 273, 203);
        buckets("member", 304, 204);
        buckets("outside", 340, 204);
        // A block with no item of its own: GriefPrevention asks about it by its item type.
        torch("stranger wall torch", 274, 205, Material.GOLD_BLOCK, Material.TORCH, false);
        torch("member wall torch", 306, 207, Material.GOLD_BLOCK, Material.TORCH, false);
    }

    private void worldGuard() {
        region("walled", 210, 196, 230, 224, Y + 20);
        command("rg flag walled water-flow deny");
        command("rg flag walled lava-flow deny");
        region("plain", 210, 228, 230, 235, Y + 20);
        region("low", 209, 244, 217, 256, Y + 2);
        command("rg flag low water-flow deny");
        command("rg flag low lava-flow deny");
        region("formed", 250, 196, 262, 222, Y + 20);
        region("theirs", 270, 200, 276, 206, Y + 20);
        region("mine", 300, 200, 309, 209, Y + 20);
        then(20, () -> bot.performCommand("rg addmember mine uuid:" + bot.getUniqueId()));
        zones();
        // WorldGuard caches the bypass permission of an operator for a moment.
        then(80, () -> bot.setOp(false));
        safeSpot();
        worldStages();
        bucketStages();
        safeSpot();
    }

    // ---- GriefPrevention -----------------------------------------------------------------------

    private void claim(int x1, int z1, int x2, int z2) {
        then(5, () -> bot.getInventory().setItemInMainHand(new ItemStack(Material.GOLDEN_SHOVEL)));
        corner(x1, z1);
        corner(x2, z2);
    }

    private void corner(int x, int z) {
        then(20, () -> bot.teleport(new Location(world, x - 1.5, Y + 1, z + 0.5, -90f, 30f)));
        then(20, () -> bot.sendMessage("wg: use " + x + " " + Y + " " + z + " 1"));
    }

    private void griefPrevention() {
        command("adminclaims");
        claim(210, 196, 262, 235);
        claim(270, 196, 279, 212);
        command("basicclaims");
        claim(300, 200, 309, 209);
        then(1, () -> bot.getInventory().setItemInMainHand(null));
        safeSpot();
        zones();
        then(80, () -> bot.setOp(false));
        worldStages();
        bucketStages();
        cauldrons("stranger", 273, 203);
        cauldronFromOutside("snow onto snow", "POWDER_SNOW_BUCKET");
        cauldronFromOutside("water on snow", "WATER_BUCKET");
        cauldronFromOutside("lava on snow", "LAVA_BUCKET");
        cauldrons("member", 304, 204);
        cauldrons("outside", 340, 204);
        safeSpot();
    }

    /** Buckets at a cauldron standing in the pit: a right click on the block, no item use. */
    private void cauldrons(String area, int x, int z) {
        cauldron(area, x, z, "water on snow", "powder_snow_cauldron[level=3]", "WATER_BUCKET");
        cauldron(area, x, z, "lava on snow", "powder_snow_cauldron[level=3]", "LAVA_BUCKET");
        cauldron(area, x, z, "water into cauldron", "cauldron", "WATER_BUCKET");
        cauldron(area, x, z, "fill from water", "water_cauldron[level=3]", "BUCKET");
        cauldron(area, x, z, "fill from lava", "lava_cauldron", "BUCKET");
        cauldron(area, x, z, "snow into cauldron", "cauldron", "POWDER_SNOW_BUCKET");
        cauldron(area, x, z, "fill from snow", "powder_snow_cauldron[level=3]", "BUCKET");
        cauldron(
                area,
                x,
                z,
                "snow onto snow",
                "powder_snow_cauldron[level=1]",
                "POWDER_SNOW_BUCKET");
        then(
                10,
                () -> {
                    block(x, Y, z).setType(Material.STONE);
                    bot.getInventory().clear();
                });
    }

    /**
     * The outer side of a cauldron on the claim's west edge, clicked from outside it: a pour is
     * judged by the neighbour on that side unless the event names none.
     */
    private void cauldronFromOutside(String name, String held) {
        int x = 270;
        int z = 202;
        String label = "stranger cauldron " + name + " from outside";
        click(
                label,
                x,
                z,
                "powder_snow_cauldron[level=1]",
                GameMode.SURVIVAL,
                Material.valueOf(held),
                null,
                0,
                Y,
                Y + 0.5,
                false,
                true,
                4);
        dump(label, "bucket,cauldron", "stranger");
        then(
                10,
                () -> {
                    block(x, Y, z).setType(Material.STONE);
                    bot.getInventory().clear();
                });
    }

    private void cauldron(String area, int x, int z, String name, String pit, String held) {
        String label = area + " cauldron " + name;
        click(
                label,
                x,
                z,
                pit,
                GameMode.SURVIVAL,
                Material.valueOf(held),
                null,
                0,
                Y,
                Y + 0.5,
                false,
                true);
        dump(label, "bucket,cauldron", area);
    }

    // ---- the fields: a plain listener, nothing protected ----------------------------------------

    /** A source over air with three source neighbours: refused down, it must not go sideways. */
    private void downRig(String label, int x, int z) {
        then(
                2,
                () -> {
                    for (int i = -2; i <= 2; i++) {
                        for (int j = -2; j <= 2; j++) {
                            set(x + i, Y + 4, z + j, Material.STONE);
                            set(x + i, Y + 3, z + j, Material.STONE);
                        }
                    }
                    // Open: the block under the centre, its south side and the block under that.
                    set(x, Y + 3, z, Material.AIR);
                    set(x - 1, Y + 4, z, Material.AIR);
                    set(x + 1, Y + 4, z, Material.AIR);
                    set(x, Y + 4, z - 1, Material.AIR);
                    set(x, Y + 4, z + 1, Material.AIR);
                    set(x, Y + 4, z, Material.AIR);
                });
        source(x - 1, Y + 4, z, "water");
        source(x + 1, Y + 4, z, "water");
        source(x, Y + 4, z - 1, "water");
        source(x, Y + 4, z, "water");
        then(100, () -> {});
        then(
                1,
                () ->
                        say(
                                label
                                        + ": below="
                                        + cell(block(x, Y + 3, z))
                                        + " beside="
                                        + cell(block(x, Y + 4, z + 1))));
    }

    private void torch(String label, int x, int z, Material pillar, Material held, boolean off) {
        then(
                5,
                () -> {
                    set(x, Y + 1, z, pillar);
                    bot.getInventory().clear();
                    if (off) {
                        bot.getInventory().setItemInOffHand(new ItemStack(held));
                    } else {
                        bot.getInventory().setItemInMainHand(new ItemStack(held));
                    }
                });
        then(20, () -> bot.teleport(new Location(world, x - 1.5, Y + 1, z + 0.5, -90f, 20f)));
        probe("clear");
        then(
                30,
                () ->
                        bot.sendMessage(
                                "wg: use "
                                        + x
                                        + " "
                                        + (Y + 1)
                                        + " "
                                        + z
                                        + " 4"
                                        + (off ? " off" : "")));
        then(1, () -> say(label + ": " + cell(block(x - 1, Y + 1, z)) + " " + inventory()));
        dump(label, "place", "torch stranger member");
    }

    private void fields() {
        zone("water", 205, 198, 230, 202);
        zone("lava", 205, 203, 230, 206);
        zone("noflow", 205, 210, 230, 214);
        zone("nodown", 238, 198, 242, 202);
        zone("shaft", 238, 222, 242, 226);
        zone("obsidian", 250, 196, 262, 200);
        zone("cobble", 250, 202, 262, 206);
        zone("stone", 250, 208, 262, 212);
        zone("basalt", 250, 214, 262, 218);
        zone("glass", 280, 196, 292, 200);
        zone("noform", 280, 202, 292, 206);
        zone("free", 270, 200, 276, 206);
        zone("cancel", 300, 200, 309, 209);
        zone("torch", 318, 216, 326, 240);
        probe("cancel flow noflow");
        probe("cancel down nodown");
        probe("replace glass GLASS");
        probe("cancel form noform");
        probe("cancel bucket cancel");
        probe("cancel place cancel");
        then(20, () -> bot.setOp(false));
        channel(208, 200, 5);
        channel(208, 204, 5);
        channel(208, 212, 5);
        source(208, Y + 1, 200, "water");
        source(208, Y + 1, 204, "lava");
        source(208, Y + 1, 212, "water");
        shaft(240, 224, Y + 4);
        source(240, Y + 4, 224, "water");
        then(SETTLE, () -> {});
        cells("water channel", 208, 200, 5);
        cells("lava channel", 208, 204, 5);
        cells("cancelled flow", 208, 212, 5);
        column("shaft", 240, 224, Y + 4);
        dump("water flows", "flowdetail", "water");
        dump("lava flows", "flowdetail", "lava");
        dump("shaft flows", "flowdetail", "shaft");
        dump("cancelled flows", "flowdetail", "noflow");
        downRig("cancelled down flow", 240, 200);
        downRig("open down flow", 240, 210);
        dump("down flows", "flow", "nodown");
        probe("clear");
        formations("free", 252);
        dump("formed", "form", "obsidian cobble stone basalt");
        obsidian("replaced", 282, 198);
        dump("replaced form", "form", "glass");
        cobblestone("refused", 282, 204);
        dump("refused form", "form", "noform");
        buckets("free", 273, 203);
        // A place-on-water item: used like a bucket, it asks BlockPlaceEvent.
        click(
                "lily pad",
                273,
                203,
                "water",
                GameMode.SURVIVAL,
                Material.LILY_PAD,
                null,
                0,
                Y - 1,
                Y + 0.5,
                false,
                false);
        dump("lily pad", "place", "free");
        buckets("cancel", 304, 204);
        torch("wall torch on gold", 322, 220, Material.GOLD_BLOCK, Material.TORCH, false);
        torch("wall torch off hand", 322, 225, Material.GOLD_BLOCK, Material.TORCH, true);
        torch("wall sign on gold", 322, 230, Material.GOLD_BLOCK, Material.OAK_SIGN, false);
        torch("wall torch on the floor material", 322, 235, Material.STONE, Material.TORCH, false);
        safeSpot();
    }
}

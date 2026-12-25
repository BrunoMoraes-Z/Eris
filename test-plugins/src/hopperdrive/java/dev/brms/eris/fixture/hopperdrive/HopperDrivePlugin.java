// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.hopperdrive;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.block.DoubleChest;
import org.bukkit.block.Hopper;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.minecart.HopperMinecart;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-039): when {@code ErisBot} joins it builds hopper, hopper minecart, dropper and
 * double chest rigs, protected ones and unprotected controls, and reports the diamonds left in
 * each. The game moves every item; the fixture calls no event. Summons, redstone and region
 * commands go through the harness ({@code wg: console}).
 *
 * <p>The locked drop is staged: the fixture puts GriefPrevention's {@code GP_ITEMOWNER} metadata on
 * a summoned item entity, so this compares the hopper alone. The lock a real death puts on its
 * drops is covered by {@code ItemProtectionDifferentialTest} (ADR-044).
 *
 * <p>The scenario is read from {@code plugins/HopperDrive/scenario.txt}: {@code worldguard}, {@code
 * worldguard-break} or {@code griefprevention}.
 */
public final class HopperDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;
    private static final int Z = 200;
    private static final int ITEMS = 16;

    /** A hopper moves one item every 8 ticks: enough for every item of a rig. */
    private static final int SETTLE = 250;

    private final Deque<Consumer<Runnable>> steps = new ArrayDeque<>();

    /** The kinds of events seen since the last report; their number and order are not compared. */
    private final Set<String> events = new TreeSet<>();

    private Player bot;
    private World world;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("hopper: " + text);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onMove(InventoryMoveItemEvent event) {
        events.add(
                "move by "
                        + kind(event.getInitiator())
                        + " from "
                        + kind(event.getSource())
                        + " to "
                        + kind(event.getDestination())
                        + " item="
                        + event.getItem().getType()
                        + " cancelled="
                        + event.isCancelled());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPickup(InventoryPickupItemEvent event) {
        events.add(
                "pickup by "
                        + kind(event.getInventory())
                        + " item="
                        + event.getItem().getItemStack().getType()
                        + " cancelled="
                        + event.isCancelled());
    }

    private static String kind(Inventory inventory) {
        InventoryHolder holder = inventory.getHolder(false);
        String held =
                holder instanceof Hopper
                        ? "Hopper"
                        : holder instanceof Chest
                                ? "Chest"
                                : holder instanceof DoubleChest
                                        ? "DoubleChest"
                                        : holder instanceof HopperMinecart
                                                ? "HopperMinecart"
                                                : holder == null ? "none" : "other";
        return inventory.getType() + "/" + held;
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
                    bot.setGameMode(GameMode.CREATIVE);
                    floor();
                    bot.teleport(new Location(world, 222.5, Y + 1, 206.5));
                    bot.setOp(true);
                });
        // One real step of the client, so that the chunks around the rigs count as loaded.
        then(40, () -> bot.sendMessage("wg: walk 223.5 206.5 hopperdone"));
        for (String command :
                new String[] {
                    "gamerule logAdminCommands false",
                    "gamerule doMobSpawning false",
                    "gamerule doDaylightCycle false",
                    "gamerule doWeatherCycle false"
                }) {
            console(command);
        }
        switch (scenario) {
            case "worldguard" -> worldGuard();
            case "worldguard-break" -> breaks();
            default -> griefPrevention();
        }
        then(1, () -> bot.sendMessage("wg: scenario done"));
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

    // ---- scenarios ------------------------------------------------------------------------------

    private void worldGuard() {
        // Above a hopper, around a chest under a hopper, beside a dropper, half a double chest.
        region("drained", 200, Y + 2, 200, Y + 4);
        region("filled", 208, Y, 208, Y + 1);
        region("carted", 216, Y + 2, 216, Y + 4);
        region("dropped", 225, Y, 225, Y + 4);
        region("halved", 237, Y + 2, 237, Y + 4);
        drain("drain", 200);
        drain("drain control", 204);
        fill("fill", 208);
        fill("fill control", 212);
        cart("minecart", 216);
        cart("minecart control", 220);
        dropper("dropper", 224);
        dropper("dropper control", 230);
        doubleChest("double chest", 236);
        doubleChest("double chest control", 240);
    }

    private void breaks() {
        region("drained", 200, Y + 2, 200, Y + 4);
        drain("broken hopper", 200);
    }

    private void griefPrevention() {
        pickup("locked drop", 244, true);
        pickup("free drop", 248, false);
    }

    // ---- rigs -----------------------------------------------------------------------------------

    /** A full chest above a hopper. */
    private void drain(String label, int x) {
        place(x, Y + 1, "minecraft:hopper[facing=down]");
        place(x, Y + 2, "minecraft:chest[facing=north]");
        then(2, () -> events.clear());
        then(SETTLE, () -> give(x, Y + 2));
        then(1, () -> report(label, x, x));
    }

    /** A full hopper above a chest. */
    private void fill(String label, int x) {
        place(x, Y + 1, "minecraft:chest[facing=north]");
        place(x, Y + 2, "minecraft:hopper[facing=down]");
        then(2, () -> events.clear());
        then(SETTLE, () -> give(x, Y + 2));
        then(1, () -> report(label, x, x));
    }

    /** A full chest above a hopper minecart on a rail. */
    private void cart(String label, int x) {
        place(x, Y + 1, "minecraft:rail");
        place(x, Y + 2, "minecraft:chest[facing=north]");
        console("summon minecraft:hopper_minecart " + x + ".5 " + (Y + 1.0625) + " " + Z + ".5");
        then(20, () -> events.clear());
        then(SETTLE, () -> give(x, Y + 2));
        // The minecart drops what it took.
        console(
                "kill @e[type=minecraft:hopper_minecart,x="
                        + x
                        + ",y="
                        + (Y + 1)
                        + ",z="
                        + Z
                        + ",distance=..3]");
        then(20, () -> report(label, x, x));
    }

    /** A dropper facing a chest to its east, pulsed by a redstone block on top. */
    private void dropper(String label, int x) {
        place(x, Y + 1, "minecraft:dropper[facing=east]");
        place(x + 1, Y + 1, "minecraft:chest[facing=north]");
        then(2, () -> events.clear());
        // The dropper has no typed state on Eris: the game fills it from the console.
        console(
                "item replace block "
                        + x
                        + " "
                        + (Y + 1)
                        + " "
                        + Z
                        + " container.0 with minecraft:diamond "
                        + ITEMS);
        for (int i = 0; i < 4; i++) {
            console("setblock " + x + " " + (Y + 2) + " " + Z + " minecraft:redstone_block");
            then(10, () -> {});
            console("setblock " + x + " " + (Y + 2) + " " + Z + " minecraft:air");
            then(10, () -> {});
        }
        // Its contents fall out where it stood.
        console("setblock " + x + " " + (Y + 1) + " " + Z + " minecraft:air destroy");
        then(20, () -> report(label, x, x + 1));
    }

    /** A hopper under one half of a double chest; the other half is to its east. */
    private void doubleChest(String label, int x) {
        place(x, Y + 1, "minecraft:hopper[facing=down]");
        place(x, Y + 2, "minecraft:chest[facing=north,type=left]");
        place(x + 1, Y + 2, "minecraft:chest[facing=north,type=right]");
        then(2, () -> events.clear());
        then(SETTLE, () -> give(x, Y + 2));
        then(1, () -> report(label, x, x + 1));
    }

    /** A hopper, held by redstone while a dropped item is staged above it. */
    private void pickup(String label, int x, boolean locked) {
        place(x, Y + 1, "minecraft:hopper[facing=down]");
        place(x + 1, Y + 1, "minecraft:redstone_block");
        then(2, () -> events.clear());
        console(
                "summon minecraft:item "
                        + x
                        + ".5 "
                        + (Y + 2.3)
                        + " "
                        + Z
                        + ".5 {Item:{id:\"minecraft:diamond\",count:5}}");
        then(
                20,
                () -> {
                    for (Item item : items(x)) {
                        if (locked) {
                            item.setMetadata(
                                    "GP_ITEMOWNER",
                                    new FixedMetadataValue(this, bot.getUniqueId()));
                        }
                    }
                });
        console("setblock " + (x + 1) + " " + (Y + 1) + " " + Z + " minecraft:air");
        then(100, () -> report(label, x, x));
    }

    // ---- blocks and counting --------------------------------------------------------------------

    private void floor() {
        for (int x = 196; x <= 256; x++) {
            for (int z = 194; z <= 210; z++) {
                block(x, Y, z).setType(Material.STONE);
            }
        }
    }

    private Block block(int x, int y, int z) {
        return world.getBlockAt(x, y, z);
    }

    private void place(int x, int y, String data) {
        then(2, () -> block(x, y, Z).setBlockData(Bukkit.createBlockData(data)));
    }

    /** Puts the diamonds into the container: from here on the game moves them. */
    private void give(int x, int y) {
        ItemStack diamonds = new ItemStack(Material.DIAMOND, ITEMS);
        if (block(x, y, Z).getState() instanceof Hopper hopper) {
            hopper.getInventory().setItem(0, diamonds);
        } else if (block(x, y, Z).getState() instanceof Chest chest) {
            chest.getInventory().setItem(0, diamonds);
        } else {
            say("no container at " + x + " " + y);
        }
    }

    private java.util.List<Item> items(int x) {
        java.util.List<Item> found = new java.util.ArrayList<>();
        for (Entity entity : world.getEntities()) {
            Location at = entity.getLocation();
            if (entity instanceof Item item
                    && Math.abs(at.getX() - x - 0.5) < 2
                    && Math.abs(at.getZ() - Z - 0.5) < 2) {
                found.add(item);
            }
        }
        return found;
    }

    private static int count(Inventory inventory) {
        int found = 0;
        for (ItemStack stack : inventory.getContents()) {
            if (stack != null && stack.getType() == Material.DIAMOND) {
                found += stack.getAmount();
            }
        }
        return found;
    }

    /** Diamonds in the chests, the hoppers and on the ground of one rig, and its events. */
    private void report(String label, int from, int to) {
        int chest = 0;
        int hopper = 0;
        int hoppers = 0;
        for (int x = from; x <= to; x++) {
            for (int y = Y + 1; y <= Y + 2; y++) {
                if (block(x, y, Z).getState() instanceof Chest state) {
                    chest += count(state.getBlockInventory());
                } else if (block(x, y, Z).getState() instanceof Hopper state) {
                    hopper += count(state.getInventory());
                    hoppers++;
                }
            }
        }
        int ground = 0;
        for (Item item : items(from)) {
            ItemStack stack = item.getItemStack();
            if (stack.getType() == Material.DIAMOND) {
                ground += stack.getAmount();
            }
            item.remove();
        }
        say(
                label
                        + ": chest="
                        + chest
                        + " hopper="
                        + hopper
                        + " ground="
                        + ground
                        + " hoppers="
                        + hoppers);
        say("events " + label + ": " + String.join("; ", events) + " .");
        events.clear();
    }

    // ---- regions and the step queue -------------------------------------------------------------

    private void region(String name, int x1, int y1, int x2, int y2) {
        command("/pos1 " + x1 + "," + y1 + "," + Z);
        command("/pos2 " + x2 + "," + y2 + "," + Z);
        command("rg define " + name);
    }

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
}

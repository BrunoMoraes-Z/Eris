// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.helddrive;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture: what a plugin does to the stack an event hands out, and what a stack of more than 99
 * does to a saved player. Every case prints one line, {@code held: <case>: <what was read>}.
 */
@SuppressWarnings("deprecation") // legacy display names are how the case lines print
public final class HeldDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;

    private final Deque<Consumer<Runnable>> steps = new ArrayDeque<>();

    private World world;
    private Action wanted;
    private EquipmentSlot wantedHand = EquipmentSlot.HAND;
    private Consumer<PlayerInteractEvent> onInteract;
    private Consumer<BlockPlaceEvent> onPlace;
    private String seen = "";
    private int cases;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("held: " + text);
    }

    private void report(String name, String text) {
        cases++;
        say(name + ": " + text);
    }

    private File savedMarker() {
        return new File(getDataFolder(), "saved");
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player bot = event.getPlayer();
        if (!bot.getName().equals(BOT)) {
            return;
        }
        bot.sendMessage("wg: welcome");
        world = bot.getWorld();
        if (savedMarker().exists()) {
            then(20, () -> report("oversize/reloaded", all(bot().getInventory())));
            then(
                    2,
                    () -> {
                        report(
                                "oversize/reloaded-ender",
                                contents(bot().getEnderChest().getContents()));
                        say("done cases=" + cases);
                        bot().sendMessage("wg: scenario done");
                    });
        } else {
            script();
        }
        later(20, this::run);
    }

    private Player bot() {
        return Bukkit.getPlayerExact(BOT);
    }

    // ---- listeners ------------------------------------------------------------------------------

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (onInteract == null || event.getAction() != wanted || event.getHand() != wantedHand) {
            return;
        }
        Consumer<PlayerInteractEvent> body = onInteract;
        onInteract = null;
        try {
            seen = "item=" + text(event.getItem());
            body.accept(event);
            seen += " then=" + text(event.getItem());
        } catch (Throwable thrown) {
            seen += " threw " + thrown.getClass().getSimpleName() + ": " + thrown.getMessage();
        }
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent event) {
        if (onPlace == null) {
            return;
        }
        Consumer<BlockPlaceEvent> body = onPlace;
        onPlace = null;
        try {
            seen = "item=" + text(event.getItemInHand());
            body.accept(event);
            seen += " then=" + text(event.getItemInHand());
        } catch (Throwable thrown) {
            seen += " threw " + thrown.getClass().getSimpleName() + ": " + thrown.getMessage();
        }
    }

    // ---- the script -----------------------------------------------------------------------------

    private void script() {
        then(
                20,
                () -> {
                    bot().setGameMode(GameMode.CREATIVE);
                    for (int x = 192; x <= 216; x++) {
                        for (int z = 192; z <= 216; z++) {
                            world.getBlockAt(x, Y, z).setType(Material.STONE);
                        }
                    }
                    bot().teleport(new Location(world, 200.5, Y + 1, 200.5));
                });
        then(20, () -> bot().setGameMode(GameMode.SURVIVAL));
        then(20, () -> bot().sendMessage("wg: walk 199.5 200.5 walked"));
        then(20, () -> bot().sendMessage("wg: walk 200.5 200.5 walked"));

        String air = "wg: bucket 202 " + Y + " 201 1 main 0 -90";
        String right = "wg: use 202 " + Y + " 201 1";
        String left = "wg: dig 202 " + Y + " 201";
        interact("air/take-one", paper(5), Action.RIGHT_CLICK_AIR, air, e -> take(e, 1));
        interact("block/take-one", paper(5), Action.RIGHT_CLICK_BLOCK, right, e -> take(e, 1));
        interact("left/take-one", paper(5), Action.LEFT_CLICK_BLOCK, left, e -> take(e, 1));
        offHand("offhand/take-one", paper(5), "wg: use 202 " + Y + " 201 1 off");
        interact("air/take-last", paper(1), Action.RIGHT_CLICK_AIR, air, e -> take(e, 1));
        interact(
                "air/type",
                new ItemStack(Material.SNOWBALL, 5),
                Action.RIGHT_CLICK_AIR,
                air,
                e -> e.getItem().setType(Material.PAPER));
        interact("block/take-last", paper(1), Action.RIGHT_CLICK_BLOCK, right, e -> take(e, 1));
        interact(
                "block/zero-and-back",
                paper(5),
                Action.RIGHT_CLICK_BLOCK,
                right,
                e -> {
                    e.getItem().setAmount(0);
                    e.getItem().setAmount(3);
                });
        interact(
                "block/meta",
                paper(5),
                Action.RIGHT_CLICK_BLOCK,
                right,
                e -> {
                    ItemMeta meta = e.getItem().getItemMeta();
                    meta.setDisplayName("Used");
                    e.getItem().setItemMeta(meta);
                });
        interact(
                "block/type",
                paper(5),
                Action.RIGHT_CLICK_BLOCK,
                right,
                e -> e.getItem().setType(Material.STICK));
        interact(
                "block/type-air",
                paper(5),
                Action.RIGHT_CLICK_BLOCK,
                right,
                e -> e.getItem().setType(Material.AIR));
        interact(
                "block/replaced",
                paper(5),
                Action.RIGHT_CLICK_BLOCK,
                right,
                e -> {
                    e.getPlayer()
                            .getInventory()
                            .setItemInMainHand(new ItemStack(Material.STICK, 2));
                    e.getItem().setAmount(1);
                });
        interact("block/empty-hand", null, Action.RIGHT_CLICK_BLOCK, right, e -> {});

        interact("planks/take-one", planks(5), Action.RIGHT_CLICK_BLOCK, right, e -> take(e, 1));
        interact("planks/take-three", planks(5), Action.RIGHT_CLICK_BLOCK, right, e -> take(e, 3));
        interact("planks/take-all", planks(5), Action.RIGHT_CLICK_BLOCK, right, e -> take(e, 5));
        interact(
                "planks/cancel-take-one",
                planks(5),
                Action.RIGHT_CLICK_BLOCK,
                right,
                e -> {
                    take(e, 1);
                    e.setCancelled(true);
                });
        interact(
                "planks/type",
                planks(5),
                Action.RIGHT_CLICK_BLOCK,
                right,
                e -> e.getItem().setType(Material.DIRT));
        interact("planks/left-take-all", planks(5), Action.LEFT_CLICK_BLOCK, left, e -> take(e, 5));

        place("place/take-one", planks(5), right, e -> take(e.getItemInHand(), 1));
        place("place/take-three", planks(5), right, e -> take(e.getItemInHand(), 3));
        place("place/take-all", planks(5), right, e -> take(e.getItemInHand(), 5));
        place(
                "place/cancel-take-one",
                planks(5),
                right,
                e -> {
                    take(e.getItemInHand(), 1);
                    e.setCancelled(true);
                });
        place(
                "place/cancel-take-last",
                planks(1),
                right,
                e -> {
                    take(e.getItemInHand(), 1);
                    e.setCancelled(true);
                });
        place(
                "place/hand-take-three",
                planks(5),
                right,
                e -> take(e.getPlayer().getInventory().getItemInMainHand(), 3));

        place(
                "place/meta",
                planks(5),
                right,
                e -> {
                    ItemMeta meta = e.getItemInHand().getItemMeta();
                    meta.setDisplayName("Used");
                    e.getItemInHand().setItemMeta(meta);
                });
        place("place/type", planks(5), right, e -> e.getItemInHand().setType(Material.DIRT));
        place(
                "place/offhand-take-three",
                EquipmentSlot.OFF_HAND,
                planks(5),
                "wg: use 202 " + Y + " 201 1 off",
                e -> take(e.getItemInHand(), 3));
        place("place/last-refill", planks(1), right, e -> e.getItemInHand().setAmount(4));

        oversize();
    }

    private static ItemStack paper(int amount) {
        return new ItemStack(Material.PAPER, amount);
    }

    private static ItemStack planks(int amount) {
        return new ItemStack(Material.OAK_PLANKS, amount);
    }

    private static void take(PlayerInteractEvent event, int amount) {
        take(event.getItem(), amount);
    }

    private static void take(ItemStack stack, int amount) {
        stack.setAmount(stack.getAmount() - amount);
    }

    private void prepare(EquipmentSlot slot, ItemStack stack) {
        world.getBlockAt(202, Y + 1, 201).setType(Material.AIR);
        PlayerInventory inventory = bot().getInventory();
        inventory.clear();
        inventory.setHeldItemSlot(0);
        if (stack != null) {
            inventory.setItem(slot, stack);
        }
        seen = "(not fired)";
    }

    private void interact(
            String name,
            ItemStack stack,
            Action action,
            String cue,
            Consumer<PlayerInteractEvent> body) {
        then(5, () -> prepare(EquipmentSlot.HAND, stack));
        then(
                1,
                () -> {
                    wanted = action;
                    onInteract = body;
                    bot().sendMessage(cue);
                });
        awaitEvent();
        then(2, () -> outcome(name));
    }

    private void offHand(String name, ItemStack stack, String cue) {
        then(5, () -> prepare(EquipmentSlot.OFF_HAND, stack));
        then(
                1,
                () -> {
                    wanted = Action.RIGHT_CLICK_BLOCK;
                    wantedHand = EquipmentSlot.OFF_HAND;
                    onInteract = event -> take(event, 1);
                    bot().sendMessage(cue);
                });
        awaitEvent();
        then(2, () -> outcome(name));
    }

    private void place(String name, ItemStack stack, String cue, Consumer<BlockPlaceEvent> body) {
        place(name, EquipmentSlot.HAND, stack, cue, body);
    }

    private void place(
            String name,
            EquipmentSlot slot,
            ItemStack stack,
            String cue,
            Consumer<BlockPlaceEvent> body) {
        then(5, () -> prepare(slot, stack));
        then(
                1,
                () -> {
                    onPlace = body;
                    bot().sendMessage(cue);
                });
        awaitEvent();
        then(2, () -> outcome(name));
    }

    /** Goes on a few ticks after the listener has run, or after five seconds without an event. */
    private void awaitEvent() {
        steps.add(next -> awaitEvent(100, next));
    }

    private void awaitEvent(int ticks, Runnable next) {
        if (ticks > 0 && (onInteract != null || onPlace != null)) {
            later(1, () -> awaitEvent(ticks - 1, next));
        } else {
            later(5, next);
        }
    }

    private void outcome(String name) {
        wantedHand = EquipmentSlot.HAND;
        onInteract = null;
        onPlace = null;
        report(
                name,
                seen
                        + " inventory="
                        + contents(bot().getInventory().getContents())
                        + " block="
                        + world.getBlockAt(202, Y + 1, 201).getType());
    }

    // ---- more than 99 ---------------------------------------------------------------------------

    private void oversize() {
        then(
                5,
                () -> {
                    PlayerInventory inventory = bot().getInventory();
                    inventory.clear();
                    bot().getEnderChest().clear();
                    inventory.setItem(0, new ItemStack(Material.DIAMOND, 127));
                    inventory.setItem(1, new ItemStack(Material.IRON_INGOT, 16));
                    inventory.setItem(2, new ItemStack(Material.ENDER_PEARL, 100));
                    inventory.setItem(3, new ItemStack(Material.DIRT, 99));
                    inventory.setItemInOffHand(new ItemStack(Material.GOLD_INGOT, 200));
                    inventory.setHelmet(new ItemStack(Material.IRON_HELMET, 120));
                    ItemStack[] contents = inventory.getContents();
                    contents[4] = new ItemStack(Material.EMERALD, 150);
                    inventory.setContents(contents);
                    inventory.addItem(new ItemStack(Material.COAL, 130));
                    ItemStack grown = new ItemStack(Material.REDSTONE, 1);
                    inventory.setItem(20, grown);
                    inventory.getItem(20).setAmount(140);
                    bot().getEnderChest().setItem(0, new ItemStack(Material.DIAMOND, 127));
                    bot().getEnderChest().setItem(1, new ItemStack(Material.IRON_INGOT, 16));
                    bot().getEquipment()
                            .setChestplate(new ItemStack(Material.IRON_CHESTPLATE, 110));
                    inventory.setItem(9, new ItemStack(Material.STONE, 1));
                    bot().getOpenInventory()
                            .getBottomInventory()
                            .setItem(10, new ItemStack(Material.GLASS, 105));
                    report("oversize/set", all(inventory));
                    report("oversize/set-ender", contents(bot().getEnderChest().getContents()));
                });
        then(
                5,
                () -> {
                    try {
                        getDataFolder().mkdirs();
                        savedMarker().createNewFile();
                    } catch (IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                    bot().sendMessage("wg: leave");
                });
    }

    private static String all(PlayerInventory inventory) {
        return contents(inventory.getContents());
    }

    private static String contents(ItemStack[] stacks) {
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < stacks.length; i++) {
            if (stacks[i] != null && !stacks[i].getType().isAir()) {
                parts.add(i + ":" + text(stacks[i]));
            }
        }
        return "{" + String.join(" ", parts) + "}";
    }

    private static String text(ItemStack stack) {
        if (stack == null) {
            return "null";
        }
        String name =
                stack.hasItemMeta() && stack.getItemMeta().hasDisplayName()
                        ? "\"" + stack.getItemMeta().getDisplayName() + "\""
                        : "";
        return stack.getType() + "x" + stack.getAmount() + name;
    }

    // ---- steps ----------------------------------------------------------------------------------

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
            } catch (Throwable thrown) {
                say("step threw " + thrown);
            }
            later(ticksAfter, next);
        });
    }
}

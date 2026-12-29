// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.lootdrive;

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
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.block.DoubleChest;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.minecart.StorageMinecart;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.inventory.BlockInventoryHolder;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-070 track L): when {@code ErisBot} joins it places chests with seeded loot tables
 * and has the game roll them (a click of the client, console commands, a hopper), recording the
 * {@code LootGenerateEvent}s and what each container holds afterwards. It calls no event.
 */
public final class LootDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;
    private static final String TABLE =
            "{LootTable:\"minecraft:chests/simple_dungeon\",LootTableSeed:";

    private final Deque<Consumer<Runnable>> steps = new ArrayDeque<>();
    private final List<String> events = new ArrayList<>();
    private Player bot;
    private World world;
    private Consumer<LootGenerateEvent> onLoot = event -> {};
    private boolean destroying;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("loot: " + text);
    }

    // ---- the record -----------------------------------------------------------------------

    @EventHandler
    public void on(LootGenerateEvent event) {
        var context = event.getLootContext();
        Location at = context.getLocation();
        events.add(
                "loot "
                        + event.getLootTable().getKey()
                        + " entity="
                        + name(event.getEntity())
                        + " holder="
                        + holder(event.getInventoryHolder())
                        + " at="
                        + at.getX()
                        + ","
                        + at.getY()
                        + ","
                        + at.getZ()
                        + " looted="
                        + name(context.getLootedEntity())
                        + " killer="
                        + name(context.getKiller())
                        + " luck="
                        + context.getLuck()
                        + " plugin="
                        + event.isPlugin()
                        + " items="
                        + items(event.getLoot()));
        onLoot.accept(event);
    }

    private static String name(Entity entity) {
        return entity == null ? "null" : entity.getType().name();
    }

    private String holder(InventoryHolder holder) {
        // A broken container's holder is Paper's chest state and Eris's plain block holder.
        if (destroying && holder instanceof BlockInventoryHolder block) {
            return "Block@" + block.getBlock().getX() + "," + block.getBlock().getZ();
        }
        if (holder instanceof DoubleChest) {
            return "DoubleChest";
        }
        if (holder instanceof Chest chest) {
            return "Chest@" + chest.getX() + "," + chest.getZ();
        }
        return holder instanceof Entity entity ? name(entity) : String.valueOf(holder);
    }

    private static List<String> items(List<ItemStack> items) {
        List<String> found = new ArrayList<>();
        for (ItemStack item : items) {
            found.add(item.getType() + "x" + item.getAmount());
        }
        return found;
    }

    private static String slots(Inventory inventory) {
        List<String> found = new ArrayList<>();
        ItemStack[] contents = inventory.getContents();
        for (int i = 0; i < contents.length; i++) {
            if (contents[i] != null && !contents[i].getType().isAir()) {
                found.add(i + ":" + contents[i].getType() + "x" + contents[i].getAmount());
            }
        }
        return found.toString();
    }

    private String chest(int x, int z) {
        return slots(((Chest) world.getBlockAt(x, Y + 1, z).getState()).getBlockInventory());
    }

    private String dropped() {
        List<String> found = new ArrayList<>();
        for (Item item : world.getEntitiesByClass(Item.class)) {
            found.add(item.getItemStack().getType() + "x" + item.getItemStack().getAmount());
            item.remove();
        }
        found.sort(null);
        return found.toString();
    }

    // ---- the drive ------------------------------------------------------------------------

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!event.getPlayer().getName().equals(BOT)) {
            return;
        }
        bot = event.getPlayer();
        world = bot.getWorld();
        bot.sendMessage("wg: welcome");
        then(
                20,
                () -> {
                    bot.setGameMode(GameMode.CREATIVE);
                    for (int x = 312; x <= 324; x++) {
                        for (int z = 210; z <= 222; z++) {
                            world.getBlockAt(x, Y, z).setType(Material.STONE);
                        }
                    }
                    bot.teleport(new Location(world, 318.5, Y + 1, 216.5));
                    bot.setOp(true);
                });
        // The game moves the chunk tickets on a movement packet; the test client sends one only
        // when it walks.
        then(40, () -> bot.sendMessage("wg: walk 319.5 216.5 lootdone"));
        for (String command :
                new String[] {
                    "gamerule logAdminCommands false",
                    "gamerule doMobSpawning false",
                    "gamerule doTileDrops true",
                    "difficulty peaceful"
                }) {
            console(command);
        }
        then(20, () -> {});
        then(1, events::clear);
        player();
        commands();
        edited();
        refused();
        written();
        broken();
        hopper();
        doubleChest();
        minecart();
        destroyed();
        then(1, () -> bot.sendMessage("wg: scenario done"));
        later(40, this::run);
    }

    private void place(int x, int z, long seed) {
        console("setblock " + x + " " + (Y + 1) + " " + z + " chest" + TABLE + seed + "L}");
    }

    private void roll(int x, int z) {
        console(
                "item replace block "
                        + x
                        + " "
                        + (Y + 1)
                        + " "
                        + z
                        + " container.26 with minecraft:stick");
    }

    private void player() {
        place(320, 216, 11);
        then(10, () -> bot.sendMessage("wg: use 320 " + (Y + 1) + " 216 4"));
        then(40, () -> {});
        report("player opens", () -> chest(320, 216));
        then(10, bot::closeInventory);
        then(10, () -> bot.sendMessage("wg: use 320 " + (Y + 1) + " 216 4"));
        then(40, () -> {});
        report("player opens again", () -> chest(320, 216));
        then(10, bot::closeInventory);
    }

    private void commands() {
        place(321, 214, 12);
        roll(321, 214);
        report("command", () -> chest(321, 214));
        roll(321, 214);
        report("command again", () -> chest(321, 214));
    }

    private void edited() {
        place(321, 212, 13);
        then(
                1,
                () ->
                        onLoot =
                                event -> {
                                    List<ItemStack> loot = event.getLoot();
                                    loot.remove(0);
                                    loot.add(new ItemStack(Material.DIAMOND, 70));
                                });
        roll(321, 212);
        report("edited", () -> chest(321, 212));
        place(321, 211, 13);
        then(1, () -> onLoot = event -> event.setLoot(List.of(new ItemStack(Material.EMERALD, 1))));
        roll(321, 211);
        report("set loot", () -> chest(321, 211));
    }

    private void refused() {
        then(1, () -> onLoot = event -> event.setCancelled(true));
        place(317, 212, 14);
        roll(317, 212);
        report("refused", () -> chest(317, 212));
        then(1, () -> onLoot = event -> {});
        roll(317, 212);
        report("after refusal", () -> chest(317, 212));
    }

    private void written() {
        place(315, 212, 15);
        then(
                1,
                () ->
                        onLoot =
                                event -> {
                                    if (event.getInventoryHolder() instanceof Chest chest) {
                                        for (int i = 0; i < 20; i++) {
                                            chest.getInventory()
                                                    .setItem(i, new ItemStack(Material.DIRT));
                                        }
                                    }
                                });
        roll(315, 212);
        report("handler writes", () -> chest(315, 212));
        then(1, () -> onLoot = event -> {});
    }

    private void broken() {
        place(313, 212, 16);
        then(1, this::dropped);
        then(
                1,
                () ->
                        onLoot =
                                event -> {
                                    Block block = world.getBlockAt(313, Y + 1, 212);
                                    block.breakNaturally();
                                });
        roll(313, 212);
        report(
                "handler breaks",
                () -> world.getBlockAt(313, Y + 1, 212).getType() + " dropped=" + dropped());
        then(1, () -> onLoot = event -> {});
    }

    private void hopper() {
        console("setblock 313 " + (Y + 2) + " 216 chest" + TABLE + "17L}");
        console("setblock 313 " + (Y + 1) + " 216 hopper");
        then(100, () -> {});
        report(
                "hopper",
                () -> {
                    Inventory hopper =
                            ((org.bukkit.block.Hopper) world.getBlockAt(313, Y + 1, 216).getState())
                                    .getInventory();
                    Inventory above =
                            ((Chest) world.getBlockAt(313, Y + 2, 216).getState())
                                    .getBlockInventory();
                    int total = 0;
                    for (Inventory side : new Inventory[] {hopper, above}) {
                        for (ItemStack item : side.getContents()) {
                            total += item == null ? 0 : item.getAmount();
                        }
                    }
                    return "total=" + total;
                });
    }

    private void doubleChest() {
        console("setblock 315 " + (Y + 1) + " 220 chest[type=left,facing=north]" + TABLE + "18L}");
        console("setblock 316 " + (Y + 1) + " 220 chest[type=right,facing=north]" + TABLE + "19L}");
        roll(315, 220);
        report("double left", () -> chest(315, 220));
        roll(316, 220);
        report("double right", () -> chest(316, 220));
    }

    private void minecart() {
        console(
                "summon chest_minecart 320.5 "
                        + (Y + 1)
                        + " 220.5 "
                        + TABLE
                        + "20L,Tags:[\"lootdrive\"]}");
        console(
                "item replace entity @e[type=chest_minecart,tag=lootdrive] container.26 with"
                        + " minecraft:stick");
        report(
                "minecart",
                () -> {
                    String found = "none";
                    // The world has carts of its own, in mineshafts.
                    for (StorageMinecart cart : world.getEntitiesByClass(StorageMinecart.class)) {
                        if (cart.getScoreboardTags().contains("lootdrive")) {
                            found = slots(cart.getInventory());
                        }
                    }
                    return found;
                });
    }

    /** Drops as totals: item entities merge. */
    private String totals() {
        java.util.Map<String, Integer> found = new java.util.TreeMap<>();
        for (Item item : world.getEntitiesByClass(Item.class)) {
            ItemStack stack = item.getItemStack();
            found.merge(stack.getType().name(), stack.getAmount(), Integer::sum);
            item.remove();
        }
        return found.toString();
    }

    private void destroyed() {
        then(1, () -> destroying = true);
        destroy("destroy unopened", 312, 221, 21);
        then(1, () -> onLoot = event -> event.setCancelled(true));
        destroy("destroy refused", 324, 221, 22);
        then(1, () -> onLoot = event -> {});
        console(
                "summon chest_minecart 312.5 "
                        + (Y + 1)
                        + " 220.5 "
                        + TABLE
                        + "23L,Tags:[\"lootkill\"]}");
        then(1, this::totals);
        console("kill @e[type=chest_minecart,tag=lootkill]");
        report("kill minecart", () -> "dropped=" + totals());
    }

    private void destroy(String label, int x, int z, long seed) {
        place(x, z, seed);
        then(1, this::totals);
        console("setblock " + x + " " + (Y + 1) + " " + z + " air destroy");
        report(label, () -> "dropped=" + totals());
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
            }
            later(ticksAfter, next);
        });
    }

    private void console(String command) {
        then(10, () -> bot.sendMessage("wg: console " + command));
    }

    private void report(String label, java.util.function.Supplier<String> state) {
        then(
                1,
                () -> {
                    say(label + ": " + state.get() + " events=" + events);
                    events.clear();
                });
    }
}

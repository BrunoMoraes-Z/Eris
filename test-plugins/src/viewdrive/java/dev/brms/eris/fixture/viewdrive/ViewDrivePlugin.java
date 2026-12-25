// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.viewdrive;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.block.Hopper;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-049): what a plugin does with the stacks it takes from an inventory, without cloning
 * them. Every case prints one line, {@code view: <case>: <what was read>}; the test holds the exact
 * expected line of each. A stack reads as {@code TYPExAMOUNT}, with {@code "name"} and {@code
 * #damage} when it has them; {@code null} and an empty stack ({@code AIRx0}) are different things.
 *
 * <p>The player joins twice: the second join ends the staff mode case.
 */
@SuppressWarnings("deprecation") // legacy display names are how the case lines print
public final class ViewDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;

    /** A kind of inventory and the three slots the cases use in it. */
    private record Kind(String name, int a, int b, int c) {}

    private static final Kind PLAYER = new Kind("player", 0, 1, 4);
    private static final Kind PLUGIN = new Kind("plugin", 0, 1, 4);
    private static final Kind CHEST = new Kind("chest", 0, 1, 4);
    // Slots 27 and above are the second half.
    private static final Kind DOUBLE = new Kind("double", 0, 28, 31);
    private static final List<Kind> KINDS = List.of(PLAYER, PLUGIN, CHEST, DOUBLE);

    /** The two stacks of the restore, swap and move cases. */
    private record Variant(String name, Supplier<ItemStack> first, Supplier<ItemStack> second) {}

    private static final List<Variant> VARIANTS =
            List.of(
                    new Variant(
                            "plain",
                            () -> new ItemStack(Material.DIAMOND, 5),
                            () -> new ItemStack(Material.IRON_INGOT, 16)),
                    new Variant(
                            "named",
                            () -> named(Material.DIAMOND, 5, "Gem"),
                            () -> named(Material.IRON_INGOT, 16, "Bar")),
                    new Variant(
                            "damaged",
                            () -> damaged(Material.IRON_SWORD, 7),
                            () -> damaged(Material.DIAMOND_PICKAXE, 100)));

    private final Deque<Consumer<Runnable>> steps = new ArrayDeque<>();

    private World world;
    private UUID staff;
    private ItemStack[] staffStore;
    private Player firstSession;
    private int cases;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("view: " + text);
    }

    private void report(String name, String text) {
        cases++;
        say(name + ": " + text);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player bot = event.getPlayer();
        if (!bot.getName().equals(BOT)) {
            return;
        }
        bot.sendMessage("wg: welcome");
        if (staffStore != null) {
            returnFromStaffMode();
        } else {
            world = bot.getWorld();
            firstSession = bot;
            start();
        }
        later(20, this::run);
    }

    private Player bot() {
        return Bukkit.getPlayerExact(BOT);
    }

    // ---- the script -----------------------------------------------------------------------------

    private void start() {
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
        then(
                20,
                () -> {
                    bot().setGameMode(GameMode.SURVIVAL);
                    bot().getInventory().clear();
                });
        // The server moves the player's chunk tickets when a movement packet arrives. A vanilla
        // client sends one after a teleport; the test client only does so when it walks. Without
        // it the chunks around the arena would not tick.
        walk(199.5);
        walk(200.5);
        for (Variant variant : VARIANTS) {
            for (Kind kind : KINDS) {
                check(
                        "restore/" + kind.name() + "/" + variant.name(),
                        () -> restore(kind, variant));
                check("swap/" + kind.name() + "/" + variant.name(), () -> swap(kind, variant));
                check("move/" + kind.name() + "/" + variant.name(), () -> move(kind, variant));
            }
        }
        for (Kind kind : KINDS) {
            String name = "/" + kind.name();
            check("sort" + name, () -> sort(kind));
            check("write" + name, () -> writeThrough(kind));
            check("two-views" + name, () -> twoViews(kind));
            check("replaced" + name, () -> replaced(kind));
            check("partial-add" + name, () -> partialAdd(kind));
            check("partial-remove" + name, () -> partialRemove(kind));
            check("zero" + name, () -> zeroAndBack(kind));
            check("type-stone" + name, () -> typeStone(kind));
            check("type-air" + name, () -> typeAir(kind));
            check("itself" + name, () -> intoItself(kind));
        }
        check("empty-hand/player", this::emptyHand);
        hopper(CHEST);
        hopper(DOUBLE);
        for (Kind kind : KINDS) {
            offThread(kind);
        }
        arena();
        enterStaffMode();
    }

    private void walk(double x) {
        then(20, () -> bot().sendMessage("wg: walk " + x + " 200.5 walked"));
    }

    private void check(String name, Supplier<String> body) {
        then(1, () -> report(name, attempt(body)));
    }

    private static String attempt(Supplier<String> body) {
        try {
            return body.get();
        } catch (Throwable thrown) {
            return "threw " + thrown.getClass().getSimpleName() + ": " + thrown.getMessage();
        }
    }

    // ---- restore, swap, move --------------------------------------------------------------------

    private Inventory seeded(Kind kind, Variant variant) {
        Inventory inventory = fresh(kind);
        inventory.setItem(kind.a(), variant.first().get());
        inventory.setItem(kind.b(), variant.second().get());
        return inventory;
    }

    private String restore(Kind kind, Variant variant) {
        Inventory inventory = seeded(kind, variant);
        ItemStack[] saved = inventory.getContents();
        inventory.clear();
        String cleared = contents(inventory);
        String held = stacks(saved);
        inventory.setContents(saved);
        return "size="
                + inventory.getSize()
                + " cleared="
                + cleared
                + " saved="
                + held
                + " after="
                + contents(inventory)
                + " views="
                + stacks(saved);
    }

    private String swap(Kind kind, Variant variant) {
        Inventory inventory = seeded(kind, variant);
        ItemStack first = inventory.getItem(kind.a());
        ItemStack second = inventory.getItem(kind.b());
        inventory.setItem(kind.a(), second);
        inventory.setItem(kind.b(), first);
        return "after=" + contents(inventory) + " views=" + text(first) + "," + text(second);
    }

    private String move(Kind kind, Variant variant) {
        Inventory inventory = seeded(kind, variant);
        ItemStack moved = inventory.getItem(kind.a());
        inventory.setItem(kind.a(), null);
        inventory.setItem(kind.c(), moved);
        return "after=" + contents(inventory) + " views=" + text(moved);
    }

    // ---- one view -------------------------------------------------------------------------------

    private String sort(Kind kind) {
        Inventory inventory = fresh(kind);
        inventory.setItem(kind.a(), new ItemStack(Material.STONE, 3));
        inventory.setItem(kind.b(), new ItemStack(Material.IRON_INGOT, 16));
        inventory.setItem(kind.c(), new ItemStack(Material.DIAMOND, 5));
        ItemStack[] contents = inventory.getContents();
        Arrays.sort(
                contents,
                Comparator.nullsLast(Comparator.comparing((ItemStack s) -> s.getType().name())));
        inventory.setContents(contents);
        return "after=" + contents(inventory) + " views=" + stacks(contents);
    }

    private Inventory diamonds(Kind kind, ItemStack stack) {
        Inventory inventory = fresh(kind);
        inventory.setItem(kind.a(), stack);
        return inventory;
    }

    private String writeThrough(Kind kind) {
        Inventory inventory = diamonds(kind, new ItemStack(Material.DIAMOND, 5));
        int slot = kind.a();
        ItemStack view = inventory.getItem(slot);
        view.setAmount(3);
        String amount = read(inventory, slot, view);
        ItemMeta meta = view.getItemMeta();
        meta.setDisplayName("One");
        view.setItemMeta(meta);
        String set = read(inventory, slot, view);
        view.editMeta(edited -> edited.setDisplayName("Two"));
        return "amount "
                + amount
                + " meta "
                + set
                + " edit "
                + read(inventory, slot, view)
                + " all="
                + contents(inventory);
    }

    private String twoViews(Kind kind) {
        Inventory inventory = diamonds(kind, new ItemStack(Material.DIAMOND, 5));
        int slot = kind.a();
        ItemStack one = inventory.getItem(slot);
        ItemStack two = inventory.getItem(slot);
        one.setAmount(3);
        String amount = "slot=" + text(inventory.getItem(slot)) + " other=" + text(two);
        two.editMeta(meta -> meta.setDisplayName("Two"));
        return "amount "
                + amount
                + " edit slot="
                + text(inventory.getItem(slot))
                + " other="
                + text(one)
                + " all="
                + contents(inventory);
    }

    private String replaced(Kind kind) {
        Inventory inventory = diamonds(kind, new ItemStack(Material.DIAMOND, 5));
        int slot = kind.a();
        ItemStack view = inventory.getItem(slot);
        inventory.setItem(slot, new ItemStack(Material.STONE, 2));
        view.setAmount(1);
        view.editMeta(meta -> meta.setDisplayName("Old"));
        return read(inventory, slot, view) + " all=" + contents(inventory);
    }

    private String partialAdd(Kind kind) {
        Inventory inventory = diamonds(kind, new ItemStack(Material.DIAMOND, 5));
        int slot = kind.a();
        ItemStack view = inventory.getItem(slot);
        int left = inventory.addItem(new ItemStack(Material.DIAMOND, 3)).size();
        String added = read(inventory, slot, view);
        view.setAmount(2);
        return "left="
                + left
                + " added "
                + added
                + " written "
                + read(inventory, slot, view)
                + " all="
                + contents(inventory);
    }

    private String partialRemove(Kind kind) {
        Inventory inventory = diamonds(kind, new ItemStack(Material.DIAMOND, 5));
        int slot = kind.a();
        ItemStack view = inventory.getItem(slot);
        int left = inventory.removeItem(new ItemStack(Material.DIAMOND, 2)).size();
        String removed = read(inventory, slot, view);
        view.setAmount(1);
        return "left="
                + left
                + " removed "
                + removed
                + " written "
                + read(inventory, slot, view)
                + " all="
                + contents(inventory);
    }

    private String zeroAndBack(Kind kind) {
        Inventory inventory = diamonds(kind, named(Material.DIAMOND, 5, "Gem"));
        int slot = kind.a();
        ItemStack view = inventory.getItem(slot);
        view.setAmount(0);
        String zero = read(inventory, slot, view) + " all=" + contents(inventory);
        view.setAmount(5);
        return "zero "
                + zero
                + " back "
                + read(inventory, slot, view)
                + " all="
                + contents(inventory);
    }

    private String typeStone(Kind kind) {
        Inventory inventory = diamonds(kind, named(Material.DIAMOND, 5, "Gem"));
        int slot = kind.a();
        ItemStack view = inventory.getItem(slot);
        view.setType(Material.STONE);
        return read(inventory, slot, view) + " all=" + contents(inventory);
    }

    private String typeAir(Kind kind) {
        Inventory inventory = diamonds(kind, named(Material.DIAMOND, 5, "Gem"));
        int slot = kind.a();
        ItemStack view = inventory.getItem(slot);
        view.setType(Material.AIR);
        return read(inventory, slot, view) + " all=" + contents(inventory);
    }

    private String emptyHand() {
        PlayerInventory inventory = bot().getInventory();
        inventory.clear();
        inventory.setHeldItemSlot(0);
        ItemStack hand = inventory.getItemInMainHand();
        String empty = read(inventory, 0, hand);
        hand.setType(Material.STONE);
        hand.setAmount(3);
        String stone = read(inventory, 0, hand);
        hand.setType(Material.AIR);
        return "empty "
                + empty
                + " stone "
                + stone
                + " air "
                + read(inventory, 0, hand)
                + " all="
                + contents(inventory);
    }

    private String intoItself(Kind kind) {
        Inventory inventory = seeded(kind, VARIANTS.get(0));
        ItemStack view = inventory.getItem(kind.a());
        inventory.setItem(kind.a(), inventory.getItem(kind.a()));
        String same = contents(inventory);
        inventory.setContents(inventory.getContents());
        String all = contents(inventory);
        inventory.setItem(kind.b(), inventory.getItem(kind.a()));
        String copied = contents(inventory);
        view.setAmount(2);
        return "same="
                + same
                + " contents="
                + all
                + " copied="
                + copied
                + " written="
                + contents(inventory)
                + " view="
                + text(view);
    }

    // ---- a hopper, another thread ---------------------------------------------------------------

    private void hopper(Kind kind) {
        ItemStack[] view = new ItemStack[1];
        int slot = kind == DOUBLE ? 30 : 0;
        // Below one half of the double chest: a hopper there drains both halves.
        Block under = world.getBlockAt(kind == CHEST ? 200 : 197, Y + 3, 204);
        then(
                2,
                () -> {
                    Inventory inventory = fresh(kind);
                    inventory.setItem(slot, new ItemStack(Material.DIAMOND, 5));
                    view[0] = inventory.getItem(slot);
                    under.setType(Material.HOPPER);
                });
        await(
                () -> hopperHolds(under, 5),
                done ->
                        report(
                                "hopper/" + kind.name(),
                                attempt(() ->
                                        "moved="
                                                + done
                                                + " chest="
                                                + contents(chest(kind))
                                                + " hopper="
                                                + contents(
                                                        ((Hopper) under.getState()).getInventory())
                                                + " view="
                                                + text(view[0]))));
        then(
                2,
                () -> {
                    ((Hopper) under.getState()).getInventory().clear();
                    under.setType(Material.AIR);
                });
    }

    private static boolean hopperHolds(Block block, int amount) {
        if (!(block.getState() instanceof Hopper hopper)) {
            return false;
        }
        int held = 0;
        for (ItemStack stack : hopper.getInventory().getContents()) {
            held += stack == null ? 0 : stack.getAmount();
        }
        return held >= amount;
    }

    private void offThread(Kind kind) {
        then(
                1,
                next -> {
                    try {
                        ItemStack[] saved = seeded(kind, VARIANTS.get(1)).getContents();
                        Bukkit.getScheduler()
                                .runTaskAsynchronously(
                                        this,
                                        () -> {
                                            String read =
                                                    attempt(() ->
                                                            "primary="
                                                                    + Bukkit.isPrimaryThread()
                                                                    + " reads="
                                                                    + stacks(saved));
                                            Bukkit.getScheduler()
                                                    .runTask(
                                                            this,
                                                            () -> {
                                                                report(
                                                                        "off-thread/" + kind.name(),
                                                                        read);
                                                                next.run();
                                                            });
                                        });
                    } catch (Throwable thrown) {
                        report("off-thread/" + kind.name(), "threw " + thrown);
                        next.run();
                    }
                });
    }

    // ---- an arena round -------------------------------------------------------------------------

    private static void carried(PlayerInventory inventory) {
        inventory.clear();
        inventory.setItem(0, new ItemStack(Material.DIAMOND, 5));
        inventory.setItem(1, named(Material.IRON_INGOT, 16, "Bar"));
        inventory.setItem(2, damaged(Material.IRON_SWORD, 7));
        inventory.setItem(9, new ItemStack(Material.GOLD_INGOT, 3));
        inventory.setItem(36, new ItemStack(Material.IRON_BOOTS));
        inventory.setItem(40, new ItemStack(Material.OAK_LOG, 7));
    }

    private void arena() {
        ItemStack[][] saved = new ItemStack[1][];
        then(
                5,
                () -> {
                    PlayerInventory inventory = bot().getInventory();
                    bot().setGameMode(GameMode.SURVIVAL);
                    carried(inventory);
                    saved[0] = inventory.getContents();
                    inventory.clear();
                    inventory.setHeldItemSlot(0);
                    inventory.setItem(0, new ItemStack(Material.OAK_PLANKS, 8));
                    inventory.setItem(1, new ItemStack(Material.IRON_INGOT, 2));
                    report(
                            "arena/kit",
                            "saved=" + stacks(saved[0]) + " inventory=" + contents(inventory));
                });
        // The game picks up: into a free slot, and onto a stack of the kit.
        summon("minecraft:diamond", 2);
        awaitSlot(2, Material.DIAMOND, 2);
        summon("minecraft:iron_ingot", 3);
        awaitSlot(1, Material.IRON_INGOT, 5);
        // The game moves: a shift click on the first pick-up's hotbar slot (menu slot 38).
        then(5, () -> bot().sendMessage("wg: shiftclick 38"));
        awaitSlot(9, Material.DIAMOND, 2);
        // The game uses: a right click places one plank of the held stack.
        then(5, () -> bot().sendMessage("wg: use 202 " + Y + " 200 1"));
        awaitSlot(0, Material.OAK_PLANKS, 7);
        then(
                2,
                () -> {
                    PlayerInventory inventory = bot().getInventory();
                    report(
                            "arena/round",
                            "inventory="
                                    + contents(inventory)
                                    + " placed="
                                    + world.getBlockAt(202, Y + 1, 200).getType()
                                    + " saved="
                                    + stacks(saved[0]));
                    inventory.clear();
                    inventory.setContents(saved[0]);
                    report(
                            "arena/restored",
                            "inventory=" + contents(inventory) + " saved=" + stacks(saved[0]));
                    world.getBlockAt(202, Y + 1, 200).setType(Material.AIR);
                    inventory.clear();
                });
    }

    private void summon(String item, int count) {
        then(
                2,
                () ->
                        bot().sendMessage(
                                        "wg: console summon minecraft:item 200.5 "
                                                + (Y + 1)
                                                + " 200.5 {PickupDelay:0s,Item:{id:\""
                                                + item
                                                + "\",count:"
                                                + count
                                                + "}}"));
    }

    /** Waits for the game to bring one slot to this; a time-out shows in the next report. */
    private void awaitSlot(int slot, Material type, int amount) {
        await(
                () -> {
                    ItemStack now = bot().getInventory().getItem(slot);
                    return now != null && now.getType() == type && now.getAmount() == amount;
                },
                done -> {
                    if (!done) {
                        say("timed out waiting for " + type + "x" + amount + " in slot " + slot);
                    }
                });
    }

    // ---- staff mode -----------------------------------------------------------------------------

    private void enterStaffMode() {
        then(
                5,
                () -> {
                    PlayerInventory inventory = bot().getInventory();
                    carried(inventory);
                    staff = bot().getUniqueId();
                    staffStore = inventory.getContents();
                    inventory.clear();
                    report(
                            "staff/saved",
                            "saved=" + stacks(staffStore) + " inventory=" + contents(inventory));
                    bot().sendMessage("wg: leave");
                });
    }

    private void returnFromStaffMode() {
        steps.clear();
        then(
                20,
                () -> {
                    report(
                            "staff/restored",
                            attempt(() -> {
                                Player back = Bukkit.getPlayer(staff);
                                PlayerInventory inventory = back.getInventory();
                                String before = contents(inventory);
                                String held = stacks(staffStore);
                                inventory.setContents(staffStore);
                                return "newPlayerObject="
                                        + (back != firstSession)
                                        + " before="
                                        + before
                                        + " saved="
                                        + held
                                        + " inventory="
                                        + contents(inventory)
                                        + " views="
                                        + stacks(staffStore);
                            }));
                    say("done cases=" + cases);
                    bot().sendMessage("wg: scenario done");
                });
    }

    // ---- containers -----------------------------------------------------------------------------

    /** An empty inventory of the kind. */
    private Inventory fresh(Kind kind) {
        if (kind == PLAYER) {
            bot().getInventory().clear();
            return bot().getInventory();
        }
        if (kind == PLUGIN) {
            return Bukkit.createInventory(null, 54);
        }
        if (kind == CHEST) {
            Block single = world.getBlockAt(200, Y + 4, 204);
            if (single.getType() != Material.CHEST) {
                single.setType(Material.CHEST, false);
            }
        } else {
            Block left = world.getBlockAt(196, Y + 4, 204);
            if (left.getType() != Material.CHEST) {
                left.setBlockData(
                        Bukkit.createBlockData("minecraft:chest[facing=north,type=left]"), false);
                world.getBlockAt(197, Y + 4, 204)
                        .setBlockData(
                                Bukkit.createBlockData("minecraft:chest[facing=north,type=right]"),
                                false);
            }
        }
        Inventory inventory = chest(kind);
        inventory.clear();
        return inventory;
    }

    /** The placed chest's inventory, both halves for the double chest. */
    private Inventory chest(Kind kind) {
        Block block = world.getBlockAt(kind == CHEST ? 200 : 196, Y + 4, 204);
        return ((Chest) block.getState()).getInventory();
    }

    // ---- texts ----------------------------------------------------------------------------------

    private static String read(Inventory inventory, int slot, ItemStack view) {
        return "slot=" + text(inventory.getItem(slot)) + " view=" + text(view);
    }

    private static String contents(Inventory inventory) {
        return stacks(inventory.getContents());
    }

    private static String stacks(ItemStack[] stacks) {
        List<String> found = new ArrayList<>();
        for (int i = 0; i < stacks.length; i++) {
            if (stacks[i] != null) {
                found.add(i + ":" + text(stacks[i]));
            }
        }
        return "{" + String.join(" ", found) + "}";
    }

    private static String text(ItemStack stack) {
        if (stack == null) {
            return "null";
        }
        StringBuilder text = new StringBuilder(stack.getType().name());
        text.append('x').append(stack.getAmount());
        if (!stack.getType().isAir() && stack.hasItemMeta()) {
            ItemMeta meta = stack.getItemMeta();
            if (meta.hasDisplayName()) {
                text.append('"').append(meta.getDisplayName()).append('"');
            }
            if (meta instanceof Damageable damage && damage.hasDamage()) {
                text.append('#').append(damage.getDamage());
            }
        }
        return text.toString();
    }

    private static ItemStack named(Material type, int amount, String name) {
        ItemStack stack = new ItemStack(type, amount);
        stack.editMeta(meta -> meta.setDisplayName(name));
        return stack;
    }

    private static ItemStack damaged(Material type, int damage) {
        ItemStack stack = new ItemStack(type);
        stack.editMeta(Damageable.class, meta -> meta.setDamage(damage));
        return stack;
    }

    // ---- the step queue -------------------------------------------------------------------------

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
        then(
                ticksAfter,
                next -> {
                    try {
                        action.run();
                    } catch (Throwable thrown) {
                        say("step threw " + thrown);
                        getLogger().log(java.util.logging.Level.WARNING, "step", thrown);
                    }
                    next.run();
                });
    }

    private void then(int ticksAfter, Consumer<Runnable> action) {
        steps.add(next -> action.accept(() -> later(ticksAfter, next)));
    }

    /** Asks every tick until the condition holds, for at most ten seconds of ticks. */
    private void await(BooleanSupplier condition, Consumer<Boolean> then) {
        steps.add(next -> poll(condition, then, 200, next));
    }

    private void poll(
            BooleanSupplier condition, Consumer<Boolean> then, int ticksLeft, Runnable next) {
        boolean done = false;
        int remaining = ticksLeft;
        try {
            done = condition.getAsBoolean();
        } catch (Throwable thrown) {
            say("wait threw " + thrown);
            remaining = 0;
        }
        if (done || remaining <= 0) {
            then.accept(done);
            later(1, next);
        } else {
            int fewer = remaining - 1;
            later(1, () -> poll(condition, then, fewer, next));
        }
    }
}

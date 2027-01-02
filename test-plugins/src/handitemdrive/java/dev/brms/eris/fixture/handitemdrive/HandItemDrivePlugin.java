// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.handitemdrive;

import com.destroystokyo.paper.event.player.PlayerArmorChangeEvent;
import io.papermc.paper.event.player.PlayerFlowerPotManipulateEvent;
import io.papermc.paper.event.player.PlayerInsertLecternBookEvent;
import io.papermc.paper.event.player.PlayerItemFrameChangeEvent;
import io.papermc.paper.event.player.PlayerLecternPageChangeEvent;
import io.papermc.paper.event.player.PlayerPickItemEvent;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HexFormat;
import java.util.List;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerEditBookEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-071 track I1): {@code ErisBot} swaps hands, picks a block, wears armour, uses an
 * armour stand, an item frame, a flower pot and a lectern, and saves and signs a book. Each row
 * holds the events heard and what the player, the block or the entity then holds. No driver calls
 * an event.
 */
@SuppressWarnings("deprecation") // the String forms of the book meta
public final class HandItemDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int X = 618;
    private static final int Y = 120;
    private static final int Z = 516;

    private record Step(int delay, Runnable run, boolean awaitEvent) {}

    private final Deque<Step> steps = new ArrayDeque<>();
    private final List<String> events = new ArrayList<>();
    private Player bot;
    private World world;
    private ArmorStand stand;
    private ItemFrame frame;

    private boolean refuse;
    private boolean edit;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("handitem: " + text);
    }

    private void then(int delay, Runnable run) {
        steps.add(new Step(delay, run, false));
    }

    /** Waits until an event was heard, or gives up after ten seconds. */
    private void awaitEvent() {
        steps.add(new Step(1, () -> {}, true));
    }

    private void next() {
        Step step = steps.poll();
        if (step != null) {
            run(step, 200);
        }
    }

    private void run(Step step, int patience) {
        getServer()
                .getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            if (step.awaitEvent() && events.isEmpty() && patience > 0) {
                                run(step, patience - 1);
                                return;
                            }
                            try {
                                step.run().run();
                            } catch (Throwable t) {
                                say("failed: " + t);
                            }
                            next();
                        },
                        step.delay());
    }

    // ---- the record -----------------------------------------------------------------------

    private static String item(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) {
            return "-";
        }
        return stack.getType().name().toLowerCase(java.util.Locale.ROOT) + "x" + stack.getAmount();
    }

    private static String book(ItemStack stack) {
        if (stack == null || !(stack.getItemMeta() instanceof BookMeta meta)) {
            return item(stack);
        }
        return item(stack)
                + " pages="
                + meta.getPages()
                + (meta.hasTitle() ? " title=" + meta.getTitle() : "");
    }

    @EventHandler
    public void on(PlayerSwapHandItemsEvent event) {
        events.add("swap " + item(event.getMainHandItem()) + " " + item(event.getOffHandItem()));
        if (edit) {
            event.setMainHandItem(new ItemStack(Material.APPLE, 2));
        }
        event.setCancelled(refuse);
    }

    @EventHandler
    public void on(PlayerPickItemEvent event) {
        events.add("pick " + event.getTargetSlot() + " " + event.getSourceSlot());
        if (edit) {
            event.setTargetSlot(4);
        }
        event.setCancelled(refuse);
    }

    @EventHandler
    public void on(PlayerArmorChangeEvent event) {
        events.add(
                "armor "
                        + event.getSlotType()
                        + " "
                        + item(event.getOldItem())
                        + " "
                        + item(event.getNewItem()));
    }

    @EventHandler
    public void on(PlayerArmorStandManipulateEvent event) {
        events.add(
                "stand "
                        + event.getSlot()
                        + " "
                        + event.getHand()
                        + " "
                        + item(event.getPlayerItem())
                        + " "
                        + item(event.getArmorStandItem()));
        event.setCancelled(refuse);
    }

    @EventHandler
    public void on(PlayerItemFrameChangeEvent event) {
        events.add("frame " + event.getAction() + " " + item(event.getItemStack()));
        if (edit) {
            event.setItemStack(new ItemStack(Material.APPLE, 3));
        }
        event.setCancelled(refuse);
    }

    @EventHandler
    public void on(PlayerFlowerPotManipulateEvent event) {
        events.add(
                "pot "
                        + event.getFlowerpot().getType()
                        + " "
                        + item(event.getItem())
                        + " placing="
                        + event.isPlacing());
        event.setCancelled(refuse);
    }

    @EventHandler
    public void on(PlayerInsertLecternBookEvent event) {
        events.add("insert " + book(event.getBook()));
        if (edit) {
            ItemStack other = new ItemStack(Material.WRITABLE_BOOK);
            BookMeta meta = (BookMeta) other.getItemMeta();
            meta.setPages("w", "x", "y", "z");
            other.setItemMeta(meta);
            event.setBook(other);
        }
        event.setCancelled(refuse);
    }

    @EventHandler
    public void on(PlayerLecternPageChangeEvent event) {
        events.add(
                "page "
                        + event.getPageChangeDirection()
                        + " "
                        + event.getOldPage()
                        + " "
                        + event.getNewPage());
        if (edit) {
            event.setNewPage(3);
        }
        event.setCancelled(refuse);
    }

    @EventHandler
    public void on(PlayerEditBookEvent event) {
        events.add(
                "book "
                        + event.getSlot()
                        + " signing="
                        + event.isSigning()
                        + " "
                        + event.getPreviousBookMeta().getPages()
                        + " "
                        + event.getNewBookMeta().getPages());
        if (edit) {
            BookMeta meta = event.getNewBookMeta();
            meta.setPages("changed");
            event.setNewBookMeta(meta);
        }
        event.setCancelled(refuse);
    }

    private void report(String label, java.util.function.Supplier<String> state) {
        then(
                10,
                () -> {
                    say(label + ": " + state.get() + " events=" + events);
                    events.clear();
                });
    }

    private String hands() {
        return "main="
                + item(bot.getInventory().getItemInMainHand())
                + " off="
                + item(bot.getInventory().getItemInOffHand());
    }

    /** The dropped and carried items of a type: the bot may pick a drop up at any moment. */
    private int apart(Material type) {
        int count = 0;
        for (ItemStack stack : bot.getInventory().getContents()) {
            if (stack != null && stack.getType() == type) {
                count += stack.getAmount();
            }
        }
        for (Entity near : bot.getNearbyEntities(16, 8, 16)) {
            if (near instanceof Item drop && drop.getItemStack().getType() == type) {
                count += drop.getItemStack().getAmount();
            }
        }
        return count;
    }

    /** Whether {@code execute if} holds: Eris has no getter for a page or a rotation. */
    private boolean holds(String condition) {
        Block probe = world.getBlockAt(X, Y - 3, Z);
        probe.setType(Material.AIR);
        getServer()
                .dispatchCommand(
                        getServer().getConsoleSender(),
                        "execute if "
                                + condition
                                + " run setblock "
                                + X
                                + " "
                                + (Y - 3)
                                + " "
                                + Z
                                + " minecraft:gold_block");
        return probe.getType() == Material.GOLD_BLOCK;
    }

    // ---- the client's packets -------------------------------------------------------------

    private interface Body {
        void write(DataOutputStream out) throws IOException;
    }

    private void packet(int id, Body body) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            body.write(out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        bot.sendMessage("wg: packet " + id + " " + HexFormat.of().formatHex(bytes.toByteArray()));
    }

    private static void varInt(DataOutputStream out, int value) throws IOException {
        while ((value & ~0x7F) != 0) {
            out.writeByte(value & 0x7F | 0x80);
            value >>>= 7;
        }
        out.writeByte(value);
    }

    private static void string(DataOutputStream out, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        varInt(out, bytes.length);
        out.write(bytes);
    }

    private void swap() {
        packet(
                0x24,
                out -> {
                    varInt(out, 6); // SWAP_ITEM_WITH_OFFHAND
                    out.writeLong(0);
                    out.writeByte(0);
                    varInt(out, 0);
                });
    }

    private void editBook(int slot, String page, String title) {
        packet(
                0x14,
                out -> {
                    varInt(out, slot);
                    varInt(out, 1);
                    string(out, page);
                    out.writeBoolean(title != null);
                    if (title != null) {
                        string(out, title);
                    }
                });
    }

    /** A right click at a point of the armour stand, as a client sends it. */
    private void clickStand(float height) {
        packet(
                0x16,
                out -> {
                    varInt(out, stand.getEntityId());
                    varInt(out, 2); // interact at
                    out.writeFloat(0);
                    out.writeFloat(height);
                    out.writeFloat(0);
                    varInt(out, 0);
                    out.writeBoolean(false);
                });
    }

    private void use(Block block, int face) {
        bot.sendMessage(
                "wg: use " + block.getX() + " " + block.getY() + " " + block.getZ() + " " + face);
    }

    // ---- the scenario ----------------------------------------------------------------------

    private void act(boolean refused, boolean edited, Runnable action) {
        then(
                25,
                () -> {
                    refuse = refused;
                    edit = edited;
                    action.run();
                });
        awaitEvent();
    }

    /** An action of the client that raises no event. */
    private void quietly(Runnable action) {
        then(
                25,
                () -> {
                    refuse = false;
                    edit = false;
                    action.run();
                });
    }

    private void give(ItemStack main, ItemStack off) {
        then(
                1,
                () -> {
                    bot.getInventory().clear();
                    bot.getInventory().setHeldItemSlot(0);
                    bot.getInventory().setItemInMainHand(main);
                    bot.getInventory().setItemInOffHand(off);
                });
        then(5, events::clear);
    }

    private static ItemStack of(Material type, int amount) {
        return new ItemStack(type, amount);
    }

    private static ItemStack writable(String... pages) {
        ItemStack book = new ItemStack(Material.WRITABLE_BOOK);
        BookMeta meta = (BookMeta) book.getItemMeta();
        meta.setPages(pages);
        book.setItemMeta(meta);
        return book;
    }

    private void handsScenario() {
        give(of(Material.STONE, 5), of(Material.DIRT, 3));
        act(true, false, this::swap);
        report("swap refused", this::hands);
        act(false, false, this::swap);
        report("swap", this::hands);
        act(false, true, this::swap);
        report("swap edited", this::hands);
    }

    private void pickScenario() {
        give(null, null);
        then(1, () -> bot.getInventory().setItem(20, of(Material.STONE, 7)));
        act(true, false, () -> packet(0x20, out -> varInt(out, 20)));
        report("pick refused", this::slots);
        act(false, true, () -> packet(0x20, out -> varInt(out, 20)));
        report("pick edited", this::slots);
    }

    private String slots() {
        return "held="
                + bot.getInventory().getHeldItemSlot()
                + " 4="
                + item(bot.getInventory().getItem(4))
                + " 20="
                + item(bot.getInventory().getItem(20));
    }

    private void armourScenario() {
        give(null, null);
        then(1, () -> bot.getInventory().setHelmet(of(Material.IRON_HELMET, 1)));
        report("armour on", () -> item(bot.getInventory().getHelmet()));
        then(1, () -> bot.getInventory().setHelmet(null));
        report("armour off", () -> item(bot.getInventory().getHelmet()));
    }

    private void standScenario() {
        then(
                1,
                () -> {
                    stand =
                            (ArmorStand)
                                    world.spawnEntity(
                                            new Location(world, X + 2.5, Y, Z + 0.5),
                                            EntityType.ARMOR_STAND);
                });
        give(of(Material.IRON_HELMET, 1), null);
        java.util.function.Supplier<String> state =
                () ->
                        "main="
                                + item(bot.getInventory().getItemInMainHand())
                                + " head="
                                + item(stand.getEquipment().getHelmet());
        act(true, false, () -> clickStand(1.8f));
        report("stand refused", state);
        act(false, false, () -> clickStand(1.8f));
        report("stand", state);
        act(false, false, () -> clickStand(1.8f));
        report("stand take", state);
        then(1, () -> stand.remove());
    }

    private void frameScenario() {
        then(
                1,
                () -> {
                    world.getBlockAt(X + 2, Y, Z - 1).setType(Material.STONE);
                    getServer()
                            .dispatchCommand(
                                    getServer().getConsoleSender(),
                                    "summon minecraft:item_frame "
                                            + (X + 2)
                                            + " "
                                            + Y
                                            + " "
                                            + Z
                                            + " {Facing:3b}");
                });
        then(5, () -> frame = world.getEntitiesByClass(ItemFrame.class).iterator().next());
        give(of(Material.STONE, 3), null);
        java.util.function.Supplier<String> state =
                () ->
                        "main="
                                + item(bot.getInventory().getItemInMainHand())
                                + " framed="
                                + item(frame.getItem())
                                + " turned="
                                + holds("entity @e[type=item_frame,nbt={ItemRotation:1b}]")
                                + " apples="
                                + apart(Material.APPLE);
        Runnable click = () -> bot.sendMessage("wg: click " + frame.getEntityId());
        Runnable hit = () -> bot.sendMessage("wg: attack " + frame.getEntityId() + " 1");
        act(true, false, click);
        report("frame place refused", state);
        act(false, true, click);
        report("frame place edited", state);
        act(true, false, click);
        report("frame rotate refused", state);
        act(false, false, click);
        report("frame rotate", state);
        act(true, false, hit);
        report("frame remove refused", state);
        act(false, false, hit);
        report("frame remove", state);
        then(1, () -> frame.remove());
    }

    private void potScenario() {
        Runnable fill = () -> use(world.getBlockAt(X + 2, Y, Z + 2), 1);
        then(1, () -> world.getBlockAt(X + 2, Y, Z + 2).setType(Material.FLOWER_POT));
        java.util.function.Supplier<String> state =
                () ->
                        "block="
                                + world.getBlockAt(X + 2, Y, Z + 2).getType()
                                + " main="
                                + item(bot.getInventory().getItemInMainHand());
        give(of(Material.POPPY, 2), null);
        act(true, false, fill);
        report("pot fill refused", state);
        act(false, false, fill);
        report("pot fill", state);
        give(null, null);
        act(true, false, fill);
        report("pot take refused", state);
        act(false, false, fill);
        report("pot take", state);
    }

    /** The book, its length and the page of the lectern at the scenario's place. */
    private String lectern() {
        String at = "block " + (X + 2) + " " + Y + " " + (Z - 2) + " ";
        String book = "-";
        if (holds("data " + at + "{Book:{id:\"minecraft:writable_book\"}}")) {
            book =
                    holds(
                                    "data "
                                            + at
                                            + "Book.components.\"minecraft:writable_book_content\".pages[3]")
                            ? "four pages"
                            : "two pages";
        }
        int page = 0;
        for (int shown = 1; shown < 4; shown++) {
            if (holds("data " + at + "{Page:" + shown + "}")) {
                page = shown;
            }
        }
        return "lectern=" + book + " page=" + page;
    }

    private void lecternScenario() {
        Runnable use = () -> use(world.getBlockAt(X + 2, Y, Z - 2), 1);
        then(1, () -> world.getBlockAt(X + 2, Y, Z - 2).setType(Material.LECTERN));
        java.util.function.Supplier<String> state =
                () -> lectern() + " main=" + item(bot.getInventory().getItemInMainHand());
        give(writable("a", "b"), null);
        act(true, false, use);
        report("lectern insert refused", state);
        act(false, true, use);
        report("lectern insert edited", state);
        // The click on a lectern with a book opens it: the player's first window.
        quietly(use);
        report("lectern open", state);
        act(true, false, () -> bot.sendMessage("wg: button 1 2"));
        report("page refused", state);
        act(false, false, () -> bot.sendMessage("wg: button 1 2"));
        report("page", state);
        act(false, true, () -> bot.sendMessage("wg: button 1 2"));
        report("page edited", state);
        act(false, false, () -> bot.sendMessage("wg: button 1 1"));
        report("page back", state);
        then(1, () -> bot.closeInventory());
    }

    private void bookScenario() {
        give(writable("old"), null);
        java.util.function.Supplier<String> state =
                () ->
                        "main="
                                + book(bot.getInventory().getItemInMainHand())
                                + " off="
                                + book(bot.getInventory().getItemInOffHand());
        act(true, false, () -> editBook(0, "new", null));
        report("book save refused", state);
        act(false, false, () -> editBook(0, "new", null));
        report("book save", state);
        act(false, true, () -> editBook(0, "typed", null));
        report("book save edited", state);
        give(null, writable("off"));
        act(false, false, () -> editBook(40, "signed", "Title"));
        report("book sign", state);
    }

    @EventHandler
    public void on(PlayerJoinEvent event) {
        if (!BOT.equals(event.getPlayer().getName())) {
            return;
        }
        bot = event.getPlayer();
        world = bot.getWorld();
        bot.sendMessage("wg: welcome");
        then(
                20,
                () -> {
                    for (String command :
                            new String[] {
                                "gamerule doMobSpawning false",
                                "gamerule doWeatherCycle false",
                                "gamerule logAdminCommands false",
                                "gamerule sendCommandFeedback false"
                            }) {
                        getServer().dispatchCommand(getServer().getConsoleSender(), command);
                    }
                    for (int x = X - 4; x <= X + 6; x++) {
                        for (int z = Z - 5; z <= Z + 5; z++) {
                            world.getBlockAt(x, Y - 1, z).setType(Material.STONE);
                        }
                    }
                    bot.setGameMode(GameMode.SURVIVAL);
                    bot.teleport(new Location(world, X + 0.5, Y, Z + 0.5));
                });
        // The client confirms no teleport; a step of its own moves the chunk tickets.
        then(40, () -> bot.sendMessage("wg: walk " + (X + 1.5) + " " + (Z + 0.5) + " handdone"));
        then(40, events::clear);
        handsScenario();
        pickScenario();
        armourScenario();
        standScenario();
        frameScenario();
        potScenario();
        lecternScenario();
        bookScenario();
        then(20, () -> bot.sendMessage("wg: scenario done"));
        next();
    }
}

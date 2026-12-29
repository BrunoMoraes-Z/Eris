// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.owngriddrive;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-070 P2): what a plugin sees of a player's own screen. A client clicks in it, one
 * case at a time; each case prints one {@code owngrid: case ...} line with every event it raised
 * and what the player holds afterwards.
 */
public final class OwnGridDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";

    /** One case: what is put where, what the client sends and what the click handler does. */
    private record Case(
            String name,
            Consumer<Player> setup,
            List<String> cues,
            Consumer<InventoryClickEvent> handler) {}

    private final List<Case> cases = new ArrayList<>();
    private final StringBuilder seen = new StringBuilder();
    private Case running;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("owngrid: enabled");
    }

    @Override
    @SuppressWarnings("deprecation")
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        build();
        say("armed");
        later(
                20,
                () -> {
                    Player player = Bukkit.getPlayerExact(BOT);
                    if (player == null) {
                        onCommand(sender, command, label, args);
                        return;
                    }
                    player.setGameMode(GameMode.SURVIVAL);
                    clean(player);
                    say("facts survival " + facts(player));
                    run(player, 0);
                });
        return true;
    }

    private void add(
            String name,
            Consumer<Player> setup,
            Consumer<InventoryClickEvent> handler,
            String... cues) {
        cases.add(new Case(name, setup, List.of(cues), handler));
    }

    private static String click(int slot, int mode, int button) {
        return "wg: windowclick 0 " + slot + " " + mode + " " + button;
    }

    private static ItemStack stack(Material type, int amount) {
        return new ItemStack(type, amount);
    }

    private static Inventory grid(Player player) {
        return player.getOpenInventory().getTopInventory();
    }

    private void build() {
        cases.clear();
        Consumer<InventoryClickEvent> none = event -> {};
        Consumer<InventoryClickEvent> cancel = event -> event.setCancelled(true);
        Consumer<Player> two =
                p -> {
                    grid(p).setItem(1, stack(Material.DIRT, 4));
                    grid(p).setItem(4, stack(Material.STONE, 2));
                };
        add("left-grid", two, none, click(1, 0, 0));
        add("right-grid", two, none, click(4, 0, 1));
        add("result-empty", two, none, click(0, 0, 0));
        add(
                "armor",
                p -> p.getInventory().setHelmet(stack(Material.IRON_HELMET, 1)),
                none,
                click(5, 0, 0));
        add(
                "main-shift",
                p -> p.getInventory().setItem(9, stack(Material.DIRT, 5)),
                none,
                click(9, 1, 0));
        add(
                "hotbar-key",
                p -> p.getInventory().setItem(0, stack(Material.APPLE, 3)),
                none,
                click(36, 2, 1));
        add(
                "offhand",
                p -> p.getInventory().setItemInOffHand(stack(Material.STICK, 3)),
                none,
                click(45, 0, 0));
        add("drop-grid", two, none, click(1, 4, 0));
        add("drop-all-grid", two, none, click(1, 4, 1));
        add(
                "collect",
                p -> {
                    two.accept(p);
                    p.setItemOnCursor(stack(Material.DIRT, 1));
                },
                none,
                click(2, 6, 0));
        add("offhand-key-grid", two, none, click(1, 2, 40));
        add(
                "key-grid",
                p -> p.getInventory().setItem(2, stack(Material.APPLE, 3)),
                none,
                click(2, 2, 2));
        add("outside", p -> p.setItemOnCursor(stack(Material.APPLE, 3)), none, click(-999, 0, 0));
        add(
                "outside-right",
                p -> p.setItemOnCursor(stack(Material.APPLE, 3)),
                none,
                click(-999, 0, 1));
        add(
                "cancel-grid",
                p -> p.setItemOnCursor(stack(Material.APPLE, 3)),
                cancel,
                click(1, 0, 0));
        add(
                "cancel-shift",
                p -> p.getInventory().setItem(0, stack(Material.DIRT, 5)),
                cancel,
                click(36, 1, 0));
        add(
                "write-armor",
                p -> {},
                event -> {
                    event.setCurrentItem(stack(Material.LEATHER_BOOTS, 1));
                    event.setCancelled(true);
                },
                click(8, 0, 0));
        add(
                "write-grid",
                two,
                event -> {
                    event.getView().setItem(2, stack(Material.APPLE, 2));
                    event.setCancelled(true);
                },
                click(1, 0, 0));
        add(
                "drag",
                p -> p.setItemOnCursor(stack(Material.DIRT, 6)),
                none,
                click(-999, 5, 0),
                click(1, 5, 1),
                click(2, 5, 1),
                click(-999, 5, 2));
        add(
                "craft-take",
                p -> grid(p).setItem(1, stack(Material.OAK_LOG, 2)),
                none,
                click(0, 0, 0));
        add(
                "craft-shift",
                p -> grid(p).setItem(1, stack(Material.OAK_LOG, 2)),
                none,
                click(0, 1, 0));
        add(
                "craft-cancel",
                p -> grid(p).setItem(1, stack(Material.OAK_LOG, 2)),
                cancel,
                click(0, 1, 0));
        add("close", two, none, "wg: closewindow 0");
    }

    private void run(Player player, int index) {
        if (index == cases.size()) {
            creative(player);
            return;
        }
        Case next = cases.get(index);
        clean(player);
        later(
                3,
                () -> {
                    next.setup().accept(player);
                    later(
                            3,
                            () -> {
                                running = next;
                                seen.setLength(0);
                                next.cues().forEach(player::sendMessage);
                                awaitEvents(
                                        1,
                                        0,
                                        () -> {
                                            say("case " + next.name() + seen + " " + holds(player));
                                            running = null;
                                            run(player, index + 1);
                                        });
                            });
                });
    }

    /**
     * Runs {@code then} a second after the case raised {@code expected} events. The client takes
     * half a second per packet, so a fixed wait would cut a case of several packets short and let
     * its events fall into the next one. After ten seconds it runs anyway and the line shows it.
     */
    private void awaitEvents(int expected, int waited, Runnable then) {
        int raised = seen.toString().split(" \\[", -1).length - 1;
        if (raised >= expected || waited >= 200) {
            later(20, then);
            return;
        }
        later(5, () -> awaitEvents(expected, waited + 5, then));
    }

    /** The creative screen: the view's facts and the two events of an emptied slot. */
    private void creative(Player player) {
        clean(player);
        player.setGameMode(GameMode.CREATIVE);
        later(
                3,
                () -> {
                    say("facts creative " + facts(player));
                    player.getInventory().setItem(0, stack(Material.DIRT, 3));
                    later(
                            3,
                            () -> {
                                running = new Case("creative", p -> {}, List.of(), e -> {});
                                seen.setLength(0);
                                player.sendMessage("wg: creativeclear 36");
                                player.sendMessage("wg: creativeclear -1");
                                awaitEvents(
                                        2,
                                        0,
                                        () -> {
                                            say("case creative" + seen + " " + holds(player));
                                            running = null;
                                            player.setGameMode(GameMode.SURVIVAL);
                                            clean(player);
                                            player.sendMessage("wg: owngrid done");
                                        });
                            });
                });
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (running == null || event instanceof InventoryCreativeEvent) {
            return;
        }
        InventoryView view = event.getView();
        Inventory clicked = event.getClickedInventory();
        seen.append(" [click raw=")
                .append(event.getRawSlot())
                .append(" slot=")
                .append(event.getSlot())
                .append(' ')
                .append(event.getSlotType())
                .append(' ')
                .append(event.getClick())
                .append(' ')
                .append(event.getAction())
                .append(" key=")
                .append(event.getHotbarButton())
                .append(" view=")
                .append(view.getType())
                .append(" top=")
                .append(event.getInventory().getType())
                .append(" clicked=")
                .append(clicked == null ? "none" : clicked.getType().name())
                .append(" current=")
                .append(text(event.getCurrentItem()))
                .append(" cursor=")
                .append(text(event.getCursor()))
                .append(']');
        running.handler().accept(event);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (running == null) {
            return;
        }
        seen.append(" [drag view=")
                .append(event.getView().getType())
                .append(" raw=")
                .append(event.getRawSlots())
                .append(" slots=")
                .append(event.getInventorySlots())
                .append(']');
    }

    @EventHandler
    public void onCreative(InventoryCreativeEvent event) {
        if (running == null) {
            return;
        }
        seen.append(" [creative raw=")
                .append(event.getRawSlot())
                .append(' ')
                .append(event.getSlotType())
                .append(" view=")
                .append(event.getView().getType())
                .append(" top=")
                .append(event.getInventory().getType())
                .append(" current=")
                .append(text(event.getCurrentItem()))
                .append(" cursor=")
                .append(text(event.getCursor()))
                .append(']');
    }

    @EventHandler
    public void onOpen(InventoryOpenEvent event) {
        if (running != null) {
            seen.append(" [open ").append(event.getView().getType()).append(']');
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (running == null) {
            return;
        }
        Inventory top = event.getInventory();
        seen.append(" [close view=")
                .append(event.getView().getType())
                .append(" top=")
                .append(top.getType())
                .append(contents(top))
                .append(']');
    }

    /** What the view of the own screen answers, with an item in one slot of each region. */
    @SuppressWarnings("deprecation") // getTitle, which plugins still call
    private String facts(Player player) {
        InventoryView view = player.getOpenInventory();
        Inventory top = view.getTopInventory();
        player.getInventory().setHelmet(stack(Material.IRON_HELMET, 1));
        player.getInventory().setItemInOffHand(stack(Material.STICK, 1));
        player.getInventory().setItem(0, stack(Material.APPLE, 1));
        player.getInventory().setItem(9, stack(Material.DIRT, 1));
        top.setItem(1, stack(Material.STONE, 1));
        StringBuilder out = new StringBuilder();
        out.append("view=").append(view.getType());
        out.append(" top=").append(top.getType()).append('/').append(top.getSize());
        out.append(" crafting=").append(top instanceof CraftingInventory);
        out.append(" matrix=")
                .append(top instanceof CraftingInventory c ? c.getMatrix().length : -1);
        out.append(" holder=").append(top.getHolder() == player);
        out.append(" viewers=").append(top.getViewers().size());
        out.append(" at=").append(player.getLocation().equals(top.getLocation()));
        out.append(" count=").append(view.countSlots());
        out.append(" title=").append(view.getTitle());
        for (int raw = 0; raw < 46; raw++) {
            Inventory of = view.getInventory(raw);
            out.append(' ')
                    .append(raw)
                    .append('>')
                    .append(view.convertSlot(raw))
                    .append(',')
                    .append(view.getSlotType(raw))
                    .append(',')
                    .append(of == null ? "none" : of.getType().name())
                    .append(',')
                    .append(text(view.getItem(raw)));
        }
        clean(player);
        return out.toString();
    }

    private static String contents(Inventory top) {
        StringBuilder out = new StringBuilder();
        for (int slot = 0; slot < top.getSize(); slot++) {
            out.append(' ').append(text(top.getItem(slot)));
        }
        return out.toString();
    }

    private static String text(ItemStack item) {
        if (item == null) {
            return "null";
        }
        return item.getType().isAir() ? "-" : item.getType() + "x" + item.getAmount();
    }

    /** Where every item of the player is: inventory, grid, cursor and the ground around. */
    private static String holds(Player player) {
        StringBuilder out = new StringBuilder("inv=");
        for (int slot = 0; slot < 41; slot++) {
            ItemStack item = player.getInventory().getItem(slot);
            if (item != null && !item.getType().isAir()) {
                out.append(slot).append(':').append(text(item)).append(',');
            }
        }
        out.append(" grid=").append(contents(grid(player)));
        out.append(" cursor=").append(text(player.getItemOnCursor()));
        int ground = 0;
        for (Entity entity : player.getNearbyEntities(12, 6, 12)) {
            if (entity instanceof Item item) {
                ground += item.getItemStack().getAmount();
            }
        }
        return out.append(" ground=").append(ground).toString();
    }

    private static void clean(Player player) {
        player.getInventory().clear();
        player.setItemOnCursor(null);
        grid(player).clear();
        for (Entity entity : player.getNearbyEntities(12, 6, 12)) {
            if (entity instanceof Item) {
                entity.remove();
            }
        }
    }

    private void later(int ticks, Runnable task) {
        Bukkit.getScheduler().runTaskLater(this, task, ticks);
    }

    private void say(String text) {
        getLogger().info("owngrid: " + text);
    }
}

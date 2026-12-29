// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.stationdrive;

import com.destroystokyo.paper.event.inventory.PrepareResultEvent;
import java.util.List;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.inventory.PrepareGrindstoneEvent;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.view.AnvilView;

/**
 * Fixture (ADR-070 track A): the result events of the stations and the take of what they decide.
 * The joined client clicks the result slot on a cue; each case prints the events it saw, the window
 * and what the player holds. Events may repeat on one platform, so only the last answer of a case
 * is printed.
 */
final class ResultCases implements Listener {

    /** A station, its inputs, the click and what the listener does to the result. */
    private record Case(String name, String station, int click, String listener) {}

    private static final List<Case> CASES =
            List.of(
                    new Case("anvil-take", "anvil", 0, "watch"),
                    new Case("anvil-edit", "anvil", 0, "edit"),
                    new Case("anvil-edit-shift", "anvil", 1, "edit"),
                    new Case("anvil-refuse", "anvil", 0, "refuse"),
                    new Case("anvil-cancel", "anvil", 0, "cancel"),
                    new Case("grindstone-take", "grindstone", 0, "watch"),
                    new Case("grindstone-edit-shift", "grindstone", 1, "edit"),
                    new Case("grindstone-refuse", "grindstone", 0, "refuse"),
                    new Case("smithing-take", "smithing", 0, "watch"),
                    new Case("smithing-edit-shift", "smithing", 1, "edit"),
                    new Case("smithing-refuse", "smithing", 0, "refuse"),
                    new Case("smithing-cancel", "smithing", 1, "cancel"),
                    new Case("loom-take", "loom", 0, "watch"),
                    new Case("loom-refuse", "loom", 0, "refuse"),
                    new Case("loom-edit-shift", "loom", 1, "edit"),
                    new Case("cartography-take", "cartography", 0, "watch"),
                    new Case("cartography-shift", "cartography", 1, "watch"),
                    new Case("cartography-cancel", "cartography", 0, "cancel"),
                    new Case("cartography-shift-cancel", "cartography", 1, "cancel"),
                    new Case("cartography-key", "cartography", 2, "watch"),
                    new Case("cartography-key-cancel", "cartography", 2, "cancel"));

    private final StationDrivePlugin plugin;
    private boolean armed;
    private Case running;
    private String prepared = "none";
    private String clicked = "none";
    private int windows;
    private ItemStack filledMap;

    ResultCases(StationDrivePlugin plugin) {
        this.plugin = plugin;
    }

    void arm() {
        armed = true;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!armed || !event.getPlayer().getName().equals("ErisBot")) {
            return;
        }
        armed = false;
        windows = 0;
        Player player = event.getPlayer();
        plugin.later(
                20,
                () -> {
                    player.setGameMode(GameMode.SURVIVAL);
                    StationDrivePlugin.clean(player);
                    run(player, 0);
                });
    }

    /**
     * The cartography table takes only a map with saved data, which the game makes when a player
     * uses an empty map. Drawn before the first cartography case, then the case runs.
     */
    private void drawMap(Player player, int index) {
        player.getInventory().setHeldItemSlot(0);
        player.getInventory().setItem(0, new ItemStack(Material.MAP));
        Location at = player.getLocation();
        player.sendMessage(
                "wg: bucket "
                        + at.getBlockX()
                        + " "
                        + (at.getBlockY() - 1)
                        + " "
                        + at.getBlockZ()
                        + " 1 main 0 90");
        plugin.later(
                20,
                () -> {
                    ItemStack drawn = player.getInventory().getItem(0);
                    plugin.say("map drawn " + StationDrivePlugin.text(drawn));
                    filledMap = drawn == null ? new ItemStack(Material.MAP) : drawn.clone();
                    StationDrivePlugin.clean(player);
                    run(player, index);
                });
    }

    private void run(Player player, int index) {
        if (index == CASES.size()) {
            player.sendMessage("wg: results done");
            return;
        }
        Case next = CASES.get(index);
        if (next.station().equals("cartography") && filledMap == null) {
            drawMap(player, index);
            return;
        }
        running = next;
        prepared = "none";
        clicked = "none";
        player.setLevel(30);
        InventoryView view =
                switch (next.station()) {
                    case "anvil" -> player.openAnvil(null, true);
                    case "grindstone" -> player.openGrindstone(null, true);
                    case "smithing" -> player.openSmithingTable(null, true);
                    case "cartography" -> player.openCartographyTable(null, true);
                    default -> player.openLoom(null, true);
                };
        int window = ++windows;
        Inventory top = view.getTopInventory();
        List<ItemStack> inputs = inputs(next.station());
        for (int slot = 0; slot < inputs.size(); slot++) {
            top.setItem(slot, inputs.get(slot));
        }
        int result = next.station().equals("smithing") || next.station().equals("loom") ? 3 : 2;
        plugin.later(
                10,
                () -> {
                    plugin.say(
                            "result " + next.name() + " shown " + StationDrivePlugin.contents(top));
                    player.sendMessage(
                            "wg: clickslot " + window + " " + result + " " + next.click());
                });
        plugin.later(
                30,
                () -> {
                    plugin.say("result " + next.name() + " prepare " + prepared);
                    plugin.say("result " + next.name() + " click " + clicked);
                    plugin.say(
                            "result "
                                    + next.name()
                                    + " after "
                                    + StationDrivePlugin.contents(top)
                                    + " cursor="
                                    + StationDrivePlugin.text(player.getItemOnCursor())
                                    + " level="
                                    + player.getLevel()
                                    + " "
                                    + StationDrivePlugin.holdings(player));
                    running = null;
                    player.setItemOnCursor(null);
                    top.clear();
                    player.closeInventory();
                    plugin.later(
                            5,
                            () -> {
                                StationDrivePlugin.clean(player);
                                run(player, index + 1);
                            });
                });
    }

    private List<ItemStack> inputs(String station) {
        return switch (station) {
            case "anvil" ->
                    List.of(
                            damaged(Material.IRON_SWORD, 200),
                            new ItemStack(Material.IRON_INGOT, 6));
            case "grindstone" -> {
                ItemStack sword = damaged(Material.IRON_SWORD, 100);
                sword.addUnsafeEnchantment(Enchantment.VANISHING_CURSE, 1);
                sword.addUnsafeEnchantment(Enchantment.SHARPNESS, 3);
                yield List.of(sword);
            }
            case "cartography" -> List.of(filledMap.clone(), new ItemStack(Material.MAP, 3));
            case "smithing" ->
                    List.of(
                            new ItemStack(Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE, 3),
                            new ItemStack(Material.DIAMOND_SWORD),
                            new ItemStack(Material.NETHERITE_INGOT, 2));
            default ->
                    List.of(
                            new ItemStack(Material.WHITE_BANNER, 3),
                            new ItemStack(Material.RED_DYE, 4),
                            new ItemStack(Material.FLOWER_BANNER_PATTERN));
        };
    }

    private static ItemStack damaged(Material type, int damage) {
        ItemStack stack = new ItemStack(type);
        Damageable meta = (Damageable) stack.getItemMeta();
        meta.setDamage(damage);
        stack.setItemMeta(meta);
        return stack;
    }

    @EventHandler
    public void onPrepare(PrepareResultEvent event) {
        if (running == null) {
            return;
        }
        String kind =
                event instanceof PrepareAnvilEvent
                        ? "PrepareAnvilEvent"
                        : event instanceof PrepareSmithingEvent
                                ? "PrepareSmithingEvent"
                                : event instanceof PrepareGrindstoneEvent
                                        ? "PrepareGrindstoneEvent"
                                        : "PrepareResultEvent";
        ItemStack offered = event.getResult();
        boolean some = offered != null && !offered.getType().isAir();
        if (some && running.listener().equals("edit")) {
            event.setResult(new ItemStack(Material.EMERALD, 2));
        } else if (running.listener().equals("refuse")) {
            event.setResult(null);
        }
        if (!some && running.listener().equals("refuse") && !prepared.equals("none")) {
            return; // Paper asks twice at the smithing table, the second time with nothing
        }
        String cost = "";
        if (event.getView() instanceof AnvilView anvil) {
            if (some && running.listener().equals("edit")) {
                anvil.setRepairCost(5);
                anvil.setRepairItemCountCost(1);
            }
            // Without a result Paper's cost is -1 and the game's 0.
            cost =
                    some
                            ? " cost="
                                    + anvil.getRepairCost()
                                    + " items="
                                    + anvil.getRepairItemCountCost()
                            : "";
        }
        prepared =
                kind
                        + " offered="
                        + StationDrivePlugin.text(offered)
                        + " answered="
                        + StationDrivePlugin.text(event.getResult())
                        + cost;
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (running == null) {
            return;
        }
        clicked =
                event.getEventName()
                        + " slot="
                        + event.getRawSlot()
                        + " slotType="
                        + event.getSlotType()
                        + " click="
                        + event.getClick();
        if (running.listener().equals("cancel")) {
            event.setCancelled(true);
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.stationdrive;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.enchantments.EnchantmentOffer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.enchantment.PrepareItemEnchantEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.view.EnchantmentView;

/**
 * Fixture (ADR-070 track E): the two events of the enchanting table. A table with bookshelves and a
 * fixed seed, an item and lapis put in by the plugin, and the joined client presses a button on a
 * cue. Each case prints the offers, what the enchant event said and what is left.
 */
final class EnchantCases implements Listener {

    private record Case(String name, Material item, int amount, int button, String listener) {}

    private static final List<Case> CASES =
            List.of(
                    new Case("watch", Material.DIAMOND_SWORD, 1, 2, "watch"),
                    new Case("book", Material.BOOK, 1, 2, "watch"),
                    new Case("offer-edit", Material.DIAMOND_PICKAXE, 1, 0, "offer-edit"),
                    new Case("offer-cancel", Material.DIAMOND_SWORD, 1, 2, "offer-cancel"),
                    new Case("cancel", Material.DIAMOND_SWORD, 1, 1, "cancel"),
                    new Case("costly", Material.DIAMOND_SWORD, 1, 2, "costly"),
                    new Case("cheap", Material.DIAMOND_SWORD, 1, 2, "cheap"),
                    new Case("empty", Material.DIAMOND_SWORD, 1, 2, "empty"),
                    new Case("edit", Material.DIAMOND_SWORD, 1, 2, "edit"),
                    new Case("book-edit", Material.BOOK, 1, 1, "edit"),
                    new Case("item-edit", Material.DIAMOND_SWORD, 1, 2, "item-edit"),
                    new Case("book-stack", Material.BOOK, 4, 2, "watch"),
                    new Case("closed", Material.DIAMOND_SWORD, 1, 2, "close"));

    private final StationDrivePlugin plugin;
    private boolean armed;
    private Case running;
    private String prepared = "none";
    private String enchanted = "none";
    private int windows;

    EnchantCases(StationDrivePlugin plugin) {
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
                    Location table = build(player);
                    plugin.later(
                            5,
                            () -> {
                                // What the cleared grass dropped is not part of any case.
                                StationDrivePlugin.clean(player);
                                run(player, table, 0);
                            });
                });
    }

    /** A table three blocks away, with a ring of bookshelves around it. */
    private static Location build(Player player) {
        Location table = player.getLocation().getBlock().getLocation().add(3, 0, 0);
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                boolean ring = Math.abs(x) == 2 || Math.abs(z) == 2;
                table.clone().add(x, -1, z).getBlock().setType(Material.STONE);
                table.clone().add(x, 1, z).getBlock().setType(Material.AIR);
                table.clone()
                        .add(x, 0, z)
                        .getBlock()
                        .setType(ring ? Material.BOOKSHELF : Material.AIR);
            }
        }
        table.getBlock().setType(Material.ENCHANTING_TABLE);
        return table;
    }

    private void run(Player player, Location table, int index) {
        if (index == CASES.size()) {
            player.sendMessage("wg: enchants done");
            return;
        }
        Case next = CASES.get(index);
        running = next;
        prepared = "none";
        enchanted = "none";
        player.setLevel(40);
        // Paper's openEnchanting is not there, so the client uses the block.
        player.sendMessage(
                "wg: use "
                        + table.getBlockX()
                        + " "
                        + table.getBlockY()
                        + " "
                        + table.getBlockZ()
                        + " 1");
        plugin.later(10, () -> opened(player, table, index));
    }

    private void opened(Player player, Location table, int index) {
        Case next = running;
        if (!(player.getOpenInventory() instanceof EnchantmentView view)) {
            plugin.say("enchant " + next.name() + " no window");
            return;
        }
        int window = ++windows;
        Inventory top = view.getTopInventory();
        view.setEnchantmentSeed(4242 + index);
        top.setItem(1, new ItemStack(Material.LAPIS_LAZULI, 10));
        top.setItem(0, new ItemStack(next.item(), next.amount()));
        plugin.later(
                10,
                () -> {
                    plugin.say("enchant " + next.name() + " offers " + offers(view.getOffers()));
                    player.sendMessage("wg: button " + window + " " + next.button());
                });
        plugin.later(
                30,
                () -> {
                    plugin.say("enchant " + next.name() + " prepare " + prepared);
                    plugin.say("enchant " + next.name() + " event " + enchanted);
                    boolean open = player.getOpenInventory().getTopInventory().equals(top);
                    plugin.say(
                            "enchant "
                                    + next.name()
                                    + " after "
                                    + (open
                                            ? "item="
                                                    + describe(top.getItem(0))
                                                    + " lapis="
                                                    + StationDrivePlugin.text(top.getItem(1))
                                            : "closed")
                                    // Paper takes the levels of an enchant whose window was
                                    // closed, Eris refuses it (ADR-070), so not printed there.
                                    + (next.listener().equals("close")
                                            ? ""
                                            : " level=" + player.getLevel())
                                    + " "
                                    + StationDrivePlugin.holdings(player));
                    running = null;
                    if (open) {
                        top.clear();
                    }
                    player.closeInventory();
                    plugin.later(
                            5,
                            () -> {
                                StationDrivePlugin.clean(player);
                                run(player, table, index + 1);
                            });
                });
    }

    private static String offers(EnchantmentOffer[] offers) {
        List<String> all = new ArrayList<>();
        for (EnchantmentOffer offer : offers) {
            all.add(
                    offer == null
                            ? "-"
                            : offer.getEnchantment().getKey().getKey()
                                    + ":"
                                    + offer.getEnchantmentLevel()
                                    + ":"
                                    + offer.getCost());
        }
        return all.toString();
    }

    private static String enchants(Map<Enchantment, Integer> enchants) {
        Map<String, Integer> all = new TreeMap<>();
        enchants.forEach((enchantment, level) -> all.put(enchantment.getKey().getKey(), level));
        return all.toString();
    }

    @SuppressWarnings("deprecation") // the legacy name is what Paper and Eris both have
    private static String describe(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return "-";
        }
        Map<Enchantment, Integer> enchants =
                item.getItemMeta() instanceof EnchantmentStorageMeta stored
                        ? stored.getStoredEnchants()
                        : item.getEnchantments();
        String name =
                item.getItemMeta().hasDisplayName()
                        ? " name=" + item.getItemMeta().getDisplayName()
                        : "";
        return StationDrivePlugin.text(item) + enchants(enchants) + name;
    }

    @EventHandler
    public void onPrepare(PrepareItemEnchantEvent event) {
        // Paper also fires for an item that cannot be enchanted, cancelled from the start.
        if (running == null || event.isCancelled()) {
            return;
        }
        String before = offers(event.getOffers());
        if (running.listener().equals("offer-edit")) {
            event.getOffers()[0] = new EnchantmentOffer(Enchantment.EFFICIENCY, 2, 7);
            event.getOffers()[1] = null;
        } else if (running.listener().equals("offer-cancel")) {
            event.setCancelled(true);
        }
        prepared =
                "item="
                        + StationDrivePlugin.text(event.getItem())
                        + " bonus="
                        + event.getEnchantmentBonus()
                        + " offered="
                        + before;
    }

    @EventHandler
    @SuppressWarnings("deprecation") // as above
    public void onEnchant(EnchantItemEvent event) {
        if (running == null) {
            return;
        }
        String said =
                "item="
                        + StationDrivePlugin.text(event.getItem())
                        + " button="
                        + event.whichButton()
                        + " cost="
                        + event.getExpLevelCost()
                        + " hint="
                        + (event.getEnchantmentHint() == null
                                ? "-"
                                : event.getEnchantmentHint().getKey().getKey())
                        + ":"
                        + event.getLevelHint()
                        + " add="
                        + enchants(event.getEnchantsToAdd());
        switch (running.listener()) {
            case "cancel" -> event.setCancelled(true);
            case "costly" -> event.setExpLevelCost(100);
            case "cheap" -> event.setExpLevelCost(1);
            case "empty" -> event.getEnchantsToAdd().clear();
            case "edit" -> {
                event.getEnchantsToAdd().clear();
                event.getEnchantsToAdd().put(Enchantment.UNBREAKING, 5);
            }
            case "close" -> event.getEnchanter().closeInventory();
            case "item-edit" -> {
                ItemMeta meta = event.getItem().getItemMeta();
                meta.setDisplayName("kept");
                event.getItem().setItemMeta(meta);
            }
            default -> {}
        }
        enchanted = said;
    }
}

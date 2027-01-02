// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.stationdrive;

import com.destroystokyo.paper.event.block.AnvilDamagedEvent;
import io.papermc.paper.event.player.PlayerChangeBeaconEffectEvent;
import io.papermc.paper.event.player.PlayerLoomPatternSelectEvent;
import io.papermc.paper.event.player.PlayerPurchaseEvent;
import io.papermc.paper.event.player.PlayerStonecutterRecipeSelectEvent;
import io.papermc.paper.event.player.PlayerTradeEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.block.Block;
import org.bukkit.block.banner.Pattern;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.WanderingTrader;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.inventory.StonecuttingRecipe;
import org.bukkit.inventory.meta.BannerMeta;
import org.bukkit.potion.PotionEffectType;

/**
 * Fixture (ADR-071 track I6): trades, the anvil's damage, the stonecutter, the loom and the beacon.
 * The joined client takes and presses on cues; each case prints what the event said and what the
 * window, the player and the block hold afterwards.
 */
@SuppressWarnings({"deprecation", "removal"}) // Registry.BANNER_PATTERN and getKey
final class TradeStationCases implements Listener {

    /** Ticks a cue gets: the client takes about half a second for each. */
    private static final int CUE = 30;

    /** Repairs an anvil case tries before the game's own roll must have damaged it. */
    private static final int REPAIRS = 80;

    private final StationDrivePlugin plugin;
    private final Deque<Runnable> cases = new ArrayDeque<>();
    private final List<String> events = new ArrayList<>();
    private String listener = "off";
    private boolean armed;
    private int windows;
    private Player player;
    private Block base;

    TradeStationCases(StationDrivePlugin plugin) {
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
        player = event.getPlayer();
        plugin.later(
                20,
                () -> {
                    player.setGameMode(GameMode.SURVIVAL);
                    StationDrivePlugin.clean(player);
                    base = player.getLocation().getBlock();
                    for (String name :
                            List.of(
                                    "click",
                                    "shift",
                                    "number",
                                    "offhand",
                                    "drop",
                                    "cancel-click",
                                    "cancel-shift",
                                    "cancel-number",
                                    "cancel-drop",
                                    "cancel-third",
                                    "unrewarded",
                                    "cheaper",
                                    "full",
                                    "edit-price",
                                    "edit-price-shift",
                                    "edit-uses",
                                    "edit-cancel",
                                    "edit-replace")) {
                        cases.add(() -> trade(name));
                    }
                    for (String name : List.of("watch", "cancel", "damaged", "broken")) {
                        cases.add(() -> anvil(name));
                    }
                    for (String name : List.of("watch", "cancel", "replace", "unoffered")) {
                        cases.add(() -> stonecutter(name));
                    }
                    for (String name : List.of("watch", "cancel", "replace")) {
                        cases.add(() -> loom(name));
                    }
                    for (String name : List.of("watch", "cancel", "change", "keep")) {
                        cases.add(() -> beacon(name));
                    }
                    next();
                });
    }

    private void next() {
        Runnable next = cases.poll();
        if (next == null) {
            player.sendMessage("wg: i6 done");
            return;
        }
        listener = "off";
        events.clear();
        player.closeInventory();
        StationDrivePlugin.clean(player);
        plugin.later(5, next);
    }

    private void cue(String cue) {
        player.sendMessage("wg: " + cue);
    }

    private void report(String name, String event, String after) {
        plugin.say("i6 " + name + " event " + event);
        plugin.say("i6 " + name + " after " + after);
    }

    // ---- Trades ----

    private void trade(String name) {
        for (Entity entity : player.getNearbyEntities(8, 8, 8)) {
            if (entity.getType() == EntityType.WANDERING_TRADER) {
                entity.remove();
            }
        }
        player.getInventory().setItem(9, new ItemStack(Material.EMERALD, 20));
        Bukkit.dispatchCommand(
                Bukkit.getConsoleSender(),
                "execute at ErisBot run summon minecraft:wandering_trader ~2 ~ ~"
                        + " {NoAI:1b,NoGravity:1b,Invulnerable:1b,Offers:{Recipes:["
                        + "{buy:{id:\"minecraft:emerald\",count:3},"
                        + "sell:{id:\"minecraft:bread\",count:6},maxUses:16,xp:1}]}}");
        plugin.later(
                10,
                () -> {
                    WanderingTrader trader =
                            player.getNearbyEntities(8, 8, 8).stream()
                                    .filter(WanderingTrader.class::isInstance)
                                    .map(WanderingTrader.class::cast)
                                    .findFirst()
                                    .orElseThrow();
                    cue("click " + trader.getEntityId());
                    plugin.later(CUE, () -> cue("trade 0"));
                    plugin.later(
                            2 * CUE,
                            () -> {
                                // After the payment moved, so that no slot stays free.
                                if (name.equals("full")) {
                                    fill(player);
                                }
                                listener = name;
                                cue("windowclick " + windows + " 2 " + take(name));
                            });
                    plugin.later(3 * CUE, () -> traded(name, trader));
                });
    }

    private static void fill(Player player) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack there = player.getInventory().getItem(slot);
            if (there == null || there.getType().isAir()) {
                player.getInventory().setItem(slot, new ItemStack(Material.DIRT, 64));
            }
        }
    }

    /** The click mode and button of a case. */
    private static String take(String name) {
        return switch (name) {
            case "shift",
                    "cancel-shift",
                    "cancel-third",
                    "unrewarded",
                    "cheaper",
                    "full",
                    "edit-price-shift" ->
                    "1 0";
            case "number", "cancel-number" -> "2 0";
            case "offhand" -> "2 40";
            case "drop", "cancel-drop" -> "4 0";
            default -> "0 0";
        };
    }

    private void traded(String name, WanderingTrader trader) {
        listener = "off";
        String window = "closed";
        if (player.getOpenInventory().getTopInventory().getSize() == 3) {
            window = StationDrivePlugin.contents(player.getOpenInventory().getTopInventory());
        }
        report(
                name,
                events.size() + " " + (events.isEmpty() ? "-" : events.get(0)),
                window
                        + " "
                        + StationDrivePlugin.holdings(player)
                        + " uses="
                        + trader.getRecipe(0).getUses()
                        + " max="
                        + trader.getRecipe(0).getMaxUses()
                        + " price="
                        + trader.getRecipe(0).getIngredients().get(0).getAmount()
                        + " xp="
                        + trader.getRecipe(0).getVillagerExperience());
        player.closeInventory();
        plugin.later(
                CUE,
                () -> {
                    plugin.say("i6 " + name + " returned " + StationDrivePlugin.holdings(player));
                    trader.remove();
                    next();
                });
    }

    @EventHandler
    public void onPurchase(PlayerPurchaseEvent event) {
        if (listener.equals("off")) {
            return;
        }
        MerchantRecipe trade = event.getTrade();
        events.add(
                event.getEventName()
                        + " villager="
                        + (event instanceof PlayerTradeEvent made
                                ? made.getVillager().getType().toString()
                                : "-")
                        + " reward="
                        + event.isRewardingExp()
                        + " uses="
                        + event.willIncreaseTradeUses()
                        + " result="
                        + StationDrivePlugin.text(trade.getResult())
                        + " first="
                        + StationDrivePlugin.text(trade.getIngredients().get(0))
                        + " used="
                        + trade.getUses()
                        + "/"
                        + trade.getMaxUses());
        switch (listener) {
            case "cancel-click", "cancel-shift", "cancel-number", "cancel-drop" ->
                    event.setCancelled(true);
            case "cancel-third" -> event.setCancelled(events.size() == 3);
            case "unrewarded" -> {
                event.setRewardExp(false);
                event.setIncreaseTradeUses(false);
            }
            case "cheaper" -> {
                MerchantRecipe cheaper = new MerchantRecipe(trade.getResult(), 16);
                cheaper.addIngredient(new ItemStack(Material.EMERALD, 1));
                event.setTrade(cheaper);
            }
            // The recipe of the event is the merchant's offer: changed in place it lasts.
            case "edit-price", "edit-price-shift" ->
                    trade.setIngredients(List.of(new ItemStack(Material.EMERALD, 1)));
            case "edit-uses" -> {
                trade.setUses(4);
                trade.setMaxUses(20);
                trade.setVillagerExperience(5);
            }
            case "edit-cancel" -> {
                trade.setUses(3);
                trade.setMaxUses(20);
                event.setCancelled(true);
            }
            case "edit-replace" -> {
                MerchantRecipe other = new MerchantRecipe(trade.getResult(), 16);
                other.addIngredient(new ItemStack(Material.EMERALD, 1));
                trade.setUses(3);
                event.setTrade(other);
            }
            default -> {}
        }
    }

    // ---- Anvil ----

    private void anvil(String name) {
        Block block = base.getRelative(2, 0, 0);
        block.setType(Material.ANVIL);
        cue("use " + block.getX() + " " + block.getY() + " " + block.getZ() + " 1");
        plugin.later(
                CUE,
                () -> {
                    listener = name;
                    repair(name, block, 0);
                });
    }

    /** Repairs until the game's own roll damaged the anvil. */
    private void repair(String name, Block block, int tries) {
        if (!events.isEmpty() || tries == REPAIRS) {
            listener = "off";
            report(
                    "anvil-" + name,
                    events.isEmpty() ? "none" : events.get(0),
                    "block=" + block.getType());
            block.setType(Material.AIR);
            next();
            return;
        }
        StationDrivePlugin.clean(player);
        player.setLevel(30);
        Inventory top = player.getOpenInventory().getTopInventory();
        ItemStack worn = new ItemStack(Material.IRON_PICKAXE);
        var meta = (org.bukkit.inventory.meta.Damageable) worn.getItemMeta();
        meta.setDamage(200);
        worn.setItemMeta(meta);
        top.setItem(0, worn.clone());
        top.setItem(1, worn.clone());
        plugin.later(3, () -> cue("windowclick " + windows + " 2 1 0"));
        plugin.later(12, () -> repair(name, block, tries + 1));
    }

    @EventHandler
    public void onAnvil(AnvilDamagedEvent event) {
        if (listener.equals("off")) {
            return;
        }
        events.add(
                "state="
                        + event.getDamageState()
                        + " breaking="
                        + event.isBreaking()
                        + " view="
                        + event.getView().getType()
                        + " "
                        + StationDrivePlugin.contents(event.getInventory()));
        switch (listener) {
            case "cancel" -> event.setCancelled(true);
            case "damaged" -> event.setDamageState(AnvilDamagedEvent.DamageState.DAMAGED);
            case "broken" -> event.setBreaking(true);
            default -> {}
        }
    }

    // ---- Stonecutter and loom ----

    private void stonecutter(String name) {
        station(
                "cutter-" + name,
                name,
                Material.STONECUTTER,
                List.of(new ItemStack(Material.STONE, 5)),
                top -> StationDrivePlugin.contents(top));
    }

    private void loom(String name) {
        station(
                "loom-" + name,
                name,
                Material.LOOM,
                List.of(
                        new ItemStack(Material.WHITE_BANNER, 2),
                        new ItemStack(Material.RED_DYE, 3)),
                top -> StationDrivePlugin.contents(top) + " patterns=" + patterns(top.getItem(3)));
    }

    private static String patterns(ItemStack banner) {
        if (banner == null || !(banner.getItemMeta() instanceof BannerMeta meta)) {
            return "-";
        }
        List<String> names = new ArrayList<>();
        for (Pattern pattern : meta.getPatterns()) {
            names.add(Registry.BANNER_PATTERN.getKeyOrThrow(pattern.getPattern()).getKey());
        }
        return names.toString();
    }

    private void station(
            String label,
            String name,
            Material type,
            List<ItemStack> inputs,
            java.util.function.Function<Inventory, String> describe) {
        Block block = base.getRelative(0, 0, 2);
        block.setType(type);
        cue("use " + block.getX() + " " + block.getY() + " " + block.getZ() + " 1");
        plugin.later(
                CUE,
                () -> {
                    Inventory top = player.getOpenInventory().getTopInventory();
                    for (int slot = 0; slot < inputs.size(); slot++) {
                        top.setItem(slot, inputs.get(slot));
                    }
                    listener = name;
                    plugin.later(5, () -> cue("button " + windows + " 0"));
                    plugin.later(
                            CUE,
                            () -> {
                                listener = "off";
                                report(label, events.size() + " " + events, describe.apply(top));
                                player.closeInventory();
                                block.setType(Material.AIR);
                                next();
                            });
                });
    }

    @EventHandler
    public void onCutter(PlayerStonecutterRecipeSelectEvent event) {
        if (listener.equals("off")) {
            return;
        }
        events.add(
                "recipe="
                        + event.getStonecuttingRecipe().getKey()
                        + " "
                        + StationDrivePlugin.contents(event.getStonecutterInventory()));
        switch (listener) {
            case "cancel" -> event.setCancelled(true);
            case "replace" ->
                    event.setStonecuttingRecipe(recipe("stone_stairs_from_stone_stonecutting"));
            case "unoffered" ->
                    event.setStonecuttingRecipe(
                            recipe("sandstone_slab_from_sandstone_stonecutting"));
            default -> {}
        }
    }

    private static StonecuttingRecipe recipe(String key) {
        return (StonecuttingRecipe) Bukkit.getRecipe(NamespacedKey.minecraft(key));
    }

    @EventHandler
    public void onLoom(PlayerLoomPatternSelectEvent event) {
        if (listener.equals("off")) {
            return;
        }
        events.add(
                "pattern="
                        + Registry.BANNER_PATTERN.getKeyOrThrow(event.getPatternType()).getKey()
                        + " "
                        + StationDrivePlugin.contents(event.getLoomInventory()));
        switch (listener) {
            case "cancel" -> event.setCancelled(true);
            case "replace" ->
                    event.setPatternType(
                            Registry.BANNER_PATTERN.get(NamespacedKey.minecraft("cross")));
            default -> {}
        }
    }

    // ---- Beacon ----

    private void beacon(String name) {
        Block block = base.getRelative(-2, 0, 0);
        block.setType(Material.BEACON);
        String at = block.getX() + " " + block.getY() + " " + block.getZ();
        cue("use " + at + " 1");
        plugin.later(
                CUE,
                () -> {
                    Inventory top = player.getOpenInventory().getTopInventory();
                    top.setItem(0, new ItemStack(Material.EMERALD));
                    listener = name;
                    // set_beacon: speed as the primary effect, no secondary.
                    plugin.later(5, () -> cue("packet 46 010000"));
                    plugin.later(
                            CUE,
                            () -> {
                                listener = "off";
                                report(
                                        "beacon-" + name,
                                        events.size() + " " + events,
                                        StationDrivePlugin.contents(top));
                                // The effect the block holds, said without its position,
                                // which differs from server to server.
                                for (String effect : List.of("speed", "haste")) {
                                    Bukkit.dispatchCommand(
                                            Bukkit.getConsoleSender(),
                                            "execute if data block "
                                                    + at
                                                    + " {primary_effect:\"minecraft:"
                                                    + effect
                                                    + "\"} run say i6 "
                                                    + name
                                                    + " effect "
                                                    + effect);
                                }
                                Bukkit.dispatchCommand(
                                        Bukkit.getConsoleSender(),
                                        "execute unless data block "
                                                + at
                                                + " primary_effect run say i6 "
                                                + name
                                                + " effect none");
                                player.closeInventory();
                                plugin.later(
                                        5,
                                        () -> {
                                            block.setType(Material.AIR);
                                            next();
                                        });
                            });
                });
    }

    @EventHandler
    public void onBeacon(PlayerChangeBeaconEffectEvent event) {
        if (listener.equals("off")) {
            return;
        }
        events.add(
                "primary="
                        + effect(event.getPrimary())
                        + " secondary="
                        + effect(event.getSecondary())
                        + " consume="
                        + event.willConsumeItem()
                        + " beacon="
                        + event.getBeacon().getType());
        switch (listener) {
            case "cancel" -> event.setCancelled(true);
            case "change" -> event.setPrimary(PotionEffectType.HASTE);
            case "keep" -> event.setConsumeItem(false);
            default -> {}
        }
    }

    @SuppressWarnings("deprecation")
    private static String effect(PotionEffectType type) {
        return type == null ? "-" : type.getKey().getKey();
    }

    @EventHandler
    public void onOpen(InventoryOpenEvent event) {
        if (event.getPlayer() == player) {
            windows++;
        }
    }
}

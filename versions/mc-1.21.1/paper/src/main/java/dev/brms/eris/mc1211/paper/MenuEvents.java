// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.event.inventory.PrepareResultEvent;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.EnchantOffers;
import dev.brms.eris.bridge.Enchanting;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.MenuResult;
import dev.brms.eris.bridge.OpenView;
import dev.brms.eris.bridge.TradeSelect;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.enchantments.EnchantmentOffer;
import org.bukkit.entity.Player;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.enchantment.PrepareItemEnchantEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.inventory.PrepareGrindstoneEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.event.inventory.TradeSelectEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.view.AnvilView;
import org.bukkit.inventory.view.EnchantmentView;
import org.bukkit.inventory.view.MerchantView;

/**
 * The Bukkit events behind the station result hook (ADR-070, track A): {@code PrepareAnvilEvent},
 * {@code PrepareSmithingEvent}, {@code PrepareGrindstoneEvent} and, for the stonecutter, loom and
 * cartography table, {@code PrepareResultEvent}. Also the two events of the enchanting table (track
 * E) and {@code TradeSelectEvent} (track T).
 */
final class MenuEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    MenuEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onPrepare(MenuResult hook) {
        // One handler list serves all of them, and crafting has an event of its own.
        if (hook.kind() == MenuResult.Kind.CRAFTING) {
            onPrepareCraft(hook);
            return;
        }
        if (!manager.hasListeners(PrepareResultEvent.class)) {
            return;
        }
        InventoryBridge station = hook.station();
        int slot = hook.resultSlot();
        ItemSnapshot was = station.get(slot);
        List<ItemSnapshot> inputs = inputs(station, slot);
        Player player = server.objects().player(hook.player());
        ErisInventoryView view =
                ErisInventoryView.of(
                        server,
                        player,
                        server.objects().inventory(station),
                        (ErisInventory) player.getInventory(),
                        false,
                        hook.view().legacyTitle());
        // A copy, as Paper's: what counts is what getResult() answers after the event.
        ItemStack shown = was.isEmpty() ? null : server.items().stack(was);
        PrepareResultEvent event =
                switch (hook.kind()) {
                    case ANVIL -> new PrepareAnvilEvent((AnvilView) view, shown);
                    case SMITHING -> new PrepareSmithingEvent(view, shown);
                    case GRINDSTONE -> new PrepareGrindstoneEvent(view, shown);
                    default -> new PrepareResultEvent(view, shown);
                };
        manager.callEvent(event);
        ItemSnapshot decided = server.items().snapshotOf(event.getResult());
        if (!same(decided, was)) {
            station.set(slot, decided);
        } else if (!same(station.get(slot), was) && inputs.equals(inputs(station, slot))) {
            // Paper writes the event's result over whatever the slot was given directly. With
            // changed inputs the slot holds what the game computed for them, which stays.
            station.set(slot, was);
        }
    }

    /**
     * The result is in slot 0 already and a plugin changes it there, through the inventory: the
     * event carries no result of its own.
     */
    private void onPrepareCraft(MenuResult hook) {
        if (!manager.hasListeners(PrepareItemCraftEvent.class)) {
            return;
        }
        Player player = server.objects().player(hook.player());
        InventoryView view =
                hook.view().top().isEmpty()
                        ? server.objects().ownView(player, hook.player())
                        : view(player, hook.view());
        manager.callEvent(
                new PrepareItemCraftEvent(
                        (CraftingInventory) view.getTopInventory(), view, hook.repair()));
    }

    void onOffers(EnchantOffers hook) {
        if (!manager.hasListeners(PrepareItemEnchantEvent.class)) {
            return;
        }
        Block block = block(hook.table());
        if (block == null) {
            return;
        }
        Player player = server.objects().player(hook.player());
        EnchantmentView view = (EnchantmentView) view(player, hook.view());
        EnchantmentOffer[] offers = new EnchantmentOffer[hook.offers().size()];
        for (int i = 0; i < offers.length; i++) {
            EnchantOffers.Offer offer = hook.offers().get(i);
            Enchantment enchantment =
                    offer == null ? null : server.enchantment(offer.enchantmentKey());
            if (enchantment != null) {
                offers[i] = new EnchantmentOffer(enchantment, offer.level(), offer.cost());
            }
        }
        PrepareItemEnchantEvent event =
                new PrepareItemEnchantEvent(
                        player,
                        view,
                        block,
                        server.objects().mirror(hook.item()),
                        offers,
                        hook.bookshelves());
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
        EnchantmentOffer[] decided = event.getOffers();
        for (int i = 0; i < decided.length; i++) {
            EnchantmentOffer offer = decided[i];
            EnchantOffers.Offer was = hook.offers().get(i);
            // A place the API could not show, and that no plugin filled, keeps the game's offer.
            if (offer == null && was != null && server.enchantment(was.enchantmentKey()) == null) {
                continue;
            }
            hook.offers()
                    .set(
                            i,
                            offer == null || offer.getEnchantment() == null
                                    ? null
                                    : new EnchantOffers.Offer(
                                            offer.getEnchantment().getKey().toString(),
                                            offer.getEnchantmentLevel(),
                                            offer.getCost()));
        }
    }

    void onEnchant(Enchanting hook) {
        if (!manager.hasListeners(EnchantItemEvent.class)) {
            return;
        }
        Block block = block(hook.table());
        if (block == null) {
            return;
        }
        Player player = server.objects().player(hook.player());
        Map<Enchantment, Integer> enchantments = new LinkedHashMap<>();
        hook.enchantments()
                .forEach((key, level) -> {
                    Enchantment enchantment = server.enchantment(key);
                    if (enchantment != null) {
                        enchantments.put(enchantment, level);
                    }
                });
        EnchantItemEvent event =
                new EnchantItemEvent(
                        player,
                        view(player, hook.view()),
                        block,
                        server.objects().mirror(hook.item()),
                        hook.levelCost(),
                        enchantments,
                        hook.hintKey().map(server::enchantment).orElse(null),
                        hook.hintLevel(),
                        hook.button());
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
        hook.levelCost(event.getExpLevelCost());
        // The event holds a copy of the map; an untouched one leaves the game's list alone.
        if (!event.getEnchantsToAdd().equals(enchantments)) {
            // What the API could not show is not the plugin's to remove.
            hook.enchantments().keySet().removeIf(key -> server.enchantment(key) != null);
            event.getEnchantsToAdd()
                    .forEach((enchantment, level) ->
                            hook.enchantments().put(enchantment.getKey().toString(), level));
        }
    }

    void onTradeSelect(TradeSelect hook) {
        if (!manager.hasListeners(TradeSelectEvent.class)) {
            return;
        }
        Player player = server.objects().player(hook.player());
        TradeSelectEvent event =
                new TradeSelectEvent((MerchantView) view(player, hook.view()), hook.index());
        event.setCancelled(hook.cancelled());
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
    }

    private ErisInventoryView view(Player player, OpenView view) {
        return ErisInventoryView.of(
                server,
                player,
                server.objects().inventory(view.top().orElseThrow()),
                (ErisInventory) player.getInventory(),
                false,
                view.legacyTitle());
    }

    private Block block(BlockRef at) {
        ErisWorld world = server.objects().worldByKey(at.worldKey());
        return world == null ? null : world.getBlockAt(at.pos().x(), at.pos().y(), at.pos().z());
    }

    private static List<ItemSnapshot> inputs(InventoryBridge station, int resultSlot) {
        List<ItemSnapshot> inputs = new ArrayList<>(resultSlot);
        for (int i = 0; i < resultSlot; i++) {
            inputs.add(station.get(i));
        }
        return inputs;
    }

    private static boolean same(ItemSnapshot one, ItemSnapshot other) {
        return one.isEmpty() ? other.isEmpty() : one.equals(other);
    }
}

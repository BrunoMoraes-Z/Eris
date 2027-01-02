// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.event.block.AnvilDamagedEvent;
import dev.brms.eris.bridge.AnvilDamage;
import dev.brms.eris.bridge.BeaconChoice;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.MerchantPurchase;
import dev.brms.eris.bridge.MerchantTrade;
import dev.brms.eris.bridge.OpenView;
import dev.brms.eris.bridge.RecipePick;
import io.papermc.paper.event.player.PlayerChangeBeaconEffectEvent;
import io.papermc.paper.event.player.PlayerLoomPatternSelectEvent;
import io.papermc.paper.event.player.PlayerPurchaseEvent;
import io.papermc.paper.event.player.PlayerStonecutterRecipeSelectEvent;
import io.papermc.paper.event.player.PlayerTradeEvent;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.banner.PatternType;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.LoomInventory;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.StonecutterInventory;
import org.bukkit.inventory.StonecuttingRecipe;
import org.bukkit.potion.PotionEffectType;

/**
 * The events of trades and stations (ADR-071 track I6): {@code PlayerPurchaseEvent} and {@code
 * PlayerTradeEvent}, {@code AnvilDamagedEvent}, {@code PlayerStonecutterRecipeSelectEvent}, {@code
 * PlayerLoomPatternSelectEvent} and {@code PlayerChangeBeaconEffectEvent}. Each handler checks for
 * a listener before it builds anything.
 */
final class StationEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    StationEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    /**
     * A villager or wandering trader raises the trade event, any other merchant the purchase event.
     * The two share a handler list.
     */
    void onTrade(MerchantPurchase hook) {
        if (!manager.hasListeners(PlayerPurchaseEvent.class)) {
            return;
        }
        Player player = server.objects().player(hook.player());
        MerchantRecipe recipe = Traders.recipe(server, hook.trade());
        MerchantTrade before = trade(recipe);
        var trader = hook.merchant().map(server.objects()::entity).orElse(null);
        PlayerPurchaseEvent event =
                trader instanceof org.bukkit.entity.AbstractVillager villager
                        ? new PlayerTradeEvent(
                                player, villager, recipe, hook.rewardExperience(), hook.countUse())
                        : new PlayerPurchaseEvent(
                                player, recipe, hook.rewardExperience(), hook.countUse());
        event.setCancelled(hook.cancelled());
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
        hook.rewardExperience(event.isRewardingExp());
        hook.countUse(event.willIncreaseTradeUses());
        // As on Paper the recipe given is the merchant's offer: another object replaces the trade
        // of this purchase, a change of the one given edits the offer. A plugin may do both. The
        // merchant's own recipe read anew and unchanged is the offer too.
        MerchantRecipe taken = event.getTrade();
        if (taken != recipe
                && !(taken instanceof Traders.OwnRecipe && trade(taken).equals(before))) {
            hook.trade(trade(taken));
        }
        MerchantTrade edited = trade(recipe);
        if (!edited.equals(before)) {
            hook.editOffer(edited);
        }
    }

    private MerchantTrade trade(MerchantRecipe recipe) {
        ErisItems items = server.items();
        List<ItemSnapshot> ingredients = new ArrayList<>();
        for (ItemStack ingredient : recipe.getIngredients()) {
            ingredients.add(items.snapshotOf(ingredient));
        }
        return new MerchantTrade(
                items.snapshotOf(recipe.getResult()),
                ingredients,
                recipe.getUses(),
                recipe.getMaxUses(),
                recipe.hasExperienceReward(),
                recipe.getVillagerExperience(),
                recipe.getPriceMultiplier(),
                recipe.getDemand(),
                recipe.getSpecialPrice());
    }

    void onAnvilDamage(AnvilDamage hook) {
        if (!manager.hasListeners(AnvilDamagedEvent.class)) {
            return;
        }
        Material becomes =
                switch (hook.state()) {
                    case FULL -> Material.ANVIL;
                    case CHIPPED -> Material.CHIPPED_ANVIL;
                    case DAMAGED -> Material.DAMAGED_ANVIL;
                    case BROKEN -> null;
                };
        AnvilDamagedEvent event =
                new AnvilDamagedEvent(
                        view(server.objects().player(hook.player()), hook.view()),
                        becomes == null ? null : server.createBlockData(becomes));
        event.setCancelled(hook.cancelled());
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
        hook.state(AnvilDamage.State.valueOf(event.getDamageState().name()));
    }

    void onPick(RecipePick hook) {
        if (hook.kind() == RecipePick.Kind.STONECUTTER) {
            onStonecutter(hook);
        } else {
            onLoom(hook);
        }
    }

    private void onStonecutter(RecipePick hook) {
        if (!manager.hasListeners(PlayerStonecutterRecipeSelectEvent.class)) {
            return;
        }
        Player player = server.objects().player(hook.player());
        var inventory = view(player, hook.view()).getTopInventory();
        if (!(inventory instanceof StonecutterInventory station)) {
            return;
        }
        StonecuttingRecipe recipe = stonecutting(hook.key(), station.getItem(0));
        if (recipe == null) {
            return;
        }
        PlayerStonecutterRecipeSelectEvent event =
                new PlayerStonecutterRecipeSelectEvent(player, station, recipe);
        event.setCancelled(hook.cancelled());
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
        hook.key(event.getStonecuttingRecipe().getKey().toString());
    }

    /**
     * The recipe of that key. A mod's recipe type that the API has no class for is shown as a
     * stonecutting recipe with its key, its result and the input in the window; null where even
     * that cannot be built.
     */
    private StonecuttingRecipe stonecutting(String key, ItemStack input) {
        NamespacedKey parsed = NamespacedKey.fromString(key);
        if (parsed == null) {
            return null;
        }
        org.bukkit.inventory.Recipe known = server.getRecipe(parsed);
        if (known instanceof StonecuttingRecipe stonecutting) {
            return stonecutting;
        }
        if (known == null || known.getResult().getType().isAir() || input == null) {
            return null;
        }
        return new StonecuttingRecipe(
                parsed, known.getResult(), new RecipeChoice.ExactChoice(input));
    }

    @SuppressWarnings({"deprecation", "removal"}) // PatternType#getKey
    private void onLoom(RecipePick hook) {
        if (!manager.hasListeners(PlayerLoomPatternSelectEvent.class)) {
            return;
        }
        Player player = server.objects().player(hook.player());
        var inventory = view(player, hook.view()).getTopInventory();
        NamespacedKey parsed = NamespacedKey.fromString(hook.key());
        PatternType pattern =
                parsed == null
                        ? null
                        : RegistryAccess.registryAccess()
                                .getRegistry(RegistryKey.BANNER_PATTERN)
                                .get(parsed);
        if (!(inventory instanceof LoomInventory loom) || pattern == null) {
            return;
        }
        PlayerLoomPatternSelectEvent event =
                new PlayerLoomPatternSelectEvent(player, loom, pattern);
        event.setCancelled(hook.cancelled());
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
        if (event.getPatternType() != pattern) {
            hook.key(event.getPatternType().getKey().toString());
        }
    }

    void onBeacon(BeaconChoice hook) {
        if (!manager.hasListeners(PlayerChangeBeaconEffectEvent.class)) {
            return;
        }
        BlockRef at = hook.block();
        ErisWorld world = server.objects().worldByKey(at.worldKey());
        if (world == null) {
            return;
        }
        PotionEffectType primary = effect(hook.primary());
        PotionEffectType secondary = effect(hook.secondary());
        // An effect the API has no type for cannot be shown.
        if (primary == null && hook.primary().isPresent()
                || secondary == null && hook.secondary().isPresent()) {
            return;
        }
        PlayerChangeBeaconEffectEvent event =
                new PlayerChangeBeaconEffectEvent(
                        server.objects().player(hook.player()),
                        primary,
                        secondary,
                        world.getBlockAt(at.pos().x(), at.pos().y(), at.pos().z()));
        event.setConsumeItem(hook.consume());
        event.setCancelled(hook.cancelled());
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
        hook.consume(event.willConsumeItem());
        if (event.getPrimary() != primary) {
            hook.primary(key(event.getPrimary()));
        }
        if (event.getSecondary() != secondary) {
            hook.secondary(key(event.getSecondary()));
        }
    }

    private static PotionEffectType effect(Optional<String> key) {
        NamespacedKey parsed = key.map(NamespacedKey::fromString).orElse(null);
        return parsed == null ? null : org.bukkit.Registry.EFFECT.get(parsed);
    }

    @SuppressWarnings({"deprecation", "removal"}) // PotionEffectType#getKey
    private static Optional<String> key(PotionEffectType effect) {
        return Optional.ofNullable(effect).map(type -> type.getKey().toString());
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
}

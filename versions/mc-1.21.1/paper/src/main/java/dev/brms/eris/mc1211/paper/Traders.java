// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.MerchantBridge;
import dev.brms.eris.bridge.MerchantTrade;
import dev.brms.eris.bridge.PlayerBridge;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import org.bukkit.inventory.MerchantRecipe;

/**
 * The merchant side of the open trading windows (ADR-070, ADR-071 W1). The recipes are copies: a
 * change to one does not reach the game, which on Paper it does. Server thread.
 */
final class Traders {

    /** A player's open window onto a merchant. */
    record Window(PlayerBridge player, InventoryBridge top, MerchantBridge merchant) {}

    private Traders() {}

    /** The window somebody has open with this entity, or null. */
    static Window window(ErisServer server, UUID trader) {
        return find(
                server,
                window ->
                        window.merchant()
                                .entity()
                                .map(entity -> entity.uuid().equals(trader))
                                .orElse(false));
    }

    /** The first open trading window that matches, or null. */
    static Window find(ErisServer server, Predicate<Window> wanted) {
        for (PlayerBridge player : server.bridge().onlinePlayers()) {
            var top = player.openView().top().orElse(null);
            var merchant = top == null ? null : top.merchant().orElse(null);
            if (merchant != null) {
                Window window = new Window(player, top, merchant);
                if (wanted.test(window)) {
                    return window;
                }
            }
        }
        return null;
    }

    static List<MerchantRecipe> recipes(ErisServer server, MerchantBridge merchant) {
        List<MerchantRecipe> recipes = new ArrayList<>();
        for (MerchantTrade trade : merchant.trades()) {
            recipes.add(recipe(server, trade));
        }
        return Collections.unmodifiableList(recipes);
    }

    /**
     * A copy of one of the merchant's recipes. On Paper it is the offer's own object, so a handler
     * that gives it to {@code setTrade} unchanged replaces nothing (ADR-071 G5); the type alone
     * tells that from a recipe the plugin built.
     */
    static final class OwnRecipe extends MerchantRecipe {
        private OwnRecipe(
                org.bukkit.inventory.ItemStack result,
                int uses,
                int maxUses,
                boolean experienceReward,
                int villagerExperience,
                float priceMultiplier,
                int demand,
                int specialPrice) {
            super(
                    result,
                    uses,
                    maxUses,
                    experienceReward,
                    villagerExperience,
                    priceMultiplier,
                    demand,
                    specialPrice);
        }
    }

    static MerchantRecipe recipe(ErisServer server, MerchantTrade trade) {
        ErisItems items = server.items();
        MerchantRecipe recipe =
                new OwnRecipe(
                        items.stack(trade.result()),
                        trade.uses(),
                        trade.maxUses(),
                        trade.experienceReward(),
                        trade.villagerExperience(),
                        trade.priceMultiplier(),
                        trade.demand(),
                        trade.specialPrice());
        for (ItemSnapshot ingredient : trade.ingredients()) {
            recipe.addIngredient(items.stack(ingredient));
        }
        return recipe;
    }
}

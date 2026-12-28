// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.base.Preconditions;
import dev.brms.eris.bridge.EnchantOffers;
import dev.brms.eris.bridge.EnchantState;
import java.util.Arrays;
import java.util.List;
import org.bukkit.enchantments.EnchantmentOffer;
import org.bukkit.entity.HumanEntity;
import org.bukkit.inventory.EnchantingInventory;
import org.bukkit.inventory.view.EnchantmentView;

/** What a player has open at this station (ADR-070). */
final class ErisEnchantmentView extends ErisInventoryView implements EnchantmentView {

    ErisEnchantmentView(
            ErisServer server,
            HumanEntity player,
            ErisInventory top,
            ErisInventory bottom,
            String title) {
        super(server, player, top, bottom, false, title);
    }

    @Override
    public EnchantingInventory getTopInventory() {
        return (EnchantingInventory) super.getTopInventory();
    }

    private EnchantState state() {
        return ((ErisInventory) super.getTopInventory()).bridge().enchanting().orElseThrow();
    }

    @Override
    public int getEnchantmentSeed() {
        return state().seed();
    }

    @Override
    public void setEnchantmentSeed(int seed) {
        state().seed(seed);
    }

    @Override
    public EnchantmentOffer[] getOffers() {
        ErisServer server = ((ErisInventory) super.getTopInventory()).erisServer();
        List<EnchantOffers.Offer> offers = state().offers();
        EnchantmentOffer[] result = new EnchantmentOffer[offers.size()];
        for (int i = 0; i < result.length; i++) {
            EnchantOffers.Offer offer = offers.get(i);
            if (offer != null) {
                result[i] =
                        new EnchantmentOffer(
                                server.enchantment(offer.enchantmentKey()),
                                offer.level(),
                                offer.cost());
            }
        }
        return result;
    }

    @Override
    public void setOffers(EnchantmentOffer[] offers) {
        Preconditions.checkArgument(offers.length == 3, "There must be 3 offers given");
        EnchantOffers.Offer[] made = new EnchantOffers.Offer[offers.length];
        for (int i = 0; i < made.length; i++) {
            if (offers[i] != null) {
                made[i] =
                        new EnchantOffers.Offer(
                                offers[i].getEnchantment().getKey().toString(),
                                offers[i].getEnchantmentLevel(),
                                offers[i].getCost());
            }
        }
        state().offers(Arrays.asList(made));
    }
}

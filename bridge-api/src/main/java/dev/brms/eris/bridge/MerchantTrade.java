// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Objects;

/** One trade of a merchant (ADR-070), a copy. */
public record MerchantTrade(
        ItemSnapshot result,
        List<ItemSnapshot> ingredients,
        int uses,
        int maxUses,
        boolean experienceReward,
        int villagerExperience,
        float priceMultiplier,
        int demand,
        int specialPrice) {

    public MerchantTrade {
        Objects.requireNonNull(result, "result");
        ingredients = List.copyOf(ingredients);
    }
}

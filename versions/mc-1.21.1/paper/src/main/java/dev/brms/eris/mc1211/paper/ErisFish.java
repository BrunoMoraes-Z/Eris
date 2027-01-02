// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedFish;

/**
 * The base of the fish wrappers: {@code PlayerBucketFishEvent} and protection plugins test for
 * {@code Fish}. Its reads answer, neutrally where the bridge carries nothing; writes without a
 * contract are not implemented (ADR-071 W1).
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisFish extends UnsupportedFish {

    public ErisFish(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }

    // What the bridge does not carry answers a neutral value: a read in a listener never throws.

    @Override
    public org.bukkit.inventory.ItemStack getBaseBucketItem() {
        return new org.bukkit.inventory.ItemStack(
                org.bukkit.Material.valueOf(getType().name() + "_BUCKET"));
    }

    @Override
    public org.bukkit.Sound getPickupSound() {
        return getType() == org.bukkit.entity.EntityType.TADPOLE
                ? org.bukkit.Sound.ITEM_BUCKET_FILL_TADPOLE
                : org.bukkit.Sound.ITEM_BUCKET_FILL_FISH;
    }

    @Override
    public boolean isFromBucket() {
        return false;
    }
}

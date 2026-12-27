// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedThrownPotion;
import java.util.Collection;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffect;

/**
 * A {@code ThrownPotion}, so that the {@code instanceof} checks of plugins hold on the projectile
 * events. What the interface adds beyond its item throws until the bridge carries it.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public final class ErisThrownPotion extends UnsupportedThrownPotion {

    private final ErisServer server;
    private final EntityBridge bridge;

    public ErisThrownPotion(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
        this.bridge = bridge;
    }

    @Override
    public ItemStack getItem() {
        return ErisThrownItems.of(server, bridge, "minecraft:potion");
    }

    /** A copy of the meta of the thrown stack. */
    @Override
    public PotionMeta getPotionMeta() {
        ItemStack item = getItem();
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof PotionMeta potion) {
            return potion;
        }
        // A mod's potion item the factory knows no meta for: the potion meta of its data.
        return new ErisPotionMeta(server, server.items().snapshotOf(item));
    }

    @Override
    public Collection<PotionEffect> getEffects() {
        return ((ErisPotionMeta) getPotionMeta()).allEffects();
    }
}

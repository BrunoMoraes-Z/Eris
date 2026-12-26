// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedThrownExpBottle;
import org.bukkit.inventory.ItemStack;

/**
 * A {@code ThrownExpBottle}, so that the {@code instanceof} checks of plugins hold on the projectile events. What the interface adds beyond its item
 * throws until the bridge carries it.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public final class ErisThrownExpBottle extends UnsupportedThrownExpBottle {

    private final ErisServer server;
    private final EntityBridge bridge;

    public ErisThrownExpBottle(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
        this.bridge = bridge;
    }

    @Override
    public ItemStack getItem() {
        return ErisThrownItems.of(server, bridge, "minecraft:experience_bottle");
    }
}

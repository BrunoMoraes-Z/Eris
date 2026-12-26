// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedEnderPearl;
import org.bukkit.inventory.ItemStack;

/**
 * A {@code EnderPearl}, so that the {@code instanceof} checks of plugins hold on the projectile events. What the interface adds beyond its item
 * throws until the bridge carries it.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public final class ErisEnderPearl extends UnsupportedEnderPearl {

    private final ErisServer server;
    private final EntityBridge bridge;

    public ErisEnderPearl(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
        this.bridge = bridge;
    }

    @Override
    public ItemStack getItem() {
        return ErisThrownItems.of(server, bridge, "minecraft:ender_pearl");
    }
}

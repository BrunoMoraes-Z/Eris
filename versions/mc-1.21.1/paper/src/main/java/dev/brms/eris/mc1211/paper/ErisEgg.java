// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.mc1211.paper.generated.UnsupportedEgg;
import org.bukkit.inventory.ItemStack;

/**
 * A thrown egg (ADR-062): {@link #getItem()} is a copy of the stack it stands for. A gone egg
 * answers a plain egg, where Paper still has the object; writing the stack is not supported.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "this-escape"})
public final class ErisEgg extends UnsupportedEgg {

    private final ErisServer server;
    private final EntityBridge bridge;

    public ErisEgg(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
        this.bridge = bridge;
    }

    @Override
    public ItemStack getItem() {
        AsyncGuard.catchOp(server, "egg item");
        var items = server.items();
        // Through the binding, as any other stack it hands out.
        return items.stack(
                items.bridge()
                        .thrownItem(bridge)
                        .orElse(ItemSnapshot.of("minecraft:egg", 1)));
    }
}

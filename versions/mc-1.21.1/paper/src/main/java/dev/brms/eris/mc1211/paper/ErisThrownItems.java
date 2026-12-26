// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import org.bukkit.inventory.ItemStack;

/** {@code getItem} of the thrown projectiles: a copy of the stack each stands for. */
final class ErisThrownItems {

    private ErisThrownItems() {}

    /** A gone entity answers one item of {@code fallback}, where Paper still has the object. */
    static ItemStack of(ErisServer server, EntityBridge entity, String fallback) {
        AsyncGuard.catchOp(server, "projectile item");
        var items = server.items();
        // Through the binding, as any other stack it hands out.
        return items.stack(
                items.bridge().thrownItem(entity).orElse(ItemSnapshot.of(fallback, 1)));
    }
}

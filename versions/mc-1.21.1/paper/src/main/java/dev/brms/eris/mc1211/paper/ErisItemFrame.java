// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.mc1211.paper.generated.UnsupportedItemFrame;
import org.bukkit.inventory.ItemStack;

/**
 * An item frame (ADR-039). {@link #getItem()} is a copy of the stack it holds, air when empty
 * (ADR-020); writing the item is not supported.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "this-escape"})
public class ErisItemFrame extends UnsupportedItemFrame {

    private final ErisServer server;
    private final EntityBridge bridge;

    public ErisItemFrame(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
        this.bridge = bridge;
    }

    @Override
    public ItemStack getItem() {
        var items = server.items();
        return items.stack(
                items.bridge()
                        .entityItem(bridge)
                        .orElse(ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0)));
    }
}

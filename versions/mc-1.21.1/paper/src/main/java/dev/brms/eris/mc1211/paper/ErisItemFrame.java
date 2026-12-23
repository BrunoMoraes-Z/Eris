// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.mc1211.paper.generated.UnsupportedItemFrame;
import org.bukkit.inventory.ItemStack;

/**
 * An item frame (ADR-039).
 *
 * <p>Known difference from Paper: {@link #getItem()} asks {@code ItemBridge#entityItem}, whose
 * contract covers dropped items only, so it answers air for a frame that holds an item. It must not
 * throw: WorldGuard calls it on every interaction with a frame, and a failing handler would let the
 * interaction through. With air WorldGuard skips its {@code item-frame-rotation} flag and judges
 * the click by build and interact rights.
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

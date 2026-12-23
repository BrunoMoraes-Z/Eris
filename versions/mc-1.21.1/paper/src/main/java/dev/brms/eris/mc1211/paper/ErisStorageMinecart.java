// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedStorageMinecart;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;

/**
 * A chest minecart (ADR-039): an {@code InventoryHolder} entity, so a protection plugin can judge a
 * transfer that reaches it. {@code getInventory} works only for a minecart an item transfer has
 * shown; the other minecart members throw a clear {@link UnsupportedOperationException}.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "this-escape"})
public final class ErisStorageMinecart extends UnsupportedStorageMinecart
        implements ErisContainerCart {

    private final ErisServer server;
    private volatile InventoryBridge container;

    public ErisStorageMinecart(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
    }

    @Override
    public void container(InventoryBridge found) {
        this.container = found;
    }

    @Override
    public Inventory getInventory() {
        InventoryBridge known = container;
        if (known == null) {
            throw Unsupported.method("StorageMinecart#getInventory() outside an item transfer");
        }
        return Containers.of(server, known, self(), InventoryType.CHEST);
    }
}

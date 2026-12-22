// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * One end of an automatic item transfer (ADR-039): a block or an entity. {@code container} is empty
 * when the end is a mod's item handler that is not a game container, such as a machine that only
 * exposes the {@code IItemHandler} capability; a protection plugin still needs its position.
 */
@MainThread
public sealed interface ItemEndpoint {

    /** The container behind this end, when it has slots Bukkit can show. */
    Optional<InventoryBridge> container();

    /** A block: a chest, a hopper, a mod machine. Of a double chest, the half that was reached. */
    record Block(BlockRef at, Optional<InventoryBridge> container) implements ItemEndpoint {}

    /** An entity: a hopper or chest minecart, a mod vehicle. */
    record Entity(EntityBridge entity, Optional<InventoryBridge> container)
            implements ItemEndpoint {}
}

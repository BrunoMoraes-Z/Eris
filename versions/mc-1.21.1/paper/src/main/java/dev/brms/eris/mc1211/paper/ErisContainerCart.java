// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.InventoryBridge;

/**
 * A container minecart wrapper (ADR-039). The entity bridge has no accessor for its container, so
 * the wrapper learns it from the transfer that reached the minecart, and forgets it when the game
 * entity behind the wrapper is replaced.
 */
public interface ErisContainerCart {

    void container(InventoryBridge container);
}

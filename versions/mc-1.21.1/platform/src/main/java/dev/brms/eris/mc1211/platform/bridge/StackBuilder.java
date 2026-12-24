// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.ItemSnapshot;
import net.minecraft.world.item.ItemStack;

/**
 * Builds the stacks a death event asks for, one by one (ADR-044). A stack the game cannot build (an
 * item or component it does not know) gives null and one WARN, so that one bad entry does not
 * discard the answer for all the others. Main thread only.
 */
final class StackBuilder {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private boolean warned;

    StackBuilder(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
    }

    ItemStack build(ItemSnapshot snapshot) {
        try {
            return bridge.itemCodec().toStack(snapshot);
        } catch (RuntimeException broken) {
            skipped(broken);
            return null;
        }
    }

    ItemStack onto(ItemSnapshot snapshot, ItemStack live) {
        try {
            return bridge.itemCodec().toStackOnto(snapshot, live);
        } catch (RuntimeException broken) {
            skipped(broken);
            return null;
        }
    }

    private void skipped(RuntimeException broken) {
        if (!warned) {
            warned = true;
            logger.log(
                    System.Logger.Level.WARNING,
                    "A stack of a death event cannot be built and is skipped; everything else"
                            + " applies: "
                            + broken);
        }
    }
}

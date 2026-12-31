// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.RidingMixinSupport;

/**
 * No plugin handler runs while a chunk is promoted to full or adds its entities: one that loads a
 * chunk there waits for itself and hangs the server (ADR-071). A mod that changes the world from a
 * {@code ChunkEvent.Load} listener gets there, and so does one that runs a block or entity tick or
 * rolls a loot table there. A hook that skips is not delivered later, and the game and the mod go
 * on as without a listener. The one exception is the inventory close, which cannot be refused and
 * on which plugins save items: it is delivered after the promotion. A player cannot act inside a
 * promotion, so what a player does is always asked about.
 */
final class PromotionGuard {

    private PromotionGuard() {}

    /** Whether the hooks ask nothing now. One field read outside a promotion. */
    static boolean active() {
        return RidingMixinSupport.chunkLoading() && RidingMixinSupport.onServerThread();
    }

    /** Fires {@code hook}, unless a promotion runs: the payload is then left as it was built. */
    static <E> void fire(SimpleHookPoint<E> hook, E payload) {
        if (!active()) {
            hook.fire(payload);
        }
    }
}

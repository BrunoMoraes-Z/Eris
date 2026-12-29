// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import java.util.HashMap;
import java.util.function.Predicate;

/**
 * The chunks plugins were asked about not long ago (ADR-070 track K), by chunk position. Expired
 * entries are dropped so the map does not grow with every chunk the server ever unloaded, at most
 * once per {@link #PRUNE_INTERVAL_TICKS}: a mass unload inside that time has nothing expired to
 * drop, and a scan per insert would be quadratic. Server thread only.
 */
final class AskedChunks<V> extends HashMap<Long, V> {

    private static final long serialVersionUID = 1L;

    static final int PRUNE_SIZE = 4096;
    static final int PRUNE_INTERVAL_TICKS = 100;

    private int prunedAt = -PRUNE_INTERVAL_TICKS;

    void prune(int now, Predicate<V> expired) {
        if (size() >= PRUNE_SIZE && now - prunedAt >= PRUNE_INTERVAL_TICKS) {
            prunedAt = now;
            values().removeIf(expired);
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Makes boss bars and finds the keyed ones of the game (ADR-053). */
public interface BossBars {

    /**
     * Makes a visible bar without viewers, full (progress 1). The server keeps no reference to it:
     * it is neither saved nor listed by {@link #keyed()}. Touches no shared state, so it may be
     * called from any thread.
     */
    @AnyThread
    BossBarBridge create(
            String titleJson,
            BossBarBridge.Color color,
            BossBarBridge.Overlay overlay,
            Set<BossBarBridge.Flag> flags);

    /**
     * Makes a bar the game knows by {@code key}, as {@code /bossbar add} does: visible, no viewers,
     * empty (progress 0), saved with the world. A bar that already has the key is replaced in the
     * game's list, and its viewers keep seeing the old one, as on Paper.
     *
     * @param key {@code namespace:path}; {@code IllegalArgumentException} when it is not valid
     */
    @MainThread
    BossBarBridge createKeyed(
            String key,
            String titleJson,
            BossBarBridge.Color color,
            BossBarBridge.Overlay overlay,
            Set<BossBarBridge.Flag> flags);

    /** The bar the game knows by {@code key}, whoever made it (racy snapshot). */
    @AnyThread
    Optional<BossBarBridge> keyed(String key);

    /** Every keyed bar, as an immutable snapshot. */
    @AnyThread
    List<BossBarBridge> keyed();

    /**
     * Forgets a keyed bar. As on Paper its viewers keep seeing it: the caller removes them first.
     *
     * @return whether there was one
     */
    @MainThread
    boolean removeKeyed(String key);
}

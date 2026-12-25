// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/** A fishing bobber (Bukkit {@code FishHook}, ADR-043). */
public interface FishingHookBridge extends EntityBridge {

    /** Whether the bobber floats in open water, where treasure can be caught (racy snapshot). */
    @AnyThread
    boolean inOpenWater();

    /** The entity the hook is stuck in, if any. */
    @MainThread
    Optional<EntityBridge> hookedEntity();
}

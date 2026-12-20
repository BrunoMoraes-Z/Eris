// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Block hook points (ADR-022). Both fire on the main thread and only for blocks changed by a real
 * player; fake players, machines and non-player entities are skipped until ADR-016's policy API
 * exists (the safe default of that ADR). Each is subscribed only while a plugin listens to the
 * matching Bukkit event, so a server without such plugins pays one volatile read per hook.
 */
public interface BlockHooks {

    /** A player broke a block. NeoForge: {@code BlockEvent.BreakEvent}. */
    @AnyThread
    HookPoint<BlockBreak> breakBlock();

    /** A player placed a block. NeoForge: {@code BlockEvent.EntityPlaceEvent}. */
    @AnyThread
    HookPoint<BlockPlace> placeBlock();
}

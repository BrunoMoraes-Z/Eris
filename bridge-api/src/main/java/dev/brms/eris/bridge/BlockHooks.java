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

    /**
     * A dispenser or dropper dispenses an item (ADR-027). Fires on the main thread before the
     * behaviour runs, for vanilla and mod behaviours alike (Paper fires it only from its own
     * behaviour classes). Unlike {@link #breakBlock()} it is not limited to players: a dispenser
     * has no actor.
     */
    @AnyThread
    HookPoint<BlockDispense> dispense();

    /**
     * The items a player's break is about to spawn (ADR-031 Amendment B). NeoForge: {@code
     * BlockDropsEvent}, fired at the drop site of the same break; Bukkit: {@code
     * BlockDropItemEvent}. Main thread, real players only. Default: a hook point that never fires,
     * so an implementation written before this method existed keeps compiling.
     */
    @AnyThread
    default HookPoint<BlockDropItems> dropItems() {
        return HookPoint.none();
    }
}

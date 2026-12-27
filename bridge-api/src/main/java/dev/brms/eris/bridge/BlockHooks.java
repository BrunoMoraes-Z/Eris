// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Block hook points (ADR-022). The break and place hooks fire only for blocks changed by a real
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

    /** Fire is about to appear (ADR-039). Every source; players only when real. */
    @AnyThread
    default HookPoint<BlockIgnite> ignite() {
        return HookPoint.none();
    }

    /** Fire is about to destroy a block (ADR-039). Every source. */
    @AnyThread
    default HookPoint<BlockBurn> burn() {
        return HookPoint.none();
    }

    /** Fire is about to spread, after {@link #ignite()} (ADR-039). Every source. */
    @AnyThread
    default HookPoint<BlockSpread> spread() {
        return HookPoint.none();
    }

    /** Two fluids are about to form a block (ADR-039). Every source, mod fluids included. */
    @AnyThread
    default HookPoint<BlockForm> form() {
        return HookPoint.none();
    }

    /** A fluid is about to flow (ADR-039). Every source, mod fluids included; hot path. */
    @AnyThread
    default HookPoint<BlockFlow> flow() {
        return HookPoint.none();
    }

    /**
     * The game is about to destroy a block, for example one that lost its support (ADR-067). Every
     * source, mods included.
     */
    @AnyThread
    default HookPoint<BlockDestroy> destroy() {
        return HookPoint.none();
    }

    /** A real player starts to mine a block (ADR-067). */
    @AnyThread
    default HookPoint<BlockDamage> damage() {
        return HookPoint.none();
    }

    /** Growing, fading and bone meal (ADR-064). Default: hooks that never fire. */
    @AnyThread
    default GrowthHooks growth() {
        return GrowthHooks.none();
    }
}

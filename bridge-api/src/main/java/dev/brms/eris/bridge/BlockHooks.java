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

    /** A player stopped mining (ADR-071). */
    @AnyThread
    default HookPoint<BlockDamageAbort> damageAbort() {
        return HookPoint.none();
    }

    /** A sign editor is about to open (ADR-071). */
    @AnyThread
    default HookPoint<SignOpen> signOpen() {
        return HookPoint.none();
    }

    /** A cauldron is about to change (ADR-071). */
    @AnyThread
    default HookPoint<CauldronChange> cauldron() {
        return HookPoint.none();
    }

    /** Farmland moisture is about to change (ADR-071). */
    @AnyThread
    default HookPoint<MoistureChange> moisture() {
        return HookPoint.none();
    }

    /** A fluid level is about to change (ADR-071). Hot. */
    @AnyThread
    default HookPoint<FluidLevelChange> fluidLevel() {
        return HookPoint.none();
    }

    /** A sponge is about to take water (ADR-071). */
    @AnyThread
    default HookPoint<SpongeAbsorb> sponge() {
        return HookPoint.none();
    }

    /** Sculk is about to receive charge (ADR-071). */
    @AnyThread
    default HookPoint<SculkBloom> sculkBloom() {
        return HookPoint.none();
    }

    /** TNT is about to be primed (ADR-071). */
    @AnyThread
    default HookPoint<TntPrime> tntPrime() {
        return HookPoint.none();
    }

    /** A bell rings, resonates or reveals a raider (ADR-071). */
    @AnyThread
    default HookPoint<BellAction> bell() {
        return HookPoint.none();
    }

    /** A note block is about to play (ADR-071). */
    @AnyThread
    default HookPoint<NotePlay> note() {
        return HookPoint.none();
    }

    /** A placement was checked (ADR-071). */
    @AnyThread
    default HookPoint<BlockCanBuild> canBuild() {
        return HookPoint.none();
    }

    /** Mining progress is about to be shown (ADR-071). */
    @AnyThread
    default HookPoint<BreakProgress> breakProgress() {
        return HookPoint.none();
    }

    /** A block is about to react to a neighbour update (ADR-071). Very hot. */
    @AnyThread
    default HookPoint<BlockPhysics> physics() {
        return HookPoint.none();
    }

    /** A redstone current changes (ADR-071). Hot. */
    @AnyThread
    default HookPoint<BlockRedstone> redstone() {
        return HookPoint.none();
    }

    /** A block is about to drop experience (ADR-071). */
    @AnyThread
    default HookPoint<BlockExperience> experience() {
        return HookPoint.none();
    }

    /** A block broke another (ADR-071). */
    @AnyThread
    default HookPoint<BlockBreakBlock> breakByBlock() {
        return HookPoint.none();
    }

    /** A beacon switched on or off (ADR-071). */
    @AnyThread
    default HookPoint<BeaconToggle> beacon() {
        return HookPoint.none();
    }

    /** A beacon is about to give an effect (ADR-071). */
    @AnyThread
    default HookPoint<BeaconEffect> beaconEffect() {
        return HookPoint.none();
    }

    /** A lock is about to be tested (ADR-071). */
    @AnyThread
    default HookPoint<LockCheck> lockCheck() {
        return HookPoint.none();
    }

    /** A block is about to hear a game event (ADR-069). */
    @AnyThread
    default HookPoint<BlockGameEvent> receiveGameEvent() {
        return HookPoint.none();
    }

    /** Blocks that work on items (ADR-071). Default: hooks that never fire. */
    @AnyThread
    default MachineBlockHooks machines() {
        return MachineBlockHooks.none();
    }
}

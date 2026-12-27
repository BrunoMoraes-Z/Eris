// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Hook points of blocks that grow and fade (ADR-064), reached through {@link BlockHooks#growth()}.
 * All fire on the main thread at the action site, after every mod had its say, so a cancel is final
 * and a growth a mod stopped fires nothing. They fire for every source, mod blocks included. Each
 * is subscribed only while a plugin listens to the matching Bukkit event.
 */
public interface GrowthHooks {

    /** A plant or an egg is about to reach its next state. */
    @AnyThread
    default HookPoint<BlockGrow> grow() {
        return HookPoint.none();
    }

    /** A block is about to melt, dry, die or burn out. */
    @AnyThread
    default HookPoint<BlockFade> fade() {
        return HookPoint.none();
    }

    /** A leaf block without a trunk is about to disappear. */
    @AnyThread
    default HookPoint<LeavesDecay> leavesDecay() {
        return HookPoint.none();
    }

    /** A tree, a huge mushroom or a huge fungus is about to appear. */
    @AnyThread
    default HookPoint<StructureGrow> structure() {
        return HookPoint.none();
    }

    /** Bone meal is about to change blocks, after {@link #structure()}. */
    @AnyThread
    default HookPoint<BlockFertilize> fertilize() {
        return HookPoint.none();
    }

    /** The instance without any event. */
    @AnyThread
    static GrowthHooks none() {
        return new GrowthHooks() {};
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Entry of the physics Mixins into the bridge (ADR-071 H1). The switch is one volatile handler
 * field, null unless a plugin listens to {@code BlockPhysicsEvent}, so a neighbour update costs one
 * volatile read and allocates nothing without one. The handler never throws.
 */
public final class PhysicsMixinSupport {

    public interface Handler {
        /**
         * The block at {@code pos} is about to react to a change at {@code source} ({@code pos}
         * itself when the block is its own cause). True when the game must skip the reaction: a
         * plugin refused it, or, with {@code guardChange}, changed the block while it was asked.
         *
         * @param changed the state the event reports, or null for the one now at {@code pos}
         */
        boolean refused(
                Level level,
                BlockState changed,
                BlockPos pos,
                BlockPos source,
                boolean guardChange);
    }

    private static volatile Handler handler;

    private PhysicsMixinSupport() {}

    public static Handler handler() {
        return handler;
    }

    public static void set(Handler next) {
        handler = next;
    }

    /** Switches off what {@code owner} still holds; a newer handler stays. */
    public static void clear(Handler owner) {
        if (handler == owner) {
            handler = null;
        }
    }
}

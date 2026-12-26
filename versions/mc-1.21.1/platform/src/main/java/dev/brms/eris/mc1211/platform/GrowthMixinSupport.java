// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Entry of the growth and fade Mixins into the bridge (ADR-064). Each hook switch is one volatile
 * handler field, null unless a plugin listens, so a site costs one volatile read without plugins. A
 * handler never throws.
 *
 * <p>Some sites do more than the write a plugin is asked about (an attached stem, an upper half, a
 * sound). The decision is carried to those follow-up sites in a server thread field: the site that
 * asks sets it only when a follow-up site is certain to read it in the same method call, and the
 * last one takes it.
 */
public final class GrowthMixinSupport {

    /** A plant or an egg about to reach its next state. */
    public interface Grow {
        /** The state to set at {@code pos}: {@code state} itself, an edit, or null when refused. */
        BlockState grown(ServerLevel level, BlockPos pos, BlockState state);
    }

    /** A block about to fade. */
    public interface Fade {
        boolean fadeRefused(ServerLevel level, BlockPos pos, BlockState newState);
    }

    /** A leaf block about to decay. */
    public interface Decay {
        boolean decayRefused(ServerLevel level, BlockPos pos);
    }

    private static volatile Grow grow;
    private static volatile Fade fade;
    private static volatile Decay decay;

    // Server thread only.
    private static boolean skipFollowing;
    private static BlockState pendingEdit;

    private GrowthMixinSupport() {}

    public static Grow grow() {
        return grow;
    }

    public static Fade fade() {
        return fade;
    }

    public static Decay decay() {
        return decay;
    }

    public static void set(Grow growHandler, Fade fadeHandler, Decay decayHandler) {
        grow = growHandler;
        fade = fadeHandler;
        decay = decayHandler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switches stay. */
    public static void clear(Object handler) {
        if (grow == handler) {
            grow = null;
        }
        if (fade == handler) {
            fade = null;
        }
        if (decay == handler) {
            decay = null;
        }
    }

    /**
     * Asks about a growth write. Returns whether the game's own write is to run; an edited state is
     * written here.
     */
    public static boolean growWrite(Level level, BlockPos pos, BlockState state, int flags) {
        Grow handler = grow;
        if (handler == null) {
            return true;
        }
        ServerLevel server = FireMixinSupport.serverLevel(level);
        if (server == null) {
            return true;
        }
        BlockState result = handler.grown(server, pos, state);
        if (result == state) {
            return true;
        }
        if (result != null) {
            level.setBlock(pos, result, flags);
        }
        return false;
    }

    /**
     * {@link #growWrite} for a write with follow-up sites: a refusal is remembered for them. An
     * edit is not a refusal.
     */
    public static boolean growWriteBeforeMore(
            Level level, BlockPos pos, BlockState state, int flags) {
        Grow handler = grow;
        if (handler == null) {
            return true;
        }
        ServerLevel server = FireMixinSupport.serverLevel(level);
        if (server == null) {
            return true;
        }
        BlockState result = handler.grown(server, pos, state);
        skipFollowing = result == null;
        if (result == state) {
            return true;
        }
        if (result != null) {
            level.setBlock(pos, result, flags);
        }
        return false;
    }

    /** Remembers that the follow-up sites of the current write are to do nothing. */
    public static void skipFollowing() {
        skipFollowing = true;
    }

    /** Whether the follow-up site is to do nothing; later follow-up sites still read it. */
    public static boolean skipped() {
        return skipFollowing;
    }

    /** {@link #skipped} for the last follow-up site: forgets the decision. */
    public static boolean takeSkipped() {
        boolean skipped = skipFollowing;
        skipFollowing = false;
        return skipped;
    }

    /**
     * For a site that asks before the write, ahead of a sound: whether the growth is refused. An
     * edit is kept for {@link #takeEdit}.
     */
    public static boolean growRefused(
            Grow handler, ServerLevel level, BlockPos pos, BlockState state) {
        BlockState result = handler.grown(level, pos, state);
        pendingEdit = result == state ? null : result;
        return result == null;
    }

    /** The write that follows {@link #growRefused}: whether the game's own write is to run. */
    public static boolean takeEdit(Level level, BlockPos pos, int flags) {
        BlockState edit = pendingEdit;
        if (edit == null || FireMixinSupport.serverLevel(level) == null) {
            return true;
        }
        pendingEdit = null;
        level.setBlock(pos, edit, flags);
        return false;
    }

    /** Whether a plugin refused that the block at {@code pos} becomes {@code newState}. */
    public static boolean fadeRefused(Level level, BlockPos pos, BlockState newState) {
        Fade handler = fade;
        if (handler == null) {
            return false;
        }
        ServerLevel server = FireMixinSupport.serverLevel(level);
        return server != null && handler.fadeRefused(server, pos, newState);
    }

    /** {@link #fadeRefused} for a block about to be removed, which leaves its fluid behind. */
    public static boolean removalRefused(Level level, BlockPos pos) {
        return fade != null
                && fadeRefused(level, pos, level.getFluidState(pos).createLegacyBlock());
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Entry of the {@code Level#destroyBlock} Mixin into the bridge (ADR-067, Paper's {@code
 * BlockDestroyEvent}). The handler is one volatile field, null unless a plugin listens, so without
 * plugins the hook costs one volatile read and the other sites one field read.
 *
 * <p>What a plugin changed is noted for the one call that asked, and read by the later sites of
 * that call. The notes are a linked stack, since a destroy can destroy another block inside itself;
 * a note is made only when something was changed, so the common path allocates nothing.
 */
public final class BlockDestroyMixinSupport {

    /** Asks the plugins; returns whether the destroy is refused. Server thread; never throws. */
    public interface Handler {
        boolean refused(
                ServerLevel level, BlockPos pos, BlockState state, boolean drop, Entity entity);
    }

    /** What the plugins left of one destroy. */
    public static final class Note {
        private final ServerLevel level;
        private final BlockPos pos;
        private final int tick;
        private final BlockState state;
        private final BlockState effect;
        private final boolean playEffect;
        private final boolean drop;
        private int experience;
        private Note previous;

        private Note(
                ServerLevel level,
                BlockPos pos,
                BlockState state,
                BlockState effect,
                boolean playEffect,
                boolean drop,
                int experience) {
            this.level = level;
            this.pos = pos.immutable();
            this.tick = level.getServer().getTickCount();
            this.state = state;
            this.effect = effect;
            this.playEffect = playEffect;
            this.drop = drop;
            this.experience = experience;
        }

        public BlockState effect() {
            return effect;
        }

        public boolean playEffect() {
            return playEffect;
        }

        public boolean drop() {
            return drop;
        }

        /** The experience a plugin set for {@code state}, once; -1 when the game rolls it. */
        public int takeExperience(BlockState destroyed) {
            if (destroyed != state) {
                return -1;
            }
            int set = experience;
            experience = -1;
            return set;
        }
    }

    private static volatile Handler handler;
    // Server thread only.
    private static Note top;

    private BlockDestroyMixinSupport() {}

    public static Handler handler() {
        return handler;
    }

    public static void handler(Handler value) {
        handler = value;
    }

    /** Clears the handler only if it is still {@code expected} (a closing bridge's own). */
    public static void clear(Handler expected) {
        if (handler == expected) {
            handler = null;
            top = null;
        }
    }

    /**
     * Notes the changes of the destroy at {@code pos}; {@code experience} is -1 unless a plugin set
     * it. Notes of an earlier tick (a destroy that threw, or left through another mod's return) go.
     */
    public static void note(
            ServerLevel level,
            BlockPos pos,
            BlockState state,
            BlockState effect,
            boolean playEffect,
            boolean drop,
            int experience) {
        Note next = new Note(level, pos, state, effect, playEffect, drop, experience);
        if (top != null && top.tick == next.tick) {
            next.previous = top;
        }
        top = next;
    }

    /** The note of the destroy running at {@code pos}, or null. */
    public static Note of(Level level, BlockPos pos) {
        Note note = top;
        return note != null
                        && note.level == level
                        && note.tick == note.level.getServer().getTickCount()
                        && note.pos.equals(pos)
                ? note
                : null;
    }

    /** The destroy at {@code pos} returned. */
    public static void done(Level level, BlockPos pos) {
        Note note = of(level, pos);
        if (note != null) {
            top = note.previous;
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.LockCode;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Entry of the beacon and container lock Mixins into the bridge (ADR-071 E6). Each switch is one
 * volatile handler field, null unless a plugin listens, so a site costs one volatile read without
 * plugins. A handler never throws.
 */
public final class BeaconMixinSupport {

    public interface Toggle {
        /** The beacon at {@code pos} switched on, or off (also when its block entity goes). */
        void toggled(ServerLevel level, BlockPos pos, boolean on);

        /**
         * {@code chunk} is about to drop its block entities: every beacon in it is told off now,
         * while they are all still in place.
         */
        void unloading(ServerLevel level, LevelChunk chunk);
    }

    /** Implemented by the Mixin on the chunk source. */
    public interface Pinning {
        /**
         * Makes reads of {@code chunk} answer that object until another call; null releases it.
         * Returns the chunk pinned before.
         */
        ChunkAccess eris$pin(ChunkAccess chunk);
    }

    /** Implemented by the Mixin on the beacon. */
    public interface Leaving {
        /** This beacon was told off for its chunk's unload: its removal is not told again. */
        void eris$leaving();
    }

    public interface Effect {
        /**
         * The beacon at {@code pos} is about to give {@code effect} to {@code player}. Returns the
         * effect to give, {@code effect} itself when no plugin changed it, or null when refused.
         */
        MobEffectInstance give(
                ServerLevel level,
                BlockPos pos,
                ServerPlayer player,
                MobEffectInstance effect,
                boolean primary);
    }

    public interface Lock {
        /**
         * The game is about to test whether {@code player} may open {@code container}. Returns the
         * lock the game's test is to run with ({@code lock} itself when no plugin changed the
         * answer, {@link LockCode#NO_LOCK} when a plugin lets the player in), or null when refused.
         * The game's test always runs when the answer is not a refusal, so what a mod refuses there
         * stays refused.
         */
        LockCode check(ServerPlayer player, LockCode lock, Component name, BlockEntity container);
    }

    private static volatile Toggle toggle;
    private static volatile Effect effect;
    private static volatile Lock lock;

    private BeaconMixinSupport() {}

    public static Toggle toggle() {
        return toggle;
    }

    public static Effect effect() {
        return effect;
    }

    public static Lock lock() {
        return lock;
    }

    public static void set(Toggle toggleHandler, Effect effectHandler, Lock lockHandler) {
        toggle = toggleHandler;
        effect = effectHandler;
        lock = lockHandler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switches stay. */
    public static void clear(Object handler) {
        if (toggle == handler) {
            toggle = null;
        }
        if (effect == handler) {
            effect = null;
        }
        if (lock == handler) {
            lock = null;
        }
    }
}

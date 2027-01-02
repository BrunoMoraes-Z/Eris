// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.LockCode;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.level.block.entity.BlockEntity;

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
         * The chunk of {@code holder} is about to be saved and dropped, while the holder can still
         * be taken back: every beacon in it is told off now. Reads and writes of the chunk reach
         * the departing object. Returns the beacons marked as told.
         */
        List<Leaving> unloading(ServerLevel level, ChunkHolder holder);
    }

    /** Implemented by the Mixin on the beacon. */
    public interface Leaving {
        /** The beacon goes with its chunk: its removal is not told again. */
        void eris$leaving();

        /** The chunk stays after all: the beacon counts as off until it counts its base again. */
        void eris$kept();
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

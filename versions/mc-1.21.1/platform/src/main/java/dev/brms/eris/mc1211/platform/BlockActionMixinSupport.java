// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.bridge.TntPrime;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.level.NoteBlockEvent;

/**
 * Entry of the TNT, bell, note block, placement check and break progress Mixins into the bridge
 * (ADR-071 B6). Each hook switch is one volatile handler field, null unless a plugin listens, so a
 * site costs one volatile read without plugins. A handler never throws.
 */
public final class BlockActionMixinSupport {

    public interface Tnt {
        /**
         * The TNT at {@code pos} is about to be primed (and removed by the game). True when a
         * plugin refused it, or changed the block while it was asked: then nothing is primed or
         * removed.
         *
         * @param cause Bukkit's cause, or null when the site raises no such event
         * @param reason Paper's reason, or null likewise
         * @param entity the causing entity, or null
         * @param source the causing block, or null
         */
        boolean refused(
                ServerLevel level,
                BlockPos pos,
                TntPrime.Cause cause,
                TntPrime.Reason reason,
                Entity entity,
                BlockPos source);
    }

    public interface Bell {
        /** The bell at {@code pos} is about to ring; true when refused. */
        boolean ringRefused(ServerLevel level, BlockPos pos, Direction side, Entity entity);

        /**
         * The bell is about to make {@code raiders} glow. Returns the ones to go on with: a plugin
         * may edit the list, and each may be refused.
         */
        Stream<LivingEntity> resonate(
                ServerLevel level, BlockPos pos, Stream<LivingEntity> raiders);

        /** The bell is about to reveal {@code raider}; true when refused. */
        boolean revealRefused(ServerLevel level, BlockPos pos, LivingEntity raider);
    }

    public interface Note {
        /** A note block is about to play; true when refused. Edits are written into the event. */
        boolean refused(ServerLevel level, BlockPos pos, NoteBlockEvent.Play event);
    }

    public interface CanBuild {
        /** The game judged {@code state} at {@code pos}; returns the verdict plugins leave. */
        boolean buildable(
                ServerLevel level,
                BlockPos pos,
                BlockState state,
                Player player,
                InteractionHand hand,
                boolean buildable);
    }

    public interface Progress {
        void progress(ServerLevel level, int breakerId, BlockPos pos, int progress);
    }

    private static volatile Tnt tnt;
    private static volatile Bell bell;
    private static volatile Note note;
    private static volatile CanBuild canBuild;
    private static volatile Progress progress;

    private BlockActionMixinSupport() {}

    public static Tnt tnt() {
        return tnt;
    }

    public static Bell bell() {
        return bell;
    }

    public static Note note() {
        return note;
    }

    public static CanBuild canBuild() {
        return canBuild;
    }

    public static Progress progress() {
        return progress;
    }

    public static void set(
            Tnt tntHandler,
            Bell bellHandler,
            Note noteHandler,
            CanBuild canBuildHandler,
            Progress progressHandler) {
        tnt = tntHandler;
        bell = bellHandler;
        note = noteHandler;
        canBuild = canBuildHandler;
        progress = progressHandler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switches stay. */
    public static void clear(Object handler) {
        if (tnt == handler) {
            tnt = null;
        }
        if (bell == handler) {
            bell = null;
        }
        if (note == handler) {
            note = null;
        }
        if (canBuild == handler) {
            canBuild = null;
        }
        if (progress == handler) {
            progress = null;
        }
    }

    /** {@link Tnt#refused}, false without a listener or off the server thread. */
    public static boolean tntRefused(
            net.minecraft.world.level.Level level,
            BlockPos pos,
            TntPrime.Cause cause,
            TntPrime.Reason reason,
            Entity entity,
            BlockPos source) {
        Tnt handler = tnt;
        if (handler == null) {
            return false;
        }
        ServerLevel server = FireMixinSupport.serverLevel(level);
        return server != null && handler.refused(server, pos, cause, reason, entity, source);
    }
}

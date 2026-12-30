// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.bridge.SignOpen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Entry of the sign Mixins into the bridge (ADR-071 track B1): the editor of a sign, and the
 * commands of a clicked sign. Each switch is one volatile handler, null unless a plugin listens.
 * The notes below are server-thread state.
 */
public final class SignMixinSupport {

    /** The editor of a sign is about to open. */
    public interface Open {
        /** False when a plugin refused. Never throws. */
        boolean opens(ServerPlayer player, SignBlockEntity sign, boolean front, SignOpen.Cause why);
    }

    /** A clicked sign is about to run one of its commands. */
    public interface Click {
        /**
         * The command to run, or null when a plugin refused the click. Unedited, it is {@code
         * command} itself. Never throws, never logs the text.
         */
        String command(
                ServerPlayer player, Level level, BlockPos pos, boolean front, String command);
    }

    /** A sign placed by an item whose placement has not been accepted yet. */
    private record Held(ServerPlayer player, Level level, BlockPos pos, boolean front) {}

    private static volatile Open open;
    private static volatile Click click;

    private static SignOpen.Cause cause;
    private static int placing;
    private static Held held;

    private SignMixinSupport() {}

    public static Open open() {
        return open;
    }

    public static void setOpen(Open handler) {
        open = handler;
    }

    public static void clearOpen(Open handler) {
        if (open == handler) {
            open = null;
            cause = null;
            held = null;
        }
    }

    public static Click click() {
        return click;
    }

    public static void setClick(Click handler) {
        click = handler;
    }

    public static void clearClick(Click handler) {
        if (click == handler) {
            click = null;
        }
    }

    /** Why the next editor opens; returns the note to put back. */
    public static SignOpen.Cause note(SignOpen.Cause why) {
        SignOpen.Cause before = cause;
        cause = why;
        return before;
    }

    /**
     * The head of {@code openTextEdit}. False when the editor must not open now: a plugin refused,
     * or the sign is still being placed and is asked about once the placement is accepted.
     */
    public static boolean opens(Open handler, Player user, SignBlockEntity sign, boolean front) {
        Level level = sign.getLevel();
        if (!(user instanceof ServerPlayer player)
                || player instanceof FakePlayer
                || level == null
                || level.isClientSide
                || !player.server.isSameThread()) {
            return true;
        }
        SignOpen.Cause why = cause == null ? SignOpen.Cause.UNKNOWN : cause;
        cause = null;
        // While CommonHooks captures the placed blocks, a handler's own block changes would be
        // taken for part of the placement, and a later refusal would undo them.
        if (why == SignOpen.Cause.PLACE && placing > 0 && level.captureBlockSnapshots) {
            held = new Held(player, level, sign.getBlockPos().immutable(), front);
            return false;
        }
        return handler.opens(player, sign, front, why);
    }

    /** A placement starts; returns what {@link #placed} needs. */
    public static Object placing() {
        Held outer = held;
        held = null;
        placing++;
        return outer;
    }

    /** A placement is over, accepted or not: asks about the sign it held back. */
    public static void placed(Object outer, InteractionResult result) {
        placing--;
        Held now = held;
        held = (Held) outer;
        if (now == null || result == null || !result.consumesAction()) {
            return;
        }
        Level level = now.level();
        // A handler of the placement may have sent the player to another dimension, where another
        // sign may stand at the same position.
        if (now.player().level() != level) {
            return;
        }
        if (level.getBlockEntity(now.pos()) instanceof SignBlockEntity sign
                && sign.getBlockState().getBlock() instanceof SignBlock block) {
            SignOpen.Cause before = note(SignOpen.Cause.PLACE);
            try {
                block.openTextEdit(now.player(), sign, now.front());
            } finally {
                note(before);
            }
        }
    }
}

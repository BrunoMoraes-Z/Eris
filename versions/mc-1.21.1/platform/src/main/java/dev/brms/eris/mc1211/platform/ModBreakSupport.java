// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Entry of the per-mod Mixins of {@code platform.compat} into the bridge (ADR-067): mod code that
 * takes a block down and hands out its drops without posting NeoForge's {@code BreakEvent} asks
 * here first, so plugins get a {@code BlockBreakEvent} before anything moves. The handler is one
 * volatile field, null unless a plugin listens to block breaks, so without such a plugin every site
 * costs a volatile read and the mod behaves as shipped. The question goes to plugins only: no
 * NeoForge event is posted, so no other mod sees a break it did not see before.
 */
public final class ModBreakSupport {

    /** What the plugins said about one block. */
    public enum Verdict {
        GO,
        REFUSED,
        /** The break goes on and nothing is to drop ({@code setDropItems(false)}). */
        NO_DROPS
    }

    /** Asks the plugins about one block. Server thread; never throws. */
    public interface Handler {
        Verdict ask(ServerLevel level, BlockPos pos, ServerPlayer player);
    }

    private record TakeDown(
            ServerLevel level, ServerPlayer player, int tick, Set<BlockPos> positions) {}

    private static volatile Handler handler;
    private static volatile boolean noting;
    // Server thread only.
    private static TakeDown takeDown;
    private static ServerPlayer wrenching;
    private static int wrenchingTick;

    private ModBreakSupport() {}

    public static void handler(Handler next) {
        CompatAudit.verify();
        handler = next;
    }

    public static void clear(Handler expected) {
        if (handler == expected) {
            handler = null;
        }
    }

    /**
     * Whether the mod must not take the block at {@code pos} down for {@code actor}: a plugin
     * refused it, or switched the drops off and the block has already been removed here without
     * them. Every part of a structure that comes down with the block is asked about first. Only
     * real players are asked about (ADR-016): fake players and other entities answer false, as do
     * the client side and a server without a listening plugin.
     */
    public static boolean refused(Level level, BlockPos pos, Entity actor) {
        Handler current = handler;
        if ((current == null && !noting)
                || !(level instanceof ServerLevel server)
                || !(actor instanceof ServerPlayer player)
                || actor instanceof FakePlayer) {
            return false;
        }
        Set<BlockPos> parts = TakeDownParts.of(server, pos);
        Verdict verdict = Verdict.GO;
        if (current != null) {
            for (BlockPos part : parts) {
                Verdict answer = current.ask(server, part, player);
                if (answer == Verdict.REFUSED) {
                    return true;
                }
                if (answer == Verdict.NO_DROPS) {
                    verdict = answer;
                }
            }
        }
        allowed(server, player, parts);
        if (verdict == Verdict.NO_DROPS) {
            removeWithoutDrops(server, pos, player);
            return true;
        }
        return false;
    }

    /**
     * Removes the block as a player's break does, without its drops: what its own removal code
     * does, such as a container spilling its contents, still happens.
     */
    public static void removeWithoutDrops(ServerLevel level, BlockPos pos, ServerPlayer player) {
        BlockState state = level.getBlockState(pos);
        BlockState left = state.getBlock().playerWillDestroy(level, pos, state, player);
        if (left.onDestroyedByPlayer(level, pos, player, false, level.getFluidState(pos))) {
            left.getBlock().destroy(level, pos, left);
        }
    }

    /** Set while plugins listen to placements: only then are take-downs noted. */
    public static void noting(boolean on) {
        noting = on;
        if (!on) {
            takeDown = null;
        }
    }

    /** A wrench of {@code actor} is at work; null when it is done. */
    public static void wrenching(Entity actor) {
        if (actor instanceof ServerPlayer player && !(actor instanceof FakePlayer)) {
            wrenching = player;
            wrenchingTick = player.server.getTickCount();
        } else {
            wrenching = null;
        }
    }

    /** Whether a wrench of {@code player} is taking something down right now. */
    public static boolean isWrenching(ServerPlayer player) {
        return wrenching == player && wrenchingTick == player.server.getTickCount();
    }

    /**
     * Notes that {@code player} was allowed to take these positions down in this tick: the items
     * may be out. Nothing is kept while nobody listens to placements.
     */
    public static void allowed(
            ServerLevel level, ServerPlayer player, Collection<BlockPos> positions) {
        if (!noting) {
            return;
        }
        if (!isNoteOf(level, player)) {
            takeDown =
                    new TakeDown(level, player, level.getServer().getTickCount(), new HashSet<>());
        }
        positions.forEach(position -> takeDown.positions().add(position.immutable()));
    }

    /** Whether this player has a take-down noted in this tick. */
    public static boolean isNoteOf(ServerLevel level, ServerPlayer player) {
        TakeDown last = takeDown;
        return last != null
                && last.level() == level
                && last.player() == player
                && last.tick() == level.getServer().getTickCount();
    }

    /** Whether {@code pos} is noted for this player in this tick. */
    public static boolean noted(ServerLevel level, ServerPlayer player, BlockPos pos) {
        return isNoteOf(level, player) && takeDown.positions().contains(pos);
    }

    /** A noted position is good for one placement question only. */
    public static void used(Collection<BlockPos> positions) {
        if (takeDown != null) {
            takeDown.positions().removeAll(positions);
        }
    }

    /**
     * Whether {@code now} is what taking {@code before} down by a tool leaves: its fluid (air for a
     * dry block), the plain rail of Create's cart assembler, or the shaft of a belt's pulley.
     */
    public static boolean leftBehind(BlockState before, BlockState now) {
        if (now == before.getFluidState().createLegacyBlock()) {
            return true;
        }
        String id = BuiltInRegistries.BLOCK.getKey(before.getBlock()).toString();
        return (id.equals("create:cart_assembler") && now.getBlock() instanceof BaseRailBlock)
                || (id.equals("create:belt")
                        && BuiltInRegistries.BLOCK
                                .getKey(now.getBlock())
                                .toString()
                                .equals("create:shaft"));
    }
}

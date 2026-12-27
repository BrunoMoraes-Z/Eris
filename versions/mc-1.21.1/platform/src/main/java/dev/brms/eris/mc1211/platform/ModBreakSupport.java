// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.BlockPos;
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
 * costs one volatile read and the mod behaves as shipped. The question goes to plugins only: no
 * NeoForge event is posted, so no other mod sees a break it did not see before.
 */
public final class ModBreakSupport {

    /** Asks the plugins; returns whether the take-down is refused. Server thread; never throws. */
    public interface Handler {
        boolean refused(ServerLevel level, BlockPos pos, ServerPlayer player);
    }

    private record TakeDown(ServerLevel level, long pos, int tick) {}

    private static volatile Handler handler;
    private static volatile boolean noting;
    // Server thread only.
    private static TakeDown takeDown;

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
     * Whether a plugin refuses that {@code actor} takes the block at {@code pos} down. Only real
     * players are asked about (ADR-016): fake players and other entities answer false, as do the
     * client side and a server without a listening plugin. A take-down that goes on is noted: see
     * {@link #takenDown}.
     */
    public static boolean refused(Level level, BlockPos pos, Entity actor) {
        Handler current = handler;
        if ((current == null && !noting)
                || !(level instanceof ServerLevel server)
                || !(actor instanceof ServerPlayer player)
                || actor instanceof FakePlayer) {
            return false;
        }
        if (current != null && current.refused(server, pos, player)) {
            return true;
        }
        if (noting) {
            allowed(server, pos);
        }
        return false;
    }

    /** Set while plugins listen to placements: only then are take-downs noted. */
    public static void noting(boolean on) {
        noting = on;
        if (!on) {
            takeDown = null;
        }
    }

    /** Notes that a take-down at {@code pos} was allowed in this tick: its items may be out. */
    public static void allowed(ServerLevel level, BlockPos pos) {
        takeDown = new TakeDown(level, pos.asLong(), level.getServer().getTickCount());
    }

    /**
     * Whether the change of {@code pos} from {@code before} to {@code now} is what a take-down
     * allowed in this tick leaves behind. NeoForge posts a place event for whatever an item changed
     * while it was used, the removal by a wrench included, and a cancel puts the block back
     * although its drops are already in the player's inventory. A removal leaves the fluid of the
     * block, air for a dry one; Create's cart assembler leaves a plain rail. A match uses the note
     * up. Server thread.
     */
    public static boolean takenDown(
            ServerLevel level, BlockPos pos, BlockState before, BlockState now) {
        TakeDown last = takeDown;
        if (last == null
                || last.level() != level
                || last.pos() != pos.asLong()
                || last.tick() != level.getServer().getTickCount()
                || !leftBehind(before, now)) {
            return false;
        }
        takeDown = null;
        return true;
    }

    /** Whether {@code now} is what removing {@code before} by a tool leaves. */
    public static boolean leftBehind(BlockState before, BlockState now) {
        return now == before.getFluidState().createLegacyBlock()
                || (before.getBlock() instanceof BaseRailBlock
                        && now.getBlock() instanceof BaseRailBlock
                        && now.getBlock() != before.getBlock());
    }
}

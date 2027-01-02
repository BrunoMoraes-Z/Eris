// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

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

    /** What is known of the take-down in progress, kept over a break a plugin asks for. */
    public record Saved(
            Object takeDown,
            ServerPlayer wrenching,
            int wrenchingTick,
            ServerPlayer silent,
            int silentTick,
            Object answered) {}

    /**
     * Sets the take-down in progress aside (ADR-072): a break a plugin asks for from inside it is a
     * break of its own, asked about and dropping as one, and leaves no mark on the mod's.
     */
    public static Saved suspend() {
        Saved saved = new Saved(takeDown, wrenching, wrenchingTick, silent, silentTick, answered);
        takeDown = null;
        wrenching = null;
        silent = null;
        answered = null;
        return saved;
    }

    public static void resume(Saved saved) {
        takeDown = (TakeDown) saved.takeDown();
        wrenching = saved.wrenching();
        wrenchingTick = saved.wrenchingTick();
        silent = saved.silent();
        silentTick = saved.silentTick();
        answered = (TakeDown) saved.answered();
    }

    private record TakeDown(ServerLevel level, ServerPlayer player, int tick, BlockPos pos) {}

    private static volatile Handler handler;
    private static volatile boolean noting;
    // Server thread only.
    private static TakeDown takeDown;
    private static ServerPlayer wrenching;
    private static int wrenchingTick;
    private static ServerPlayer silent;
    private static int silentTick;
    private static TakeDown answered;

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
     * Whether the mod must not take the block at {@code pos} down for {@code actor}. Plugins are
     * asked once, about that block, as for a break by hand: what comes down with it is not asked
     * about. A plugin that refused keeps it. A plugin that switched the drops off lets a wrench of
     * {@link #wrenching} go on with its hand-out suppressed, so that the mod takes exactly what it
     * would have taken; for any other tool the block is removed here without drops and the mod is
     * stopped. Only real players are asked about (ADR-016): fake players and other entities answer
     * false, as do the client side and a server without a listening plugin.
     */
    public static boolean refused(Level level, BlockPos pos, Entity actor) {
        Handler current = handler;
        if ((current == null && !noting)
                || !(level instanceof ServerLevel server)
                || !(actor instanceof ServerPlayer player)
                || actor instanceof FakePlayer) {
            return false;
        }
        Verdict verdict = current == null ? Verdict.GO : current.ask(server, pos, player);
        if (verdict == Verdict.REFUSED) {
            return true;
        }
        allowed(server, player, pos);
        if (verdict != Verdict.NO_DROPS) {
            return false;
        }
        if (isWrenching(player)) {
            silence(player);
            return false;
        }
        removeWithoutDrops(server, pos, player);
        return true;
    }

    /**
     * {@link #refused} for a site that hands something out before the {@code BreakEvent} the mod
     * posts itself: plugins are asked here, and that event, of the same click, is not shown to them
     * again. A second site of the same click is answered by the first.
     */
    public static boolean refusedAhead(Level level, BlockPos pos, Entity actor) {
        if (handler == null) {
            // Nobody to ask, so nothing to remember; a take-down is still noted for placements.
            return refused(level, pos, actor);
        }
        if (actor instanceof ServerPlayer player && wasAnswered(player, pos)) {
            return false;
        }
        if (refused(level, pos, actor)) {
            return true;
        }
        if (level instanceof ServerLevel server && actor instanceof ServerPlayer player) {
            answered = new TakeDown(server, player, player.server.getTickCount(), pos.immutable());
        }
        return false;
    }

    /**
     * {@link #refusedAhead} for a site that takes a part off and leaves the block: a copycat's
     * material. Plugins only have {@code BlockBreakEvent} to say no with (GriefPrevention does not
     * refuse a player's {@code EntityChangeBlockEvent}), and one that switched the drops off has
     * paid for a whole block, so the block is then removed without drops and the mod stopped. Does
     * nothing when the whole take-down of this click was already allowed.
     */
    public static boolean refusedPart(Level level, BlockPos pos, Entity actor) {
        Handler current = handler;
        if (current == null
                || !(level instanceof ServerLevel server)
                || !(actor instanceof ServerPlayer player)
                || actor instanceof FakePlayer
                || wasAnswered(player, pos)) {
            return false;
        }
        Verdict verdict = current.ask(server, pos, player);
        if (verdict != Verdict.NO_DROPS) {
            return verdict == Verdict.REFUSED;
        }
        allowed(server, player, pos);
        removeWithoutDrops(server, pos, player);
        return true;
    }

    /** Whether the plugins were already asked about {@code pos} in this click. */
    public static boolean wasAnswered(ServerPlayer player, BlockPos pos) {
        TakeDown last = answered;
        return last != null
                && last.player() == player
                && last.tick() == player.server.getTickCount()
                && last.pos().equals(pos);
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
        silent = null;
        answered = null;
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

    /** The loot of the take-down of the wrench at work is discarded until it is done. */
    public static void silence(ServerPlayer player) {
        silent = player;
        silentTick = player.server.getTickCount();
    }

    /** Whether drops are switched off for the take-down in progress. */
    public static boolean isSilencing() {
        ServerPlayer current = silent;
        return current != null && silentTick == current.server.getTickCount();
    }

    /** Whether loot read for {@code entity} now is a drop that was switched off. */
    public static boolean isSilenced(Entity entity) {
        return silent != null && silent == entity && isSilencing();
    }

    /**
     * Notes that {@code player} was allowed to take {@code pos} down in this tick: the items may be
     * out. Nothing is kept while nobody listens to placements.
     */
    public static void allowed(ServerLevel level, ServerPlayer player, BlockPos pos) {
        if (noting) {
            takeDown =
                    new TakeDown(level, player, level.getServer().getTickCount(), pos.immutable());
        }
    }

    /** Whether {@code pos} is the noted take-down of this player in this tick. */
    public static boolean noted(ServerLevel level, ServerPlayer player, BlockPos pos) {
        TakeDown last = takeDown;
        return last != null
                && last.level() == level
                && last.player() == player
                && last.tick() == level.getServer().getTickCount()
                && last.pos().equals(pos);
    }

    /** A note is good for one placement question only. */
    public static void used() {
        takeDown = null;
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

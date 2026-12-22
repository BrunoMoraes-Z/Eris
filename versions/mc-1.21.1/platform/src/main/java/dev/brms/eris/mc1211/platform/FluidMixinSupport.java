// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.SolidBucketItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Entry of the fluid and bucket Mixins into the bridge (ADR-039). Each hook switch is one volatile
 * handler field, null unless a plugin listens to an event that site can fire. A handler never
 * throws and never turns a "no" of the game or of a mod into a "yes".
 */
public final class FluidMixinSupport {

    /** NeoForge's fluid placement hook, after every listener. */
    public interface Place {
        /**
         * {@code placed} is about to be set at {@code pos} because of the fluid at {@code
         * liquidPos}. Returns the state to set; the one already there when a plugin refused it.
         */
        BlockState placed(ServerLevel level, BlockPos pos, BlockPos liquidPos, BlockState placed);
    }

    /** A flowing fluid about to spread. */
    public interface Flow {
        /** The fluid at {@code source} can flow towards {@code direction}: whether to refuse. */
        boolean flowRefused(ServerLevel level, BlockPos source, Direction direction);
    }

    /** A real player about to use a bucket. */
    public interface Bucket {
        /**
         * The game's guards passed for the bucket in {@code hand}, before anything changed.
         *
         * @param clickedHoldsIt whether the bucket's own test says the clicked block takes its
         *     content itself
         * @return true when a plugin refused it
         */
        boolean bucketRefused(
                ServerPlayer player,
                Level level,
                InteractionHand hand,
                BlockHitResult hit,
                boolean clickedHoldsIt);
    }

    private static volatile Place place;
    private static volatile Flow flow;
    private static volatile Bucket bucket;

    // Server thread only. Set by the flow Mixin with every downward decision it asks for, and
    // consumed by the source count that follows it in the same spread.
    private static boolean downRefused;

    // Server thread only: the player whose powder snow placement a plugin just refused.
    private static ServerPlayer refusedPlacer;

    private FluidMixinSupport() {}

    public static Place place() {
        return place;
    }

    public static Flow flow() {
        return flow;
    }

    public static Bucket bucket() {
        return bucket;
    }

    public static void set(Place placeHandler, Flow flowHandler, Bucket bucketHandler) {
        place = placeHandler;
        flow = flowHandler;
        bucket = bucketHandler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switches stay. */
    public static void clear(Object handler) {
        if (place == handler) {
            place = null;
        }
        if (flow == handler) {
            flow = null;
        }
        if (bucket == handler) {
            bucket = null;
        }
    }

    /** Records the decision on a downward flow. */
    public static void downRefused(boolean refused) {
        downRefused = refused;
    }

    /** Whether the downward flow just asked about was refused; forgets it. */
    public static boolean takeDownRefused(Level level) {
        if (!downRefused || FireMixinSupport.serverLevel(level) == null) {
            return false;
        }
        downRefused = false;
        return true;
    }

    /**
     * A bucket item is about to fill or empty: whether a plugin refused it. Real players only
     * (ADR-016). On a refusal the client, which predicted the action, is sent both blocks it could
     * have changed and its inventory again.
     */
    public static boolean bucketRefused(
            Bucket handler,
            ServerPlayer player,
            Level level,
            InteractionHand hand,
            BlockHitResult hit,
            boolean clickedHoldsIt) {
        ServerLevel server = FireMixinSupport.serverLevel(level);
        if (server == null) {
            return false;
        }
        // A plugin's own writes during the event must not become part of a mod's captured
        // placement, should a mod use a bucket from inside one.
        boolean capturing = server.captureBlockSnapshots;
        server.captureBlockSnapshots = false;
        boolean refused;
        try {
            refused = handler.bucketRefused(player, level, hand, hit, clickedHoldsIt);
        } finally {
            server.captureBlockSnapshots = capturing;
        }
        if (refused && player.connection != null) {
            BlockPos clicked = hit.getBlockPos();
            player.connection.send(new ClientboundBlockUpdatePacket(level, clicked));
            player.connection.send(
                    new ClientboundBlockUpdatePacket(level, clicked.relative(hit.getDirection())));
            player.containerMenu.sendAllDataToRemote();
        }
        return refused;
    }

    /** A plugin refused the block placement of {@code player}. */
    public static void placeRefused(Player player) {
        refusedPlacer =
                player instanceof ServerPlayer real && !(real instanceof FakePlayer) ? real : null;
    }

    /**
     * The end of a placement a player made with an item. {@code SolidBucketItem#useOn} puts the
     * empty bucket in the hand before NeoForge asks whether the block may be placed, and NeoForge's
     * cancel restores only the old stack, which left the hand: a refused powder snow bucket would
     * be lost. Only after a plugin's refusal is that stack put back.
     */
    public static void afterPlacement(InteractionResult result, UseOnContext context) {
        ServerPlayer player = refusedPlacer;
        if (player == null) {
            return;
        }
        refusedPlacer = null;
        if (result == InteractionResult.FAIL
                && context.getPlayer() == player
                && context.getItemInHand().getItem() instanceof SolidBucketItem) {
            player.setItemInHand(context.getHand(), context.getItemInHand());
            if (player.connection != null) {
                player.containerMenu.sendAllDataToRemote();
            }
        }
    }
}

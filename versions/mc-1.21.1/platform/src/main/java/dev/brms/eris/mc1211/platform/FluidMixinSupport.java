// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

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

        /**
         * A water, lava or powder snow bucket is about to be emptied into the cauldron at {@code
         * pos}, or an empty one filled from it, before anything changed (ADR-071).
         *
         * @param result the bucket that results
         * @return true when a plugin refused it
         */
        default boolean cauldronRefused(
                ServerPlayer player,
                Level level,
                InteractionHand hand,
                BlockPos pos,
                Direction face,
                Item result,
                boolean fill) {
            return false;
        }
    }

    private static volatile Place place;
    private static volatile Flow flow;
    private static volatile Bucket bucket;

    // Server thread only. Set by the flow Mixin with every downward decision it asks for, and
    // consumed by the source count that follows it in the same spread.
    private static boolean downRefused;

    // Server thread only: the click on a cauldron that is being handled, set while a plugin
    // listens to a bucket event. The game's bucket helpers do not know the clicked face.
    private static CauldronClick cauldronClick;

    /** The player, cauldron and face of the click being handled. */
    public record CauldronClick(Player player, Level level, BlockPos pos, Direction face) {}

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

    /** Sets the cauldron click being handled; returns the one noted before, to put back. */
    public static CauldronClick noteCauldronClick(CauldronClick click) {
        CauldronClick before = cauldronClick;
        cauldronClick = click;
        return before;
    }

    /**
     * The bucket event of a cauldron, asked by the game's bucket helpers: {@code null} to go on, or
     * what the helper answers instead. Only for the player, cauldron and click noted by {@link
     * #noteCauldronClick}: a caller of the helpers without a click has no face, as Paper's
     * overloads without a direction, and gets no event. A cancel passes to the block's default
     * interaction, as Paper, except when powder snow goes in or out ({@code powderSnow}, which
     * Paper does not ask about): a powder snow bucket places a block when used, so the click ends
     * there. A handler that changed the cauldron or what is about to be consumed ends the click
     * too.
     */
    public static ItemInteractionResult cauldronBucket(
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            ItemStack stack,
            Item result,
            boolean fill,
            boolean powderSnow) {
        Bucket handler = bucket;
        CauldronClick click = cauldronClick;
        if (handler == null
                || click == null
                || click.player() != player
                || click.level() != level
                || !click.pos().equals(pos)
                || !(player instanceof ServerPlayer real)) {
            return null;
        }
        ServerLevel server = FireMixinSupport.serverLevel(level);
        if (server == null) {
            return null;
        }
        BlockState state = server.getBlockState(pos);
        Item item = stack.getItem();
        int count = stack.getCount();
        boolean held = player.getItemInHand(hand) == stack;
        boolean capturing = server.captureBlockSnapshots;
        server.captureBlockSnapshots = false;
        boolean refused;
        try {
            refused = handler.cauldronRefused(real, level, hand, pos, click.face(), result, fill);
        } finally {
            server.captureBlockSnapshots = capturing;
        }
        boolean changed =
                !refused
                        && (server.getBlockState(pos) != state
                                || !LevelChangeMixinSupport.unchanged(
                                        player, hand, stack, item, count, held));
        if (!refused && !changed) {
            return null;
        }
        LevelChangeMixinSupport.resend(server, pos, player);
        return refused && !powderSnow
                ? ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
                : ItemInteractionResult.SUCCESS;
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
}

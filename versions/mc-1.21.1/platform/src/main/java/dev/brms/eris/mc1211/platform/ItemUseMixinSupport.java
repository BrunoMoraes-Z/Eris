// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Entry of the Mixins of entities and blocks turned into items (ADR-071 I4) into the bridge. Each
 * hook switch is one volatile handler field, null unless a plugin listens, so a site costs one
 * volatile read without plugins. A handler never throws and asks nothing inside a chunk promotion.
 * Player hooks are for real players (ADR-016).
 */
public final class ItemUseMixinSupport {

    /**
     * What the Mixins call; implemented by the bridge. Every question comes before a stack moves.
     */
    public interface Handler {
        /**
         * {@code player} is about to catch {@code entity} in the bucket in {@code hand}. Returns
         * the stack to hand over, {@code filled} itself when untouched, or null when nothing may
         * move.
         */
        ItemStack bucket(
                ServerPlayer player, InteractionHand hand, LivingEntity entity, ItemStack filled);

        /**
         * {@code player} is about to pick {@code drop} from the block at {@code pos}. Returns what
         * to drop, or null when nothing may move.
         */
        List<ItemStack> harvest(ServerPlayer player, Level level, BlockPos pos, ItemStack drop);

        /**
         * {@code player} is about to shear the block at {@code pos}. Returns what to drop, or null
         * when nothing may move.
         */
        List<ItemStack> shearBlock(
                ServerPlayer player,
                InteractionHand hand,
                Level level,
                BlockPos pos,
                ItemStack drop);

        /**
         * {@code player} is about to give {@code target} the name {@code name} with {@code tag},
         * which is a copy of the stack in hand in creative.
         */
        Naming name(
                ServerPlayer player,
                InteractionHand hand,
                ItemStack tag,
                LivingEntity target,
                Component name);

        /**
         * {@code player} is about to place {@code placed} against the {@code face} of the block at
         * {@code clicked}. Returns whether it may.
         */
        boolean place(
                ServerPlayer player,
                InteractionHand hand,
                Entity placed,
                BlockPos clicked,
                Direction face);

        /** {@code dropper} is about to drop {@code item}. Returns whether it may be added. */
        boolean drop(Entity dropper, ItemEntity item);
    }

    /**
     * The answer for one naming.
     *
     * @param refused nothing may change
     * @param edited a plugin changed who is named, the name or the persistence
     * @param entity who gets the name, when edited
     * @param name the name, null to clear it, when edited
     * @param persistent whether the mob must stay, when edited
     */
    public record Naming(
            boolean refused,
            boolean edited,
            LivingEntity entity,
            Component name,
            boolean persistent) {
        public static final Naming REFUSED = new Naming(true, false, null, null, false);
        public static final Naming UNEDITED = new Naming(false, false, null, null, false);
    }

    private static volatile Handler bucket;
    private static volatile Handler harvest;
    private static volatile Handler shear;
    private static volatile Handler naming;
    private static volatile Handler place;
    private static volatile Handler drop;

    // Server thread only: the player whose own stacks Eris is giving back, not an event.
    private static Entity quiet;

    private ItemUseMixinSupport() {}

    public static void set(
            Handler bucket,
            Handler harvest,
            Handler shear,
            Handler naming,
            Handler place,
            Handler drop) {
        ItemUseMixinSupport.bucket = bucket;
        ItemUseMixinSupport.harvest = harvest;
        ItemUseMixinSupport.shear = shear;
        ItemUseMixinSupport.naming = naming;
        ItemUseMixinSupport.place = place;
        ItemUseMixinSupport.drop = drop;
    }

    /** Removes {@code handler} only if it is the installed one. */
    public static void clear(Handler handler) {
        if (bucket == handler) {
            bucket = null;
        }
        if (harvest == handler) {
            harvest = null;
        }
        if (shear == handler) {
            shear = null;
        }
        if (naming == handler) {
            naming = null;
        }
        if (place == handler) {
            place = null;
        }
        if (drop == handler) {
            drop = null;
        }
    }

    /**
     * Whether {@code player} left, died or was kicked by the handler, and is then still waiting to
     * be removed (ADR-009 amendment I). A use refused for such a player must be consumed: the game
     * would go on to use the held stack.
     */
    public static boolean left(Player player) {
        return !player.isAlive()
                || player.isRemoved()
                || player instanceof ServerPlayer real
                        && (real.hasDisconnected() || ErisKickState.leaving(real));
    }

    /** The bucket handler, if {@code player} is one it asks about; else null. */
    public static Handler bucket(Player player) {
        return asked(bucket, player);
    }

    public static Handler harvest(Player player) {
        return asked(harvest, player);
    }

    public static Handler shear(Player player) {
        return asked(shear, player);
    }

    public static Handler naming(Player player) {
        return asked(naming, player);
    }

    public static Handler place(Player player) {
        return asked(place, player);
    }

    private static Handler asked(Handler handler, Player player) {
        return handler != null
                        && player instanceof ServerPlayer real
                        && !(player instanceof FakePlayer)
                        && real.server.isSameThread()
                ? handler
                : null;
    }

    /**
     * Whether {@code item}, which {@code dropper} is about to drop for a reason other than its
     * death, may be added to the world. Allocates nothing without a listener.
     */
    public static boolean mayDrop(Entity dropper, ItemEntity item) {
        Handler handler = drop;
        if (handler == null || dropper == quiet) {
            return true;
        }
        return handler.drop(dropper, item);
    }

    /** The drop handler, or null; for a site that has to make its item entities itself. */
    public static Handler drop() {
        return drop;
    }

    /**
     * {@code player} drops a stack Eris itself took out of its inventory to give it back: no
     * question, a refusal would lose the item.
     */
    public static void dropUnasked(ServerPlayer player, ItemStack stack) {
        Entity outer = quiet;
        quiet = player;
        try {
            player.spawnAtLocation(stack);
        } finally {
            quiet = outer;
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Entry of the cauldron, farmland, fluid level, sponge and sculk Mixins into the bridge (ADR-071).
 * Each hook switch is one volatile handler field, null unless a plugin listens, so a site costs one
 * volatile read without plugins. A handler never throws.
 */
public final class LevelChangeMixinSupport {

    /** Why a cauldron changes, the reasons of the game's own sites. */
    public enum Reason {
        BUCKET_FILL,
        BUCKET_EMPTY,
        BOTTLE_FILL,
        BOTTLE_EMPTY,
        BANNER_WASH,
        ARMOR_WASH,
        SHULKER_WASH,
        EXTINGUISH,
        NATURAL_FILL
    }

    public interface Cauldron {
        /**
         * The cauldron at {@code pos} is about to become {@code next}. Returns the state to write:
         * {@code next} itself, an edit, or null when a plugin refused it (or changed the block
         * itself while it was asked).
         */
        BlockState change(
                ServerLevel level, BlockPos pos, BlockState next, Entity entity, Reason reason);
    }

    public interface Moisture {
        /** The state to write, {@code next} itself or an edit; null when refused. */
        BlockState moisten(ServerLevel level, BlockPos pos, BlockState next);
    }

    public interface FluidLevel {
        /** As {@link Moisture#moisten}, for the level of a flowing fluid. */
        BlockState level(ServerLevel level, BlockPos pos, BlockState next);
    }

    public interface Sponge {
        /**
         * Runs the sponge's traversal at {@code pos}. Returns what the traversal answers: at most
         * one (the sponge itself) leaves it dry.
         */
        int absorb(ServerLevel level, BlockPos pos, Traversal traversal);
    }

    /** The sponge's own traversal with its own test, or a decorated one. */
    public interface Traversal {
        Predicate<BlockPos> own();

        int run(Predicate<BlockPos> test);
    }

    public interface Sculk {
        /** The charge the new cursor at {@code pos} gets; negative when refused. */
        int bloom(ServerLevel level, BlockPos pos, int charge);
    }

    private static volatile Cauldron cauldron;
    private static volatile Moisture moisture;
    private static volatile FluidLevel fluidLevel;
    private static volatile Sponge sponge;
    private static volatile Sculk sculk;

    // Server thread only, as only its refusals set it: the flow tick in hand was refused. Read by
    // the calls that follow the write in the same tick, the last of which clears it.
    private static boolean fluidRefused;

    // Server thread only: the level of the sculk catalyst that is adding charge right now.
    private static ServerLevel sculkLevel;

    private LevelChangeMixinSupport() {}

    public static Cauldron cauldron() {
        return cauldron;
    }

    public static Moisture moisture() {
        return moisture;
    }

    public static FluidLevel fluidLevel() {
        return fluidLevel;
    }

    public static Sponge sponge() {
        return sponge;
    }

    public static Sculk sculk() {
        return sculk;
    }

    public static void set(
            Cauldron cauldronHandler,
            Moisture moistureHandler,
            FluidLevel fluidLevelHandler,
            Sponge spongeHandler,
            Sculk sculkHandler) {
        cauldron = cauldronHandler;
        moisture = moistureHandler;
        fluidLevel = fluidLevelHandler;
        sponge = spongeHandler;
        sculk = sculkHandler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switches stay. */
    public static void clear(Object handler) {
        if (cauldron == handler) {
            cauldron = null;
        }
        if (moisture == handler) {
            moisture = null;
        }
        if (fluidLevel == handler) {
            fluidLevel = null;
        }
        if (sponge == handler) {
            sponge = null;
        }
        if (sculk == handler) {
            sculk = null;
        }
    }

    public static void fluidRefused() {
        fluidRefused = true;
    }

    public static boolean isFluidRefused() {
        return fluidRefused;
    }

    public static boolean takeFluidRefused() {
        boolean refused = fluidRefused;
        fluidRefused = false;
        return refused;
    }

    /** Sets the level a catalyst adds charge in; returns the one noted before. */
    public static ServerLevel noteSculk(ServerLevel level) {
        ServerLevel before = sculkLevel;
        sculkLevel = level;
        return before;
    }

    /** The noted level on its own thread, or null: a spreader does not know where it is. */
    public static ServerLevel sculkLevel() {
        ServerLevel level = sculkLevel;
        return level == null || FireMixinSupport.serverLevel(level) == null ? null : level;
    }

    /**
     * {@link Cauldron#change} for a site that moves no item: {@code next} without a listener or off
     * the server thread.
     */
    public static BlockState cauldronChange(
            Level level, BlockPos pos, BlockState next, Entity entity, Reason reason) {
        Cauldron handler = cauldron;
        if (handler == null) {
            return next;
        }
        ServerLevel server = FireMixinSupport.serverLevel(level);
        return server == null ? next : handler.change(server, pos, next, entity, reason);
    }

    /**
     * {@link Cauldron#change} for a player with an item, asked before anything moves. Refused too
     * when the handler changed what the interaction is about to consume: the stack in the hand (the
     * same object, item and count) or the player itself. The client is then sent the block and its
     * inventory again.
     */
    public static BlockState cauldronUse(
            Cauldron handler,
            Level level,
            BlockPos pos,
            BlockState next,
            Player player,
            InteractionHand hand,
            ItemStack stack,
            Reason reason) {
        ServerLevel server = FireMixinSupport.serverLevel(level);
        if (server == null) {
            return next;
        }
        Item item = stack.getItem();
        int count = stack.getCount();
        boolean held = player.getItemInHand(hand) == stack;
        BlockState result = handler.change(server, pos, next, player, reason);
        if (result != null && unchanged(player, hand, stack, item, count, held)) {
            return result;
        }
        resend(server, pos, player);
        return null;
    }

    /**
     * Whether what an interaction is about to consume is still there after a plugin's handler: the
     * player, and the stack in the hand (the same object, item and count).
     */
    static boolean unchanged(
            Player player,
            InteractionHand hand,
            ItemStack stack,
            Item item,
            int count,
            boolean held) {
        return player.isAlive()
                && !(player instanceof ServerPlayer real && real.hasDisconnected())
                && (!held || player.getItemInHand(hand) == stack)
                && stack.getItem() == item
                && stack.getCount() == count;
    }

    /** Sends the block and the inventory again to a player whose client predicted the change. */
    static void resend(ServerLevel level, BlockPos pos, Player player) {
        if (player instanceof ServerPlayer real && real.connection != null) {
            real.connection.send(
                    new net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket(
                            level, pos));
            real.containerMenu.sendAllDataToRemote();
        }
    }
}

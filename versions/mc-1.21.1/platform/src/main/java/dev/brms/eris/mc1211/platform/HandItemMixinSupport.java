// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.LecternMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingSwapItemsEvent;

/**
 * Entry of the Mixins of ADR-071 track I1 (hands, stands, frames, pots, lecterns and books) into
 * the bridge. Each switch is one volatile handler field, null unless a plugin listens. A handler
 * never throws.
 */
public final class HandItemMixinSupport {

    /** The slots {@code Inventory#pickSlot} swaps. */
    public record Pick(int target, int source) {}

    /** What the bridge does for a site. Every question comes before a stack moves. */
    public interface Handler {

        /** May cancel or edit {@code event}, which no mod has cancelled. */
        void swapHands(ServerPlayer player, LivingSwapItemsEvent.Hands event);

        /**
         * @return null when refused, else the slots to swap
         */
        Pick pickItem(ServerPlayer player, int source);

        boolean standRefused(
                ServerPlayer player,
                ArmorStand stand,
                EquipmentSlot slot,
                ItemStack held,
                InteractionHand hand);

        /**
         * @return null when refused, {@code held} when unchanged, else the stack to put in
         */
        ItemStack framePlace(
                ServerPlayer player, ItemFrame frame, ItemStack held, InteractionHand hand);

        /**
         * @return null when refused, the frame's own item when unchanged, else the new item
         */
        ItemStack frameRotate(ServerPlayer player, ItemFrame frame);

        /**
         * @return null when refused, the frame's own item when unchanged, else the item to drop
         */
        ItemStack frameRemove(ServerPlayer player, ItemFrame frame);

        boolean potRefused(
                ServerPlayer player,
                Level level,
                BlockPos pos,
                BlockState state,
                ItemStack item,
                boolean placing);

        /**
         * @return null when refused, {@code book} when unchanged, else the book to put in
         */
        ItemStack lecternInsert(ServerPlayer player, Level level, BlockPos pos, ItemStack book);

        /**
         * @return -1 when refused, else the page to show
         */
        int lecternPage(
                ServerPlayer player,
                LecternMenu menu,
                LecternBlockEntity lectern,
                int oldPage,
                int newPage);

        /**
         * @param slot the inventory slot of the book
         * @param book the stack in that slot, not yet changed
         * @param proposed what the game is about to make of it
         * @return null when refused, {@code proposed} when unchanged, else the stack to write
         */
        ItemStack editBook(
                ServerPlayer player, int slot, ItemStack book, ItemStack proposed, boolean signing);
    }

    private static volatile Handler swap;
    private static volatile Handler pick;
    private static volatile Handler stand;
    private static volatile Handler frame;
    private static volatile Handler pot;
    private static volatile Handler lecternInsert;
    private static volatile Handler lecternPage;
    private static volatile Handler book;

    private HandItemMixinSupport() {}

    public static Handler swap() {
        return swap;
    }

    public static Handler pick() {
        return pick;
    }

    public static Handler stand() {
        return stand;
    }

    public static Handler frame() {
        return frame;
    }

    public static Handler pot() {
        return pot;
    }

    public static Handler lecternInsert() {
        return lecternInsert;
    }

    public static Handler lecternPage() {
        return lecternPage;
    }

    public static Handler book() {
        return book;
    }

    /** Each argument is the handler of one site, or null while nobody listens to it. */
    public static void set(
            Handler swapHandler,
            Handler pickHandler,
            Handler standHandler,
            Handler frameHandler,
            Handler potHandler,
            Handler lecternInsertHandler,
            Handler lecternPageHandler,
            Handler bookHandler) {
        swap = swapHandler;
        pick = pickHandler;
        stand = standHandler;
        frame = frameHandler;
        pot = potHandler;
        lecternInsert = lecternInsertHandler;
        lecternPage = lecternPageHandler;
        book = bookHandler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switches stay. */
    public static void clear(Object handler) {
        if (swap == handler) {
            swap = null;
        }
        if (pick == handler) {
            pick = null;
        }
        if (stand == handler) {
            stand = null;
        }
        if (frame == handler) {
            frame = null;
        }
        if (pot == handler) {
            pot = null;
        }
        if (lecternInsert == handler) {
            lecternInsert = null;
        }
        if (lecternPage == handler) {
            lecternPage = null;
        }
        if (book == handler) {
            book = null;
        }
    }

    /**
     * The player a site asks about, or null: only a real player on the server thread is asked
     * about, never a mod's machine player or a client-side call.
     */
    public static ServerPlayer asked(Player player) {
        return player instanceof ServerPlayer server
                        && !(player instanceof FakePlayer)
                        && server.getServer().isSameThread()
                ? server
                : null;
    }

    /**
     * Whether the player can no longer act: dead, removed or disconnected, as a handler that kicked
     * or killed them leaves them. A disconnect saves the player at once, so nothing may move after.
     */
    public static boolean gone(ServerPlayer player) {
        return !player.isAlive()
                || player.isRemoved()
                || player.hasDisconnected()
                || ErisKickState.leaving(player);
    }

    /** {@link #asked(Player)} for a site that any living entity reaches. */
    public static ServerPlayer asked(LivingEntity entity) {
        return entity instanceof Player player ? asked(player) : null;
    }
}

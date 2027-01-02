// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import javax.annotation.Nullable;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.inventory.MerchantResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;

/**
 * Entry of the trade Mixins into the bridge (ADR-071 track I6). The plugins are asked before the
 * result slot gives anything; {@code onTake} then only acts on the answer. With no listener the
 * handler is null and every Mixin returns after one volatile read.
 */
public final class TradeMixinSupport {

    /** Implemented by the bridge; never throws. */
    public interface Handler {
        /** Asks about the take the game is about to make from {@code slot}. */
        Take ask(ServerPlayer player, MerchantMenu menu, MerchantResultSlot slot);
    }

    /**
     * The answer for one take.
     *
     * @param offer the offer that is paid and counted
     * @param countUse whether the uses of the offer go up
     * @param rewardTrade whether the villager rewards the trade
     * @param orb whether that reward may drop experience
     */
    public record Take(MerchantOffer offer, boolean countUse, boolean rewardTrade, boolean orb) {

        /** Nothing may be taken. */
        public static final Take REFUSED = new Take(null, false, false, false);
    }

    /** Implemented on the result slot by its Mixin: the answer waiting for {@code onTake}. */
    public interface Answered {
        void eris$answer(@Nullable Take take);
    }

    private static volatile Handler handler;

    /** The take {@code onTake} is carrying out, on the server thread. */
    private static Take running;

    private TradeMixinSupport() {}

    public static Handler handler() {
        return handler;
    }

    public static void handler(Handler value) {
        handler = value;
    }

    /** Whether the game may take from {@code slot}, asking the plugins where it is a trade. */
    public static boolean allow(Player player, Slot slot) {
        Handler current = handler;
        forget(slot); // an earlier answer belongs to an earlier take
        if (current == null
                || !(slot instanceof MerchantResultSlot result)
                || !(player instanceof ServerPlayer real)
                || !(real.containerMenu instanceof MerchantMenu menu)
                || menu.slots.size() <= 2
                || menu.getSlot(2) != slot) {
            return true;
        }
        Take take = current.ask(real, menu, result);
        if (take == Take.REFUSED) {
            return false;
        }
        ((Answered) result).eris$answer(take);
        return true;
    }

    /** Forgets the answer of a take that did not happen. */
    public static void forget(Slot slot) {
        if (slot instanceof Answered answered) {
            answered.eris$answer(null);
        }
    }

    /**
     * Whether {@code moveItemStackTo} would move any of {@code stack} into the slots {@code start}
     * to {@code end}: the game's two passes, without writing.
     */
    public static boolean hasRoom(MerchantMenu menu, ItemStack stack, int start, int end) {
        for (int i = start; i < end; i++) {
            Slot slot = menu.getSlot(i);
            ItemStack there = slot.getItem();
            if (there.isEmpty()) {
                if (slot.mayPlace(stack)) {
                    return true;
                }
            } else if (stack.isStackable()
                    && ItemStack.isSameItemSameComponents(stack, there)
                    && there.getCount() < slot.getMaxStackSize(there)) {
                return true;
            }
        }
        return false;
    }

    public static Take running() {
        return running;
    }

    /** Returns the take that was running before. */
    public static Take run(Take take) {
        Take before = running;
        running = take;
        return before;
    }
}

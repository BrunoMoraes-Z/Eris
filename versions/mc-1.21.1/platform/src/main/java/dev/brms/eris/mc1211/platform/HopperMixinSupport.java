// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * Entry of the hopper Mixins into the bridge (ADR-039). Each switch is one volatile handler field,
 * null unless a plugin listens to the event of that site. A handler never throws and never turns a
 * "no" of the game or of a mod into a "yes": it is only asked after a "yes", and can only refuse.
 */
public final class HopperMixinSupport {

    /** An automatic transfer the target has accepted in simulation. True refuses it. */
    public interface Move {
        /** A hopper, dropper or crafter pushes into the item handler next to it. */
        boolean pushRefused(
                BlockEntity source,
                Object destination,
                IItemHandler handler,
                ItemStack stack,
                int slot);

        /** A hopper or hopper minecart pulls from an item handler into {@code hopperSlot}. */
        boolean pullRefused(
                Hopper hopper,
                Object sourceOwner,
                IItemHandler handler,
                int handlerSlot,
                int hopperSlot,
                ItemStack simulated);

        /**
         * The same between game containers. {@code direction} is null for a pull and set for a
         * push, as in the game.
         */
        boolean containerRefused(
                Container source,
                Container destination,
                ItemStack stack,
                int slot,
                Direction direction);
    }

    /** A hopper or hopper minecart about to take an item entity. */
    public interface Pickup {
        boolean pickupRefused(Hopper hopper, ItemEntity item);

        /** {@code found} with the refused entities skipped, asking as each one is reached. */
        List<ItemEntity> asked(Hopper hopper, List<ItemEntity> found);
    }

    private static volatile Move move;
    private static volatile Pickup pickup;

    // Server thread only: the item that fell into a hopper, between the game's test that it
    // touches the hopper and its test that the hopper has room.
    private static HopperBlockEntity fallingInto;
    private static ItemEntity falling;

    private HopperMixinSupport() {}

    public static Move move() {
        return move;
    }

    public static Pickup pickup() {
        return pickup;
    }

    public static void set(Move moveHandler, Pickup pickupHandler) {
        move = moveHandler;
        pickup = pickupHandler;
        falling = null;
        fallingInto = null;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switches stay. */
    public static void clear(Object handler) {
        if (move == handler) {
            move = null;
        }
        if (pickup == handler) {
            pickup = null;
            falling = null;
            fallingInto = null;
        }
    }

    /** {@code item} touches {@code hopper}, which is enabled and off cooldown. */
    public static void falling(HopperBlockEntity hopper, ItemEntity item) {
        fallingInto = hopper;
        falling = item;
    }

    /** The item that fell into {@code hopper} and was not asked about yet, or null; forgets it. */
    public static ItemEntity takeFalling(HopperBlockEntity hopper) {
        if (fallingInto != hopper) {
            return null;
        }
        ItemEntity item = falling;
        fallingInto = null;
        falling = null;
        return item;
    }
}

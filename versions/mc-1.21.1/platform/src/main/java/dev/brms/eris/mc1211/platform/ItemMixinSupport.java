// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;

/**
 * Entry of the item entity Mixins into the bridge (ADR-044 sections 1 to 3). Each hook switch is
 * one volatile handler field, null unless a plugin listens. A handler never throws.
 */
public final class ItemMixinSupport {

    /** Two item entities that the game and the mods agreed to merge. */
    public interface Merge {
        /**
         * @param item the entity that disappears
         * @param target the entity that grows
         * @return true when a plugin refused it
         */
        boolean mergeRefused(ItemEntity item, ItemEntity target);
    }

    /** An item entity that reached its age limit and that no mod keeps. */
    public interface Despawn {
        /**
         * @return true when a plugin refused it
         */
        boolean despawnRefused(ItemEntity item);
    }

    /** An entity about to be added to the level it travels to. */
    public interface Travel {
        void travelling(Entity entity);
    }

    private static volatile Merge merge;
    private static volatile Despawn despawn;
    private static volatile Travel travel;

    private ItemMixinSupport() {}

    public static Merge merge() {
        return merge;
    }

    public static Despawn despawn() {
        return despawn;
    }

    public static Travel travel() {
        return travel;
    }

    public static void set(Merge mergeHandler, Despawn despawnHandler, Travel travelHandler) {
        merge = mergeHandler;
        despawn = despawnHandler;
        travel = travelHandler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switches stay. */
    public static void clear(Object handler) {
        if (merge == handler) {
            merge = null;
        }
        if (despawn == handler) {
            despawn = null;
        }
        if (travel == handler) {
            travel = null;
        }
    }

    /**
     * Whether the game may run its merge. The game goes on with the two stacks it read before the
     * question, so after an allow both entities must still be in the world with those very stacks,
     * still mergeable (a listener may have changed a stack in place). Anything else would make
     * items vanish, so it is answered "do not merge"; the game asks again at its next search.
     */
    public static boolean mergeAllowed(
            Merge handler,
            ItemEntity target,
            ItemStack targetStack,
            ItemEntity item,
            ItemStack itemStack) {
        if (FireMixinSupport.serverLevel(target.level()) == null) {
            return true;
        }
        // Removed by an earlier question of the same search: nothing left to ask about.
        if (target.isRemoved() || item.isRemoved()) {
            return false;
        }
        return !handler.mergeRefused(item, target)
                && !target.isRemoved()
                && !item.isRemoved()
                && target.getItem() == targetStack
                && item.getItem() == itemStack
                && ItemEntity.areMergable(targetStack, itemStack);
    }

    /** Whether a plugin refused the despawn; false off the server thread. */
    public static boolean despawnRefused(Despawn handler, ItemEntity item) {
        return FireMixinSupport.serverLevel(item.level()) != null && handler.despawnRefused(item);
    }
}

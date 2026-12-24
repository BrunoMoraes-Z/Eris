// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.Collection;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;

/**
 * Entry of {@code LivingDropsMixin} into the bridge (ADR-044 section 4): one volatile handler
 * field, null unless a plugin listens. The handler never throws.
 */
public final class DeathMixinSupport {

    /** The drops of a death, after every mod had its say. */
    public interface Drops {
        /**
         * @param drops the entities the game is about to add; the handler may change it
         * @param cancelled whether the game will add none of them
         */
        void dropping(LivingEntity entity, Collection<ItemEntity> drops, boolean cancelled);
    }

    private static volatile Drops drops;

    private DeathMixinSupport() {}

    public static Drops drops() {
        return drops;
    }

    public static void set(Drops handler) {
        drops = handler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switch stays. */
    public static void clear(Object handler) {
        if (drops == handler) {
            drops = null;
        }
    }
}

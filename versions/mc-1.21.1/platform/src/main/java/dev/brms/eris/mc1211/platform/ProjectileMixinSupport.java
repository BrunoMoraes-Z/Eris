// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.HitResult;

/**
 * Entry of the projectile Mixins into the bridge (ADR-065). Each switch is one volatile handler
 * field, null unless a plugin listens to that hook. A handler never throws.
 */
public final class ProjectileMixinSupport {

    public interface Hit {
        /**
         * The game posted its impact event of {@code projectile}; {@code byMod} is what the mods
         * answered. Called for every impact on the server thread while a plugin listens.
         *
         * @return the answer of the event: true makes the game skip the impact altogether, which is
         *     only right for a refused entity. A refused block is noted on the projectile
         */
        boolean impact(Projectile projectile, HitResult ray, boolean byMod);
    }

    /** What becomes of one projectile of a shot. */
    public enum Shot {
        GO,
        /** The shot ends; the game's projectile is not added. */
        REFUSED,
        /** A plugin added something else; the shot goes on without the game's projectile. */
        REPLACED
    }

    public interface Bow {
        /** {@code shooter} is about to add {@code projectile}, which is in no world yet. */
        Shot shoot(
                LivingEntity shooter,
                ItemStack weapon,
                ItemStack ammo,
                Projectile projectile,
                InteractionHand hand,
                float force);
    }

    private static volatile Hit hit;
    private static volatile Bow bow;

    private ProjectileMixinSupport() {}

    public static Hit hit() {
        return hit;
    }

    public static Bow bow() {
        return bow;
    }

    public static void set(Hit hitHandler, Bow bowHandler) {
        hit = hitHandler;
        bow = bowHandler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switch stays. */
    public static void clear(Object handler) {
        if (hit == handler) {
            hit = null;
        }
        if (bow == handler) {
            bow = null;
        }
    }
}

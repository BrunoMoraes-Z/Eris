// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.Map;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ThrownPotion;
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

    /**
     * What plugins decided about a splash.
     *
     * @param intensities who gets how much when a plugin edited the list, else null: the game's own
     */
    public record Splashed(boolean cancelled, Map<LivingEntity, Double> intensities) {
        public static final Splashed UNTOUCHED = new Splashed(false, null);
    }

    public interface Splash {
        /** A splash potion that is not water is about to act on what is around it. */
        Splashed splash(ThrownPotion potion, HitResult ray);
    }

    /** What becomes of the cloud of a lingering potion. */
    public enum Cloud {
        ADD,
        /** A plugin refused it: neither cloud nor particles. */
        CANCELLED,
        /** It has no effect and nobody asked for an empty one: no cloud. */
        EMPTY
    }

    public interface Lingering {
        /** {@code cloud} is complete and in no world yet; {@code hadEffects} is the potion's. */
        Cloud cloud(ThrownPotion potion, HitResult ray, AreaEffectCloud cloud, boolean hadEffects);
    }

    private static volatile Hit hit;
    private static volatile Bow bow;
    private static volatile Splash splash;
    private static volatile Lingering lingering;

    private ProjectileMixinSupport() {}

    public static Hit hit() {
        return hit;
    }

    public static Bow bow() {
        return bow;
    }

    public static Splash splash() {
        return splash;
    }

    public static Lingering lingering() {
        return lingering;
    }

    public static void set(
            Hit hitHandler, Bow bowHandler, Splash splashHandler, Lingering lingeringHandler) {
        hit = hitHandler;
        bow = bowHandler;
        splash = splashHandler;
        lingering = lingeringHandler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switch stays. */
    public static void clear(Object handler) {
        if (hit == handler) {
            hit = null;
        }
        if (bow == handler) {
            bow = null;
        }
        if (splash == handler) {
            splash = null;
        }
        if (lingering == handler) {
            lingering = null;
        }
    }
}

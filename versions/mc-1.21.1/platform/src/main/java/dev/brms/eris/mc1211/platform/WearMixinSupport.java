// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import javax.annotation.Nullable;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Entry of the wear and totem Mixins into the bridge (ADR-071 track I2). Each hook is one volatile
 * handler field, null unless a plugin listens. A handler never throws.
 */
public final class WearMixinSupport {

    /** {@link Shield#ticks}: nothing was asked, the game disables the shield as it would. */
    public static final int NOT_ASKED = -2;

    /** A refused cooldown or shield disable. */
    public static final int REFUSED = -1;

    public interface Damage {
        /**
         * The durability {@code stack} loses, given the game's {@code damage} after Unbreaking; 0
         * when refused.
         *
         * @param original the damage before Unbreaking
         */
        int damage(ItemStack stack, @Nullable LivingEntity holder, int damage, int original);
    }

    public interface Break {
        /** {@code stack} is about to break; it still holds its last item. */
        void broke(ItemStack stack, @Nullable LivingEntity holder);
    }

    public interface Cooldown {
        /** The ticks of a cooldown the game gives {@code ticks} for, or {@link #REFUSED}. */
        int ticks(ServerPlayer player, Item item, int ticks);
    }

    public interface Shield {
        /** The ticks the shield stays disabled, {@link #REFUSED} or {@link #NOT_ASKED}. */
        int ticks(Player player, LivingEntity attacker);
    }

    public interface Riptide {
        void launched(Player player, ItemStack trident, double x, double y, double z);
    }

    public interface Totem {
        /** Whether the totem in the hand may be used. */
        boolean allowed(LivingEntity entity, boolean offHand);

        /**
         * The entity is dying and no totem was offered: whether a plugin revived it. The revival
         * has happened when this answers true.
         */
        boolean revived(LivingEntity entity);
    }

    private static volatile Damage damage;
    private static volatile Break breaking;
    private static volatile Cooldown cooldown;
    private static volatile Shield shield;
    private static volatile Riptide riptide;
    private static volatile Totem totem;

    // Server thread only.
    private static int shieldTicks = NOT_ASKED;
    private static ItemStack brokenByEdit;

    private WearMixinSupport() {}

    public static void set(
            @Nullable Damage damageHandler,
            @Nullable Break breakHandler,
            @Nullable Cooldown cooldownHandler,
            @Nullable Shield shieldHandler,
            @Nullable Riptide riptideHandler,
            @Nullable Totem totemHandler) {
        damage = damageHandler;
        breaking = breakHandler;
        cooldown = cooldownHandler;
        shield = shieldHandler;
        riptide = riptideHandler;
        totem = totemHandler;
        if (damageHandler == null) {
            brokenByEdit = null;
        }
    }

    @Nullable
    public static Damage damage() {
        return damage;
    }

    @Nullable
    public static Break breaking() {
        return breaking;
    }

    @Nullable
    public static Cooldown cooldown() {
        return cooldown;
    }

    @Nullable
    public static Shield shield() {
        return shield;
    }

    @Nullable
    public static Riptide riptide() {
        return riptide;
    }

    @Nullable
    public static Totem totem() {
        return totem;
    }

    /** The ticks a plugin gave the shield being disabled; {@link #NOT_ASKED} outside of it. */
    public static int shieldTicks() {
        return shieldTicks;
    }

    /** Sets the note and returns the previous one, which the caller puts back. */
    public static int shieldTicks(int ticks) {
        int previous = shieldTicks;
        shieldTicks = ticks;
        return previous;
    }

    /** A plugin's edit of the damage is about to break {@code stack}. */
    public static void breakingByEdit(ItemStack stack) {
        brokenByEdit = stack;
    }

    /** Whether {@code stack} was emptied by a plugin's edit of its damage; forgets it. */
    public static boolean brokeByEdit(ItemStack stack) {
        if (brokenByEdit != stack) {
            return false;
        }
        brokenByEdit = null;
        return stack.isEmpty();
    }
}

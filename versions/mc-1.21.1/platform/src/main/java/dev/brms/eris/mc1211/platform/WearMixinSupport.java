// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import javax.annotation.Nullable;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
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
    }

    /** Switches off what {@code held} still holds; what a newer handler installed stays. */
    public static void clear(Object held) {
        set(
                damage == held ? null : damage,
                breaking == held ? null : breaking,
                cooldown == held ? null : cooldown,
                shield == held ? null : shield,
                riptide == held ? null : riptide,
                totem == held ? null : totem);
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

    /** Whether {@code stack} itself, not a copy, lies in the player's inventory. */
    public static boolean holds(Player player, ItemStack stack) {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            if (player.getInventory().getItem(slot) == stack) {
                return true;
            }
        }
        return false;
    }

    /**
     * The stack a thrown pearl is used up from, or {@code null} when none may fly. A handler of the
     * cooldown may have put an equal stack back into the hand (to edit it): the pearl then comes
     * out of that one. A stack that was emptied, or whose place holds something else, throws
     * nothing.
     *
     * @param asked the stack the use began with
     * @param count its size then
     */
    @Nullable
    public static ItemStack pearlSource(
            ItemStack asked, Player thrower, InteractionHand hand, int count) {
        if (asked.isEmpty()) {
            return null;
        }
        if (thrower.hasInfiniteMaterials() || holds(thrower, asked)) {
            return asked;
        }
        ItemStack now = thrower.getItemInHand(hand);
        return now.is(asked.getItem()) && now.getCount() == count ? now : null;
    }

    /**
     * Whether what a plugin was asked about may still be thrown: a handler may have emptied or
     * broken the stack, or taken it out of the inventory, where the game would leave the copy
     * behind.
     *
     * @param held whether the stack lay in the thrower's inventory before the question
     */
    public static boolean throwable(ItemStack stack, LivingEntity thrower, boolean held) {
        return !stack.isEmpty()
                && (!held
                        || !(thrower instanceof Player player)
                        || player.hasInfiniteMaterials()
                        || holds(player, stack));
    }
}

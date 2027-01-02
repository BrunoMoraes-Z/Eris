// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import javax.annotation.Nullable;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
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
    private static ItemStack heldTrident;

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
            heldTrident = null;
        }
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

    /** Whether a plugin listens to any of these hooks. */
    public static boolean listening() {
        return damage != null
                || breaking != null
                || cooldown != null
                || shield != null
                || riptide != null
                || totem != null;
    }

    /**
     * Whether {@code entity} is a player whose connection is gone. A handler that kicks saves and
     * removes the player at once: what the game would still do acts on an inventory already saved.
     */
    public static boolean gone(Entity entity) {
        return entity instanceof ServerPlayer player && player.hasDisconnected();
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

    /** The trident a plugin is being asked about lies in its holder's inventory. */
    public static void askedAboutHeld(ItemStack trident) {
        heldTrident = trident;
    }

    /**
     * Whether the trident may still fly: a handler of its damage may have emptied or broken it,
     * taken it out of the inventory (the game would then leave the copy behind) or kicked the
     * thrower. The game itself does none of this, so nothing changes without a listener.
     */
    public static boolean throwable(ItemStack trident, LivingEntity thrower) {
        boolean held = heldTrident == trident;
        if (held) {
            heldTrident = null;
        }
        if (!listening()) {
            return true;
        }
        if (trident.isEmpty() || gone(thrower)) {
            return false;
        }
        return !held
                || !(thrower instanceof Player player)
                || player.hasInfiniteMaterials()
                || holds(player, trident);
    }

    private static boolean holds(Player player, ItemStack stack) {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            if (player.getInventory().getItem(slot) == stack) {
                return true;
            }
        }
        return false;
    }
}

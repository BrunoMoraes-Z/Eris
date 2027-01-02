// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Entry of the Mixins of ADR-071 track I3 (shots) into the bridge. Each switch is one volatile
 * field, null unless a plugin listens to that hook. The handler never throws.
 */
public final class ShotMixinSupport {

    /** What becomes of a projectile a player is about to launch from an item. */
    public enum Launch {
        GO,
        /** Nothing is launched and nothing is used up. */
        REFUSED,
        /** It flies and the item stays. */
        KEEP
    }

    public interface Handler {
        /** {@code projectile} is in no world yet; {@code stack} is the item it comes from. */
        Launch launch(
                Player player,
                Entity projectile,
                ItemStack stack,
                InteractionHand hand,
                boolean elytraBoost);

        /** Whether {@code weapon} may take {@code arrow}. Must neither change nor consume. */
        boolean ready(Player player, ItemStack weapon, ItemStack arrow);

        /** Runs {@code load}, or not; answers what the game's own load would. */
        boolean load(LivingEntity shooter, ItemStack crossbow, BooleanSupplier load);

        /** The arrow count to write; the current one refuses the change. */
        int arrows(LivingEntity entity, int count);
    }

    private static volatile Handler launch;
    private static volatile Handler ready;
    private static volatile Handler load;
    private static volatile Handler arrows;

    // Server thread only.
    private static LivingEntity freeShooter;
    private static ItemStack accepted;
    private static boolean asking;
    // Of the lookup under way: the hand that held the weapon when it began, and whether a plugin
    // was asked since.
    private static InteractionHand holding;
    private static boolean asked;
    private static ItemStack lookupWeapon;
    private static Item lookupItem;

    private ShotMixinSupport() {}

    public static Handler launch() {
        return launch;
    }

    public static Handler ready() {
        return ready;
    }

    public static Handler load() {
        return load;
    }

    public static Handler arrows() {
        return arrows;
    }

    public static void set(
            Handler launchHandler,
            Handler readyHandler,
            Handler loadHandler,
            Handler arrowsHandler) {
        launch = launchHandler;
        ready = readyHandler;
        load = loadHandler;
        arrows = arrowsHandler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switch stays. */
    public static void clear(Handler handler) {
        if (launch == handler) {
            launch = null;
        }
        if (ready == handler) {
            ready = null;
        }
        if (load == handler) {
            load = null;
        }
        if (arrows == handler) {
            arrows = null;
        }
    }

    /**
     * The game's test of what {@code weapon} can take, with the plugins' answer. A lookup made from
     * inside a plugin's handler is the game's own. {@code begins} marks the first test of a lookup.
     */
    public static Predicate<ItemStack> filter(
            Player player, ItemStack weapon, Predicate<ItemStack> supported, boolean begins) {
        Handler hook = ready;
        if (hook == null || asking || player.level().isClientSide()) {
            return supported;
        }
        accepted = null;
        if (begins) {
            asked = false;
            lookupWeapon = weapon;
            lookupItem = weapon.getItem();
            holding =
                    player.getItemInHand(InteractionHand.MAIN_HAND) == weapon
                            ? InteractionHand.MAIN_HAND
                            : player.getItemInHand(InteractionHand.OFF_HAND) == weapon
                                    ? InteractionHand.OFF_HAND
                                    : null;
        }
        return candidate ->
                supported.test(candidate)
                        && !lost(player, weapon)
                        && ask(hook, player, weapon, candidate);
    }

    /**
     * A lookup starts: what one that ended in an exception left behind is forgotten. One made from
     * inside a plugin's handler leaves the record of the lookup it is asked from.
     */
    public static void starting() {
        if (!asking) {
            asked = false;
            lookupWeapon = null;
            accepted = null;
        }
    }

    /**
     * The item of {@code weapon} for the lookup under way. A handler that drops the weapon empties
     * the very stack the game goes on to read its item from, and casts.
     */
    public static Item weaponItem(ItemStack weapon, Item now) {
        return asked && weapon == lookupWeapon ? lookupItem : now;
    }

    /**
     * Whether a handler of this lookup took the player or the weapon away: there is nothing left to
     * shoot with, and nothing further to ask about.
     */
    private static boolean lost(Player player, ItemStack weapon) {
        return asked
                && (PluginSpawnRefusal.gone(player)
                        || weapon.isEmpty()
                        || holding != null && player.getItemInHand(holding) != weapon);
    }

    /** {@code ammo} is the game's creative fallback, which nobody is asked about. */
    public static void fallback(ItemStack ammo) {
        if (ready != null && !asking) {
            accepted = ammo;
        }
    }

    /**
     * What the lookup answers. A stack that is not the one accepted came from a mod ({@code
     * LivingGetProjectileEvent}), and is asked about too.
     */
    public static ItemStack answer(Player player, ItemStack weapon, ItemStack ammo) {
        Handler hook = ready;
        if (hook == null || asking || player.level().isClientSide()) {
            return ammo;
        }
        ItemStack known = accepted;
        accepted = null;
        lookupWeapon = null;
        // Nothing is left to shoot with, the creative fallback included.
        if (lost(player, weapon)) {
            accepted = null;
            return ItemStack.EMPTY;
        }
        // A copy of the stack accepted, as a quiver mod may answer, is the same question.
        if (ammo.isEmpty()
                || ammo == known
                || known != null && ItemStack.isSameItemSameComponents(ammo, known)
                || ask(hook, player, weapon, ammo)) {
            accepted = null;
            return ammo;
        }
        return ItemStack.EMPTY;
    }

    private static boolean ask(Handler hook, Player player, ItemStack weapon, ItemStack ammo) {
        asking = true;
        asked = true;
        try {
            boolean allowed = hook.ready(player, weapon, ammo) && !lost(player, weapon);
            if (allowed) {
                accepted = ammo;
            }
            return allowed;
        } finally {
            asking = false;
        }
    }

    /** Runs {@code load} so that what it draws for {@code shooter} costs nothing. */
    public static boolean loadFree(LivingEntity shooter, BooleanSupplier load) {
        LivingEntity before = freeShooter;
        freeShooter = shooter;
        try {
            return load.getAsBoolean();
        } finally {
            freeShooter = before;
        }
    }

    public static boolean drawsFree(LivingEntity shooter) {
        return freeShooter == shooter;
    }
}

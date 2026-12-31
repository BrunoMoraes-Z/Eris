// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DispenseItemBehavior;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;

/**
 * Entry of the dispenser, vault, trial spawner and block breaking Mixins into the bridge (ADR-071
 * I5). Each hook switch is one volatile handler field, null unless a plugin listens, so a site
 * costs one volatile read without plugins. A handler never throws.
 */
public final class MachineMixinSupport {

    /**
     * What the plugins decided about an armour dispense.
     *
     * @param refused nothing moves
     * @param replacement the stack to dress with instead, or null for the dispenser's own
     */
    public record Armor(boolean refused, ItemStack replacement) {}

    /** What the Mixins call; implemented by the bridge. */
    public interface Handler {
        /** An item of {@code slot} is about to be dispensed; true when refused. */
        boolean preDispenseRefused(
                ServerLevel level,
                BlockPos pos,
                DispenserBlockEntity blockEntity,
                int slot,
                ItemStack stack);

        /** An empty dispenser or dropper was triggered; false to keep it silent. */
        boolean failedEffect(ServerLevel level, BlockPos pos);

        /** {@code target} is about to be dressed with one of {@code stack}; null to go on. */
        Armor armor(BlockSource source, ItemStack stack, LivingEntity target);

        /**
         * A vault is about to take {@code key} and eject {@code items}. Returns the list to eject,
         * the same object when untouched, or null when nothing may move.
         */
        List<ItemStack> vaultLoot(
                ServerLevel level,
                BlockPos pos,
                Player player,
                ItemStack key,
                List<ItemStack> items);

        /** A trial spawner is about to eject {@code items}; null when nothing is ejected. */
        List<ItemStack> spawnerLoot(ServerLevel level, BlockPos pos, List<ItemStack> items);

        /** A vault is about to show {@code item}; null to keep what it shows. */
        ItemStack vaultDisplay(ServerLevel level, BlockPos pos, ItemStack item);

        /** The block at {@code pos} drops because of {@code source}; returns what to restore. */
        Object breaking(ServerLevel level, BlockPos pos, BlockPos source);

        /** Ends {@link #breaking}. */
        void broken(Object previous);
    }

    private static volatile Handler preDispense;
    private static volatile Handler failedDispense;
    private static volatile Handler armor;
    private static volatile Handler loot;
    private static volatile Handler display;
    private static volatile Handler breaking;

    // Server thread only.
    private static boolean keepSlot;
    private static boolean silent;
    private static BlockPos fluidSource;

    private MachineMixinSupport() {}

    public static Handler preDispense() {
        return preDispense;
    }

    public static Handler failedDispense() {
        return failedDispense;
    }

    public static Handler loot() {
        return loot;
    }

    public static Handler display() {
        return display;
    }

    public static Handler breaking() {
        return breaking;
    }

    public static boolean armorAsks() {
        return armor != null;
    }

    public static void set(
            Handler preDispenseHandler,
            Handler failedHandler,
            Handler armorHandler,
            Handler lootHandler,
            Handler displayHandler,
            Handler breakingHandler) {
        preDispense = preDispenseHandler;
        failedDispense = failedHandler;
        armor = armorHandler;
        loot = lootHandler;
        display = displayHandler;
        breaking = breakingHandler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switches stay. */
    public static void clear(Handler handler) {
        if (preDispense == handler) {
            preDispense = null;
        }
        if (failedDispense == handler) {
            failedDispense = null;
        }
        if (armor == handler) {
            armor = null;
        }
        if (loot == handler) {
            loot = null;
        }
        if (display == handler) {
            display = null;
        }
        if (breaking == handler) {
            breaking = null;
        }
    }

    /**
     * Forgets a refusal no dispenser took up (a mod that dressed an entity by itself). Called as a
     * dispense starts.
     */
    public static void dispenseStarted() {
        keepSlot = false;
    }

    /**
     * Whether the dispenser must leave its slot alone: the armour was refused, and a handler may
     * have written the slot.
     */
    public static boolean keepSlot() {
        boolean keep = keepSlot;
        keepSlot = false;
        return keep;
    }

    /** The decision for the click of an empty dispenser, kept for {@link #silent()}. */
    public static boolean failedEffect(ServerLevel level, BlockPos pos) {
        Handler handler = failedDispense;
        silent = handler != null && !handler.failedEffect(level, pos);
        return !silent;
    }

    /** Whether the last {@link #failedEffect} silenced the dispenser; reads it once. */
    public static boolean silent() {
        boolean was = silent;
        silent = false;
        return was;
    }

    /**
     * Asks before {@code target} is dressed from {@code stack}. True when the site is done:
     * refused, or the plugin's item took the place of the dispenser's, which then keeps its own.
     * False lets the game's code go on.
     *
     * @param own the behaviour that is running; an edited item with another one goes to that
     * @param fits whether the site's own test still holds for the target. A handler that dressed it
     *     itself would otherwise have its piece overwritten and lost
     * @param equip puts an edited stack on the target, or null when the site just goes on
     */
    public static boolean dressed(
            BlockSource source,
            ItemStack stack,
            LivingEntity target,
            DispenseItemBehavior own,
            BooleanSupplier fits,
            Consumer<ItemStack> equip) {
        Handler handler = armor;
        if (handler == null || DispenseScope.redispatching()) {
            return false;
        }
        Armor verdict = handler.armor(source, stack, target);
        if (verdict != null && verdict.refused() || !fits.getAsBoolean()) {
            keepSlot = true;
            return true;
        }
        if (verdict == null) {
            return false;
        }
        ItemStack edited = verdict.replacement();
        DispenseItemBehavior other = DispenserBlock.DISPENSER_REGISTRY.get(edited.getItem());
        if (other != DispenseItemBehavior.NOOP && other != own) {
            DispenseScope.enterRedispatch();
            try {
                other.dispense(source, edited);
            } finally {
                DispenseScope.exitRedispatch();
            }
            return true;
        }
        if (equip == null) {
            return false;
        }
        equip.accept(edited);
        return true;
    }

    /** The behaviour of worn items, for {@link #dressed}. */
    public static DispenseItemBehavior armorBehaviour() {
        return ArmorItem.DISPENSE_ITEM_BEHAVIOR;
    }

    /** Where a flowing fluid came from, while it asks the block it replaces to drop. */
    public static BlockPos fluidSource() {
        return fluidSource;
    }

    /** Sets {@link #fluidSource} and returns the one before. Server thread only. */
    public static BlockPos fluidSource(BlockPos source) {
        BlockPos before = fluidSource;
        fluidSource = source;
        return before;
    }
}

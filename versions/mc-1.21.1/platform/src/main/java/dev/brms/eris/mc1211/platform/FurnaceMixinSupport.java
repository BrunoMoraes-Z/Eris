// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;

/**
 * Entry of the furnace and brewing stand Mixins into the bridge (ADR-070, track B). Each switch is
 * one volatile handler field, null unless a plugin listens to the event of that site. A handler
 * never throws; a null answer leaves the game as it is.
 *
 * <p>The values carried from one injection of a tick to the next are static and belong to the
 * server thread: every one is written before it is read in the same call of the same method, and
 * writing them allocates nothing. {@code @Share} is avoided in the ticks because it may allocate
 * there.
 */
public final class FurnaceMixinSupport {

    /** The burn time the plugins decided, and whether the fuel stays. */
    public record BurnAnswer(int ticks, boolean keepFuel) {}

    /** The power a brewing stand takes from its fuel, and whether the fuel is used up. */
    public record FuelAnswer(int power, boolean consume) {}

    /** A brew: refused, or the places the plugins changed ({@code null} where the game brews). */
    public record BrewAnswer(boolean refused, ItemStack[] edits) {}

    public interface Burn {
        @Nullable
        BurnAnswer burn(AbstractFurnaceBlockEntity furnace, ItemStack fuel, int ticks);
    }

    public interface Fuel {
        @Nullable
        FuelAnswer fuel(BrewingStandBlockEntity stand, ItemStack fuel);
    }

    public interface Brew {
        @Nullable
        BrewAnswer brew(Level level, BlockPos pos, NonNullList<ItemStack> items);
    }

    /**
     * A finishing item: refused, or the stack the plugins put in place of the recipe's ({@code
     * null} where the game makes its own).
     */
    public record SmeltAnswer(boolean refused, ItemStack result) {}

    public interface Start {
        /** The cooking time of the item about to start, or a negative number to refuse. */
        int start(AbstractFurnaceBlockEntity furnace, RecipeHolder<?> recipe, int totalTicks);
    }

    public interface Smelt {
        @Nullable
        SmeltAnswer smelt(AbstractFurnaceBlockEntity furnace, RecipeHolder<?> recipe);
    }

    public interface Extract {
        /** The experience to award for one recipe. */
        int experience(Taking taking, int experience);
    }

    /** A player taking from a furnace output, noted around the award of the experience. */
    public record Taking(
            ServerPlayer player, AbstractFurnaceBlockEntity furnace, ItemStack item, int amount) {}

    private static volatile Burn burn;
    private static volatile Fuel fuel;
    private static volatile Brew brew;
    private static volatile Extract extract;
    private static volatile Start start;
    private static volatile Smelt smelt;

    // Server thread only, see the class comment.
    private static boolean keepFurnaceFuel;
    // -1 while no plugin changed the power: the game's value, a mod's change included, stands.
    private static int fuelPower = -1;
    private static boolean consumeFuel = true;
    private static ItemStack[] brewEdits;
    private static Taking taking;
    private static ItemStack smeltResult;
    // A block that was gone when a plugin's handler returned.
    private static BlockEntity removedByPlugin;

    private FurnaceMixinSupport() {}

    public static void set(Burn burnHandler, Fuel fuelHandler, Brew brewHandler, Extract xp) {
        burn = burnHandler;
        fuel = fuelHandler;
        brew = brewHandler;
        extract = xp;
    }

    public static void smelting(Start startHandler, Smelt smeltHandler) {
        start = startHandler;
        smelt = smeltHandler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switches stay. */
    public static void clear(Object handler) {
        if (burn == handler) {
            burn = null;
        }
        if (fuel == handler) {
            fuel = null;
        }
        if (brew == handler) {
            brew = null;
        }
        if (extract == handler) {
            extract = null;
        }
        if (start == handler) {
            start = null;
        }
        if (smelt == handler) {
            smelt = null;
        }
    }

    // --- burn -----------------------------------------------------------------------------

    /** The burn time of the fuel the furnace is about to light. */
    public static int burnTicks(AbstractFurnaceBlockEntity furnace, ItemStack stack, int ticks) {
        Burn handler = burn;
        BurnAnswer answer = handler == null ? null : handler.burn(furnace, stack, ticks);
        keepFurnaceFuel = answer != null && answer.keepFuel();
        if (handler != null) {
            noteRemoved(furnace);
        }
        return answer == null ? ticks : answer.ticks();
    }

    /** Whether the game should use up the fuel of the furnace that just lit. */
    public static boolean useFurnaceFuel(AbstractFurnaceBlockEntity furnace, boolean lit) {
        if (!keepFurnaceFuel) {
            return lit;
        }
        keepFurnaceFuel = false;
        if (lit) {
            // The skipped block is what marks the furnace as changed.
            furnace.setChanged();
        }
        return false;
    }

    /**
     * Whether a tick may still write its block state: a plugin may have removed the block while it
     * was asked, and the state the tick holds would put it back. Only what was noted when a handler
     * returned counts, so that the handler may have left since, and a block that a mod removes
     * during a tick behaves as without Eris.
     */
    public static boolean mayWriteState(BlockEntity block) {
        return block != removedByPlugin || !block.isRemoved();
    }

    /** Also for the brew start hook of {@code CookingMixinSupport}. */
    public static void noteRemoved(BlockEntity block) {
        removedByPlugin = block != null && block.isRemoved() ? block : null;
    }

    // --- smelting -------------------------------------------------------------------------

    public static boolean listensStart() {
        return start != null;
    }

    /** The cooking time of the item about to start, or a negative number to refuse the tick. */
    public static int startSmelt(
            AbstractFurnaceBlockEntity furnace, RecipeHolder<?> recipe, int totalTicks) {
        Start handler = start;
        if (handler == null) {
            return totalTicks;
        }
        int decided = handler.start(furnace, recipe, totalTicks);
        noteRemoved(furnace);
        return decided;
    }

    /** The plugins' answer for the item about to finish, or null to leave it to the game. */
    @Nullable
    public static SmeltAnswer smelt(AbstractFurnaceBlockEntity furnace, RecipeHolder<?> recipe) {
        smeltResult = null;
        Smelt handler = smelt;
        if (handler == null) {
            return null;
        }
        SmeltAnswer answer = handler.smelt(furnace, recipe);
        noteRemoved(furnace);
        if (answer != null) {
            smeltResult = answer.result();
        }
        return answer;
    }

    /** The stack the running smelt places, given the recipe's. */
    public static ItemStack smelted(ItemStack result) {
        ItemStack edited = smeltResult;
        if (edited == null) {
            return result;
        }
        smeltResult = null;
        return edited;
    }

    // --- brewing fuel ---------------------------------------------------------------------

    /** Whether the stand takes the blaze powder; the game has already tested that it is one. */
    public static boolean takeFuel(BrewingStandBlockEntity stand, ItemStack stack) {
        Fuel handler = fuel;
        FuelAnswer answer = handler == null ? null : handler.fuel(stand, stack);
        fuelPower = answer == null || answer.power() == 20 ? -1 : answer.power();
        consumeFuel = answer == null || answer.consume();
        if (handler != null) {
            noteRemoved(stand);
        }
        return answer == null || answer.power() > 0;
    }

    /** The fuel level to set, given the one the game and the mods decided. */
    public static int fuelPower(int power) {
        return fuelPower < 0 ? power : fuelPower;
    }

    public static boolean consumeFuel() {
        return consumeFuel;
    }

    // --- brew -----------------------------------------------------------------------------

    /** True refuses the brew before anything is taken. */
    public static boolean brewRefused(Level level, BlockPos pos, NonNullList<ItemStack> items) {
        Brew handler = brew;
        BrewAnswer answer = null;
        if (handler != null) {
            BlockEntity stand = level.getBlockEntity(pos);
            answer = handler.brew(level, pos, items);
            noteRemoved(stand);
        }
        brewEdits = answer == null ? null : answer.edits();
        return answer != null && answer.refused();
    }

    /** The plugins' stack for a place of the running brew, or null to brew as the game does. */
    @Nullable
    public static ItemStack brewed(int place) {
        ItemStack[] edits = brewEdits;
        if (edits == null) {
            return null;
        }
        if (place == edits.length - 1) {
            brewEdits = null;
        }
        return edits[place];
    }

    // --- extract --------------------------------------------------------------------------

    public static boolean listensExtract() {
        return extract != null;
    }

    /** Notes who takes from the output; returns the note that was there. */
    public static Taking taking(Taking next) {
        Taking previous = taking;
        taking = next;
        return previous;
    }

    /**
     * The experience of one recipe: {@code FurnaceExtractEvent} when a player is taking it, else
     * {@code BlockExpEvent} (a broken furnace), one of the two and never both.
     */
    public static int experience(ServerLevel level, int experience) {
        Taking now = taking;
        if (now == null) {
            return ExperienceMixinSupport.furnaceExperience(level, experience);
        }
        Extract handler = extract;
        if (handler == null) {
            return experience;
        }
        // A handler that awards a furnace's experience itself is not asked about that.
        taking = null;
        try {
            return handler.experience(now, experience);
        } finally {
            taking = now;
        }
    }
}

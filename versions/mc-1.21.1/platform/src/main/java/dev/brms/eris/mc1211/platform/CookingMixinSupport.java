// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Entry of the composter, brewing start, campfire and crafter Mixins into the bridge (ADR-071 I7).
 * Each hook switch is one volatile handler field, null unless a plugin listens, so a site costs one
 * volatile read without plugins. A handler never throws.
 */
public final class CookingMixinSupport {

    /** What the Mixins call; implemented by the bridge. */
    public interface Handler {
        /**
         * {@code entity} is about to compost {@code stack}. Returns whether the level rises, or
         * null when nothing may move.
         */
        Boolean entityCompost(
                Level level,
                BlockPos pos,
                BlockState state,
                ItemStack stack,
                Entity entity,
                float chance);

        /**
         * A composter is taking {@code stack} on a path nobody can refuse. Returns the chance the
         * game is to roll with.
         */
        float compost(
                LevelAccessor level,
                BlockPos pos,
                BlockState state,
                ItemStack stack,
                Entity entity,
                float chance);

        /**
         * A brewing stand with {@code fuel} is about to start a brew of {@code ticks}. Returns the
         * fuel level the game is to test, 0 when nothing may start, and passes the ticks to {@link
         * CookingMixinSupport#brewTimeAnswered}.
         */
        int brewStart(BrewingStandBlockEntity stand, int fuel);

        /**
         * {@code stack} is about to be put on a campfire for {@code ticks}. Returns the ticks, or a
         * negative number when nothing may move.
         */
        int campfireStart(
                CampfireBlockEntity campfire, LivingEntity entity, ItemStack stack, int ticks);

        /**
         * A campfire is about to turn {@code source} into {@code result}. Returns the stack to
         * drop, the same object when untouched, or null to keep the input.
         */
        ItemStack campfireCook(
                Level level,
                BlockPos pos,
                CampfireBlockEntity campfire,
                ItemStack source,
                ItemStack result);

        /** A crafter is about to craft {@code result}; null when refused. */
        ItemStack craft(ServerLevel level, BlockPos pos, RecipeHolder<?> recipe, ItemStack result);
    }

    /** The answer already given for the composter that {@code addItem} is about to fill. */
    private record Decided(LevelAccessor level, BlockPos pos, boolean raises) {}

    private static volatile Handler compost;
    private static volatile Handler cookStart;
    private static volatile Handler campfireCook;
    private static volatile Handler crafter;

    // Server thread only.
    private static Decided decided;
    private static ItemStack cooked;
    private static int brewTime;
    private static boolean silentCraft;

    private CookingMixinSupport() {}

    public static void set(
            Handler compost, Handler cookStart, Handler campfireCook, Handler crafter) {
        CookingMixinSupport.compost = compost;
        CookingMixinSupport.cookStart = cookStart;
        CookingMixinSupport.campfireCook = campfireCook;
        CookingMixinSupport.crafter = crafter;
    }

    /** Removes {@code handler} only if it is the installed one. */
    public static void clear(Handler handler) {
        if (compost == handler) {
            compost = null;
        }
        if (cookStart == handler) {
            cookStart = null;
        }
        if (campfireCook == handler) {
            campfireCook = null;
        }
        if (crafter == handler) {
            crafter = null;
        }
        decided = null;
        cooked = null;
        brewTime = 0;
        silentCraft = false;
    }

    // --- composter ------------------------------------------------------------------------

    /**
     * A player is about to compost, asked at the client side test of {@code useItemOn}. True skips
     * what that branch does: nothing is composted or consumed.
     */
    public static boolean playerRefused(
            Level level,
            BlockPos pos,
            BlockState state,
            ItemStack stack,
            Entity player,
            float chance) {
        Handler handler = compost;
        if (handler == null) {
            return false;
        }
        Boolean raises = handler.entityCompost(level, pos, state, stack, player, chance);
        if (raises == null) {
            return true;
        }
        decided = new Decided(level, pos.immutable(), raises);
        return false;
    }

    /** An entity inserts through {@code insertItem}; a value of 0 or less refuses. */
    public static float insertChance(
            LevelAccessor level,
            BlockPos pos,
            BlockState state,
            ItemStack stack,
            Entity entity,
            float chance) {
        Handler handler = compost;
        if (handler == null || chance <= 0 || !(level instanceof Level world)) {
            return chance;
        }
        Boolean raises = handler.entityCompost(world, pos, state, stack, entity, chance);
        if (raises == null) {
            return -1;
        }
        decided = new Decided(level, pos.immutable(), raises);
        return chance;
    }

    /** The chance {@code addItem} rolls with: above 1 always raises, below 0 never does. */
    public static float addChance(
            LevelAccessor level,
            BlockPos pos,
            BlockState state,
            ItemStack stack,
            Entity entity,
            float chance) {
        Decided answer = decided;
        if (answer != null) {
            decided = null;
            if (answer.level() == level && answer.pos().equals(pos)) {
                return answer.raises() ? 2 : -1;
            }
        }
        Handler handler = compost;
        return handler == null ? chance : handler.compost(level, pos, state, stack, entity, chance);
    }

    // --- brewing and campfire -------------------------------------------------------------

    public static int brewFuel(BrewingStandBlockEntity stand, int fuel) {
        // An answer a failed tick left behind belongs to no later brew.
        brewTime = 0;
        Handler handler = cookStart;
        return handler == null || fuel <= 0 ? fuel : handler.brewStart(stand, fuel);
    }

    /** The answer for the brew {@link #brewFuel} is letting start. */
    public static void brewTimeAnswered(int ticks) {
        brewTime = ticks;
    }

    public static int brewTime(int ticks) {
        int answer = brewTime;
        if (answer == 0) {
            return ticks;
        }
        brewTime = 0;
        return answer;
    }

    /** Whether a plugin listens to what is put on a campfire. */
    public static boolean listensCampfireStart() {
        return cookStart != null;
    }

    public static int campfireStart(
            CampfireBlockEntity campfire, LivingEntity entity, ItemStack stack, int ticks) {
        Handler handler = cookStart;
        return handler == null ? ticks : handler.campfireStart(campfire, entity, stack, ticks);
    }

    /** False keeps the input on the fire; an edited result waits for {@link #cooked}. */
    public static boolean campfireCooks(
            boolean enabled,
            Level level,
            BlockPos pos,
            CampfireBlockEntity campfire,
            ItemStack source,
            ItemStack result) {
        Handler handler = campfireCook;
        if (handler == null || !enabled) {
            return enabled;
        }
        ItemStack answer = handler.campfireCook(level, pos, campfire, source, result);
        if (answer == null) {
            return false;
        }
        cooked = answer == result ? null : answer;
        return true;
    }

    /** The stack the campfire drops: the plugins' one, if they set one. */
    public static ItemStack cooked(ItemStack result) {
        ItemStack edited = cooked;
        if (edited == null) {
            return result;
        }
        cooked = null;
        return edited;
    }

    // --- crafter --------------------------------------------------------------------------

    /** The assembled result; empty is the game's own "nothing is crafted". */
    public static ItemStack craft(
            ServerLevel level, BlockPos pos, RecipeHolder<?> recipe, ItemStack result) {
        silentCraft = false;
        Handler handler = crafter;
        if (handler == null) {
            return result;
        }
        ItemStack answer = handler.craft(level, pos, recipe, result);
        if (answer == null) {
            silentCraft = true;
            return ItemStack.EMPTY;
        }
        return answer;
    }

    /** Whether the failure sound follows: a refused craft is silent, as on Paper. */
    public static boolean craftFails() {
        boolean silent = silentCraft;
        silentCraft = false;
        return !silent;
    }
}

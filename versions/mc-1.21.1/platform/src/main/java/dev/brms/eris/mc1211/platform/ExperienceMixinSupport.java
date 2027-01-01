// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantedItemInUse;

/**
 * Entry of the experience Mixins into the bridge (ADR-071 track X1). Each hook switch is one
 * volatile handler field, null unless a plugin listens. A handler never throws.
 */
public final class ExperienceMixinSupport {

    public interface Cooldown {
        /** The ticks the player waits for the next orb, given the game's. */
        int ticks(ServerPlayer player, int ticks);
    }

    public interface Gain {
        /** The experience the orb is about to give, given what is left of it. */
        int amount(ServerPlayer player, ExperienceOrb orb, int amount);
    }

    public interface Mend {
        /**
         * The durability to restore, given the game's {@code repair}; negative when nothing may be
         * mended and the player keeps the {@code experience}.
         *
         * @param possible the durability that {@code experience} could restore
         */
        int repair(
                ServerPlayer player,
                ExperienceOrb orb,
                ItemStack stack,
                Optional<EnchantedItemInUse> picked,
                int experience,
                int possible,
                int repair);
    }

    public interface Level {
        /**
         * @param oldLevel {@code Integer.MIN_VALUE} on the first record of a player object
         */
        void changed(ServerPlayer player, int oldLevel, int newLevel);
    }

    public interface OrbMerge {
        /** Whether the game may merge {@code source} into {@code target}. */
        boolean allowed(ExperienceOrb target, ExperienceOrb source);
    }

    public interface BlockExperience {
        /** The experience to drop at {@code pos}. */
        int amount(ServerLevel level, BlockPos pos, int amount);
    }

    private static volatile Cooldown cooldown;
    private static volatile Gain gain;
    private static volatile Mend mend;
    private static volatile Level level;
    private static volatile OrbMerge orbMerge;
    private static volatile BlockExperience block;

    // Server thread only: the repair in hand was refused. A field, so that the repair allocates
    // nothing: a refusal answers 0, which ends the game's recursion, so one flag is enough.
    private static boolean mendRefused;

    /** The most a handler is asked about one orb's mend, so that an edit cannot recurse deep. */
    private static final int MEND_QUESTIONS = 64;

    // Server thread only: the questions of the mend in hand, and whether it has to end.
    private static int mendQuestions;
    private static boolean mendEnded;

    // Server thread only: the grindstone inputs a take is consuming while its event runs.
    private static Container consuming;

    // Server thread only: the furnace whose stored recipes pay right now.
    private static BlockPos furnace;

    private ExperienceMixinSupport() {}

    public static void set(
            Cooldown cooldownHandler,
            Gain gainHandler,
            Mend mendHandler,
            Level levelHandler,
            OrbMerge mergeHandler,
            BlockExperience blockHandler) {
        cooldown = cooldownHandler;
        gain = gainHandler;
        mend = mendHandler;
        level = levelHandler;
        orbMerge = mergeHandler;
        block = blockHandler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switches stay. */
    public static void clear(Object handler) {
        if (cooldown == handler) {
            cooldown = null;
        }
        if (gain == handler) {
            gain = null;
        }
        if (mend == handler) {
            mend = null;
        }
        if (level == handler) {
            level = null;
        }
        if (orbMerge == handler) {
            orbMerge = null;
        }
        if (block == handler) {
            block = null;
        }
    }

    @Nullable
    public static Cooldown cooldown() {
        return cooldown;
    }

    @Nullable
    public static Gain gain() {
        return gain;
    }

    @Nullable
    public static Mend mend() {
        return mend;
    }

    @Nullable
    public static Level level() {
        return level;
    }

    @Nullable
    public static OrbMerge orbMerge() {
        return orbMerge;
    }

    public static void mendRefused(boolean refused) {
        mendRefused = refused;
    }

    public static boolean mendRefused() {
        return mendRefused;
    }

    /** An orb starts to mend: nothing is left over of an earlier one. */
    public static void newMend() {
        mendQuestions = 0;
        mendEnded = false;
    }

    /** Whether the mend in hand may still ask; counts the question. */
    public static boolean mayAskMend() {
        return !mendEnded && ++mendQuestions <= MEND_QUESTIONS;
    }

    /** The game would go on mending for nothing: the next item is not asked about nor mended. */
    public static void endMend() {
        mendEnded = true;
    }

    /** Marks the inputs a take is consuming; returns the mark that was there. */
    public static Container consuming(Container inputs) {
        Container previous = consuming;
        consuming = inputs;
        return previous;
    }

    public static boolean isConsuming(Container inputs) {
        return inputs == consuming;
    }

    public static boolean listensBlock() {
        return block != null;
    }

    /** Notes the furnace that pays its recipes; returns the note that was there. */
    public static BlockPos furnace(BlockPos next) {
        BlockPos previous = furnace;
        furnace = next;
        return previous;
    }

    /** The experience of one recipe of the noted furnace, when no player takes its output. */
    public static int furnaceExperience(ServerLevel level, int amount) {
        BlockExperience handler = block;
        BlockPos pos = furnace;
        if (handler == null || pos == null) {
            return amount;
        }
        return handler.amount(level, pos, amount);
    }
}

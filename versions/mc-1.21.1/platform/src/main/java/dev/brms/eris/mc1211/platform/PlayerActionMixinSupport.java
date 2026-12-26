// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.mojang.datafixers.util.Either;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundRemoveMobEffectPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SuspiciousStewItem;
import net.minecraft.world.item.component.SuspiciousStewEffects;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Entry of the consume and bed Mixins into the bridge (ADR-043 sections 4 and 5). Each hook switch
 * is one volatile handler field, null unless a plugin listens. Every method requires a real player
 * (not a {@link FakePlayer}) on the server thread. A handler never throws: it answers with the
 * game's own behaviour.
 */
public final class PlayerActionMixinSupport {

    /** A real player is about to finish using up an item. */
    public interface Consume {
        /** What the plugins want, or null to leave the use as it is. */
        Meal ask(ServerPlayer player, ItemStack stack, boolean offHand);
    }

    /**
     * The answer for one finished use.
     *
     * @param refused the use stops and nothing is consumed
     * @param used the stack that acts instead of the real one, or null
     * @param replacement what the hand holds afterwards, or null for the game's own result
     */
    public record Meal(boolean refused, ItemStack used, ItemStack replacement) {}

    /** A real player tries to sleep, or a sleeping one is about to get up. */
    public interface Beds {
        /**
         * @param result what the game and the mods decided
         * @param vanilla what the game decided before the mods
         */
        Either<Player.BedSleepingProblem, Unit> enter(
                ServerPlayer player,
                BlockPos bed,
                Either<Player.BedSleepingProblem, Unit> result,
                Either<Player.BedSleepingProblem, Unit> vanilla);

        /** Whether a plugin keeps the player asleep. */
        boolean stay(ServerPlayer player);
    }

    private static volatile Consume consume;
    private static volatile Beds beds;
    private static volatile Beds leave;

    private PlayerActionMixinSupport() {}

    public static Consume consume() {
        return consume;
    }

    /** The handler of bed entry. */
    public static Beds beds() {
        return beds;
    }

    /** The handler of leaving a bed. */
    public static Beds leave() {
        return leave;
    }

    public static void set(Consume consumeHandler, Beds enterHandler, Beds leaveHandler) {
        consume = consumeHandler;
        beds = enterHandler;
        leave = leaveHandler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switches stay. */
    public static void clear(Object handler) {
        if (consume == handler) {
            consume = null;
        }
        if (beds == handler) {
            beds = null;
        }
        if (leave == handler) {
            leave = null;
        }
    }

    private static ServerPlayer realPlayer(LivingEntity entity) {
        if (!(entity instanceof ServerPlayer player) || player instanceof FakePlayer) {
            return null;
        }
        return FireMixinSupport.serverLevel(player.level()) == null ? null : player;
    }

    /**
     * The guard of {@code LivingEntity#completeUsingItem}, which is true at this point: asks the
     * plugins, keeps their answer for the two later hooks of the same call and says whether the
     * item still gets used.
     */
    public static boolean completeUse(Consume handler, LivingEntity entity, LocalRef<Meal> meal) {
        ServerPlayer player = realPlayer(entity);
        if (player == null) {
            return true;
        }
        ItemStack used = player.getUseItem();
        boolean offHand = player.getUsedItemHand() == InteractionHand.OFF_HAND;
        ServerLevel level = player.serverLevel();
        boolean capturing = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        Meal answer;
        try {
            answer = handler.ask(player, used, offHand);
        } finally {
            level.captureBlockSnapshots = capturing;
        }
        // A plugin may have stopped the use or started another one: then nothing is used up.
        boolean stopped = !player.isUsingItem() || player.getUseItem() != used;
        if ((answer != null && answer.refused()) || stopped) {
            if (!stopped) {
                player.stopUsingItem();
            }
            resend(player, used);
            return false;
        }
        meal.set(answer != null ? answer : new Meal(false, null, null));
        return true;
    }

    /**
     * A use the plugins were asked about is over and the hand is written. The client predicted the
     * game's result, and a stack equal to the old one is not sent again by itself, so the inventory
     * goes again, as on Paper.
     */
    public static void completedUse(LivingEntity entity, Meal meal) {
        ServerPlayer player = realPlayer(entity);
        if (player == null) {
            return;
        }
        player.containerMenu.sendAllDataToRemote();
        if (meal.used() != null || meal.replacement() != null) {
            player.resetSentInfo();
        }
    }

    /** The client used the item by itself: inventory, health, food and stew effects go again. */
    private static void resend(ServerPlayer player, ItemStack used) {
        player.containerMenu.sendAllDataToRemote();
        player.resetSentInfo();
        if (used.getItem() instanceof SuspiciousStewItem) {
            List<SuspiciousStewEffects.Entry> effects =
                    used.getOrDefault(
                                    DataComponents.SUSPICIOUS_STEW_EFFECTS,
                                    SuspiciousStewEffects.EMPTY)
                            .effects();
            for (SuspiciousStewEffects.Entry entry : effects) {
                player.connection.send(
                        new ClientboundRemoveMobEffectPacket(player.getId(), entry.effect()));
            }
            for (MobEffectInstance effect : player.getActiveEffects()) {
                player.connection.send(
                        new ClientboundUpdateMobEffectPacket(player.getId(), effect, false));
            }
        }
    }

    /** The answer of {@code EventHooks#canPlayerStartSleeping} after the plugins. */
    public static Either<Player.BedSleepingProblem, Unit> bedEnter(
            Beds handler,
            ServerPlayer player,
            BlockPos bed,
            Either<Player.BedSleepingProblem, Unit> result,
            Either<Player.BedSleepingProblem, Unit> vanilla) {
        ServerPlayer real = realPlayer(player);
        if (real == null) {
            return result;
        }
        ServerLevel level = real.serverLevel();
        boolean capturing = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        try {
            return handler.enter(real, bed, result, vanilla);
        } finally {
            level.captureBlockSnapshots = capturing;
        }
    }

    /** Whether a plugin keeps this sleeping player in bed. */
    public static boolean stayInBed(Beds handler, ServerPlayer player) {
        ServerPlayer real = realPlayer(player);
        if (real == null || !real.isSleeping()) {
            return false;
        }
        ServerLevel level = real.serverLevel();
        boolean capturing = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        try {
            return handler.stay(real);
        } finally {
            level.captureBlockSnapshots = capturing;
        }
    }
}

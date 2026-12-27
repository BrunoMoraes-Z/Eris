// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.bridge.GameModeChange;
import dev.brms.eris.bridge.HealthRegain;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * Entry of the game mode, food and health Mixins into the bridge (ADR-043 sections 2 and 3). Each
 * hook switch is one volatile handler field, null unless a plugin listens. Every method requires a
 * server level on the server thread; the player hooks also require a player that is not a {@link
 * FakePlayer} (ADR-016). A handler never throws: it answers with the game's own value.
 */
public final class PlayerStateMixinSupport {

    /** A real player's game mode is about to change. */
    public interface GameModes {
        /** Notes why the change that follows was asked for. */
        void cause(ServerPlayer player, GameModeChange.Cause cause);

        /** NeoForge is about to post {@code event}: the pending note belongs to it, or to none. */
        void claim(PlayerEvent.PlayerChangeGameModeEvent event, ServerPlayer player);

        /**
         * @param result what NeoForge decided, null when a mod cancelled
         * @return true when a plugin refused the change
         */
        boolean refused(
                PlayerEvent.PlayerChangeGameModeEvent event, ServerPlayer player, GameType result);

        /** The player already had the mode asked for: no event, and the note is dropped. */
        void unchanged();
    }

    /** A real player's food level is about to change. */
    public interface Food {
        /** The answer of {@link #decide} that leaves the change to the game's own call. */
        int UNCHANGED = -1;

        /** The answer of {@link #decide} that stops the change. */
        int REFUSED = -2;

        /**
         * @param proposed the level the game would set, before its own limit
         * @param item the eaten stack, or null
         * @return {@link #UNCHANGED}, {@link #REFUSED} or the new level, 0 to 20
         */
        int decide(ServerPlayer player, int proposed, ItemStack item);
    }

    /** A living entity is about to regain health. */
    public interface Heals {
        /** Notes why the heal that follows happens. */
        void cause(LivingEntity entity, HealthRegain.Cause cause, boolean fast);

        /** NeoForge is about to post {@code event}: the pending note belongs to it, or to none. */
        void claim(LivingHealEvent event);

        /** The heal of {@code entity} is over: a note no event took is dropped. */
        void forget(LivingEntity entity);

        /**
         * @param amount the amount after {@code LivingHealEvent}, 0 when a mod cancelled it
         * @return the amount the game heals; 0 for a refusal
         */
        float amount(LivingHealEvent event, float amount);
    }

    private static volatile GameModes gameModes;
    private static volatile Food food;
    private static volatile Heals heals;

    private PlayerStateMixinSupport() {}

    public static GameModes gameModes() {
        return gameModes;
    }

    public static Food food() {
        return food;
    }

    public static Heals heals() {
        return heals;
    }

    public static void set(GameModes modeHandler, Food foodHandler, Heals healHandler) {
        gameModes = modeHandler;
        food = foodHandler;
        heals = healHandler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switches stay. */
    public static void clear(Object handler) {
        if (gameModes == handler) {
            gameModes = null;
        }
        if (food == handler) {
            food = null;
        }
        if (heals == handler) {
            heals = null;
        }
    }

    /** {@code player} when it is a real player on the server thread, else null. */
    private static ServerPlayer realPlayer(Player player) {
        if (!(player instanceof ServerPlayer server) || server instanceof FakePlayer) {
            return null;
        }
        return FireMixinSupport.serverLevel(server.level()) == null ? null : server;
    }

    /** Notes the cause of the {@code setGameMode} call that follows. */
    public static void gameModeCause(
            GameModes handler, ServerPlayer player, GameModeChange.Cause cause) {
        ServerPlayer real = realPlayer(player);
        if (real != null) {
            handler.cause(real, cause);
        }
    }

    /** NeoForge built the game mode event and is about to post it. */
    public static void gameModeAsked(
            GameModes handler, PlayerEvent.PlayerChangeGameModeEvent event) {
        ServerPlayer real = realPlayer(event.getEntity());
        if (real != null) {
            handler.claim(event, real);
        }
    }

    /** The answer of {@code CommonHooks#onChangeGameType} after the plugins. */
    public static GameType gameMode(
            GameModes handler, PlayerEvent.PlayerChangeGameModeEvent event, GameType result) {
        ServerPlayer real = realPlayer(event.getEntity());
        if (real == null) {
            return result;
        }
        ServerLevel level = real.serverLevel();
        // A plugin's own block writes must not become part of the item use that changed the mode.
        boolean capturing = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        try {
            return handler.refused(event, real, result) ? null : result;
        } finally {
            level.captureBlockSnapshots = capturing;
        }
    }

    /** {@code onChangeGameType} answered without an event: the player has that mode already. */
    public static void gameModeUnchanged(GameModes handler, Player player) {
        if (realPlayer(player) != null) {
            handler.unchanged();
        }
    }

    /**
     * The player is about to eat an item: whether the game's own call runs. A changed level is
     * applied here through {@link FoodData#eat(FoodProperties)}, keeping the item's saturation.
     */
    public static boolean itemMeal(
            Food handler, Player player, FoodData data, FoodProperties food, ItemStack stack) {
        ServerPlayer real = realPlayer(player);
        if (real == null) {
            return true;
        }
        int old = data.getFoodLevel();
        int decision = ask(handler, real, old + food.nutrition(), stack);
        if (decision == Food.UNCHANGED) {
            return true;
        }
        if (decision != Food.REFUSED) {
            data.eat(
                    new FoodProperties(
                            decision - old,
                            food.saturation(),
                            food.canAlwaysEat(),
                            food.eatSeconds(),
                            food.usingConvertsTo(),
                            food.effects()));
        }
        // The client ate by itself: the game sends the health packet again.
        real.resetSentInfo();
        return false;
    }

    /**
     * Cake and the saturation effect: whether the game's own call runs. A changed level is applied
     * here, with the saturation computed from the difference.
     */
    public static boolean meal(
            Food handler, Player player, FoodData data, int nutrition, float saturationModifier) {
        ServerPlayer real = realPlayer(player);
        if (real == null) {
            return true;
        }
        int old = data.getFoodLevel();
        int decision = ask(handler, real, old + nutrition, null);
        if (decision == Food.UNCHANGED) {
            return true;
        }
        if (decision != Food.REFUSED) {
            data.eat(decision - old, saturationModifier);
        }
        real.resetSentInfo();
        return false;
    }

    /** The level exhaustion is about to set; the current level for a refusal. */
    public static int exhaustion(Food handler, Player player, FoodData data, int level) {
        ServerPlayer real = realPlayer(player);
        if (real == null) {
            return level;
        }
        int decision = ask(handler, real, level, null);
        if (decision == Food.UNCHANGED) {
            return level;
        }
        return decision == Food.REFUSED ? data.getFoodLevel() : decision;
    }

    private static int ask(Food handler, ServerPlayer player, int proposed, ItemStack item) {
        ServerLevel level = player.serverLevel();
        boolean capturing = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        try {
            return handler.decide(player, proposed, item);
        } finally {
            level.captureBlockSnapshots = capturing;
        }
    }

    /** Notes the cause of the {@code heal} call that follows. */
    public static void healCause(
            Heals handler, LivingEntity entity, HealthRegain.Cause cause, boolean fast) {
        if (FireMixinSupport.serverLevel(entity.level()) != null) {
            handler.cause(entity, cause, fast);
        }
    }

    /** NeoForge built the heal event and is about to post it. */
    public static void healAsked(Heals handler, LivingHealEvent event) {
        if (FireMixinSupport.serverLevel(event.getEntity().level()) != null) {
            handler.claim(event);
        }
    }

    /** The answer of {@code EventHooks#onLivingHeal} after the plugins. */
    public static float heal(Heals handler, LivingHealEvent event, float amount) {
        ServerLevel level = FireMixinSupport.serverLevel(event.getEntity().level());
        if (level == null) {
            return amount;
        }
        boolean capturing = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        try {
            return handler.amount(event, amount);
        } finally {
            level.captureBlockSnapshots = capturing;
        }
    }
}

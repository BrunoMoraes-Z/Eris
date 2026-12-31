// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.FoodChange;
import dev.brms.eris.bridge.GameModeChange;
import dev.brms.eris.bridge.GameModeKind;
import dev.brms.eris.bridge.HealthRegain;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.PlayerStateMixinSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * The game mode, food and health hooks of ADR-043 (sections 2 and 3), decided at the action site
 * after every mod had its say, so a cancel is final. Each switch ({@link PlayerStateMixinSupport})
 * is on only while a plugin listens to its event.
 *
 * <p>A cause note is one main-thread record per hook, written while the hook has a subscriber. The
 * NeoForge event built next takes it, before any listener runs, or drops it when the entity or the
 * server tick differs; a nested change inside a listener therefore cannot take it away. Claimed
 * notes are keyed by the identity of their event until the event's method returns.
 */
final class ErisPlayerStateHooks
        implements PlayerStateMixinSupport.GameModes,
                PlayerStateMixinSupport.Food,
                PlayerStateMixinSupport.Heals {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<GameModeChange> modeHook;
    private final SimpleHookPoint<FoodChange> foodHook;
    private final SimpleHookPoint<HealthRegain> healHook;
    private final ActivatingHookPoint<GameModeChange> modeActive;
    private final ActivatingHookPoint<FoodChange> foodActive;
    private final ActivatingHookPoint<HealthRegain> healActive;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // Guarded by this.
    private boolean closed;

    // Main thread only: the pending notes, and those an event has taken.
    private ServerPlayer modePlayer;
    private GameModeChange.Cause modeCause;
    private int modeTick;
    private final Claims<GameModeChange.Cause> modeClaims = new Claims<>();
    private LivingEntity healEntity;
    private HealthRegain.Cause healCause;
    private boolean healFast;
    private int healTick;
    private final Claims<HealthRegain.Cause> healClaims = new Claims<>();

    /** The notes of the events being posted, the innermost last. */
    private static final class Claims<C> {

        record Claim<C>(Object event, C cause, boolean fast, int tick) {}

        private final List<Claim<C>> claims = new ArrayList<>(2);

        /** Adds a claim; those of earlier ticks are of events that never came back. */
        void push(Object event, C cause, boolean fast, int tick) {
            claims.removeIf(claim -> claim.tick() != tick);
            claims.add(new Claim<>(event, cause, fast, tick));
        }

        /** The claim of exactly this event, removed; null when it has none. */
        Claim<C> take(Object event) {
            for (int i = claims.size() - 1; i >= 0; i--) {
                if (claims.get(i).event() == event) {
                    return claims.remove(i);
                }
            }
            return null;
        }

        void clear() {
            claims.clear();
        }
    }

    ErisPlayerStateHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.modeHook = new SimpleHookPoint<>("player.gameModeChange", logger);
        this.foodHook = new SimpleHookPoint<>("player.foodChange", logger);
        this.healHook = new SimpleHookPoint<>("entity.regainHealth", logger);
        this.modeActive = new ActivatingHookPoint<>(modeHook, this::sync);
        this.foodActive = new ActivatingHookPoint<>(foodHook, this::sync);
        this.healActive = new ActivatingHookPoint<>(healHook, this::sync);
    }

    HookPoint<GameModeChange> gameModeChange() {
        return modeActive;
    }

    HookPoint<FoodChange> foodChange() {
        return foodActive;
    }

    HookPoint<HealthRegain> regainHealth() {
        return healActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        PlayerStateMixinSupport.set(
                modeHook.hasSubscribers() ? this : null,
                foodHook.hasSubscribers() ? this : null,
                healHook.hasSubscribers() ? this : null);
    }

    synchronized void close() {
        closed = true;
        PlayerStateMixinSupport.clear(this);
        modePlayer = null;
        healEntity = null;
        modeClaims.clear();
        healClaims.clear();
    }

    private int tick() {
        // Not the game time: it stands still under /tick freeze.
        return bridge.server().getTickCount();
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris " + what + " hook failed and was skipped (the game goes on): " + t);
        }
    }

    @Override
    public void cause(ServerPlayer player, GameModeChange.Cause cause) {
        modePlayer = player;
        modeCause = cause;
        modeTick = tick();
    }

    @Override
    public void claim(PlayerEvent.PlayerChangeGameModeEvent event, ServerPlayer player) {
        if (modePlayer == player && modeTick == tick()) {
            modeClaims.push(event, modeCause, false, modeTick);
        }
        modePlayer = null;
    }

    @Override
    public void unchanged() {
        modePlayer = null;
    }

    @Override
    public boolean refused(
            PlayerEvent.PlayerChangeGameModeEvent event, ServerPlayer player, GameType result) {
        try {
            // Taken even when nothing fires: the event is done with.
            Claims.Claim<GameModeChange.Cause> claim = modeClaims.take(event);
            if (result == null
                    || result == event.getCurrentGameMode()
                    || !modeHook.hasSubscribers()) {
                return false;
            }
            GameModeChange payload =
                    new GameModeChange(
                            bridge.wrap(player),
                            kind(result),
                            claim == null ? GameModeChange.Cause.UNKNOWN : claim.cause());
            PromotionGuard.fire(modeHook, payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("game mode", t);
            return false;
        }
    }

    @Override
    public int decide(ServerPlayer player, int proposed, ItemStack item) {
        try {
            if (!foodHook.hasSubscribers()) {
                return UNCHANGED;
            }
            FoodChange payload =
                    new FoodChange(
                            bridge.wrap(player),
                            proposed,
                            item == null ? null : () -> bridge.itemCodec().snapshot(item.copy()));
            foodHook.fire(payload);
            if (payload.cancelled()) {
                return REFUSED;
            }
            int level = payload.foodLevel();
            return level == proposed ? UNCHANGED : Math.max(0, Math.min(20, level));
        } catch (Throwable t) {
            failed("food", t);
            return UNCHANGED;
        }
    }

    @Override
    public void cause(LivingEntity entity, HealthRegain.Cause cause, boolean fast) {
        healEntity = entity;
        healCause = cause;
        healFast = fast;
        healTick = tick();
    }

    @Override
    public void claim(LivingHealEvent event) {
        if (healEntity == event.getEntity() && healTick == tick()) {
            healClaims.push(event, healCause, healFast, healTick);
        }
        healEntity = null;
    }

    @Override
    public void forget(LivingEntity entity) {
        if (healEntity == entity) {
            healEntity = null;
        }
    }

    @Override
    public float amount(LivingHealEvent event, float amount) {
        try {
            Claims.Claim<HealthRegain.Cause> claim = healClaims.take(event);
            LivingEntity entity = event.getEntity();
            // As on Paper: something is healed, by a living entity that is in the world.
            if (!(amount > 0)
                    || !entity.isAddedToLevel()
                    || !(entity.getHealth() > 0)
                    || !healHook.hasSubscribers()) {
                return amount;
            }
            HealthRegain payload =
                    new HealthRegain(
                            bridge.living(entity),
                            amount,
                            claim == null ? HealthRegain.Cause.CUSTOM : claim.cause(),
                            claim != null && claim.fast());
            PromotionGuard.fire(healHook, payload);
            if (payload.cancelled()) {
                return 0;
            }
            float changed = (float) payload.amount();
            // Also turns a NaN into "nothing".
            return changed > 0 ? changed : 0;
        } catch (Throwable t) {
            failed("health", t);
            return amount;
        }
    }

    private static GameModeKind kind(GameType type) {
        return switch (type) {
            case CREATIVE -> GameModeKind.CREATIVE;
            case ADVENTURE -> GameModeKind.ADVENTURE;
            case SPECTATOR -> GameModeKind.SPECTATOR;
            default -> GameModeKind.SURVIVAL;
        };
    }
}

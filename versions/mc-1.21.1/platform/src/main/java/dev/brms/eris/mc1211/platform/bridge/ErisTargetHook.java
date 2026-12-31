// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityTarget;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.TargetMixinSupport;
import java.util.Optional;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;

/**
 * The mob target hook of ADR-052. Server thread; an extra event is a bug (a plugin reads any reason
 * but {@code TEMPT} as "no longer lured"), so every silent case exits before anything is built.
 */
final class ErisTargetHook implements TargetMixinSupport.Handler {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<EntityTarget> target;
    private boolean failed;

    ErisTargetHook(
            ErisGameBridge bridge, System.Logger logger, SimpleHookPoint<EntityTarget> target) {
        this.bridge = bridge;
        this.logger = logger;
        this.target = target;
    }

    private static boolean onServerThread(Entity entity) {
        return entity.level() instanceof ServerLevel level && level.getServer().isSameThread();
    }

    @Override
    public void decide(LivingChangeTargetEvent event) {
        try {
            if (!(event.getEntity() instanceof Mob mob) || !onServerThread(mob)) {
                return;
            }
            // Taken before any other exit and before a plugin runs: a note never outlives its
            // decision.
            EntityTarget.Reason noted =
                    TargetMixinSupport.takeNote(mob, event.getOriginalAboutToBeSetTarget());
            if (!target.hasSubscribers() || event.isCanceled() || TargetMixinSupport.writing(mob)) {
                return;
            }
            LivingEntity next = event.getNewAboutToBeSetTarget();
            boolean behavior =
                    event.getTargetType()
                            == LivingChangeTargetEvent.LivingTargetType.BEHAVIOR_TARGET;
            if (!behavior && next == mob.getTarget()
                    || next instanceof FakePlayer
                    || noted == null && !mob.isAddedToLevel()) {
                return;
            }
            EntityTarget payload =
                    new EntityTarget(
                            bridge.entity(mob),
                            next == null ? Optional.empty() : Optional.of(bridge.entity(next)),
                            noted != null ? noted : reasonOf(mob, next, behavior));
            PromotionGuard.fire(target, payload);
            if (payload.cancelled() || mob.isRemoved()) {
                event.setCanceled(true);
            } else if (payload.targetChanged()) {
                LivingEntity replaced = living(payload.target());
                if (replaced != null && replaced.isRemoved()) {
                    event.setCanceled(true);
                } else {
                    event.setNewAboutToBeSetTarget(replaced);
                }
            }
        } catch (Throwable t) {
            failed(t);
        }
    }

    /** The reason of a change no Mixin named. */
    private static EntityTarget.Reason reasonOf(Mob mob, LivingEntity next, boolean behavior) {
        if (next == null) {
            LivingEntity old = mob.getTarget();
            return old != null && old.isAlive()
                    ? EntityTarget.Reason.FORGOT_TARGET
                    : EntityTarget.Reason.TARGET_DIED;
        }
        return behavior ? TargetMixinSupport.closest(next) : EntityTarget.Reason.UNKNOWN;
    }

    /** The game entity a plugin named, or null when a mob cannot target it. */
    private static LivingEntity living(Optional<EntityBridge> named) {
        return named.orElse(null) instanceof McEntity wrapper
                        && wrapper.handle() instanceof LivingEntity living
                ? living
                : null;
    }

    @Override
    public Player tempted(Mob mob, Player player) {
        try {
            EntityTarget payload = tempt(mob, player);
            if (payload == null) {
                return player;
            }
            if (payload.cancelled() || mob.isRemoved()) {
                return null;
            }
            return payload.targetChanged() ? follower(payload) : player;
        } catch (Throwable t) {
            failed(t);
            return player;
        }
    }

    @Override
    public boolean remembers(Mob mob, Brain<?> brain, Player player) {
        try {
            EntityTarget payload = tempt(mob, player);
            if (payload == null) {
                return true;
            }
            // A cancel leaves the memory as it was, as on Paper.
            if (payload.cancelled() || mob.isRemoved()) {
                return false;
            }
            if (!payload.targetChanged()) {
                return true;
            }
            LivingEntity named = living(payload.target());
            // A removed replacement counts as a cancel: the memory stays.
            if (named != null && named.isRemoved()) {
                return false;
            }
            Player replaced = follower(payload);
            if (replaced != null) {
                brain.setMemory(MemoryModuleType.TEMPTING_PLAYER, replaced);
            } else {
                brain.eraseMemory(MemoryModuleType.TEMPTING_PLAYER);
            }
            return false;
        } catch (Throwable t) {
            failed(t);
            return true;
        }
    }

    /** The plugins' answer on a temptation, or null when nothing fires. */
    private EntityTarget tempt(Mob mob, Player player) {
        if (!target.hasSubscribers()
                || !(player instanceof ServerPlayer)
                || player instanceof FakePlayer
                || !onServerThread(mob)) {
            return null;
        }
        EntityTarget payload =
                new EntityTarget(
                        bridge.entity(mob),
                        Optional.of(bridge.entity(player)),
                        EntityTarget.Reason.TEMPT);
        PromotionGuard.fire(target, payload);
        return payload;
    }

    /** Only a player can tempt. */
    private static Player follower(EntityTarget payload) {
        return living(payload.target()) instanceof ServerPlayer player && !player.isRemoved()
                ? player
                : null;
    }

    private void failed(Throwable t) {
        if (!failed) {
            failed = true;
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris target hook failed and was skipped (the game goes on): " + t);
        }
    }
}

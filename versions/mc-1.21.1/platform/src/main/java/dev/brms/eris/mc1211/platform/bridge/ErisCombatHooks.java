// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.CloudApply;
import dev.brms.eris.bridge.CombatHooks;
import dev.brms.eris.bridge.ExplosionPrime;
import dev.brms.eris.bridge.FireworkExplode;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.Knockback;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.PlayerVelocity;
import dev.brms.eris.bridge.PotionEffectChange;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.EffectMixinSupport;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * The one {@link CombatHooks} of the platform. The effect and cloud hooks (ADR-071 track B2) are
 * fired here by the effect Mixins, all on the server thread; a change made on another one (a mob
 * spawned during world generation) asks nobody. The blast and push hooks (track B3) are {@link
 * ErisBlastHooks}.
 */
final class ErisCombatHooks implements CombatHooks, EffectMixinSupport.Handler {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final ErisBlastHooks blasts;
    private final SimpleHookPoint<PotionEffectChange> effect;
    private final SimpleHookPoint<CloudApply> cloudApply;
    private final ActivatingHookPoint<PotionEffectChange> effectActive;
    private final ActivatingHookPoint<CloudApply> cloudActive;
    // Server thread: the changes being asked about, as (entity, effect type) pairs. A handler that
    // changes the same effect of the same entity is not asked about it again (ADR-070 rule 6).
    private final List<Object> asking = new ArrayList<>();
    private boolean failed;
    // Guarded by this.
    private boolean closed;

    ErisCombatHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.blasts = new ErisBlastHooks(bridge, logger);
        this.effect = new SimpleHookPoint<>("entity.effect", logger);
        this.cloudApply = new SimpleHookPoint<>("entity.cloudApply", logger);
        this.effectActive = new ActivatingHookPoint<>(effect, this::sync);
        this.cloudActive = new ActivatingHookPoint<>(cloudApply, this::sync);
    }

    @Override
    public HookPoint<PotionEffectChange> effect() {
        return effectActive;
    }

    @Override
    public HookPoint<CloudApply> cloudApply() {
        return cloudActive;
    }

    @Override
    public HookPoint<ExplosionPrime> explosionPrime() {
        return blasts.explosionPrime();
    }

    @Override
    public HookPoint<FireworkExplode> fireworkExplode() {
        return blasts.fireworkExplode();
    }

    @Override
    public HookPoint<Knockback> knockback() {
        return blasts.knockback();
    }

    @Override
    public HookPoint<PlayerVelocity> velocity() {
        return blasts.velocity();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.Resurrect> resurrect() {
        return bridge.wear().resurrect();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.BodyArrows> bodyArrows() {
        return bridge.shots().bodyArrows();
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        boolean any = effect.hasSubscribers() || cloudApply.hasSubscribers();
        EffectMixinSupport.set(any ? this : null);
    }

    synchronized void close() {
        closed = true;
        EffectMixinSupport.clear(this);
        blasts.close();
    }

    @Override
    public boolean onServerThread() {
        return bridge.server().isSameThread();
    }

    @Override
    public boolean hearsClouds() {
        return cloudApply.hasSubscribers();
    }

    /** Whether a change of this entity is one plugins hear about. */
    private boolean asked(LivingEntity entity) {
        return effect.hasSubscribers()
                && !EffectMixinSupport.silent()
                && entity.level() instanceof ServerLevel level
                && level.getServer().isSameThread()
                && !(entity instanceof FakePlayer);
    }

    private boolean inFlight(LivingEntity entity, MobEffect type) {
        for (int i = 0; i < asking.size(); i += 2) {
            if (asking.get(i) == entity && asking.get(i + 1) == type) {
                return true;
            }
        }
        return false;
    }

    @Override
    public EffectMixinSupport.Verdict add(
            LivingEntity entity, MobEffectInstance current, MobEffectInstance next) {
        try {
            if (!asked(entity) || inFlight(entity, next.getEffect().value())) {
                return EffectMixinSupport.Verdict.UNCHANGED;
            }
            // As Paper: whether the game's merge of the two would change the old effect.
            boolean override = current != null && new MobEffectInstance(current).update(next);
            PotionEffectChange change =
                    new PotionEffectChange(
                            bridge.living(entity),
                            Optional.ofNullable(current).map(McLivingEntity::info),
                            Optional.of(McLivingEntity.info(next)),
                            EffectMixinSupport.take(),
                            current == null
                                    ? PotionEffectChange.Action.ADDED
                                    : PotionEffectChange.Action.CHANGED,
                            override);
            fire(entity, next.getEffect().value(), change);
            if (change.cancelled()) {
                return EffectMixinSupport.Verdict.REFUSED;
            }
            if (change.override() == override) {
                return EffectMixinSupport.Verdict.UNCHANGED;
            }
            return change.override()
                    ? EffectMixinSupport.Verdict.OVERRIDE
                    : EffectMixinSupport.Verdict.KEEP;
        } catch (Throwable t) {
            failed("add", t);
            return EffectMixinSupport.Verdict.UNCHANGED;
        }
    }

    @Override
    public boolean remove(
            LivingEntity entity,
            MobEffectInstance instance,
            PotionEffectChange.Cause cause,
            boolean cleared) {
        try {
            MobEffect type = instance.getEffect().value();
            if (!asked(entity) || inFlight(entity, type)) {
                return true;
            }
            PotionEffectChange change =
                    new PotionEffectChange(
                            bridge.living(entity),
                            Optional.of(McLivingEntity.info(instance)),
                            Optional.empty(),
                            cause,
                            cleared
                                    ? PotionEffectChange.Action.CLEARED
                                    : PotionEffectChange.Action.REMOVED,
                            // As Paper, which marks every removal as overriding.
                            true);
            fire(entity, type, change);
            return !change.cancelled();
        } catch (Throwable t) {
            failed("remove", t);
            return true;
        }
    }

    private void fire(LivingEntity entity, MobEffect type, PotionEffectChange change) {
        int depth = asking.size();
        asking.add(entity);
        asking.add(type);
        int note = EffectMixinSupport.suspend();
        try {
            PromotionGuard.fire(effect, change);
        } finally {
            EffectMixinSupport.end(note);
            while (asking.size() > depth) {
                asking.remove(asking.size() - 1);
            }
        }
    }

    @Override
    public List<LivingEntity> cloud(AreaEffectCloud cloud, List<LivingEntity> targets) {
        try {
            if (!cloudApply.hasSubscribers()
                    || PromotionGuard.active()
                    || !(cloud.level() instanceof ServerLevel level)
                    || !level.getServer().isSameThread()) {
                return targets;
            }
            List<LivingEntityBridge> offered = new ArrayList<>(targets.size());
            Map<LivingEntityBridge, LivingEntity> games = new IdentityHashMap<>();
            for (LivingEntity target : targets) {
                LivingEntityBridge wrapped = bridge.living(target);
                offered.add(wrapped);
                games.put(wrapped, target);
            }
            CloudApply event = new CloudApply(bridge.entity(cloud), offered);
            int note = EffectMixinSupport.suspend();
            try {
                cloudApply.fire(event);
            } finally {
                EffectMixinSupport.end(note);
            }
            if (event.cancelled() || cloud.isRemoved()) {
                return List.of();
            }
            List<LivingEntity> kept = new ArrayList<>(targets.size());
            for (LivingEntityBridge wrapped : event.targets()) {
                LivingEntity target = games.get(wrapped);
                if (target != null && !target.isRemoved()) {
                    kept.add(target);
                }
            }
            return kept;
        } catch (Throwable t) {
            failed("cloud", t);
            return targets;
        }
    }

    private void failed(String what, Throwable t) {
        if (!failed) {
            failed = true;
            logger.log(System.Logger.Level.WARNING, "Eris effect hook failed: " + what, t);
        }
    }
}

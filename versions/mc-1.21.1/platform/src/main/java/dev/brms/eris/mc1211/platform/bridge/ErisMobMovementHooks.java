// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.CreeperIgnite;
import dev.brms.eris.bridge.EndermanEscape;
import dev.brms.eris.bridge.EndermanStare;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityToggle;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.HorseJump;
import dev.brms.eris.bridge.MobAnger;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.PoseChange;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.MobMovementMixinSupport;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.ZombifiedPiglin;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * The movement state hooks of ADR-071 track E2. Every question is asked on the server thread, of an
 * entity that is in its level, outside a chunk promotion. Otherwise the game goes on as without a
 * listener.
 */
final class ErisMobMovementHooks implements MobMovementMixinSupport.Handler {

    private final ErisGameBridge bridge;
    private final SimpleHookPoint<EntityToggle> glideHook;
    private final SimpleHookPoint<EntityToggle> swimHook;
    private final SimpleHookPoint<PoseChange> poseHook;
    private final SimpleHookPoint<HorseJump> horseJumpHook;
    private final SimpleHookPoint<CreeperIgnite> igniteHook;
    private final SimpleHookPoint<MobAnger> angerHook;
    private final SimpleHookPoint<EndermanStare> stareHook;
    private final SimpleHookPoint<EndermanEscape> escapeHook;
    private final ActivatingHookPoint<EntityToggle> glideActive;
    private final ActivatingHookPoint<EntityToggle> swimActive;
    private final ActivatingHookPoint<PoseChange> poseActive;
    private final ActivatingHookPoint<HorseJump> horseJumpActive;
    private final ActivatingHookPoint<CreeperIgnite> igniteActive;
    private final ActivatingHookPoint<MobAnger> angerActive;
    private final ActivatingHookPoint<EndermanStare> stareActive;
    private final ActivatingHookPoint<EndermanEscape> escapeActive;
    // Guarded by this.
    private boolean closed;

    ErisMobMovementHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.glideHook = new SimpleHookPoint<>("entity.glide", logger);
        this.swimHook = new SimpleHookPoint<>("entity.swim", logger);
        this.poseHook = new SimpleHookPoint<>("entity.pose", logger);
        this.horseJumpHook = new SimpleHookPoint<>("entity.horseJump", logger);
        this.igniteHook = new SimpleHookPoint<>("entity.creeperIgnite", logger);
        this.angerHook = new SimpleHookPoint<>("entity.anger", logger);
        this.stareHook = new SimpleHookPoint<>("entity.stare", logger);
        this.escapeHook = new SimpleHookPoint<>("entity.escape", logger);
        this.glideActive = new ActivatingHookPoint<>(glideHook, this::sync);
        this.swimActive = new ActivatingHookPoint<>(swimHook, this::sync);
        this.poseActive = new ActivatingHookPoint<>(poseHook, this::sync);
        this.horseJumpActive = new ActivatingHookPoint<>(horseJumpHook, this::sync);
        this.igniteActive = new ActivatingHookPoint<>(igniteHook, this::sync);
        this.angerActive = new ActivatingHookPoint<>(angerHook, this::sync);
        this.stareActive = new ActivatingHookPoint<>(stareHook, this::sync);
        this.escapeActive = new ActivatingHookPoint<>(escapeHook, this::sync);
    }

    HookPoint<EntityToggle> glide() {
        return glideActive;
    }

    HookPoint<EntityToggle> swim() {
        return swimActive;
    }

    HookPoint<PoseChange> pose() {
        return poseActive;
    }

    HookPoint<HorseJump> horseJump() {
        return horseJumpActive;
    }

    HookPoint<CreeperIgnite> ignite() {
        return igniteActive;
    }

    HookPoint<MobAnger> anger() {
        return angerActive;
    }

    HookPoint<EndermanStare> stare() {
        return stareActive;
    }

    HookPoint<EndermanEscape> escape() {
        return escapeActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        MobMovementMixinSupport.set(
                glideHook.hasSubscribers() ? this : null,
                swimHook.hasSubscribers() ? this : null,
                poseHook.hasSubscribers() ? this : null,
                horseJumpHook.hasSubscribers() ? this : null,
                igniteHook.hasSubscribers() ? this : null,
                angerHook.hasSubscribers() ? this : null,
                stareHook.hasSubscribers() ? this : null,
                escapeHook.hasSubscribers() ? this : null);
    }

    synchronized void close() {
        closed = true;
        MobMovementMixinSupport.set(null, null, null, null, null, null, null, null);
    }

    private static boolean askable(Entity entity) {
        return entity.level() instanceof ServerLevel level
                && entity.isAddedToLevel()
                && level.getServer().isSameThread()
                && !PromotionGuard.active();
    }

    @Override
    public boolean glide(LivingEntity entity, boolean on) {
        return !askable(entity) || toggle(glideHook, entity, on);
    }

    @Override
    public boolean swim(LivingEntity entity, boolean on) {
        return !askable(entity) || toggle(swimHook, entity, on);
    }

    private boolean toggle(SimpleHookPoint<EntityToggle> hook, LivingEntity entity, boolean on) {
        EntityToggle payload = new EntityToggle(bridge.living(entity), on);
        hook.fire(payload);
        return !payload.cancelled();
    }

    @Override
    public void pose(Entity entity, Pose pose) {
        if (askable(entity)) {
            poseHook.fire(new PoseChange(bridge.entity(entity), pose.name()));
        }
    }

    @Override
    public boolean horseJump(AbstractHorse horse, int strength) {
        if (!askable(horse)) {
            return true;
        }
        // The power as Paper 1.21.1 computes it from the strength the client sent.
        float power = strength >= 90 ? 1.0F : 0.4F + 0.4F * strength / 90.0F;
        HorseJump payload = new HorseJump(bridge.entity(horse), power);
        horseJumpHook.fire(payload);
        return !payload.cancelled();
    }

    @Override
    public boolean ignite(Creeper creeper) {
        if (!askable(creeper)) {
            return true;
        }
        CreeperIgnite payload = new CreeperIgnite(bridge.entity(creeper), true);
        igniteHook.fire(payload);
        return !payload.cancelled() && payload.ignited();
    }

    @Override
    public int anger(ZombifiedPiglin piglin, int time) {
        if (!askable(piglin)) {
            return time;
        }
        UUID id = piglin.getPersistentAngerTarget();
        Entity target = id == null ? null : ((ServerLevel) piglin.level()).getEntity(id);
        Optional<EntityBridge> wrapped =
                target == null ? Optional.empty() : Optional.of(bridge.entity(target));
        MobAnger payload =
                new MobAnger(
                        bridge.living(piglin),
                        MobAnger.Kind.ZOMBIFIED_PIGLIN,
                        wrapped,
                        piglin.getRemainingPersistentAngerTime(),
                        time);
        angerHook.fire(payload);
        return payload.cancelled() ? -1 : payload.newAnger();
    }

    /** Real players only (ADR-016). */
    @Override
    public boolean stare(EnderMan enderman, Player player, boolean looking) {
        if (!(player instanceof ServerPlayer real)
                || player instanceof FakePlayer
                || player.isRemoved()
                // Left the level while the search of the goal was still walking its copy.
                || player.level() != enderman.level()
                || !askable(enderman)) {
            return looking;
        }
        EndermanStare payload =
                new EndermanStare(
                        bridge.entity(enderman), (PlayerBridge) bridge.entity(real), !looking);
        stareHook.fire(payload);
        return !payload.cancelled();
    }

    @Override
    public boolean escape(EnderMan enderman, MobMovementMixinSupport.Escape reason) {
        if (!askable(enderman)) {
            return true;
        }
        EndermanEscape payload =
                new EndermanEscape(
                        bridge.entity(enderman), EndermanEscape.Reason.valueOf(reason.name()));
        escapeHook.fire(payload);
        return !payload.cancelled();
    }
}

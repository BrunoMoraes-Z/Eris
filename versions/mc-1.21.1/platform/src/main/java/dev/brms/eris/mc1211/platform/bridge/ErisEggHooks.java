// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EggThrow;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.EggMixinSupport;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Chicken;
import net.minecraft.world.entity.projectile.ThrownEgg;

/**
 * The egg hook of ADR-062 section 5. The switch ({@link EggMixinSupport}) is on only while a plugin
 * listens.
 */
final class ErisEggHooks implements EggMixinSupport.Handler {

    private static final String CHICKEN = "minecraft:chicken";
    private static final EntityDimensions ZERO = EntityDimensions.fixed(0.0F, 0.0F);

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<EggThrow> hook;
    private final ActivatingHookPoint<EggThrow> active;
    private final AtomicBoolean failed = new AtomicBoolean();
    // Guarded by this.
    private boolean closed;

    ErisEggHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.hook = new SimpleHookPoint<>("player.eggThrow", logger);
        this.active = new ActivatingHookPoint<>(hook, this::sync);
    }

    HookPoint<EggThrow> eggThrow() {
        return active;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        EggMixinSupport.set(hook.hasSubscribers() ? this : null);
    }

    synchronized void close() {
        closed = true;
        EggMixinSupport.clear(this);
    }

    @Override
    public boolean hatched(ThrownEgg egg, ServerPlayer owner, int first, int second) {
        if (PromotionGuard.active()) {
            return false;
        }
        try {
            boolean hatching = first == 0;
            int count = !hatching ? 0 : second == 0 ? 4 : 1;
            EggThrow payload =
                    new EggThrow(
                            (PlayerBridge) bridge.entity(owner),
                            bridge.entity(egg),
                            hatching,
                            count,
                            CHICKEN);
            hook.fire(payload);
            if (!payload.edited()) {
                return false;
            }
            if (payload.hatching()) {
                hatch(egg, payload.hatchingType(), payload.hatches());
            }
            return true;
        } catch (Throwable t) {
            if (failed.compareAndSet(false, true)) {
                logger.log(
                        System.Logger.Level.WARNING,
                        "Eris egg hook failed and was skipped (the game goes on): " + t);
            }
            return false;
        }
    }

    /** As the game hatches chickens, for what and how many a plugin chose. */
    private static void hatch(ThrownEgg egg, String typeKey, int count) {
        ResourceLocation key = ResourceLocation.tryParse(typeKey);
        Optional<EntityType<?>> type =
                key == null ? Optional.empty() : BuiltInRegistries.ENTITY_TYPE.getOptional(key);
        if (type.isEmpty() || !type.get().canSummon()) {
            return;
        }
        for (int i = 0; i < count; i++) {
            Entity entity = type.get().create(egg.level());
            if (entity == null) {
                return;
            }
            if (entity instanceof Chicken chicken) {
                chicken.setAge(-24000);
            } else if (entity instanceof AgeableMob ageable) {
                ageable.setBaby(true);
            }
            entity.moveTo(egg.getX(), egg.getY(), egg.getZ(), egg.getYRot(), 0.0F);
            if (!entity.fudgePositionAfterSizeChange(ZERO)) {
                return;
            }
            egg.level().addFreshEntity(entity);
        }
    }
}

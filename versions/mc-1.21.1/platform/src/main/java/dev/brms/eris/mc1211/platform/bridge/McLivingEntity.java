// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.LivingEntityBridge;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/** A living entity: the entity members plus health, with the same thread contract. */
class McLivingEntity extends McEntity implements LivingEntityBridge {

    McLivingEntity(ErisGameBridge bridge, LivingEntity entity) {
        super(bridge, entity);
    }

    private LivingEntity living() {
        Entity entity = live();
        return entity instanceof LivingEntity living ? living : null;
    }

    @Override
    public final double health() {
        LivingEntity living = living();
        return living == null ? 0 : living.getHealth();
    }

    @Override
    public final double maxHealth() {
        LivingEntity living = living();
        return living == null ? 0 : living.getMaxHealth();
    }

    @Override
    public final void setHealth(double health) {
        bridge.requireMainThread("entity health");
        LivingEntity living = living();
        if (living == null || !living.isAlive()) {
            return;
        }
        float clamped = (float) Math.max(0, Math.min(health, living.getMaxHealth()));
        living.setHealth(clamped);
        if (clamped <= 0) {
            // LivingEntity.setHealth does not kill; CraftBukkit calls die with the generic source.
            // die posts LivingDeathEvent, so mods and the death hook see it.
            living.die(living.damageSources().generic());
        }
    }
}

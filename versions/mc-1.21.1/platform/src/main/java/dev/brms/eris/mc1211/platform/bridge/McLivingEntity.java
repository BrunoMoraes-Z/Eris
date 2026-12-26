// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EffectInfo;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EquipmentSlotKind;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.platform.TargetMixinSupport;
import dev.brms.eris.mc1211.platform.mixin.EntityAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Zoglin;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;

/** A living entity: the entity members plus health, with the same thread contract. */
class McLivingEntity extends McEntity implements LivingEntityBridge {
    @Override
    public boolean isGliding() {
        Entity entity = live();
        // Flag 7 is Entity.FLAG_FALL_FLYING; read the flag itself, as Paper does, not the
        // overridable
        // isFallFlying(). Racy snapshot off the server thread (ADR-022 Amendment C).
        return entity instanceof LivingEntity living
                && ((EntityAccess) living).eris$getSharedFlag(FLAG_FALL_FLYING);
    }

    @Override
    public void setGliding(boolean gliding) {
        bridge.requireMainThread("entity state change");
        if (writable() instanceof LivingEntity living) {
            ((EntityAccess) living).eris$setSharedFlag(FLAG_FALL_FLYING, gliding);
        }
    }

    @Override
    public boolean isSwimming() {
        return live() instanceof LivingEntity living && living.isSwimming();
    }

    @Override
    public void setSwimming(boolean swimming) {
        bridge.requireMainThread("entity state change");
        if (writable() instanceof LivingEntity living) {
            living.setSwimming(swimming);
        }
    }

    @Override
    public int age() {
        Entity entity = live();
        if (entity instanceof AgeableMob ageable) {
            return ageable.getAge();
        }
        boolean baby =
                (entity instanceof Zombie zombie && zombie.isBaby())
                        || (entity instanceof AbstractPiglin piglin && piglin.isBaby())
                        || (entity instanceof Zoglin zoglin && zoglin.isBaby());
        return baby ? -1 : 0;
    }

    @Override
    public void setAge(int age) {
        bridge.requireMainThread("entity age");
        Entity entity = writable();
        if (entity instanceof AgeableMob ageable) {
            ageable.setAge(age);
        } else if (entity instanceof Zombie zombie) {
            zombie.setBaby(age < 0);
        } else if (entity instanceof AbstractPiglin piglin) {
            piglin.setBaby(age < 0);
        } else if (entity instanceof Zoglin zoglin) {
            zoglin.setBaby(age < 0);
        }
    }

    /** {@code Entity.FLAG_FALL_FLYING}, which is protected in the game. */
    private static final int FLAG_FALL_FLYING = 7;

    McLivingEntity(ErisGameBridge bridge, LivingEntity entity) {
        super(bridge, entity);
    }

    McLivingEntity(ErisGameBridge bridge, LivingEntity entity, java.util.UUID uuid) {
        super(bridge, entity, uuid);
    }

    /** The object a change goes to; see {@link McEntity#writable}. */
    private LivingEntity writableLiving() {
        return writable() instanceof LivingEntity living ? living : null;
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
        LivingEntity living = writableLiving();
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

    @Override
    public final java.util.List<EffectInfo> effects() {
        LivingEntity living = living();
        if (living == null) {
            return java.util.List.of();
        }
        java.util.List<EffectInfo> result = new java.util.ArrayList<>();
        for (MobEffectInstance effect : living.getActiveEffects()) {
            result.add(info(effect));
        }
        return result;
    }

    /** The bridge form of a game effect, of an entity or of a potion. */
    static EffectInfo info(MobEffectInstance effect) {
        return new EffectInfo(
                effect.getEffect().unwrapKey().orElseThrow().location().toString(),
                effect.isInfiniteDuration() ? -1 : effect.getDuration(),
                effect.getAmplifier(),
                effect.isAmbient(),
                effect.isVisible(),
                effect.showIcon());
    }

    private static java.util.Optional<net.minecraft.core.Holder.Reference<MobEffect>> effect(
            String key) {
        ResourceLocation id = ResourceLocation.tryParse(key);
        return id == null ? java.util.Optional.empty() : BuiltInRegistries.MOB_EFFECT.getHolder(id);
    }

    @Override
    public final boolean addEffect(EffectInfo info) {
        bridge.requireMainThread("entity effect");
        LivingEntity living = writableLiving();
        var holder = effect(info.key());
        if (living == null || holder.isEmpty()) {
            return false;
        }
        MobEffectInstance instance =
                new MobEffectInstance(
                        holder.get(),
                        info.durationTicks() < 0
                                ? MobEffectInstance.INFINITE_DURATION
                                : info.durationTicks(),
                        info.amplifier(),
                        info.ambient(),
                        info.particles(),
                        info.icon());
        // Bukkit's force flag: an existing effect of the type is replaced, not merged.
        living.removeEffect(holder.get());
        return living.addEffect(instance);
    }

    @Override
    public final boolean removeEffect(String key) {
        bridge.requireMainThread("entity effect");
        LivingEntity living = writableLiving();
        var holder = effect(key);
        return living != null && holder.isPresent() && living.removeEffect(holder.get());
    }

    private static EquipmentSlot slot(EquipmentSlotKind kind) {
        return switch (kind) {
            case MAIN_HAND -> EquipmentSlot.MAINHAND;
            case OFF_HAND -> EquipmentSlot.OFFHAND;
            case FEET -> EquipmentSlot.FEET;
            case LEGS -> EquipmentSlot.LEGS;
            case CHEST -> EquipmentSlot.CHEST;
            case HEAD -> EquipmentSlot.HEAD;
        };
    }

    @Override
    public final ItemSnapshot equipment(EquipmentSlotKind slot) {
        bridge.requireMainThread("entity equipment");
        LivingEntity living = living();
        return bridge.itemCodec()
                .snapshot(
                        living == null
                                ? net.minecraft.world.item.ItemStack.EMPTY
                                : living.getItemBySlot(slot(slot)));
    }

    @Override
    public final void setEquipment(EquipmentSlotKind slot, ItemSnapshot stack) {
        bridge.requireMainThread("entity equipment");
        LivingEntity living = writableLiving();
        if (living != null) {
            net.minecraft.world.item.ItemStack made = bridge.itemCodec().toStack(stack);
            // A player's equipment is its inventory lists, written past any limit: the one of
            // McInventory#set applies.
            made.limitSize(
                    McLiveStack.limit(
                            living instanceof net.minecraft.world.entity.player.Player player
                                    ? player.getInventory()
                                    : null,
                            living.getItemBySlot(slot(slot)).getCount()));
            living.setItemSlot(slot(slot), made);
        }
    }

    @Override
    public final float dropChance(EquipmentSlotKind slot) {
        LivingEntity living = living();
        return living instanceof Mob mob ? mob.getEquipmentDropChance(slot(slot)) : 1.0f;
    }

    @Override
    public final void setDropChance(EquipmentSlotKind slot, float chance) {
        bridge.requireMainThread("entity equipment");
        if (writableLiving() instanceof Mob mob) {
            mob.setDropChance(slot(slot), chance);
        }
    }

    @Override
    public final int remainingAir() {
        LivingEntity living = living();
        return living == null ? 0 : living.getAirSupply();
    }

    @Override
    public final void setRemainingAir(int ticks) {
        bridge.requireMainThread("entity air");
        LivingEntity living = writableLiving();
        if (living != null) {
            living.setAirSupply(ticks);
        }
    }

    @Override
    public final int maximumAir() {
        LivingEntity living = living();
        return living == null ? 300 : living.getMaxAirSupply();
    }

    @Override
    public final void damage(double amount, EntityBridge source) {
        bridge.requireMainThread("entity damage");
        LivingEntity living = writableLiving();
        if (living == null) {
            return;
        }
        net.minecraft.world.damagesource.DamageSource reason = living.damageSources().generic();
        if (source != null && source.nativeHandle() instanceof Entity attacker) {
            reason =
                    attacker instanceof net.minecraft.world.entity.player.Player player
                            ? living.damageSources().playerAttack(player)
                            : attacker instanceof LivingEntity mob
                                    ? living.damageSources().mobAttack(mob)
                                    : reason;
        }
        living.hurt(reason, (float) amount);
    }

    @Override
    public final java.util.Optional<LivingEntityBridge> target() {
        if (!(living() instanceof Mob mob)) {
            return java.util.Optional.empty();
        }
        LivingEntity target;
        try {
            // Virtual: Zoglin reads its brain. Off the server thread that memory is a plain map,
            // so a racy read that fails answers "no target" (ADR-009 rule 1).
            target = mob.getTarget();
        } catch (RuntimeException e) {
            if (server.isSameThread()) {
                throw e;
            }
            return java.util.Optional.empty();
        }
        return target == null
                ? java.util.Optional.empty()
                : java.util.Optional.of(bridge.living(target));
    }

    @Override
    public final void setTarget(LivingEntityBridge target) {
        bridge.requireMainThread("mob target");
        LivingEntity newTarget = null;
        if (target != null) {
            if (!(target instanceof McEntity wrapper)) {
                throw new IllegalArgumentException("Not a platform entity: " + target);
            }
            if (!(wrapper.writableHandle() instanceof LivingEntity living)) {
                // Collected, or not a living entity: nothing a Mob could hold.
                return;
            }
            newTarget = living;
        }
        // The handle even when the mob was removed, as CraftMob#setTarget writes to its handle.
        if (handle() instanceof Mob mob && mob.getTarget() != newTarget) {
            // The public game method: a mod may veto or redirect it with LivingChangeTargetEvent
            // and the result is whatever getTarget answers afterwards (ADR-027 section 0). No
            // liveness, removal or world check, as CraftMob#setTarget. No target event for the
            // bridge's own write (ADR-052).
            Mob previous = TargetMixinSupport.beginWrite(mob);
            try {
                mob.setTarget(newTarget);
            } finally {
                TargetMixinSupport.endWrite(previous);
            }
        }
    }

    @Override
    public final boolean hasAi() {
        return living() instanceof Mob mob && !mob.isNoAi();
    }

    @Override
    public final void setAi(boolean ai) {
        bridge.requireMainThread("mob AI");
        if (writableHandle() instanceof Mob mob) {
            mob.setNoAi(!ai);
        }
    }
}

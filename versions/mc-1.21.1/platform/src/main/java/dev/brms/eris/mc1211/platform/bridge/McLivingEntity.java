// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.AttributeBridge;
import dev.brms.eris.bridge.DamageRequest;
import dev.brms.eris.bridge.EffectInfo;
import dev.brms.eris.bridge.EnderDragonBridge;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityHit;
import dev.brms.eris.bridge.EquipmentSlotKind;
import dev.brms.eris.bridge.HealthRegain;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PiglinBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.PotionEffectChange;
import dev.brms.eris.bridge.SheepBridge;
import dev.brms.eris.bridge.ShulkerBridge;
import dev.brms.eris.bridge.SlimeBridge;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.mc1211.platform.EffectMixinSupport;
import dev.brms.eris.mc1211.platform.PlayerStateMixinSupport;
import dev.brms.eris.mc1211.platform.TargetMixinSupport;
import dev.brms.eris.mc1211.platform.mixin.EntityAccess;
import dev.brms.eris.mc1211.platform.mixin.LivingEntityAccess;
import dev.brms.eris.mc1211.platform.mixin.PigAccess;
import dev.brms.eris.mc1211.platform.mixin.StriderAccess;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.monster.Strider;
import net.minecraft.world.entity.monster.Zoglin;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;

/** A living entity: the entity members plus health, with the same thread contract. */
class McLivingEntity extends McEntity implements LivingEntityBridge {
    @Override
    public boolean isSaddled() {
        // handle(), not live(): a damage or death listener asks the one that is going. Not
        // Saddleable, which a horse is too: its saddle is an item of HorseBridge#inventory().
        Entity entity = handle();
        return entity instanceof Pig pig && pig.isSaddled()
                || entity instanceof Strider strider && strider.isSaddled();
    }

    @Override
    public void setSaddled(boolean saddled) {
        bridge.requireMainThread("entity state change");
        if (writable() instanceof Pig pig) {
            ((PigAccess) pig).eris$steering().setSaddle(saddled);
        } else if (writable() instanceof Strider strider) {
            ((StriderAccess) strider).eris$steering().setSaddle(saddled);
        }
    }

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
        // As Paper's CraftLivingEntity: the game's own merge decides (Bukkit's force flag has no
        // effect since 1.15). Removing the old effect first would raise a REMOVED event, and lose
        // the old effect when a plugin refused the new one.
        int note =
                EffectMixinSupport.noting()
                        ? EffectMixinSupport.begin(PotionEffectChange.Cause.PLUGIN)
                        : 0;
        try {
            return living.addEffect(instance) || living.hasEffect(holder.get());
        } finally {
            EffectMixinSupport.end(note);
        }
    }

    @Override
    public final boolean removeEffect(String key) {
        bridge.requireMainThread("entity effect");
        LivingEntity living = writableLiving();
        var holder = effect(key);
        if (living == null || holder.isEmpty()) {
            return false;
        }
        int note =
                EffectMixinSupport.noting()
                        ? EffectMixinSupport.begin(PotionEffectChange.Cause.PLUGIN)
                        : 0;
        try {
            return living.removeEffect(holder.get());
        } finally {
            EffectMixinSupport.end(note);
        }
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
                            living instanceof Player player ? player.getInventory() : null,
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
                    attacker instanceof Player player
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

    // --- ADR-066: health, damage, sight and the rest ----------------------------------------

    @Override
    public final Optional<AttributeBridge> attribute(String key) {
        ResourceLocation id = ResourceLocation.tryParse(key);
        if (id == null) {
            return Optional.empty();
        }
        try {
            LivingEntity living = living();
            var holder = BuiltInRegistries.ATTRIBUTE.getHolder(id);
            if (living == null
                    || holder.isEmpty()
                    || !living.getAttributes().hasAttribute(holder.get())) {
                return Optional.empty();
            }
            return Optional.of(new McAttribute(this, id.toString(), holder.get()));
        } catch (RuntimeException e) {
            // A racy read of the attribute map off the server thread (ADR-009 rule 1).
            if (server.isSameThread()) {
                throw e;
            }
            return Optional.empty();
        }
    }

    @Override
    public final double absorption() {
        LivingEntity living = living();
        return living == null ? 0 : living.getAbsorptionAmount();
    }

    @Override
    public final void setAbsorption(double amount) {
        bridge.requireMainThread("entity health");
        LivingEntity living = writableLiving();
        if (living != null) {
            living.setAbsorptionAmount((float) amount);
        }
    }

    @Override
    public final void heal(double amount, HealthRegain.Cause cause) {
        bridge.requireMainThread("entity health");
        LivingEntity living = writableLiving();
        if (living == null) {
            return;
        }
        PlayerStateMixinSupport.Heals hook = PlayerStateMixinSupport.heals();
        if (hook != null) {
            PlayerStateMixinSupport.healCause(hook, living, cause, false);
        }
        try {
            living.heal((float) amount);
        } finally {
            // A mod that stops the heal before its event leaves the note: the next heal would get
            // it.
            if (hook != null) {
                hook.forget(living);
            }
        }
    }

    @Override
    public final void damage(double amount, DamageRequest source) {
        bridge.requireMainThread("entity damage");
        LivingEntity living = writableLiving();
        if (living == null) {
            return;
        }
        ResourceLocation id = ResourceLocation.tryParse(source.damageTypeKey());
        var type =
                id == null
                        ? Optional.<net.minecraft.core.Holder.Reference<DamageType>>empty()
                        : living.registryAccess()
                                .registryOrThrow(Registries.DAMAGE_TYPE)
                                .getHolder(id);
        if (type.isEmpty()) {
            throw new IllegalArgumentException("No damage type " + source.damageTypeKey());
        }
        Vec3d at = source.position();
        living.hurt(
                new net.minecraft.world.damagesource.DamageSource(
                        type.get(),
                        nativeEntity(source.direct()),
                        nativeEntity(source.causing()),
                        at == null ? null : new Vec3(at.x(), at.y(), at.z())),
                (float) amount);
    }

    private static Entity nativeEntity(EntityBridge entity) {
        return entity != null && entity.nativeHandle() instanceof Entity found ? found : null;
    }

    @Override
    public final int noDamageTicks() {
        LivingEntity living = living();
        return living == null ? 0 : living.invulnerableTime;
    }

    @Override
    public final void setNoDamageTicks(int ticks) {
        bridge.requireMainThread("entity damage ticks");
        LivingEntity living = writableLiving();
        if (living != null) {
            living.invulnerableTime = ticks;
            // CraftPlayer also ends the spawn protection with it.
            if (living instanceof ServerPlayer player) {
                player.spawnInvulnerableTime = ticks;
            }
        }
    }

    @Override
    public final int maximumNoDamageTicks() {
        LivingEntity living = living();
        return living == null ? 0 : living.invulnerableDuration;
    }

    @Override
    public final double lastDamage() {
        LivingEntity living = living();
        return living == null ? 0 : living.lastHurt;
    }

    @Override
    public final void setLastDamage(double amount) {
        bridge.requireMainThread("entity damage");
        LivingEntity living = writableLiving();
        if (living != null) {
            living.lastHurt = (float) amount;
        }
    }

    @Override
    public final Optional<PlayerBridge> killer() {
        LivingEntity living = living();
        return living != null
                        && living.lastHurtByPlayer instanceof ServerPlayer player
                        // getKiller() answers null for a mod machine (ADR-040 section 3).
                        && !(bridge.machineActors() && player instanceof FakePlayer)
                ? Optional.of(bridge.ownerPlayer(player))
                : Optional.empty();
    }

    @Override
    public final void setKiller(PlayerBridge player) {
        bridge.requireMainThread("entity killer");
        LivingEntity living = writableLiving();
        if (living == null) {
            return;
        }
        ServerPlayer killer = null;
        if (player != null) {
            if (!(player.nativeHandle() instanceof ServerPlayer found)) {
                return;
            }
            killer = found;
        }
        // As CraftLivingEntity#setKiller: the fields, so lastHurtByMob keeps its timestamp.
        living.lastHurtByPlayer = killer;
        living.lastHurtByMob = killer;
        living.lastHurtByPlayerTime = killer == null ? 0 : 100;
    }

    @Override
    public final boolean clearEffects() {
        bridge.requireMainThread("entity effect");
        LivingEntity living = writableLiving();
        if (living == null) {
            return false;
        }
        int note =
                EffectMixinSupport.noting()
                        ? EffectMixinSupport.begin(PotionEffectChange.Cause.PLUGIN)
                        : 0;
        try {
            return living.removeAllEffects();
        } finally {
            EffectMixinSupport.end(note);
        }
    }

    @Override
    public final boolean hasLineOfSight(EntityBridge other) {
        bridge.requireMainThread("line of sight");
        LivingEntity living = living();
        Entity target = nativeEntity(other);
        return living != null && target != null && living.hasLineOfSight(target);
    }

    @Override
    public final boolean hasLineOfSight(LocationRecord place) {
        bridge.requireMainThread("line of sight");
        LivingEntity living = living();
        if (living == null
                || !(living.level() instanceof ServerLevel level)
                || !level.dimension().location().toString().equals(place.worldKey())) {
            return false;
        }
        Vec3 from = new Vec3(living.getX(), living.getEyeY(), living.getZ());
        Vec3 to = new Vec3(place.x(), place.y(), place.z());
        return from.distanceToSqr(to) <= 128.0 * 128.0
                && McSight.firstBlock(level, from, to, living, ClipContext.Block.COLLIDER) == null;
    }

    /** As Paper's {@code LivingEntity#getTargetEntity} and {@code rayTraceEntity} (build 133). */
    @Override
    public final Optional<EntityHit> targetEntity(int maxDistance, boolean ignoreBlocks) {
        bridge.requireMainThread("target entity");
        if (maxDistance < 1 || maxDistance > 120) {
            throw new IllegalArgumentException("maxDistance must be between 1-120");
        }
        LivingEntity living = living();
        if (living == null || !(living.level() instanceof ServerLevel level)) {
            return Optional.empty();
        }
        Vec3 start = living.getEyePosition(1.0F);
        Vec3 reach = living.getLookAngle().scale(maxDistance);
        Vec3 end = start.add(reach);
        Entity found = null;
        Vec3 point = null;
        double best = 0;
        AABB search = living.getBoundingBox().expandTowards(reach).inflate(1.0);
        for (Entity candidate :
                level.getEntities(
                        living, search, EntitySelector.NO_SPECTATORS.and(Entity::isPickable))) {
            AABB box = candidate.getBoundingBox().inflate(candidate.getPickRadius());
            Optional<Vec3> clip = box.clip(start, end);
            if (clip.isPresent()) {
                double distance = start.distanceToSqr(clip.get());
                if (distance < best || best == 0) {
                    found = candidate;
                    point = clip.get();
                    best = distance;
                }
            }
        }
        if (found == null) {
            return Optional.empty();
        }
        if (!ignoreBlocks) {
            // getRayTrace of Paper: the head's rotation, outlines, no fluids.
            Vec3 eye =
                    new Vec3(living.getX(), living.getY() + living.getEyeHeight(), living.getZ());
            Vec3 look =
                    Vec3.directionFromRotation(living.getXRot(), living.getYHeadRot())
                            .scale(maxDistance);
            Vec3 block =
                    McSight.firstBlock(
                            level, eye, eye.add(look), living, ClipContext.Block.OUTLINE);
            if (block != null && eye.distanceToSqr(block) <= eye.distanceToSqr(point)) {
                return Optional.empty();
            }
        }
        return Optional.of(
                new EntityHit(bridge.entity(found), new Vec3d(point.x, point.y, point.z)));
    }

    @Override
    public final boolean removeWhenFarAway() {
        return living() instanceof Mob mob && !mob.isPersistenceRequired();
    }

    @Override
    public final void setRemoveWhenFarAway(boolean remove) {
        bridge.requireMainThread("mob persistence");
        if (writableLiving() instanceof Mob mob) {
            mob.persistenceRequired = !remove;
        }
    }

    @Override
    public final Optional<Boolean> canPickUpItems() {
        return living() instanceof Mob mob ? Optional.of(mob.canPickUpLoot()) : Optional.empty();
    }

    @Override
    public final boolean setCanPickUpItems(boolean pickUp) {
        bridge.requireMainThread("mob pickup");
        if (writableLiving() instanceof Mob mob) {
            mob.setCanPickUpLoot(pickUp);
            return true;
        }
        return false;
    }

    @Override
    public final void swing(boolean offHand) {
        bridge.requireMainThread("entity swing");
        LivingEntity living = writableLiving();
        if (living != null) {
            living.swing(offHand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND, true);
        }
    }

    @Override
    public final void attack(EntityBridge target) {
        bridge.requireMainThread("entity attack");
        LivingEntity living = writableLiving();
        Entity victim = nativeEntity(target);
        if (living == null || victim == null) {
            return;
        }
        if (living instanceof Player player) {
            player.attack(victim);
        } else {
            living.doHurtTarget(victim);
        }
    }

    @Override
    public final void knockback(double strength, double directionX, double directionZ) {
        bridge.requireMainThread("entity knockback");
        LivingEntity living = writableLiving();
        if (living != null) {
            living.knockback(strength, directionX, directionZ);
        }
    }

    @Override
    public final boolean isSleeping() {
        LivingEntity living = living();
        return living != null && living.isSleeping();
    }

    @Override
    public final boolean isClimbing() {
        bridge.requireMainThread("entity climbing");
        LivingEntity living = living();
        return living != null && living.onClimbable();
    }

    @Override
    public final boolean isRiptiding() {
        LivingEntity living = living();
        return living != null && living.isAutoSpinAttack();
    }

    // --- ADR-071 "Mob data": one view per mob, made when asked for ----------------------------

    @Override
    public final Optional<SlimeBridge> slime() {
        return traits.mobs().slime() ? Optional.of(new McSlime(this)) : Optional.empty();
    }

    @Override
    public final Optional<SheepBridge> sheep() {
        return traits.mobs().sheep() ? Optional.of(new McSheep(this)) : Optional.empty();
    }

    @Override
    public final Optional<ShulkerBridge> shulker() {
        return traits.mobs().shulker() ? Optional.of(new McShulker(this)) : Optional.empty();
    }

    @Override
    public final Optional<PiglinBridge> piglin() {
        return traits.mobs().piglin() ? Optional.of(new McPiglin(this)) : Optional.empty();
    }

    @Override
    public final Optional<EnderDragonBridge> enderDragon() {
        return traits.mobs().dragon() ? Optional.of(new McEnderDragon(this)) : Optional.empty();
    }

    @Override
    public final Optional<InventoryBridge> carriedInventory() {
        return traits.mobs().carrier()
                ? Optional.of(McInventory.ofCarrier(bridge, this))
                : Optional.empty();
    }

    @Override
    public final int arrowsInBody() {
        // handle(), not living(): a death listener reads the one that is going.
        return handle() instanceof LivingEntity living ? living.getArrowCount() : 0;
    }

    @Override
    public final void setArrowsInBody(int count, boolean ask) {
        bridge.requireMainThread("entity arrows");
        LivingEntity living = writableLiving();
        if (living == null) {
            return;
        }
        int wanted = Math.max(0, count);
        if (ask) {
            living.setArrowCount(wanted);
        } else {
            // Past setArrowCount, whose argument hook would ask (ADR-071 "Mob data").
            living.getEntityData().set(LivingEntityAccess.eris$arrowCountData(), wanted);
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.block.TargetBlockInfo;
import com.destroystokyo.paper.entity.TargetEntityInfo;
import com.google.common.base.Preconditions;
import dev.brms.eris.bridge.DamageRequest;
import dev.brms.eris.bridge.EntityHit;
import dev.brms.eris.bridge.HealthRegain;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.mc1211.paper.generated.UnsupportedLivingEntity;
import java.util.Optional;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.BlockFace;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/**
 * A {@code LivingEntity} backed by a {@link LivingEntityBridge}: health, attributes, damage, sight,
 * effects, equipment and AI on top of {@link ErisEntity}. What is left throws a clear {@link
 * UnsupportedOperationException} until the bridge carries it. Public and non-final only so the
 * CraftBukkit facade can extend it.
 */
@SuppressWarnings({
    "unchecked",
    "this-escape",
    "deprecation",
    "removal",
    "rawtypes"
}) // erased stubs; subclasses are the facade
public class ErisLivingEntity extends UnsupportedLivingEntity {

    private final LivingEntityBridge living;

    protected ErisLivingEntity(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
        this.living = bridge;
    }

    // --- Pose flags (ADR-022 Amendment C) -----------------------------------------------------

    /**
     * Paper's {@code getSharedFlag(7)}, unguarded (a racy snapshot off the server thread). Known
     * difference: the game clears the flag on its own tick when the entity is not flying.
     */
    @Override
    public boolean isGliding() {
        return living.isGliding();
    }

    @Override
    public void setGliding(boolean gliding) {
        AsyncGuard.run(erisServer(), "LivingEntity#setGliding", () -> living.setGliding(gliding));
    }

    /** {@code Entity#isSwimming}, unguarded. */
    @Override
    public boolean isSwimming() {
        return living.isSwimming();
    }

    @Override
    public void setSwimming(boolean swimming) {
        AsyncGuard.run(
                erisServer(), "LivingEntity#setSwimming", () -> living.setSwimming(swimming));
    }

    // --- AI, target and leash (ADR-027) -------------------------------------------------------

    /** Paper's {@code CraftLivingEntity#setAI}: {@code Mob#setNoAi(!ai)}, a no-op for a non-mob. */
    @Override
    public void setAI(boolean ai) {
        AsyncGuard.run(erisServer(), "LivingEntity#setAI", () -> living.setAi(ai));
    }

    /** {@code Mob && !isNoAi()}, so {@code false} for every other living entity. */
    @Override
    public boolean hasAI() {
        return living.hasAi();
    }

    /**
     * The target of a mob: the wrapper of {@code Mob#getTarget()}, or null (no guard, as Paper).
     */
    protected final org.bukkit.entity.LivingEntity targetImpl() {
        AsyncGuard.racy(erisServer(), "Mob#getTarget");
        return living.target()
                .map(t -> (org.bukkit.entity.LivingEntity) erisServer().objects().entity(t))
                .orElse(null);
    }

    /**
     * Paper's {@code CraftMob#setTarget}: {@code null} clears; an argument that is not a living
     * wrapper of this server is silently ignored; no liveness, removal or world check.
     */
    protected final void setTargetImpl(org.bukkit.entity.LivingEntity target) {
        if (target == null) {
            AsyncGuard.run(erisServer(), "Mob#setTarget", () -> living.setTarget(null));
        } else if (target instanceof ErisEntity other
                && other.entityBridge() instanceof LivingEntityBridge handle) {
            // ErisEntity, not ErisLivingEntity: a facade wrapper extends ErisEntity only.
            AsyncGuard.run(erisServer(), "Mob#setTarget", () -> living.setTarget(handle));
        }
    }

    /** Paper's {@code PaperLeashable#isLeashed}; the bridge answers false when not leashable. */
    protected final boolean leashedImpl() {
        return living.leashed();
    }

    /** {@code checkState(isLeashed(), "Entity not leashed")}, then the holder's wrapper. */
    protected final org.bukkit.entity.Entity leashHolderImpl() {
        if (!living.leashed()) {
            throw new IllegalStateException("Entity not leashed");
        }
        return living.leashHolder()
                .map(h -> erisServer().objects().entity(h))
                .orElseThrow(() -> new IllegalStateException("Entity not leashed"));
    }

    /**
     * Paper's {@code PaperLeashable#setLeashHolder}. It answers a value, so it is never queued: off
     * the server thread it throws.
     */
    protected final boolean setLeashHolderImpl(org.bukkit.entity.Entity holder) {
        AsyncGuard.catchOp(erisServer(), "leash");
        if (holder == null) {
            return living.setLeashHolder(null);
        }
        if (!(holder instanceof ErisEntity entity)) {
            throw new IllegalArgumentException("Not an entity of this server: " + holder);
        }
        return living.setLeashHolder(entity.entityBridge());
    }

    @Override
    public boolean isLeashed() {
        return leashedImpl();
    }

    @Override
    public org.bukkit.entity.Entity getLeashHolder() {
        return leashHolderImpl();
    }

    @Override
    public boolean setLeashHolder(org.bukkit.entity.Entity holder) {
        return setLeashHolderImpl(holder);
    }

    @Override
    public double getHealth() {
        return living.health();
    }

    @Override
    public void setHealth(double health) {
        double max = living.maxHealth();
        if (health < 0 || health > max) {
            throw new IllegalArgumentException(
                    "Health value (" + health + ") must be between 0 and " + max);
        }
        AsyncGuard.run(erisServer(), "LivingEntity#setHealth", () -> living.setHealth(health));
    }

    @Override
    public double getMaxHealth() {
        return living.maxHealth();
    }

    // --- Effects, equipment, air, eyes (ADR-022) ----------------------------------------------

    static org.bukkit.potion.PotionEffect effect(dev.brms.eris.bridge.EffectInfo info) {
        org.bukkit.potion.PotionEffectType type =
                org.bukkit.potion.PotionEffectType.getByKey(
                        org.bukkit.NamespacedKey.fromString(info.key()));
        return new org.bukkit.potion.PotionEffect(
                type,
                info.durationTicks() < 0
                        ? org.bukkit.potion.PotionEffect.INFINITE_DURATION
                        : info.durationTicks(),
                info.amplifier(),
                info.ambient(),
                info.particles(),
                info.icon());
    }

    static dev.brms.eris.bridge.EffectInfo info(org.bukkit.potion.PotionEffect effect) {
        return new dev.brms.eris.bridge.EffectInfo(
                effect.getType().getKey().asString(),
                effect.isInfinite() ? -1 : effect.getDuration(),
                effect.getAmplifier(),
                effect.isAmbient(),
                effect.hasParticles(),
                effect.hasIcon());
    }

    @Override
    public java.util.Collection<org.bukkit.potion.PotionEffect> getActivePotionEffects() {
        java.util.List<org.bukkit.potion.PotionEffect> result = new java.util.ArrayList<>();
        for (dev.brms.eris.bridge.EffectInfo info : living.effects()) {
            result.add(effect(info));
        }
        return result;
    }

    @Override
    public boolean hasPotionEffect(org.bukkit.potion.PotionEffectType type) {
        return getPotionEffect(type) != null;
    }

    @Override
    public org.bukkit.potion.PotionEffect getPotionEffect(org.bukkit.potion.PotionEffectType type) {
        String key = type.getKey().asString();
        for (dev.brms.eris.bridge.EffectInfo info : living.effects()) {
            if (info.key().equals(key)) {
                return effect(info);
            }
        }
        return null;
    }

    @Override
    public boolean addPotionEffect(org.bukkit.potion.PotionEffect effect) {
        return addPotionEffect(effect, false);
    }

    @Override
    public boolean addPotionEffect(org.bukkit.potion.PotionEffect effect, boolean force) {
        if (effect == null) {
            throw new IllegalArgumentException("effect");
        }
        AsyncGuard.catchOp(erisServer(), "effect add");
        return living.addEffect(info(effect));
    }

    @Override
    public boolean addPotionEffects(java.util.Collection effects) {
        boolean all = true;
        for (Object each : effects) {
            org.bukkit.potion.PotionEffect effect = (org.bukkit.potion.PotionEffect) each;
            all &= addPotionEffect(effect);
        }
        return all;
    }

    @Override
    public void removePotionEffect(org.bukkit.potion.PotionEffectType type) {
        String key = type.getKey().asString();
        AsyncGuard.run(
                erisServer(), "LivingEntity#removePotionEffect", () -> living.removeEffect(key));
    }

    @Override
    public org.bukkit.inventory.EntityEquipment getEquipment() {
        return new ErisEntityEquipment(erisServer(), this, living);
    }

    @Override
    public int getRemainingAir() {
        return living.remainingAir();
    }

    @Override
    public void setRemainingAir(int ticks) {
        AsyncGuard.run(
                erisServer(), "LivingEntity#setRemainingAir", () -> living.setRemainingAir(ticks));
    }

    @Override
    public int getArrowsInBody() {
        return living.arrowsInBody();
    }

    /** As {@code CraftLivingEntity}: without the flag nobody is asked. */
    @Override
    public void setArrowsInBody(int count) {
        setArrowsInBody(count, false);
    }

    @Override
    public void setArrowsInBody(int count, boolean fireEvent) {
        com.google.common.base.Preconditions.checkArgument(
                count >= 0, "New arrow amount must be >= 0");
        AsyncGuard.run(
                erisServer(),
                "LivingEntity#setArrowsInBody",
                () -> living.setArrowsInBody(count, fireEvent));
    }

    @Override
    public int getMaximumAir() {
        return living.maximumAir();
    }

    @Override
    public double getEyeHeight() {
        return entityBridge().eyeHeight();
    }

    @Override
    public org.bukkit.Location getEyeLocation() {
        org.bukkit.Location location = getLocation();
        location.setY(location.getY() + getEyeHeight());
        return location;
    }

    @Override
    public void damage(double amount) {
        damage(amount, (org.bukkit.entity.Entity) null);
    }

    @Override
    public void damage(double amount, org.bukkit.entity.Entity source) {
        dev.brms.eris.bridge.EntityBridge attacker =
                source instanceof ErisEntity eris ? eris.entityBridge() : null;
        AsyncGuard.run(erisServer(), "LivingEntity#damage", () -> living.damage(amount, attacker));
    }

    @Override
    public java.util.List getLineOfSight(java.util.Set transparent, int maxDistance) {
        return lineOfSight(transparent, maxDistance, 0);
    }

    private java.util.List<org.bukkit.block.Block> lineOfSight(
            java.util.Set transparent, int maxDistance, int maxLength) {
        // Paper's CraftLivingEntity#getLineOfSight, over BlockIterator.
        if (maxDistance > 120) {
            maxDistance = 120;
        }
        java.util.ArrayList<org.bukkit.block.Block> blocks = new java.util.ArrayList<>();
        org.bukkit.util.BlockIterator iterator =
                new org.bukkit.util.BlockIterator(this, maxDistance);
        while (iterator.hasNext()) {
            org.bukkit.block.Block block = iterator.next();
            blocks.add(block);
            if (maxLength != 0 && blocks.size() > maxLength) {
                blocks.remove(0);
            }
            org.bukkit.Material material = block.getType();
            if (transparent == null) {
                if (!material.isAir()) {
                    break;
                }
            } else if (!transparent.contains(material)) {
                break;
            }
        }
        return blocks;
    }

    @Override
    public org.bukkit.block.Block getTargetBlock(java.util.Set transparent, int maxDistance) {
        return lineOfSight(transparent, maxDistance, 1).get(0);
    }

    @Override
    public org.bukkit.entity.Entity.Spigot spigot() {
        return SenderSupport.ENTITY_SPIGOT;
    }

    // --- Health and attributes (ADR-066; CraftLivingEntity of Paper 1.21.1 build 133, javap) ----

    private static final String MAX_HEALTH = "minecraft:generic.max_health";

    @Override
    public double getAbsorptionAmount() {
        return living.absorption();
    }

    @Override
    public void setAbsorptionAmount(double amount) {
        Preconditions.checkArgument(
                amount >= 0 && Double.isFinite(amount), "amount < 0 or non-finite");
        AsyncGuard.run(
                erisServer(),
                "LivingEntity#setAbsorptionAmount",
                () -> living.setAbsorption(amount));
    }

    @Override
    public void setMaxHealth(double health) {
        if (!(health > 0)) {
            throw new IllegalArgumentException(
                    "Max health amount (" + health + ") must be greater than 0");
        }
        AsyncGuard.run(erisServer(), "LivingEntity#setMaxHealth", () -> applyMaxHealth(health));
    }

    private void applyMaxHealth(double health) {
        living.attribute(MAX_HEALTH).ifPresent(attribute -> attribute.setBaseValue(health));
        if (living.health() > health) {
            living.setHealth(health);
        }
    }

    /** The attribute's own default, 20, not the entity type's: as on Paper. */
    @Override
    public void resetMaxHealth() {
        AsyncGuard.run(
                erisServer(),
                "LivingEntity#resetMaxHealth",
                () ->
                        living.attribute(MAX_HEALTH)
                                .ifPresent(attribute -> applyMaxHealth(attribute.defaultValue())));
    }

    @Override
    public void heal(double amount, EntityRegainHealthEvent.RegainReason reason) {
        HealthRegain.Cause cause = regainCause(reason);
        AsyncGuard.run(erisServer(), "LivingEntity#heal", () -> living.heal(amount, cause));
    }

    private static HealthRegain.Cause regainCause(EntityRegainHealthEvent.RegainReason reason) {
        for (HealthRegain.Cause cause : HealthRegain.Cause.values()) {
            if (reason != null && cause.name().equals(reason.name())) {
                return cause;
            }
        }
        return HealthRegain.Cause.CUSTOM;
    }

    @Override
    public AttributeInstance getAttribute(Attribute attribute) {
        Preconditions.checkArgument(attribute != null, "attribute");
        AsyncGuard.racy(erisServer(), "LivingEntity#getAttribute");
        return living.attribute(attribute.getKey().asString())
                .map(found -> new ErisAttributeInstance(erisServer(), found, attribute))
                .orElse(null);
    }

    // --- Damage ---------------------------------------------------------------------------------

    private static dev.brms.eris.bridge.EntityBridge bridgeOf(org.bukkit.entity.Entity entity) {
        return entity instanceof ErisEntity eris ? eris.entityBridge() : null;
    }

    @Override
    public void damage(double amount, DamageSource source) {
        Preconditions.checkArgument(source != null, "damageSource cannot be null");
        Location at = source.getDamageLocation();
        DamageRequest request =
                new DamageRequest(
                        source.getDamageType().getKey().asString(),
                        bridgeOf(source.getDirectEntity()),
                        bridgeOf(source.getCausingEntity()),
                        at == null ? null : new Vec3d(at.getX(), at.getY(), at.getZ()));
        AsyncGuard.run(erisServer(), "LivingEntity#damage", () -> living.damage(amount, request));
    }

    @Override
    public int getNoDamageTicks() {
        return living.noDamageTicks();
    }

    @Override
    public void setNoDamageTicks(int ticks) {
        AsyncGuard.run(
                erisServer(),
                "LivingEntity#setNoDamageTicks",
                () -> living.setNoDamageTicks(ticks));
    }

    @Override
    public int getMaximumNoDamageTicks() {
        return living.maximumNoDamageTicks();
    }

    @Override
    public double getLastDamage() {
        return living.lastDamage();
    }

    @Override
    public void setLastDamage(double amount) {
        AsyncGuard.run(
                erisServer(), "LivingEntity#setLastDamage", () -> living.setLastDamage(amount));
    }

    @Override
    public Player getKiller() {
        return living.killer()
                .map(player -> (Player) erisServer().objects().entity(player))
                .orElse(null);
    }

    @Override
    public void setKiller(Player killer) {
        PlayerBridge player = bridgeOf(killer) instanceof PlayerBridge found ? found : null;
        if (killer != null && player == null) {
            throw new IllegalArgumentException("Not a player of this server: " + killer);
        }
        AsyncGuard.run(erisServer(), "LivingEntity#setKiller", () -> living.setKiller(player));
    }

    @Override
    public void attack(org.bukkit.entity.Entity target) {
        Preconditions.checkArgument(target != null, "target == null");
        dev.brms.eris.bridge.EntityBridge victim = bridgeOf(target);
        if (victim != null) {
            AsyncGuard.run(erisServer(), "LivingEntity#attack", () -> living.attack(victim));
        }
    }

    @Override
    public void knockback(double strength, double directionX, double directionZ) {
        Preconditions.checkArgument(strength > 0, "Knockback strength must be > 0");
        AsyncGuard.run(
                erisServer(),
                "LivingEntity#knockback",
                () -> living.knockback(strength, directionX, directionZ));
    }

    // --- Other state ----------------------------------------------------------------------------

    @Override
    public boolean clearActivePotionEffects() {
        return erisServer().writeOnMainThread("effect clear", living::clearEffects);
    }

    @Override
    public boolean getRemoveWhenFarAway() {
        return living.removeWhenFarAway();
    }

    @Override
    public void setRemoveWhenFarAway(boolean remove) {
        AsyncGuard.run(
                erisServer(),
                "LivingEntity#setRemoveWhenFarAway",
                () -> living.setRemoveWhenFarAway(remove));
    }

    /** A mob answers its own switch; a player always picks up, as on Paper. */
    @Override
    public boolean getCanPickupItems() {
        return living.canPickUpItems().orElse(living instanceof PlayerBridge);
    }

    /**
     * Paper keeps a field of its own for what is not a mob; the game has none, so switching a
     * player off is refused. For every other entity without a switch, and for one that is gone,
     * this does nothing.
     */
    @Override
    public void setCanPickupItems(boolean pickUp) {
        if (living.canPickUpItems().isPresent()) {
            AsyncGuard.run(
                    erisServer(),
                    "LivingEntity#setCanPickupItems",
                    () -> living.setCanPickUpItems(pickUp));
        } else if (!pickUp && living instanceof PlayerBridge) {
            throw new UnsupportedOperationException(
                    "Item pickup can only be switched for a mob on Eris");
        }
    }

    @Override
    public void swingMainHand() {
        AsyncGuard.run(erisServer(), "LivingEntity#swingMainHand", () -> living.swing(false));
    }

    @Override
    public void swingOffHand() {
        AsyncGuard.run(erisServer(), "LivingEntity#swingOffHand", () -> living.swing(true));
    }

    @Override
    public boolean isSleeping() {
        return living.isSleeping();
    }

    @Override
    public boolean isClimbing() {
        return erisServer().readOnMainThread("climbing check", living::isClimbing);
    }

    @Override
    public boolean isRiptiding() {
        return living.isRiptiding();
    }

    /** A player ignoring its pose answers the standing eye height, as {@code CraftPlayer}. */
    @Override
    public double getEyeHeight(boolean ignorePose) {
        return ignorePose && living instanceof PlayerBridge ? 1.62 : getEyeHeight();
    }

    // --- Sight ----------------------------------------------------------------------------------

    @Override
    public boolean hasLineOfSight(org.bukkit.entity.Entity other) {
        dev.brms.eris.bridge.EntityBridge target = bridgeOf(other);
        return target != null
                && erisServer()
                        .readOnMainThread("line of sight", () -> living.hasLineOfSight(target));
    }

    @Override
    public boolean hasLineOfSight(Location location) {
        if (location.getWorld() == null) {
            return false;
        }
        LocationRecord place = erisServer().objects().record(location);
        return erisServer().readOnMainThread("line of sight", () -> living.hasLineOfSight(place));
    }

    @Override
    public java.util.List getLastTwoTargetBlocks(java.util.Set transparent, int maxDistance) {
        return lineOfSight(transparent, maxDistance, 2);
    }

    @Override
    public RayTraceResult rayTraceBlocks(double maxDistance) {
        return rayTraceBlocks(maxDistance, FluidCollisionMode.NEVER);
    }

    @Override
    public RayTraceResult rayTraceBlocks(double maxDistance, FluidCollisionMode fluids) {
        Location eye = getEyeLocation();
        return getWorld().rayTraceBlocks(eye, eye.getDirection(), maxDistance, fluids, false);
    }

    private static FluidCollisionMode collision(TargetBlockInfo.FluidMode mode) {
        return FluidCollisionMode.valueOf(mode.name());
    }

    @Override
    public org.bukkit.block.Block getTargetBlock(int maxDistance, TargetBlockInfo.FluidMode mode) {
        return getTargetBlockExact(maxDistance, collision(mode));
    }

    @Override
    public org.bukkit.block.Block getTargetBlockExact(int maxDistance) {
        return getTargetBlockExact(maxDistance, FluidCollisionMode.NEVER);
    }

    @Override
    public org.bukkit.block.Block getTargetBlockExact(int maxDistance, FluidCollisionMode fluids) {
        RayTraceResult hit = rayTraceBlocks(maxDistance, fluids);
        return hit == null ? null : hit.getHitBlock();
    }

    @Override
    public BlockFace getTargetBlockFace(int maxDistance, TargetBlockInfo.FluidMode mode) {
        return getTargetBlockFace(maxDistance, collision(mode));
    }

    @Override
    public BlockFace getTargetBlockFace(int maxDistance, FluidCollisionMode fluids) {
        RayTraceResult hit = rayTraceBlocks(maxDistance, fluids);
        return hit == null ? null : hit.getHitBlockFace();
    }

    @Override
    public TargetBlockInfo getTargetBlockInfo(int maxDistance, TargetBlockInfo.FluidMode mode) {
        RayTraceResult hit = rayTraceBlocks(maxDistance, collision(mode));
        if (hit == null || hit.getHitBlock() == null || hit.getHitBlockFace() == null) {
            return null;
        }
        return new TargetBlockInfo(hit.getHitBlock(), hit.getHitBlockFace());
    }

    private Optional<EntityHit> targetHit(int maxDistance, boolean ignoreBlocks) {
        return erisServer()
                .readOnMainThread(
                        "target entity", () -> living.targetEntity(maxDistance, ignoreBlocks));
    }

    private static Vector vector(Vec3d at) {
        return new Vector(at.x(), at.y(), at.z());
    }

    @Override
    public RayTraceResult rayTraceEntities(int maxDistance, boolean ignoreBlocks) {
        return targetHit(maxDistance, ignoreBlocks)
                .map(hit ->
                        new RayTraceResult(
                                vector(hit.position()),
                                erisServer().objects().entity(hit.entity())))
                .orElse(null);
    }

    @Override
    public org.bukkit.entity.Entity getTargetEntity(int maxDistance, boolean ignoreBlocks) {
        return targetHit(maxDistance, ignoreBlocks)
                .map(hit -> erisServer().objects().entity(hit.entity()))
                .orElse(null);
    }

    @Override
    public TargetEntityInfo getTargetEntityInfo(int maxDistance, boolean ignoreBlocks) {
        return targetHit(maxDistance, ignoreBlocks)
                .map(hit ->
                        new TargetEntityInfo(
                                erisServer().objects().entity(hit.entity()),
                                vector(hit.position())))
                .orElse(null);
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedLivingEntity;

/**
 * A {@code LivingEntity} backed by a {@link LivingEntityBridge}: health on top of {@link
 * ErisEntity}. Attributes, effects, equipment and AI throw a clear {@link
 * UnsupportedOperationException} until the bridge carries them. Public and non-final only so the
 * CraftBukkit facade can extend it.
 */
@SuppressWarnings({
    "unchecked",
    "this-escape",
    "deprecation",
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
        } else if (target instanceof ErisLivingEntity other) {
            LivingEntityBridge handle = other.living;
            AsyncGuard.run(erisServer(), "Mob#setTarget", () -> living.setTarget(handle));
        }
    }

    /**
     * The loot table of a mob, for the {@code Lootable} members of the Mob wrappers: {@code
     * Mob#getLootTable}, the type's own table when no other was set, as Paper's {@code CraftMob}.
     * Read from the game entity, which only the CraftBukkit facade reaches.
     */
    protected final org.bukkit.loot.LootTable lootTableImpl() {
        return ErisLootableState.tableOf(mobLoot("Lootable#getLootTable()"));
    }

    /** {@code Mob#getLootTableSeed}, as Paper's {@code CraftMob#getSeed}. */
    protected final long lootSeedImpl() {
        return mobLoot("Lootable#getSeed()").seed();
    }

    private dev.brms.eris.bridge.BlockLoot mobLoot(String member) {
        CraftFacade facade = erisServer().objects().facade();
        if (facade == null) {
            throw Unsupported.method(member);
        }
        return facade.mobLoot(living);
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

    private static org.bukkit.potion.PotionEffect effect(dev.brms.eris.bridge.EffectInfo info) {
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
        return living.addEffect(
                new dev.brms.eris.bridge.EffectInfo(
                        effect.getType().getKey().asString(),
                        effect.isInfinite() ? -1 : effect.getDuration(),
                        effect.getAmplifier(),
                        effect.isAmbient(),
                        effect.hasParticles(),
                        effect.hasIcon()));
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
    public org.bukkit.block.Block getTargetBlockExact(int maxDistance) {
        // Approximation of Paper's ray trace: the first block on the line of sight that is not air.
        org.bukkit.block.Block block = getTargetBlock(null, maxDistance);
        return block.getType().isAir() ? null : block;
    }

    @Override
    public org.bukkit.entity.Entity.Spigot spigot() {
        return SenderSupport.ENTITY_SPIGOT;
    }
}

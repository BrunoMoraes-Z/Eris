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
}

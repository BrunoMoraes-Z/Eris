// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.damage.DamageEffect;
import org.bukkit.damage.DamageScaling;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.damage.DeathMessageType;
import org.bukkit.entity.Entity;

/**
 * The damage source of a death event, built from the damage type key the bridge reports. Only the
 * type and the causing entity are known; the direct entity, positions and flags are not carried by
 * the bridge yet (M3/M4), so they answer neutrally.
 */
final class ErisDamageSource implements DamageSource {

    private final DamageType type;
    private final Entity causing;

    ErisDamageSource(String damageTypeKey, Entity causing) {
        NamespacedKey key = NamespacedKey.fromString(damageTypeKey);
        this.type = new Type(key != null ? key : NamespacedKey.minecraft("generic"));
        this.causing = causing;
    }

    @Override
    public DamageType getDamageType() {
        return type;
    }

    @Override
    public Entity getCausingEntity() {
        return causing;
    }

    @Override
    public Entity getDirectEntity() {
        return causing;
    }

    @Override
    public Location getDamageLocation() {
        return null;
    }

    @Override
    public Location getSourceLocation() {
        return null;
    }

    @Override
    public boolean isIndirect() {
        return false;
    }

    @Override
    public float getFoodExhaustion() {
        return type.getExhaustion();
    }

    @Override
    public boolean scalesWithDifficulty() {
        return false;
    }

    /** A damage type known by key only. */
    private record Type(NamespacedKey key) implements DamageType {

        @Override
        public NamespacedKey getKey() {
            return key;
        }

        @Override
        @SuppressWarnings("removal") // abstract in the API until Paper drops it
        public String getTranslationKey() {
            return "death.attack." + key.getKey();
        }

        @Override
        public DamageScaling getDamageScaling() {
            return DamageScaling.WHEN_CAUSED_BY_LIVING_NON_PLAYER;
        }

        @Override
        public DamageEffect getDamageEffect() {
            throw Unsupported.method("DamageType#getDamageEffect()");
        }

        @Override
        public DeathMessageType getDeathMessageType() {
            return DeathMessageType.DEFAULT;
        }

        @Override
        public float getExhaustion() {
            return 0.0f;
        }
    }
}

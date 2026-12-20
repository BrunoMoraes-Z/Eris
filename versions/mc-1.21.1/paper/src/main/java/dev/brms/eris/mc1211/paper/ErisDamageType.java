// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.NamespacedKey;
import org.bukkit.damage.DamageEffect;
import org.bukkit.damage.DamageScaling;
import org.bukkit.damage.DamageType;
import org.bukkit.damage.DeathMessageType;

/**
 * A damage type known by key (ADR-020). The registry hands out one instance per key, so {@code ==}
 * with {@code DamageType.FALL} holds. Scaling, death message type and exhaustion are neutral
 * defaults until the bridge carries them (M4).
 */
@SuppressWarnings("removal") // translation members are abstract in the API until Paper drops them
final class ErisDamageType implements DamageType {

    private final NamespacedKey key;

    ErisDamageType(NamespacedKey key) {
        this.key = key;
    }

    @Override
    public NamespacedKey getKey() {
        return key;
    }

    @Override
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

    @Override
    public boolean equals(Object o) {
        return o instanceof ErisDamageType other && key.equals(other.key);
    }

    @Override
    public int hashCode() {
        return key.hashCode();
    }

    @Override
    public String toString() {
        return "DamageType{" + key + "}";
    }
}

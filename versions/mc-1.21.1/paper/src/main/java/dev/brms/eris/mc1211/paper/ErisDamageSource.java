// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Entity;

/**
 * The damage source of a death event, built from the damage type key the bridge reports. Only the
 * type and the causing entity are known; the direct entity, positions and flags are not carried by
 * the bridge yet (M3/M4), so they answer neutrally.
 */
final class ErisDamageSource implements DamageSource {

    private final DamageType type;
    private final Entity causing;

    @SuppressWarnings("deprecation") // Registry.DAMAGE_TYPE: the constants use it too
    ErisDamageSource(String damageTypeKey, Entity causing) {
        NamespacedKey key = NamespacedKey.fromString(damageTypeKey);
        // The registry's own instance, so a plugin compares with == as on Paper.
        DamageType registered = key == null ? null : org.bukkit.Registry.DAMAGE_TYPE.get(key);
        this.type =
                registered != null
                        ? registered
                        : new ErisDamageType(
                                key != null ? key : NamespacedKey.minecraft("generic"));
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
        return 0.0f;
    }

    @Override
    public boolean scalesWithDifficulty() {
        return false;
    }
}

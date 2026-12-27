// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Entity;

/**
 * The damage source of a death event, built from the damage type key the bridge reports, or of
 * {@code DamageSource.Builder}. A death event knows only the type and the causing entity, which is
 * then the direct one too. Positions follow Paper's {@code CraftDamageSource} (1.21.1 build 133):
 * both are in the world of the causing entity.
 */
final class ErisDamageSource implements DamageSource {

    private final DamageType type;
    private final Entity causing;
    private final Entity direct;
    private final Location location;

    @SuppressWarnings("deprecation") // Registry.DAMAGE_TYPE: the constants use it too
    ErisDamageSource(String damageTypeKey, Entity causing) {
        this(damageTypeKey, causing, causing, null);
    }

    @SuppressWarnings("deprecation")
    ErisDamageSource(String damageTypeKey, Entity causing, Entity direct, Location location) {
        NamespacedKey key = NamespacedKey.fromString(damageTypeKey);
        // The registry's own instance, so a plugin compares with == as on Paper.
        DamageType registered = key == null ? null : org.bukkit.Registry.DAMAGE_TYPE.get(key);
        this.type =
                registered != null
                        ? registered
                        : new ErisDamageType(
                                key != null ? key : NamespacedKey.minecraft("generic"));
        this.causing = causing;
        this.direct = direct;
        this.location = location;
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
        return direct;
    }

    @Override
    public Location getDamageLocation() {
        return location == null ? null : inCausingWorld(location);
    }

    @Override
    public Location getSourceLocation() {
        if (location != null) {
            return inCausingWorld(location);
        }
        return direct == null ? null : inCausingWorld(direct.getLocation());
    }

    private Location inCausingWorld(Location at) {
        return new Location(
                causing == null ? null : causing.getWorld(), at.getX(), at.getY(), at.getZ());
    }

    @Override
    public boolean isIndirect() {
        return causing != direct;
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

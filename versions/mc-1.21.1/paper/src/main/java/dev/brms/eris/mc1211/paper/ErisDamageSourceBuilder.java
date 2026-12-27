// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.base.Preconditions;
import org.bukkit.Location;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Entity;

/**
 * {@code DamageSource.Builder} over {@link ErisDamageSource}, with the checks of Paper's {@code
 * CraftDamageSourceBuilder} (1.21.1 build 133).
 */
final class ErisDamageSourceBuilder implements DamageSource.Builder {

    private final DamageType type;
    private Entity causing;
    private Entity direct;
    private Location location;

    ErisDamageSourceBuilder(DamageType type) {
        Preconditions.checkArgument(type != null, "DamageType cannot be null");
        this.type = type;
    }

    @Override
    public DamageSource.Builder withCausingEntity(Entity entity) {
        Preconditions.checkArgument(entity != null, "Entity cannot be null");
        this.causing = entity;
        return this;
    }

    @Override
    public DamageSource.Builder withDirectEntity(Entity entity) {
        Preconditions.checkArgument(entity != null, "Entity cannot be null");
        this.direct = entity;
        return this;
    }

    @Override
    public DamageSource.Builder withDamageLocation(Location location) {
        Preconditions.checkArgument(location != null, "Location cannot be null");
        this.location = location.clone();
        return this;
    }

    @Override
    public DamageSource build() {
        if (causing != null && direct == null) {
            throw new IllegalArgumentException(
                    "Direct entity must be set if causing entity is set");
        }
        return new ErisDamageSource(type.getKey().asString(), causing, direct, location);
    }
}

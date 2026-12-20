// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.Location;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Entity;

/** {@code DamageSource.Builder} over {@link ErisDamageSource}; the location is not kept. */
final class ErisDamageSourceBuilder implements DamageSource.Builder {

    private final DamageType type;
    private Entity causing;
    private Entity direct;

    ErisDamageSourceBuilder(DamageType type) {
        this.type = type;
    }

    @Override
    public DamageSource.Builder withCausingEntity(Entity entity) {
        this.causing = entity;
        return this;
    }

    @Override
    public DamageSource.Builder withDirectEntity(Entity entity) {
        this.direct = entity;
        return this;
    }

    @Override
    public DamageSource.Builder withDamageLocation(Location location) {
        return this;
    }

    @Override
    public DamageSource build() {
        return new ErisDamageSource(type.getKey().asString(), causing != null ? causing : direct);
    }
}

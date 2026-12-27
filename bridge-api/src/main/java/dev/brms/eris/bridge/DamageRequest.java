// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * The damage a plugin deals through {@link LivingEntityBridge#damage(double, DamageRequest)}
 * (ADR-066).
 *
 * @param damageTypeKey the damage type's registry key, a mod's included
 * @param direct what touches the victim (the arrow), or {@code null}
 * @param causing who is responsible (the shooter), or {@code null}
 * @param position where the damage comes from when no entity deals it, or {@code null}
 */
public record DamageRequest(
        String damageTypeKey, EntityBridge direct, EntityBridge causing, Vec3d position) {

    public DamageRequest {
        Objects.requireNonNull(damageTypeKey, "damageTypeKey");
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.VehiclePlace;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * ADR-062 section 4. Target: {@code VehicleEntity}. Reason: the move hook needs the last reported
 * place of a boat on the entity itself, without a map and without allocating. It only adds fields
 * and injects nowhere.
 */
@Mixin(value = VehicleEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class VehiclePlaceMixin implements VehiclePlace {

    @Unique private int eris$generation;
    @Unique private double eris$x;
    @Unique private double eris$y;
    @Unique private double eris$z;
    @Unique private float eris$yaw;
    @Unique private float eris$pitch;

    @Override
    public int eris$generation() {
        return eris$generation;
    }

    @Override
    public double eris$x() {
        return eris$x;
    }

    @Override
    public double eris$y() {
        return eris$y;
    }

    @Override
    public double eris$z() {
        return eris$z;
    }

    @Override
    public float eris$yaw() {
        return eris$yaw;
    }

    @Override
    public float eris$pitch() {
        return eris$pitch;
    }

    @Override
    public void eris$record(int generation, double x, double y, double z, float yaw, float pitch) {
        eris$generation = generation;
        eris$x = x;
        eris$y = y;
        eris$z = z;
        eris$yaw = yaw;
        eris$pitch = pitch;
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.MinecartSettings;
import dev.brms.eris.mc1211.platform.MinecartSettingsCarrier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.MinecartFurnace;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.extensions.IAbstractMinecartExtension;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-057 section 8: Paper's minecart movement settings. The holder exists only on a cart a plugin
 * changed, so without plugins each hook is one null check. No NeoForge value is written.
 */
@Mixin(value = AbstractMinecart.class, priority = MinecartMixinPriority.VALUE)
abstract class AbstractMinecartMixin implements MinecartSettingsCarrier {

    @Unique private volatile MinecartSettings eris$settings;

    @Override
    public MinecartSettings eris$minecartSettings() {
        return eris$settings;
    }

    @Override
    public MinecartSettings eris$createMinecartSettings() {
        MinecartSettings settings = eris$settings;
        if (settings == null) {
            settings = new MinecartSettings();
            eris$settings = settings;
        }
        return settings;
    }

    /**
     * Target: the {@code getRailMaxSpeed} call of {@code AbstractMinecart#getMaxSpeedWithRail}.
     * Reason: the speed setting scales the rail's limit, before the cart's cap applies. The furnace
     * cart ignores the setting, as on Paper.
     */
    @ModifyExpressionValue(
            method = "getMaxSpeedWithRail",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/BaseRailBlock;getRailMaxSpeed(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/vehicle/AbstractMinecart;)F"),
            require = 1,
            order = MinecartMixinPriority.VALUE_ORDER)
    private float eris$railLimit(float limit) {
        MinecartSettings settings = eris$settings;
        if (settings == null || (Object) this instanceof MinecartFurnace) {
            return limit;
        }
        return (float) (limit * settings.speedFactor());
    }

    /**
     * Target: the return of {@code AbstractMinecart#getMaxSpeed}. Reason: the speed setting off
     * rails, on the ground and in the air. The furnace cart overrides the method; a subclass of it
     * that calls up is left alone too.
     */
    @ModifyReturnValue(method = "getMaxSpeed", at = @At("RETURN"), require = 1)
    private double eris$groundLimit(double limit) {
        MinecartSettings settings = eris$settings;
        if (settings == null || (Object) this instanceof MinecartFurnace) {
            return limit;
        }
        return limit * settings.speedFactor();
    }

    /**
     * Target: the {@code isVehicle} call of {@code AbstractMinecart#applyNaturalSlowdown}. Reason:
     * {@code slowWhenEmpty(false)} slows an empty cart like a ridden one, Paper's own expression.
     */
    @ModifyExpressionValue(
            method = "applyNaturalSlowdown",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/vehicle/AbstractMinecart;isVehicle()Z"),
            require = 1,
            order = MinecartMixinPriority.VALUE_ORDER)
    private boolean eris$slowAsRidden(boolean ridden) {
        MinecartSettings settings = eris$settings;
        if (settings == null) {
            return ridden;
        }
        return ridden || !settings.slowWhenEmpty();
    }

    /**
     * Target: the first {@code Vec3#scale} of {@code AbstractMinecart#comeOffTrack}, the one on the
     * ground. Reason: the derailed velocity modifier takes the place of the halving.
     */
    @ModifyExpressionValue(
            method = "comeOffTrack",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/phys/Vec3;scale(D)Lnet/minecraft/world/phys/Vec3;",
                            ordinal = 0),
            require = 1,
            order = MinecartMixinPriority.VALUE_ORDER)
    private Vec3 eris$derailed(Vec3 halved) {
        MinecartSettings settings = eris$settings;
        if (settings == null || settings.derailed() == null) {
            return halved;
        }
        // The movement is not stored yet: it is still the one before the halving.
        return eris$factored(settings.derailed());
    }

    /**
     * Target: the second {@code Vec3#scale} of {@code AbstractMinecart#comeOffTrack}, the air drag.
     * Reason: the flying velocity modifier takes its place, but only while the drag has NeoForge's
     * default value: a mod that changed it keeps its flight.
     */
    @ModifyExpressionValue(
            method = "comeOffTrack",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/phys/Vec3;scale(D)Lnet/minecraft/world/phys/Vec3;",
                            ordinal = 1),
            require = 1,
            order = MinecartMixinPriority.VALUE_ORDER)
    private Vec3 eris$flying(Vec3 dragged) {
        MinecartSettings settings = eris$settings;
        if (settings == null || settings.flying() == null) {
            return dragged;
        }
        AbstractMinecart cart = (AbstractMinecart) (Object) this;
        if (cart.getDragAir() != IAbstractMinecartExtension.DEFAULT_AIR_DRAG) {
            return dragged;
        }
        return eris$factored(settings.flying());
    }

    /**
     * The movement times a plugin's factor, with Y held within the height of the level. The game
     * clamps only x and z, so a Y factor above 1 compounds every tick, and the block collision scan
     * covers the whole movement: the server would freeze. Paper clamps that scan to the world
     * height instead.
     */
    @Unique
    private Vec3 eris$factored(Vec3 factor) {
        AbstractMinecart cart = (AbstractMinecart) (Object) this;
        Vec3 movement = cart.getDeltaMovement().multiply(factor);
        double height = cart.level().getHeight();
        return Math.abs(movement.y) <= height
                ? movement
                : new Vec3(movement.x, Mth.clamp(movement.y, -height, height), movement.z);
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.bridge.BorderCenter;
import dev.brms.eris.bridge.BorderSize;
import dev.brms.eris.mc1211.platform.BorderMixinSupport;
import net.minecraft.world.level.border.BorderStatus;
import net.minecraft.world.level.border.WorldBorder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ADR-070 track W: the three world border events. NeoForge has none. The changes are whole methods
 * ({@code @WrapMethod}), because the values can be edited and the other dimensions are told from
 * inside them ({@link BorderMixinSupport}); none of them is a hot path.
 */
@Mixin(value = WorldBorder.class, priority = ProtectionMixinPriority.VALUE)
abstract class WorldBorderMixin {

    /** The move under way, for the finish event: the extent that holds it is not accessible. */
    @Unique private boolean eris$moving;

    @Unique private double eris$from;
    @Unique private double eris$to;
    @Unique private long eris$millis;

    @Shadow
    public abstract BorderStatus getStatus();

    @Shadow
    public abstract double getSize();

    @Shadow
    public abstract void lerpSizeBetween(double from, double to, long millis);

    /** Target: {@code setCenter}. Reason: {@code WorldBorderCenterChangeEvent}. */
    @WrapMethod(method = "setCenter(DD)V", require = 1)
    private void eris$center(double x, double z, Operation<Void> original) {
        BorderCenter change = BorderMixinSupport.askCenter((WorldBorder) (Object) this, x, z);
        if (change != null) {
            if (change.cancelled()) {
                return;
            }
            x = change.newX();
            z = change.newZ();
        }
        BorderMixinSupport.enterApply();
        try {
            original.call(x, z);
        } finally {
            BorderMixinSupport.exitApply();
        }
    }

    /**
     * Target: {@code setSize}. Reason: {@code WorldBorderBoundsChangeEvent} of an instant change. A
     * listener that gives it a duration makes it a move, which is asked about again, as on Paper.
     */
    @WrapMethod(method = "setSize(D)V", require = 1)
    private void eris$size(double size, Operation<Void> original) {
        if (BorderMixinSupport.handler() != null) {
            BorderSize change =
                    BorderMixinSupport.askSize(
                            (WorldBorder) (Object) this, false, getSize(), size, 0L);
            if (change != null) {
                if (change.cancelled()) {
                    return;
                }
                if (change.millis() > 0) {
                    lerpSizeBetween(change.from(), change.to(), change.millis());
                    return;
                }
                size = change.to();
            }
        }
        eris$moving = false;
        BorderMixinSupport.enterApply();
        try {
            original.call(size);
        } finally {
            BorderMixinSupport.exitApply();
        }
    }

    /**
     * Target: {@code lerpSizeBetween}. Reason: {@code WorldBorderBoundsChangeEvent} of a move. A
     * move repeated from another border ends without a finish event: that border has it.
     */
    @WrapMethod(method = "lerpSizeBetween(DDJ)V", require = 1)
    private void eris$lerp(double from, double to, long millis, Operation<Void> original) {
        BorderSize change =
                BorderMixinSupport.askSize((WorldBorder) (Object) this, true, from, to, millis);
        if (change != null) {
            if (change.cancelled()) {
                return;
            }
            to = change.to();
            millis = change.millis();
        }
        eris$moving = from != to && !BorderMixinSupport.applying();
        eris$from = from;
        eris$to = to;
        eris$millis = millis;
        BorderMixinSupport.enterApply();
        try {
            original.call(from, to, millis);
        } finally {
            BorderMixinSupport.exitApply();
        }
    }

    /**
     * Target: the end of {@code tick}, after the extent was replaced. Reason: {@code
     * WorldBorderBoundsChangeFinishEvent}; a listener that starts the next move keeps it.
     */
    @Inject(method = "tick()V", at = @At("RETURN"), require = 1)
    private void eris$finished(CallbackInfo ci) {
        if (eris$moving && getStatus() == BorderStatus.STATIONARY) {
            eris$moving = false;
            BorderMixinSupport.finished(
                    (WorldBorder) (Object) this, eris$from, eris$to, eris$millis);
        }
    }

    /** Target: {@code applySettings}. Reason: a world that loads its border asks nobody. */
    @WrapMethod(
            method = "applySettings(Lnet/minecraft/world/level/border/WorldBorder$Settings;)V",
            require = 1)
    private void eris$loading(WorldBorder.Settings settings, Operation<Void> original) {
        BorderMixinSupport.enterLoad();
        try {
            original.call(settings);
        } finally {
            BorderMixinSupport.exitLoad();
        }
    }
}

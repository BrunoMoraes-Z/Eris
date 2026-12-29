// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.RaidMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.raid.Raid;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ADR-070 track R on {@code Raid#tick}: {@code RaidSpawnWaveEvent}, {@code RaidFinishEvent} and
 * {@code RaidStopEvent}. NeoForge has no raid event. {@code Raids#tick} stopping a raid for the
 * game rule is not asked about, as on Paper.
 */
@Mixin(value = Raid.class, priority = ProtectionMixinPriority.VALUE)
abstract class RaidMixin {

    /**
     * Target: {@code spawnGroup} in {@code tick}. Reason: from the caller the raiders a mod adds at
     * the end of {@code spawnGroup} (Supplementaries) are part of the wave.
     */
    @WrapOperation(
            method = "tick()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/raid/Raid;spawnGroup(Lnet/minecraft/core/BlockPos;)V"),
            require = 1)
    private void eris$wave(Raid raid, BlockPos pos, Operation<Void> original) {
        original.call(raid, pos);
        RaidMixinSupport.Handler handler = RaidMixinSupport.handler();
        if (handler != null) {
            handler.wave(raid);
        }
    }

    /**
     * Target: every {@code stop} in {@code tick} (peaceful, village gone, timeout, no spawn place,
     * end of the celebration). Reason: the event comes before the raid stops.
     */
    @WrapOperation(
            method = "tick()V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/raid/Raid;stop()V"),
            require = 1)
    private void eris$stopping(Raid raid, Operation<Void> original) {
        RaidMixinSupport.Handler handler = RaidMixinSupport.handler();
        if (handler != null) {
            handler.stop(raid);
        }
        original.call(raid);
    }

    /**
     * Target: after each write of {@code status} in {@code tick}. Reason: the defeat. The path can
     * leave the method before its end, so it cannot wait for it; the victory is taken below, after
     * the heroes were rewarded. The handler ignores a raid that is not lost.
     */
    @Inject(
            method = "tick()V",
            at =
                    @At(
                            value = "FIELD",
                            target =
                                    "Lnet/minecraft/world/entity/raid/Raid;status:Lnet/minecraft/world/entity/raid/Raid$RaidStatus;",
                            opcode = Opcodes.PUTFIELD,
                            shift = At.Shift.AFTER),
            require = 1)
    private void eris$defeat(CallbackInfo ci) {
        Raid raid = (Raid) (Object) this;
        RaidMixinSupport.Handler handler = RaidMixinSupport.handler();
        if (handler != null && raid.isLoss()) {
            handler.finish(raid);
        }
    }

    /**
     * Target: the {@code setDirty} that ends the running branch of {@code tick}. Reason: the
     * victory, after the loop over the heroes. A handler must not run inside that loop: a kill
     * there adds a hero to the set being walked.
     */
    @Inject(
            method = "tick()V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/raid/Raid;setDirty()V"),
            require = 1)
    private void eris$victory(CallbackInfo ci) {
        Raid raid = (Raid) (Object) this;
        RaidMixinSupport.Handler handler = RaidMixinSupport.handler();
        if (handler != null && raid.isVictory()) {
            handler.finish(raid);
        }
    }
}

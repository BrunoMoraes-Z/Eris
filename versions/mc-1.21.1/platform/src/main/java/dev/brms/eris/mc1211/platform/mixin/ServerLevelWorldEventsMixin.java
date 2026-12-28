// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.bridge.TimeSkip;
import dev.brms.eris.mc1211.platform.WorldEventMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProgressListener;
import net.minecraft.world.level.storage.WritableLevelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ADR-070 track W on {@code ServerLevel}: {@code WorldSaveEvent}, {@code TimeSkipEvent} for a
 * skipped night and {@code SpawnChangeEvent}. NeoForge's own save event comes after the save, its
 * sleep event cannot keep the players asleep, and it has no spawn event.
 */
@Mixin(value = ServerLevel.class, priority = ProtectionMixinPriority.VALUE)
abstract class ServerLevelWorldEventsMixin {

    /** A field and not a local shared by the two handlers: that one is allocated every tick. */
    @Unique private boolean eris$nightRefused;

    /** Target: head of {@code save}. Reason: Paper's event comes before the world is written. */
    @Inject(
            method = "save(Lnet/minecraft/util/ProgressListener;ZZ)V",
            at = @At("HEAD"),
            require = 1)
    private void eris$saving(
            ProgressListener progress, boolean flush, boolean skipSave, CallbackInfo ci) {
        WorldEventMixinSupport.Handler handler = WorldEventMixinSupport.handler();
        if (handler != null && !skipSave) {
            handler.saving((ServerLevel) (Object) this);
        }
    }

    /**
     * Target: {@code setDayTime} in {@code tick}. Reason: the skipped night, with the time NeoForge
     * and the mods' {@code SleepFinishedTimeEvent} listeners chose.
     */
    @WrapOperation(
            method = "tick(Ljava/util/function/BooleanSupplier;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/server/level/ServerLevel;setDayTime(J)V"),
            require = 1)
    private void eris$nightSkip(ServerLevel level, long time, Operation<Void> original) {
        WorldEventMixinSupport.Handler handler = WorldEventMixinSupport.handler();
        if (handler == null) {
            original.call(level, time);
            return;
        }
        TimeSkip skip =
                handler.timeSkip(level, TimeSkip.Cause.NIGHT_SKIP, time - level.getDayTime());
        if (skip == null) {
            original.call(level, time);
        } else if (skip.cancelled()) {
            eris$nightRefused = true;
        } else {
            original.call(level, level.getDayTime() + skip.amount());
        }
    }

    /** Target: {@code wakeUpAllPlayers} in {@code tick}. Reason: a refused skip wakes nobody. */
    @WrapWithCondition(
            method = "tick(Ljava/util/function/BooleanSupplier;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/server/level/ServerLevel;wakeUpAllPlayers()V"),
            require = 1)
    private boolean eris$wakeAfterSkip(ServerLevel level) {
        if (eris$nightRefused) {
            eris$nightRefused = false;
            return false;
        }
        return true;
    }

    /**
     * Target: the write of the new spawn in {@code setDefaultSpawnPos}, inside the branch for a
     * change. Reason: the previous position is still a local there. A level that shares another
     * level's data writes nothing, so what is stored afterwards is compared.
     */
    @WrapOperation(
            method = "setDefaultSpawnPos(Lnet/minecraft/core/BlockPos;F)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/storage/WritableLevelData;setSpawn(Lnet/minecraft/core/BlockPos;F)V"),
            require = 1)
    private void eris$spawnChanged(
            WritableLevelData data,
            BlockPos pos,
            float angle,
            Operation<Void> original,
            @Local(ordinal = 1) BlockPos previous,
            @Local(ordinal = 1) float previousAngle) {
        original.call(data, pos, angle);
        WorldEventMixinSupport.Handler handler = WorldEventMixinSupport.handler();
        if (handler != null
                && (!data.getSpawnPos().equals(previous)
                        || data.getSpawnAngle() != previousAngle)) {
            handler.spawnChanged((ServerLevel) (Object) this, previous, previousAngle);
        }
    }
}

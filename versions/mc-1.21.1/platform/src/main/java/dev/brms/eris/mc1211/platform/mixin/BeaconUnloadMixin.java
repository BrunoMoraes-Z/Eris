// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.BeaconMixinSupport;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ADR-071 E6: {@code BeaconDeactivatedEvent} for a chunk unload. Target: the head of {@code
 * ServerLevel#unload}. Reason: the removals that follow iterate the chunk's block entity map, and a
 * handler that read the chunk from {@code setRemoved} would change that map under the iteration
 * and, the chunk being out of the chunk map already, load it again.
 */
@Mixin(value = ServerLevel.class, priority = ProtectionMixinPriority.VALUE)
abstract class BeaconUnloadMixin {

    @Inject(method = "unload", at = @At("HEAD"), require = 1)
    private void eris$beacons(LevelChunk chunk, CallbackInfo info) {
        BeaconMixinSupport.Toggle handler = BeaconMixinSupport.toggle();
        if (handler != null) {
            handler.unloading((ServerLevel) (Object) this, chunk);
        }
    }
}

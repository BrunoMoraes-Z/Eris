// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.EntityLifeSupport;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ADR-071 track A3. Targets: the walks of the entity manager over its sections and chunks, and its
 * tick. Reason: no plugin is asked while they run (see {@link EntityLifeSupport}); the tick's head
 * and tail deliver what a walk of the chunk system queued. Each injection counts one integer.
 */
@Mixin(value = PersistentEntitySectionManager.class, priority = ProtectionMixinPriority.VALUE)
abstract class EntityLifeSectionManagerMixin {

    @Inject(
            method = "addEntityWithoutEvent(Lnet/minecraft/world/level/entity/EntityAccess;Z)Z",
            at = @At("HEAD"),
            require = 1)
    private void eris$addStart(CallbackInfoReturnable<Boolean> ci) {
        EntityLifeSupport.enter();
    }

    @Inject(
            method = "addEntityWithoutEvent(Lnet/minecraft/world/level/entity/EntityAccess;Z)Z",
            at = @At("RETURN"),
            require = 2)
    private void eris$addEnd(CallbackInfoReturnable<Boolean> ci) {
        EntityLifeSupport.exit();
    }

    @Inject(
            method = {
                "updateChunkStatus(Lnet/minecraft/world/level/ChunkPos;"
                        + "Lnet/minecraft/world/level/entity/Visibility;)V",
                "processPendingLoads()V",
                "processUnloads()V",
                "autoSave()V",
                "saveAll()V"
            },
            at = @At("HEAD"),
            require = 5)
    private void eris$chunkStart(CallbackInfo ci) {
        EntityLifeSupport.enter();
    }

    @Inject(
            method = {
                "updateChunkStatus(Lnet/minecraft/world/level/ChunkPos;"
                        + "Lnet/minecraft/world/level/entity/Visibility;)V",
                "processPendingLoads()V",
                "processUnloads()V",
                "autoSave()V",
                "saveAll()V"
            },
            at = @At("RETURN"),
            require = 5)
    private void eris$chunkEnd(CallbackInfo ci) {
        EntityLifeSupport.exitQuietly();
    }

    // Before the game stores any chunk, so that a handler's writes are saved with it.
    @Inject(method = "autoSave()V", at = @At("HEAD"), order = 900, require = 1)
    private void eris$beforeSave(CallbackInfo ci) {
        EntityLifeSupport.safePoint();
    }

    @Inject(method = "tick()V", at = @At("HEAD"), require = 1)
    private void eris$beforeTick(CallbackInfo ci) {
        EntityLifeSupport.safePoint();
    }

    @Inject(method = "tick()V", at = @At("RETURN"), require = 1)
    private void eris$afterTick(CallbackInfo ci) {
        EntityLifeSupport.safePoint();
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.AnimalMixinSupport;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** ADR-071 track E1: an entity enters a hive. */
@Mixin(value = BeehiveBlockEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class BeehiveEnterMixin {

    @Shadow @Final private List<?> stored;

    /**
     * Target: the head of {@code BeehiveBlockEntity#addOccupant}. Reason: {@code
     * EntityEnterBlockEvent} while the entity is still in the world and rides what it rides; a
     * refusal leaves it there, never in both places.
     */
    @Inject(
            method = "addOccupant(Lnet/minecraft/world/entity/Entity;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private void eris$enter(Entity entity, CallbackInfo ci) {
        AnimalMixinSupport.Handler handler = AnimalMixinSupport.enterBlock();
        if (handler == null) {
            return;
        }
        BeehiveBlockEntity self = (BeehiveBlockEntity) (Object) this;
        if (stored.size() < 3
                && self.getLevel() != null
                && AnimalMixinSupport.inWorld(entity)
                && !handler.enterBlock(entity, self, self.getBlockPos())) {
            ci.cancel();
        }
    }
}

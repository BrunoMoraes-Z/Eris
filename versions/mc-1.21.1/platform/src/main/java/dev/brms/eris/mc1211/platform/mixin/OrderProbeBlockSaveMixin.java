// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.OrderProbe;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Test only: another mod that sets the return value at the {@code RETURN} of the two save methods
 * of {@code BlockEntity} with the default priority and order, which leaves the method before any
 * later handler of that return. The plugin data must already be in the tag (ADR-019 Amendment A);
 * applied only with {@code eris.test.mixinProbe}.
 */
@Mixin(BlockEntity.class)
abstract class OrderProbeBlockSaveMixin {

    @Inject(
            method = {
                "saveWithoutMetadata(Lnet/minecraft/core/HolderLookup$Provider;)"
                        + "Lnet/minecraft/nbt/CompoundTag;",
                "saveCustomOnly(Lnet/minecraft/core/HolderLookup$Provider;)"
                        + "Lnet/minecraft/nbt/CompoundTag;"
            },
            at = @At("RETURN"),
            cancellable = true,
            require = 2)
    private void probe$setSameTag(CallbackInfoReturnable<CompoundTag> cir) {
        OrderProbe.BLOCK_SAVE.incrementAndGet();
        cir.setReturnValue(cir.getReturnValue());
    }
}

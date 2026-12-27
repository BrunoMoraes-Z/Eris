// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.compat;

import dev.brms.eris.mc1211.platform.ModBreakSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Target: {@code AbstractBaseBlock#dismantle} of Refined Storage. Reason (ADR-067): a sneak click
 * with a wrench runs on {@code RightClickBlock} before plugins are asked about the click, gives the
 * block back and removes it without a {@code BreakEvent}.
 */
@Pseudo
@Mixin(
        targets = "com.refinedmods.refinedstorage.common.support.AbstractBaseBlock",
        priority = ProtectionPriority.VALUE,
        remap = false)
abstract class RefinedStorageDismantleMixin {

    @Inject(
            method =
                    "dismantle(Lnet/minecraft/world/level/block/state/BlockState;"
                            + "Lnet/minecraft/world/level/Level;"
                            + "Lnet/minecraft/world/phys/BlockHitResult;"
                            + "Lnet/minecraft/server/level/ServerPlayer;)Z",
            at = @At("HEAD"),
            cancellable = true,
            require = 0)
    private void eris$modbreak(
            BlockState state,
            Level level,
            BlockHitResult hit,
            ServerPlayer player,
            CallbackInfoReturnable<Boolean> cir) {
        if (ModBreakSupport.refused(level, hit.getBlockPos(), player)) {
            cir.setReturnValue(true);
        }
    }
}

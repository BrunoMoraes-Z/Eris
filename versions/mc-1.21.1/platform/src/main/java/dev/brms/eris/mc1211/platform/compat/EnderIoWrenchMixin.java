// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.compat;

import dev.brms.eris.mc1211.platform.ModBreakSupport;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Target: {@code onWrenched} of the three Ender IO block entities that can be taken down, at the
 * drops of the sneak branch. Reason (ADR-067): the drops go to the player and the block is removed
 * without a {@code BreakEvent}.
 */
@Pseudo
@Mixin(
        targets = {
            "com.enderio.enderio.foundation.block.entity.MachineBlockEntity",
            "com.enderio.enderio.foundation.block.entity.legacy.LegacyMachineBlockEntity",
            "com.enderio.enderio.content.machines.capacitor_bank.CapacitorBankBlockEntity"
        },
        priority = ProtectionPriority.VALUE,
        remap = false)
abstract class EnderIoWrenchMixin {

    @Inject(
            method =
                    "onWrenched(Lnet/minecraft/world/item/context/UseOnContext;)"
                            + "Lnet/minecraft/world/ItemInteractionResult;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/Block;getDrops("
                                            + "Lnet/minecraft/world/level/block/state/BlockState;"
                                            + "Lnet/minecraft/server/level/ServerLevel;"
                                            + "Lnet/minecraft/core/BlockPos;"
                                            + "Lnet/minecraft/world/level/block/entity/BlockEntity;)"
                                            + "Ljava/util/List;"),
            cancellable = true,
            require = 0)
    private void eris$modbreak(
            UseOnContext context, CallbackInfoReturnable<ItemInteractionResult> cir) {
        if (ModBreakSupport.refused(
                context.getLevel(), context.getClickedPos(), context.getPlayer())) {
            cir.setReturnValue(ItemInteractionResult.FAIL);
        }
    }
}

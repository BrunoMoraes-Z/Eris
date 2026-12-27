// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.compat;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.ModBreakSupport;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Target: {@code CartAssemblerBlock#onSneakWrenched} of Create. Reason (ADR-067): it hands out the
 * assembler and puts the rail back without posting the {@code BreakEvent} that the interface method
 * it overrides posts.
 */
@Pseudo
@Mixin(
        targets = "com.simibubi.create.content.contraptions.mounted.CartAssemblerBlock",
        priority = ProtectionPriority.VALUE,
        remap = false)
abstract class CreateCartAssemblerWrenchMixin {

    @Inject(
            method =
                    "onSneakWrenched(Lnet/minecraft/world/level/block/state/BlockState;"
                            + "Lnet/minecraft/world/item/context/UseOnContext;)"
                            + "Lnet/minecraft/world/InteractionResult;",
            at = @At("HEAD"),
            cancellable = true,
            require = 0)
    private void eris$modbreak(
            BlockState state, UseOnContext context, CallbackInfoReturnable<InteractionResult> cir) {
        if (ModBreakSupport.refused(
                context.getLevel(), context.getClickedPos(), context.getPlayer())) {
            cir.setReturnValue(InteractionResult.SUCCESS);
        }
    }

    // Its own loot, not Block#getDrops: empty while the drops are switched off.
    @ModifyReturnValue(
            method =
                    "getDropsNoRail(Lnet/minecraft/world/level/block/state/BlockState;"
                            + "Lnet/minecraft/server/level/ServerLevel;"
                            + "Lnet/minecraft/core/BlockPos;"
                            + "Lnet/minecraft/world/level/block/entity/BlockEntity;"
                            + "Lnet/minecraft/world/entity/Entity;"
                            + "Lnet/minecraft/world/item/ItemStack;)Ljava/util/List;",
            at = @At("RETURN"),
            require = 0)
    private List<ItemStack> eris$loot(List<ItemStack> drops) {
        return ModBreakSupport.isSilencing() ? new ArrayList<>() : drops;
    }
}

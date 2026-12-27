// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.compat;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.brms.eris.mc1211.platform.ModBreakSupport;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the lambda of {@code FactoryPanelBlock#onSneakWrenched}. Reason (ADR-067): it hands one
 * panel out without reading loot; empty while the drops are switched off.
 */
@Pseudo
@Mixin(
        targets = "com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlock",
        priority = ProtectionPriority.VALUE,
        remap = false)
abstract class CreateFactoryPanelMixin {

    @ModifyExpressionValue(
            method =
                    "lambda$onSneakWrenched$0("
                            + "Lcom/simibubi/create/content/logistics/factoryBoard/FactoryPanelBlock$PanelSlot;"
                            + "Lnet/minecraft/world/level/Level;"
                            + "Lnet/minecraft/core/BlockPos;"
                            + "Lnet/minecraft/world/entity/player/Player;"
                            + "Lcom/simibubi/create/content/logistics/factoryBoard/FactoryPanelBlockEntity;)"
                            + "Lnet/minecraft/world/InteractionResult;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/tterrag/registrate/util/entry/BlockEntry;asStack()"
                                            + "Lnet/minecraft/world/item/ItemStack;"),
            require = 0)
    private static ItemStack eris$loot(ItemStack panel) {
        return ModBreakSupport.isSilencing() ? ItemStack.EMPTY : panel;
    }
}

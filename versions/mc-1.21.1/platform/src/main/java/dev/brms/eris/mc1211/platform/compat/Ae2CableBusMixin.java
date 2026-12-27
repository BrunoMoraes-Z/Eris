// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.compat;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.ModBreakSupport;
import java.util.List;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/**
 * Target: {@code CableBusBlockEntity#disassembleWithWrench} of Applied Energistics 2. Reason
 * (ADR-067): a part and a facade are handed out without reading loot. While the drops are switched
 * off neither is listed; what a part holds still is.
 */
@Pseudo
@Mixin(
        targets = "appeng.blockentity.networking.CableBusBlockEntity",
        priority = ProtectionPriority.VALUE,
        remap = false)
abstract class Ae2CableBusMixin {

    private static final String DISASSEMBLE =
            "disassembleWithWrench(Lnet/minecraft/world/entity/player/Player;"
                    + "Lnet/minecraft/world/level/Level;"
                    + "Lnet/minecraft/world/phys/BlockHitResult;"
                    + "Lnet/minecraft/world/item/ItemStack;)"
                    + "Lnet/minecraft/world/InteractionResult;";

    @WrapWithCondition(
            method = DISASSEMBLE,
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lappeng/api/parts/IPart;addPartDrop(Ljava/util/List;Z)V"),
            require = 0)
    private boolean eris$loot(@Coerce Object part, List<ItemStack> drops, boolean wrenched) {
        return !ModBreakSupport.isSilencing();
    }

    @ModifyExpressionValue(
            method = DISASSEMBLE,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lappeng/api/parts/IFacadePart;getItemStack()"
                                            + "Lnet/minecraft/world/item/ItemStack;"),
            require = 0)
    private ItemStack eris$lootFacade(ItemStack facade) {
        return ModBreakSupport.isSilencing() ? ItemStack.EMPTY : facade;
    }
}

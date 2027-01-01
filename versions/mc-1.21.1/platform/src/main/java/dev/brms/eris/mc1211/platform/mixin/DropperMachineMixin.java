// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.MachineMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DropperBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code DropperBlock#dispenseFrom}. Reason: Paper's {@code BlockPreDispenseEvent} and
 * {@code BlockFailedDispenseEvent} (ADR-071 I5). Priority: the protection one.
 */
@Mixin(value = DropperBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class DropperMachineMixin {

    /**
     * Target: NeoForge's {@code dropperInsertHook}, which already moves items into item handlers.
     * Reason: the question comes before anything moves.
     */
    @WrapOperation(
            method = "dispenseFrom",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/items/VanillaInventoryCodeHooks;dropperInsertHook(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/DispenserBlockEntity;ILnet/minecraft/world/item/ItemStack;)Z"),
            require = 1)
    private boolean eris$preDrop(
            Level level,
            BlockPos pos,
            DispenserBlockEntity blockEntity,
            int slot,
            ItemStack stack,
            Operation<Boolean> original) {
        MachineMixinSupport.Handler handler = MachineMixinSupport.preDispense();
        if (handler != null
                && level instanceof ServerLevel server
                && handler.preDispenseRefused(server, pos, blockEntity, slot, stack)) {
            return false;
        }
        return original.call(level, pos, blockEntity, slot, stack);
    }

    /** Target: the click of an empty dropper. Reason: a plugin may silence it. */
    @WrapWithCondition(
            method = "dispenseFrom",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;levelEvent(ILnet/minecraft/core/BlockPos;I)V"),
            require = 1)
    private boolean eris$failed(ServerLevel level, int type, BlockPos pos, int data) {
        MachineMixinSupport.Handler handler = MachineMixinSupport.failedDispense();
        return handler == null || handler.failedEffect(level, pos);
    }
}

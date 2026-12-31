// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.MachineMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.dispenser.DispenseItemBehavior;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.gameevent.GameEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code DispenserBlock#dispenseFrom}. Reason: Paper's {@code BlockPreDispenseEvent} and
 * {@code BlockFailedDispenseEvent}, for which NeoForge has no event (ADR-071 I5). Priority: the
 * protection one, so a mod sees the behaviour a plugin's refusal left. A dropper overrides the
 * method and has its own Mixin.
 */
@Mixin(value = DispenserBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class DispenserMachineMixin {

    /**
     * Target: the {@code getDispenseMethod} call. Reason: the game does nothing for {@code NOOP},
     * which is how a refused dispense leaves the slot as it is.
     */
    @ModifyExpressionValue(
            method = "dispenseFrom",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/DispenserBlock;getDispenseMethod(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/core/dispenser/DispenseItemBehavior;"),
            require = 1)
    private DispenseItemBehavior eris$preDispense(
            DispenseItemBehavior behavior,
            @Local(argsOnly = true) ServerLevel level,
            @Local(argsOnly = true) BlockPos pos,
            @Local DispenserBlockEntity blockEntity,
            @Local int slot,
            @Local ItemStack stack) {
        MachineMixinSupport.dispenseStarted();
        MachineMixinSupport.Handler handler = MachineMixinSupport.preDispense();
        if (handler == null || behavior == DispenseItemBehavior.NOOP) {
            return behavior;
        }
        return handler.preDispenseRefused(level, pos, blockEntity, slot, stack)
                ? DispenseItemBehavior.NOOP
                : behavior;
    }

    /** Target: the {@code setItem} of the result. Reason: refused armour leaves the slot alone. */
    @WrapWithCondition(
            method = "dispenseFrom",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/entity/DispenserBlockEntity;setItem(ILnet/minecraft/world/item/ItemStack;)V"),
            require = 1)
    private boolean eris$keepSlot(DispenserBlockEntity blockEntity, int slot, ItemStack stack) {
        return !MachineMixinSupport.keepSlot();
    }

    /** Target: the click of an empty dispenser. Reason: a plugin may silence it. */
    @WrapWithCondition(
            method = "dispenseFrom",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;levelEvent(ILnet/minecraft/core/BlockPos;I)V"),
            require = 1)
    private boolean eris$failed(ServerLevel level, int type, BlockPos pos, int data) {
        return MachineMixinSupport.failedEffect(level, pos);
    }

    /** Target: the game event that goes with the click. Reason: the same decision. */
    @WrapWithCondition(
            method = "dispenseFrom",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;gameEvent(Lnet/minecraft/core/Holder;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/gameevent/GameEvent$Context;)V"),
            require = 1)
    private boolean eris$failedEvent(
            ServerLevel level, Holder<GameEvent> event, BlockPos pos, GameEvent.Context context) {
        return !MachineMixinSupport.silent();
    }
}

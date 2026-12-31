// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.CookingMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Target: {@code CampfireBlockEntity}. Reason: {@code CampfireStartEvent} and {@code
 * BlockCookEvent} (ADR-071 I7). NeoForge has no event here. Priority: the protection one.
 */
@Mixin(value = CampfireBlockEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class CampfireBlockEntityMixin {

    /**
     * Target: {@code placeFood}. Reason: the question and its cooking time come before the item
     * leaves the hand. Without a listener the method runs as it is.
     */
    @WrapMethod(method = "placeFood")
    private boolean eris$place(
            LivingEntity entity, ItemStack stack, int ticks, Operation<Boolean> original) {
        if (!CookingMixinSupport.listensCampfireStart()) {
            return original.call(entity, stack, ticks);
        }
        int total =
                CookingMixinSupport.campfireStart(
                        (CampfireBlockEntity) (Object) this, entity, stack, ticks);
        return total >= 0 && original.call(entity, stack, total);
    }

    /**
     * Target: the {@code isItemEnabled} of {@code cookTick}, the last test before the result drops.
     * Reason: false keeps the input on the fire.
     */
    @ModifyExpressionValue(
            method = "cookTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ItemStack;isItemEnabled(Lnet/minecraft/world/flag/FeatureFlagSet;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static boolean eris$cook(
            boolean enabled,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockPos pos,
            @Local(argsOnly = true) CampfireBlockEntity campfire,
            @Local(ordinal = 0) ItemStack source,
            @Local(ordinal = 1) ItemStack result) {
        return CookingMixinSupport.campfireCooks(enabled, level, pos, campfire, source, result);
    }

    /**
     * Target: the stack argument of the {@code Containers.dropItemStack} of {@code cookTick}.
     * Reason: the event's result. An argument change, so that no plugin costs no allocation.
     */
    @ModifyArg(
            method = "cookTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/Containers;dropItemStack(Lnet/minecraft/world/level/Level;DDDLnet/minecraft/world/item/ItemStack;)V"),
            index = 4,
            require = 1)
    private static ItemStack eris$result(ItemStack result) {
        return CookingMixinSupport.cooked(result);
    }
}

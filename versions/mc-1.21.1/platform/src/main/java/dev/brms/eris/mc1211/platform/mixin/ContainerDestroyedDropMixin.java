// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.ItemUseMixinSupport;
import java.util.function.Consumer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 I4: {@code EntityDropItemEvent}. Target: the {@code forEach} of {@code
 * ItemUtils#onContainerDestroyed}. Reason: what a destroyed bundle or shulker box item spills,
 * with the item entity as the dropper. The lambda itself has another name in each build, so the
 * walk is given a consumer that asks, only while a plugin listens.
 */
@Mixin(value = ItemUtils.class, priority = ProtectionMixinPriority.VALUE)
abstract class ContainerDestroyedDropMixin {

    @WrapOperation(
            method = "onContainerDestroyed",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Ljava/lang/Iterable;forEach(Ljava/util/function/Consumer;)V"),
            require = 1)
    private static void eris$spill(
            Iterable<ItemStack> contents,
            Consumer<ItemStack> spawn,
            Operation<Void> original,
            @Local(argsOnly = true) ItemEntity container) {
        if (ItemUseMixinSupport.drop() == null) {
            original.call(contents, spawn);
            return;
        }
        Level level = container.level();
        Consumer<ItemStack> asking =
                stack -> {
                    ItemEntity item =
                            new ItemEntity(
                                    level,
                                    container.getX(),
                                    container.getY(),
                                    container.getZ(),
                                    stack);
                    if (ItemUseMixinSupport.mayDrop(container, item)) {
                        level.addFreshEntity(item);
                    }
                };
        original.call(contents, asking);
    }
}

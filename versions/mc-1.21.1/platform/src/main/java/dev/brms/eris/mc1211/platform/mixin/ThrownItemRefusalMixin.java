// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Cancellable;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.EggItem;
import net.minecraft.world.item.EnderEyeItem;
import net.minecraft.world.item.EnderpearlItem;
import net.minecraft.world.item.ExperienceBottleItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SnowballItem;
import net.minecraft.world.item.ThrowablePotionItem;
import net.minecraft.world.item.WindChargeItem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Target: {@code addFreshEntity} in the {@code use} of the thrown items. Reason: a refused throw
 * keeps the item and answers {@code FAIL}, as Paper does; no statistic and no use follow.
 */
@Mixin(
        value = {
            SnowballItem.class,
            EggItem.class,
            EnderpearlItem.class,
            ExperienceBottleItem.class,
            ThrowablePotionItem.class,
            WindChargeItem.class,
            EnderEyeItem.class
        },
        priority = ProtectionMixinPriority.VALUE)
abstract class ThrownItemRefusalMixin {

    @WrapOperation(
            method = "use",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$refused(
            Level level,
            Entity entity,
            Operation<Boolean> original,
            @Local(argsOnly = true) Player player,
            @Local(argsOnly = true) InteractionHand hand,
            @Cancellable CallbackInfoReturnable<InteractionResultHolder<ItemStack>> ci) {
        boolean added = original.call(level, entity);
        if (!added && PluginSpawnRefusal.refused(entity)) {
            PluginSpawnRefusal.resync(player);
            // The pearl's cooldown is set before the throw; Paper sets none for a refused one.
            if ((Object) this instanceof EnderpearlItem pearl) {
                player.getCooldowns().removeCooldown(pearl);
            }
            ci.setReturnValue(InteractionResultHolder.fail(player.getItemInHand(hand)));
        }
        return added;
    }
}

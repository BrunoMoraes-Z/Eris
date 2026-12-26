// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.brms.eris.mc1211.platform.ShearFishMixinSupport;
import java.util.List;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShearsItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code IShearable} calls of {@code ShearsItem#interactLivingEntity}. Reason (ADR-043
 * section 6): {@code PlayerShearEntityEvent} may refuse the shearing or set the drops. NeoForge has
 * no event for it, and vanilla's {@code mobInteract} branches are dead code on NeoForge.
 */
@Mixin(value = ShearsItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class ShearsItemMixin {

    @ModifyExpressionValue(
            method = "interactLivingEntity",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/common/IShearable;isShearable(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Z"),
            order = ProtectionMixinPriority.VALUE_ORDER,
            require = 1)
    private boolean eris$shear(
            boolean shearable,
            @Local(argsOnly = true) ItemStack stack,
            @Local(argsOnly = true) Player player,
            @Local(argsOnly = true) LivingEntity entity,
            @Local(argsOnly = true) InteractionHand hand,
            @Share("eris$drops") LocalRef<List<ItemStack>> drops) {
        ShearFishMixinSupport.Shears hook = ShearFishMixinSupport.shears();
        return hook == null || !shearable
                ? shearable
                : ShearFishMixinSupport.playerShears(hook, player, hand, entity, stack, drops);
    }

    @ModifyExpressionValue(
            method = "interactLivingEntity",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/common/IShearable;onSheared(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Ljava/util/List;"),
            order = ProtectionMixinPriority.VALUE_ORDER,
            require = 1)
    private List<ItemStack> eris$drops(
            List<ItemStack> game,
            @Local(argsOnly = true) LivingEntity entity,
            @Share("eris$drops") LocalRef<List<ItemStack>> drops) {
        return ShearFishMixinSupport.drops(entity, game, drops);
    }
}

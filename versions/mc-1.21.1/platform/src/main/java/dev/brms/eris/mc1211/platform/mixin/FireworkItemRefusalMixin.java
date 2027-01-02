// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Cancellable;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import dev.brms.eris.mc1211.platform.ShotMixinSupport;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.FireworkRocketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Target: {@code addFreshEntity} in {@code FireworkRocketItem#use}, the elytra boost. Reason: a
 * refused rocket stays in the hand and the use answers as a success, as Paper does. The same site
 * asks {@code PlayerElytraBoostEvent} (ADR-071 track I3).
 */
@Mixin(value = FireworkRocketItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class FireworkItemRefusalMixin {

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
            @Share("keep") LocalBooleanRef keep,
            @Cancellable CallbackInfoReturnable<InteractionResultHolder<ItemStack>> ci) {
        ShotMixinSupport.Handler shots = ShotMixinSupport.launch();
        ShotMixinSupport.Launch verdict = ShotMixinSupport.Launch.GO;
        if (shots != null) {
            verdict = shots.launch(player, entity, player.getItemInHand(hand), hand, true);
            keep.set(verdict == ShotMixinSupport.Launch.KEEP);
        }
        boolean added;
        if (verdict == ShotMixinSupport.Launch.REFUSED) {
            PluginSpawnRefusal.mark(entity);
            added = false;
        } else {
            added = original.call(level, entity);
        }
        if (!added && PluginSpawnRefusal.refused(entity)) {
            PluginSpawnRefusal.resync(player);
            ci.setReturnValue(
                    InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), false));
        }
        return added;
    }

    /** Target: {@code consume} in {@code use}. Reason: a plugin may let the player keep it. */
    @WrapWithCondition(
            method = "use",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ItemStack;consume(ILnet/minecraft/world/entity/LivingEntity;)V"),
            require = 1)
    private boolean eris$consume(
            ItemStack stack,
            int amount,
            LivingEntity holder,
            @Share("keep") LocalBooleanRef keep) {
        if (!keep.get()) {
            return true;
        }
        PluginSpawnRefusal.resync((Player) holder);
        return false;
    }
}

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
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.FireworkRocketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Target: {@code addFreshEntity} in {@code FireworkRocketItem#useOn}. Reason: a refused rocket
 * stays in the hand and the use answers {@code PASS}, as Paper does. The same site asks {@code
 * PlayerLaunchProjectileEvent} (ADR-071 track I3).
 */
@Mixin(value = FireworkRocketItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class FireworkPlaceRefusalMixin {

    @WrapOperation(
            method = "useOn",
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
            @Local(argsOnly = true) UseOnContext context,
            @Share("keep") LocalBooleanRef keep,
            @Cancellable CallbackInfoReturnable<InteractionResult> ci) {
        ShotMixinSupport.Handler shots = ShotMixinSupport.launch();
        ShotMixinSupport.Launch verdict = ShotMixinSupport.Launch.GO;
        // A mod may use a rocket without a player; nobody can be asked then.
        if (shots != null && context.getPlayer() != null) {
            verdict =
                    shots.launch(
                            context.getPlayer(),
                            entity,
                            context.getItemInHand(),
                            context.getHand(),
                            false);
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
            PluginSpawnRefusal.resync(context.getPlayer());
            // Not PASS for a kicked player: the game would go on with the click.
            ci.setReturnValue(
                    PluginSpawnRefusal.gone(context.getPlayer())
                            ? InteractionResult.CONSUME
                            : InteractionResult.PASS);
        }
        return added;
    }

    /** Target: {@code shrink} in {@code useOn}. Reason: a plugin may let the player keep it. */
    @WrapWithCondition(
            method = "useOn",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;shrink(I)V"),
            require = 1)
    private boolean eris$consume(
            ItemStack stack,
            int amount,
            @Local(argsOnly = true) UseOnContext context,
            @Share("keep") LocalBooleanRef keep) {
        if (!keep.get()) {
            return true;
        }
        PluginSpawnRefusal.resync(context.getPlayer());
        return false;
    }
}

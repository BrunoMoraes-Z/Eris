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
import net.minecraft.world.item.EggItem;
import net.minecraft.world.item.EnderEyeItem;
import net.minecraft.world.item.EnderpearlItem;
import net.minecraft.world.item.ExperienceBottleItem;
import net.minecraft.world.item.Item;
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
 * keeps the item and answers {@code FAIL}, as Paper does; no statistic and no use follow. The same
 * site asks {@code PlayerLaunchProjectileEvent} (ADR-071 track I3).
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
            @Share("keep") LocalBooleanRef keep,
            @Cancellable CallbackInfoReturnable<InteractionResultHolder<ItemStack>> ci) {
        // The cooldown as the game left it, to tell it from one a handler sets.
        Item item = (Item) (Object) this;
        boolean cools = item instanceof EnderpearlItem || item instanceof WindChargeItem;
        Object cooling =
                cools && PluginSpawnRefusal.armed() || cools && ShotMixinSupport.launch() != null
                        ? ((ShotCooldownsAccess) player.getCooldowns()).eris$entries().get(item)
                        : null;
        // Paper asks before the spawn, and not for an eye of ender.
        ShotMixinSupport.Handler shots = ShotMixinSupport.launch();
        ShotMixinSupport.Launch verdict = ShotMixinSupport.Launch.GO;
        if (shots != null && !((Object) this instanceof EnderEyeItem)) {
            verdict = shots.launch(player, entity, player.getItemInHand(hand), hand, false);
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
            // The pearl's cooldown is set before the throw, and the client has set one for its
            // own wind charge: both are taken back, as Paper does, unless a handler set its own.
            if (cools
                    && ((ShotCooldownsAccess) player.getCooldowns()).eris$entries().get(item)
                            == cooling) {
                player.getCooldowns().removeCooldown(item);
            }
            ItemStack held = player.getItemInHand(hand);
            ci.setReturnValue(
                    PluginSpawnRefusal.gone(player)
                            ? InteractionResultHolder.consume(held)
                            : InteractionResultHolder.fail(held));
        }
        return added;
    }

    /**
     * Target: {@code consume} in {@code use}. Reason: a plugin may let the thrower keep the item.
     */
    @WrapWithCondition(
            method = "use",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ItemStack;consume(ILnet/minecraft/world/entity/LivingEntity;)V"),
            require = 1)
    private boolean eris$consume(
            ItemStack stack, int amount, LivingEntity holder, @Share("keep") LocalBooleanRef keep) {
        if (!keep.get()) {
            return true;
        }
        PluginSpawnRefusal.resync((Player) holder);
        return false;
    }
}

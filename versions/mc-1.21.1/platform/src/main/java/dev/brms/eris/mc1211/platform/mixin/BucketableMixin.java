// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Cancellable;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.brms.eris.mc1211.platform.ClientResync;
import dev.brms.eris.mc1211.platform.ItemUseMixinSupport;
import java.util.Optional;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Bucketable;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ADR-071 I4: {@code PlayerBucketEntityEvent}. Target: {@code Bucketable#bucketMobPickup}, which
 * the game's fish, axolotls and tadpoles and the bucketable mobs of mods call. Asked after the
 * bucket is filled in memory and before the hand, the criterion or the entity change; a refusal
 * answers {@code FAIL} and shows the client the entity and its inventory again.
 */
@Mixin(value = Bucketable.class, priority = ProtectionMixinPriority.VALUE)
interface BucketableMixin {

    /** Reason: the pickup sound is heard only for a catch nobody refused. */
    @WrapWithCondition(
            method = "bucketMobPickup",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/LivingEntity;playSound(Lnet/minecraft/sounds/SoundEvent;FF)V"),
            require = 1)
    private static boolean eris$sound(
            LivingEntity entity,
            SoundEvent sound,
            float volume,
            float pitch,
            @Local(argsOnly = true) Player player,
            @Share("eris$held") LocalBooleanRef held) {
        held.set(ItemUseMixinSupport.bucket(player) != null);
        return !held.get();
    }

    /** Reason: ask before {@code ItemUtils#createFilledResult} takes the water bucket. */
    @WrapOperation(
            method = "bucketMobPickup",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/animal/Bucketable;saveToBucketTag(Lnet/minecraft/world/item/ItemStack;)V"),
            require = 1)
    private static void eris$ask(
            Bucketable bucketable,
            ItemStack filled,
            Operation<Void> original,
            @Local(argsOnly = true) Player player,
            @Local(argsOnly = true) InteractionHand hand,
            @Local(argsOnly = true) LivingEntity entity,
            @Local(ordinal = 1) LocalRef<ItemStack> bucket,
            @Share("eris$held") LocalBooleanRef held,
            @Cancellable CallbackInfoReturnable<Optional<InteractionResult>> ci) {
        original.call(bucketable, filled);
        ItemUseMixinSupport.Handler handler = ItemUseMixinSupport.bucket(player);
        if (handler != null) {
            ItemStack answer = handler.bucket((ServerPlayer) player, hand, entity, filled);
            if (answer == null) {
                ClientResync.entityAndInventory((ServerPlayer) player, entity);
                ci.setReturnValue(
                        Optional.of(
                                ItemUseMixinSupport.left(player)
                                        ? InteractionResult.CONSUME
                                        : InteractionResult.FAIL));
                return;
            }
            if (answer != filled) {
                bucket.set(answer);
            }
        }
        if (held.get()) {
            entity.playSound(bucketable.getPickupSound(), 1.0F, 1.0F);
        }
    }
}

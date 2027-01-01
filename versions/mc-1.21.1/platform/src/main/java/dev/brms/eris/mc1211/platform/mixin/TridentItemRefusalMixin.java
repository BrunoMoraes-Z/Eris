// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Cancellable;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: {@code addFreshEntity} in {@code TridentItem#releaseUsing}. Reason: a refused throw keeps
 * the trident, as on Paper, and the point of durability the game takes before the throw (Paper
 * takes it only after a successful one). The durability is read around the {@code hurtAndBreak}
 * call. The game cannot break the trident there ({@code isTooDamagedToUse} refuses the last point);
 * a plugin's damage can, and {@code TridentItemWearMixin} then throws nothing.
 */
@Mixin(value = TridentItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class TridentItemRefusalMixin {

    @WrapOperation(
            method = "releaseUsing",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ItemStack;hurtAndBreak(ILnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;)V"),
            require = 1)
    private void eris$damage(
            ItemStack stack,
            int amount,
            LivingEntity holder,
            EquipmentSlot slot,
            Operation<Void> original,
            @Share("damage") LocalIntRef before) {
        if (PluginSpawnRefusal.armed()) {
            // One more than the damage, so that 0 means "not read".
            before.set(stack.getDamageValue() + 1);
        }
        original.call(stack, amount, holder, slot);
    }

    @WrapOperation(
            method = "releaseUsing",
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
            @Local(argsOnly = true) LivingEntity thrower,
            @Local(argsOnly = true) ItemStack trident,
            @Share("damage") LocalIntRef before,
            @Cancellable CallbackInfo ci) {
        boolean added = original.call(level, entity);
        if (!added && PluginSpawnRefusal.refused(entity)) {
            if (before.get() > 0) {
                trident.setDamageValue(before.get() - 1);
            }
            if (thrower instanceof Player player) {
                PluginSpawnRefusal.resync(player);
            }
            ci.cancel();
        }
        return added;
    }
}

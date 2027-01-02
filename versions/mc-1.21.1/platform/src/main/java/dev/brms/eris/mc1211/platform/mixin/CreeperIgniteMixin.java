// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.MobMovementMixinSupport;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 E2: {@code CreeperIgniteEvent}. A refused ignition by hand wears and consumes nothing
 * (ADR-071 rule 1; Paper wears the tool anyway).
 */
@Mixin(value = Creeper.class, priority = ProtectionMixinPriority.VALUE)
abstract class CreeperIgniteMixin {

    // The refusal of the ignite() in hand, read by the item use that called it.
    @Unique private boolean eris$refused;

    /** Target: the ignited flag write of {@code Creeper#ignite}. Reason: the fuse is lit. */
    @WrapOperation(
            method = "ignite",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/network/syncher/SynchedEntityData;set(Lnet/minecraft/network/syncher/EntityDataAccessor;Ljava/lang/Object;)V"),
            require = 1)
    private void eris$ignite(
            SynchedEntityData data,
            EntityDataAccessor<Object> key,
            Object value,
            Operation<Void> original) {
        MobMovementMixinSupport.Handler handler = MobMovementMixinSupport.ignite();
        if (handler == null
                || ((Creeper) (Object) this).isIgnited()
                || handler.ignite((Creeper) (Object) this)) {
            original.call(data, key, value);
        } else {
            eris$refused = true;
        }
    }

    /**
     * Target: the {@code ignite} call of {@code Creeper#mobInteract}. Reason: a refusal of an
     * earlier call must not spare this use.
     */
    @WrapOperation(
            method = "mobInteract",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/monster/Creeper;ignite()V"),
            require = 1)
    private void eris$byHand(Creeper self, Operation<Void> original) {
        eris$refused = false;
        original.call(self);
    }

    /** Target: the fire charge taken by {@code Creeper#mobInteract}. */
    @WrapWithCondition(
            method = "mobInteract",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/item/ItemStack;shrink(I)V"),
            require = 1)
    private boolean eris$consume(ItemStack stack, int amount) {
        return !eris$refused;
    }

    /** Target: the wear of the flint and steel in {@code Creeper#mobInteract}. */
    @WrapWithCondition(
            method = "mobInteract",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ItemStack;hurtAndBreak(ILnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;)V"),
            require = 1)
    private boolean eris$wear(
            ItemStack stack, int amount, LivingEntity holder, EquipmentSlot slot) {
        return !eris$refused;
    }
}

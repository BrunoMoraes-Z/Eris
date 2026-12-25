// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.EntityStateMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.enchantment.EnchantedItemInUse;
import net.minecraft.world.item.enchantment.effects.Ignite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-050 combust: notes the enchantment's owner; changes nothing. */
@Mixin(value = Ignite.class, priority = ProtectionMixinPriority.VALUE)
abstract class IgniteCombustMixin {

    /**
     * Target: {@code igniteForSeconds} in {@code Ignite#apply}. Reason: notes the owner of the
     * enchanted item; without one the event is the plain form.
     */
    @ModifyReceiver(
            method =
                    "apply(Lnet/minecraft/server/level/ServerLevel;ILnet/minecraft/world/item/enchantment/EnchantedItemInUse;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/Entity;igniteForSeconds(F)V"),
            require = 1)
    private Entity eris$combuster(
            Entity victim, float seconds, @Local(argsOnly = true) EnchantedItemInUse used) {
        if (used.owner() != null) {
            EntityStateMixinSupport.note(
                    victim, EntityStateMixinSupport.Fire.ENTITY, null, used.owner());
        }
        return victim;
    }
}

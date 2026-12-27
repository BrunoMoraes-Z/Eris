// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.PickupMixinSupport;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-067, {@code PlayerPickupArrowEvent}: NeoForge has no event for picking up a projectile. A mod
 * projectile that replaces {@code playerTouch} or {@code tryPickup} is not covered.
 */
@Mixin(value = AbstractArrow.class, priority = ProtectionMixinPriority.VALUE)
abstract class AbstractArrowPickupMixin implements PickupMixinSupport.ArrowTouch {

    @Unique private ItemStack eris$replacement;

    @Shadow public AbstractArrow.Pickup pickup;

    @Shadow
    protected abstract ItemStack getPickupItem();

    @Override
    public ItemStack eris$replacement() {
        return eris$replacement;
    }

    @Override
    public void eris$replacement(ItemStack stack) {
        eris$replacement = stack;
    }

    /**
     * Target: the read of {@code shakeTime} in {@code playerTouch}. Reason: it is the game's last
     * test before {@code tryPickup}; a refusal answers 1, so the arrow stays and is asked again.
     */
    @ModifyExpressionValue(
            method = "playerTouch(Lnet/minecraft/world/entity/player/Player;)V",
            at =
                    @At(
                            value = "FIELD",
                            target =
                                    "Lnet/minecraft/world/entity/projectile/AbstractArrow;shakeTime:I",
                            opcode = Opcodes.GETFIELD),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private int eris$pickingUp(int shakeTime, @Local(argsOnly = true) Player player) {
        PickupMixinSupport.ArrowHandler handler = PickupMixinSupport.arrows();
        if (handler == null || shakeTime > 0 || pickup != AbstractArrow.Pickup.ALLOWED) {
            return shakeTime;
        }
        eris$replacement = null;
        return handler.pickingUp(player, (AbstractArrow) (Object) this, getPickupItem())
                ? shakeTime
                : 1;
    }

    /**
     * Target: {@code tryPickup} in {@code playerTouch}. Reason: a plugin's stack lasts one touch.
     */
    @ModifyExpressionValue(
            method = "playerTouch(Lnet/minecraft/world/entity/player/Player;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/projectile/AbstractArrow;tryPickup(Lnet/minecraft/world/entity/player/Player;)Z"),
            require = 1)
    private boolean eris$forget(boolean picked) {
        eris$replacement = null;
        return picked;
    }

    /**
     * Target: {@code getPickupItem} in {@code tryPickup}. Reason: the stack a plugin put on the
     * event's item is the one the player gets.
     */
    @ModifyExpressionValue(
            method = "tryPickup(Lnet/minecraft/world/entity/player/Player;)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/projectile/AbstractArrow;getPickupItem()Lnet/minecraft/world/item/ItemStack;"),
            require = 1)
    private ItemStack eris$givenStack(ItemStack own) {
        return eris$replacement == null ? own : eris$replacement.copy();
    }
}

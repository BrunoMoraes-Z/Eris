// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.WearMixinSupport;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ADR-071 track I2: {@code PlayerItemDamageEvent}, {@code EntityDamageItemEvent} and {@code
 * PlayerItemBreakEvent}. Both sites are inside the one {@code hurtAndBreak} every other overload
 * delegates to, after {@code IItemExtension#damageItem} and the creative check, so a mod item that
 * takes the damage itself is not asked about. Very busy: without a listener each is one field read.
 */
@Mixin(value = ItemStack.class, priority = ProtectionMixinPriority.VALUE)
abstract class ItemStackWearMixin {

    private static final String HURT =
            "hurtAndBreak(ILnet/minecraft/server/level/ServerLevel;"
                    + "Lnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Consumer;)V";

    /**
     * Target: the damage Unbreaking leaves. Reason: the damage can be changed or refused before
     * anything reads it; the game returns by itself for 0. The {@code int} argument still holds the
     * damage before Unbreaking here.
     */
    @ModifyExpressionValue(
            method = HURT,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/enchantment/EnchantmentHelper;processDurabilityChange(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/item/ItemStack;I)I"),
            order = ProtectionMixinPriority.VALUE_ORDER,
            require = 1)
    private int eris$damage(
            int damage,
            @Local(argsOnly = true) int original,
            @Local(argsOnly = true) LivingEntity holder) {
        WearMixinSupport.Damage handler = WearMixinSupport.damage();
        return handler == null
                ? damage
                : handler.damage((ItemStack) (Object) this, holder, damage, original);
    }

    /**
     * Target: the {@code shrink} of a broken item. Reason: the item is still whole there, as Paper
     * reports it. An injection rather than a wrap, so a mod that injects here keeps working.
     */
    @Inject(
            method = HURT,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;shrink(I)V"),
            require = 1)
    private void eris$break(
            int amount,
            ServerLevel level,
            LivingEntity holder,
            Consumer<Item> onBreak,
            CallbackInfo ci) {
        WearMixinSupport.Break handler = WearMixinSupport.breaking();
        if (handler != null) {
            handler.broke((ItemStack) (Object) this, holder);
        }
    }
}

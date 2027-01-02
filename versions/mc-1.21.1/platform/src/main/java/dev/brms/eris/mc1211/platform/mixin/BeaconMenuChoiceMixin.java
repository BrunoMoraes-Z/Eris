// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.StationMixinSupport;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.inventory.BeaconMenu;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/**
 * Target: {@code BeaconMenu#updateEffects} and the payment it removes. Reason: {@code
 * PlayerChangeBeaconEffectEvent} (ADR-071 track I6), asked before the payment is taken.
 */
@Mixin(value = BeaconMenu.class, priority = 1100)
abstract class BeaconMenuChoiceMixin {

    /** Set around the game's update when the plugins keep the payment. */
    @Unique private boolean eris$keepPayment;

    @WrapMethod(method = "updateEffects")
    private void eris$choose(
            Optional<Holder<MobEffect>> primary,
            Optional<Holder<MobEffect>> secondary,
            Operation<Void> original) {
        StationMixinSupport.BeaconHandler handler = StationMixinSupport.beacon();
        if (handler == null) {
            original.call(primary, secondary);
            return;
        }
        StationMixinSupport.Choice choice =
                handler.choose((BeaconMenu) (Object) this, primary, secondary);
        if (choice == null) {
            return;
        }
        boolean before = eris$keepPayment;
        eris$keepPayment = !choice.consume();
        try {
            original.call(choice.primary(), choice.secondary());
        } finally {
            eris$keepPayment = before;
        }
    }

    @WrapWithCondition(
            method = "updateEffects",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/inventory/BeaconMenu$PaymentSlot;"
                                            + "remove(I)Lnet/minecraft/world/item/ItemStack;"),
            require = 1)
    private boolean eris$pay(@Coerce Slot slot, int amount) {
        return !eris$keepPayment;
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import dev.brms.eris.mc1211.platform.MenuMixinSupport;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.inventory.MerchantMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Targets: the {@code setSelectionHint} and {@code tryMoveItems} calls of {@code
 * handleSelectTrade}. Reason: {@code TradeSelectEvent}, one decision for both, before anything
 * moves (ADR-070, track T). With no handler the two calls run as they are. The shared flag says
 * "refused", so a call another mod skips never leaves a refusal behind.
 */
@Mixin(value = ServerGamePacketListenerImpl.class, priority = 1100)
abstract class ServerGamePacketListenerImplTradeMixin {

    @WrapWithCondition(
            method = "handleSelectTrade",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/inventory/MerchantMenu;"
                                            + "setSelectionHint(I)V"),
            require = 1)
    private boolean eris$select(
            MerchantMenu menu, int index, @Share("eris$refused") LocalBooleanRef refused) {
        MenuMixinSupport.TradeHandler handler = MenuMixinSupport.trade();
        if (handler == null) {
            return true;
        }
        boolean allowed =
                handler.allows(((ServerGamePacketListenerImpl) (Object) this).player, menu, index);
        refused.set(!allowed);
        return allowed;
    }

    @WrapWithCondition(
            method = "handleSelectTrade",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/inventory/MerchantMenu;"
                                            + "tryMoveItems(I)V"),
            require = 1)
    private boolean eris$move(
            MerchantMenu menu, int index, @Share("eris$refused") LocalBooleanRef refused) {
        return !refused.get();
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.InventoryClose;
import dev.brms.eris.mc1211.platform.InventoryMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the closes the game makes itself in {@code ServerPlayer}. Reason: {@code
 * InventoryCloseEvent#getReason} (ADR-071 piece G4). Each one only notes why before the close; with
 * no close listener the call is made as it was.
 */
@Mixin(value = ServerPlayer.class, priority = ProtectionMixinPriority.VALUE)
abstract class ServerPlayerCloseReasonMixin {

    private static final String CLOSE =
            "Lnet/minecraft/server/level/ServerPlayer;closeContainer()V";

    private static final String OPEN_MENU =
            "openMenu(Lnet/minecraft/world/MenuProvider;Ljava/util/function/Consumer;)"
                    + "Ljava/util/OptionalInt;";

    /** Target: the {@code stillValid} test of {@code ServerPlayer#tick}. */
    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = CLOSE), require = 1)
    private void eris$unusable(ServerPlayer player, Operation<Void> original) {
        if (InventoryMixinSupport.closing() == null) {
            original.call(player);
        } else {
            InventoryMixinSupport.closeAs(
                    player, InventoryClose.Reason.CANT_USE, () -> original.call(player));
        }
    }

    /** Target: the close of the menu a new one replaces, as the client is told. */
    @WrapOperation(method = OPEN_MENU, at = @At(value = "INVOKE", target = CLOSE), require = 1)
    private void eris$replaced(ServerPlayer player, Operation<Void> original) {
        eris$openNew(player, original);
    }

    /** Target: the same for a menu that closes the old one without telling the client. */
    @WrapOperation(
            method = OPEN_MENU,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerPlayer;doCloseContainer()V"),
            require = 1)
    private void eris$replacedQuietly(ServerPlayer player, Operation<Void> original) {
        eris$openNew(player, original);
    }

    /** Target: the close before a horse's screen opens. */
    @WrapOperation(
            method = "openHorseInventory",
            at = @At(value = "INVOKE", target = CLOSE),
            require = 1)
    private void eris$replacedByHorse(ServerPlayer player, Operation<Void> original) {
        eris$openNew(player, original);
    }

    private static void eris$openNew(ServerPlayer player, Operation<Void> original) {
        if (InventoryMixinSupport.closing() == null) {
            original.call(player);
        } else {
            InventoryMixinSupport.closeAs(
                    player, InventoryClose.Reason.OPEN_NEW, () -> original.call(player));
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.SignOpen;
import dev.brms.eris.mc1211.platform.SignMixinSupport;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ADR-071: {@code PlayerOpenSignEvent} and {@code PlayerSignOpenEvent}, for signs and hanging
 * signs. A mod's sign that keeps {@code openTextEdit} reaches the hook too, but its block has no
 * Bukkit {@code Sign} state, so the binding raises neither event and the editor opens.
 */
@Mixin(value = SignBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class SignBlockOpenMixin {

    /**
     * Target: the head of {@code openTextEdit}. Reason: it comes before the player becomes the
     * sign's editor, so a refusal leaves nobody able to write on it.
     */
    @Inject(
            method =
                    "openTextEdit(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/block/entity/SignBlockEntity;Z)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private void eris$open(Player player, SignBlockEntity sign, boolean front, CallbackInfo ci) {
        SignMixinSupport.Open handler = SignMixinSupport.open();
        if (handler != null && !SignMixinSupport.opens(handler, player, sign, front)) {
            ci.cancel();
        }
    }

    /** Target: the editor opened by a click. Reason: the cause {@code INTERACT}. */
    @WrapOperation(
            method = "useWithoutItem",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/SignBlock;openTextEdit(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/block/entity/SignBlockEntity;Z)V"),
            require = 1)
    private void eris$clicked(
            SignBlock block,
            Player player,
            SignBlockEntity sign,
            boolean front,
            Operation<Void> original) {
        if (SignMixinSupport.open() == null) {
            original.call(block, player, sign, front);
            return;
        }
        SignOpen.Cause before = SignMixinSupport.note(SignOpen.Cause.INTERACT);
        try {
            original.call(block, player, sign, front);
        } finally {
            SignMixinSupport.note(before);
        }
    }
}

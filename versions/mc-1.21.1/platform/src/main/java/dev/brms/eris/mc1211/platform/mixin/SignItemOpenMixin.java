// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.SignOpen;
import dev.brms.eris.mc1211.platform.SignMixinSupport;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.SignItem;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071: the cause {@code PLACE} of {@code PlayerOpenSignEvent}. */
@Mixin(value = SignItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class SignItemOpenMixin {

    @WrapOperation(
            method = "updateCustomBlockEntityTag",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/SignBlock;openTextEdit(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/block/entity/SignBlockEntity;Z)V"),
            require = 1)
    private void eris$placed(
            SignBlock block,
            Player player,
            SignBlockEntity sign,
            boolean front,
            Operation<Void> original) {
        if (SignMixinSupport.open() == null) {
            original.call(block, player, sign, front);
            return;
        }
        SignOpen.Cause before = SignMixinSupport.note(SignOpen.Cause.PLACE);
        try {
            original.call(block, player, sign, front);
        } finally {
            SignMixinSupport.note(before);
        }
    }
}

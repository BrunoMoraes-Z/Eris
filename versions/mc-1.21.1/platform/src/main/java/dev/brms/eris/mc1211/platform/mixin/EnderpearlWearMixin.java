// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.WearMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.EnderpearlItem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 track I2: a pearl whose cooldown handler kicked the thrower. */
@Mixin(value = EnderpearlItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class EnderpearlWearMixin {

    /**
     * Target: the pearl joining the level. Reason: the game starts the cooldown before it throws
     * and consumes; a handler that kicked saved the player with the pearl, so none may fly.
     */
    @WrapWithCondition(
            method = "use",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$thrown(Level level, Entity pearl, @Local(argsOnly = true) Player thrower) {
        return !(WearMixinSupport.listening() && WearMixinSupport.gone(thrower));
    }
}

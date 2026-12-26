// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code EntityType#spawn} call of the armor stand dispense behaviour ({@code
 * DispenseItemBehavior$2}). Reason: Paper keeps the stand when the spawn is refused. An armor stand
 * placed by hand is used up on Paper too.
 */
@Mixin(targets = "net.minecraft.core.dispenser.DispenseItemBehavior$2", priority = 1000)
abstract class ArmorStandDispenseRefusalMixin {

    @ModifyExpressionValue(
            method = "execute",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/EntityType;spawn(Lnet/minecraft/server/level/ServerLevel;Ljava/util/function/Consumer;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/MobSpawnType;ZZ)Lnet/minecraft/world/entity/Entity;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private Entity eris$refusedStand(Entity spawned) {
        return PluginSpawnRefusal.refused(spawned) ? null : spawned;
    }
}

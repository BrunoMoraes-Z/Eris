// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.SpawnEggItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code EntityType#spawn} calls of {@code SpawnEggItem#useOn} and {@code #use}.
 * Reason: Paper's {@code spawn} answers null for a refused spawn, and the game then keeps the egg.
 * A spawn egg used on a mob of its kind, and one in a dispenser, are used up on Paper too and are
 * not touched.
 */
@Mixin(value = SpawnEggItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class SpawnEggRefusalMixin {

    @ModifyExpressionValue(
            method = {"useOn", "use"},
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/EntityType;spawn(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/MobSpawnType;ZZ)Lnet/minecraft/world/entity/Entity;"),
            require = 2,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private Entity eris$refusedEgg(Entity spawned) {
        return PluginSpawnRefusal.refused(spawned) ? null : spawned;
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import dev.brms.eris.mc1211.platform.ShotMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code tryLoadProjectiles} in {@code CrossbowItem#releaseUsing}, which players and mobs
 * reach. Reason: {@code EntityLoadCrossbowEvent} (ADR-071 track I3), before any ammunition is
 * looked up or drawn.
 */
@Mixin(value = CrossbowItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class CrossbowLoadMixin {

    @WrapOperation(
            method = "releaseUsing",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/CrossbowItem;tryLoadProjectiles(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)Z"),
            require = 1)
    private boolean eris$load(
            LivingEntity shooter, ItemStack crossbow, Operation<Boolean> original) {
        ShotMixinSupport.Handler hook = ShotMixinSupport.load();
        if (hook != null) {
            return hook.load(shooter, crossbow, () -> original.call(shooter, crossbow));
        }
        boolean loaded = original.call(shooter, crossbow);
        // A refused arrow loads nothing, while the client already shows a charged crossbow.
        if (!loaded && ShotMixinSupport.ready() != null && shooter instanceof Player player) {
            PluginSpawnRefusal.resync(player);
        }
        return loaded;
    }
}

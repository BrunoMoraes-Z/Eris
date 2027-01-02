// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.ItemUseMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 I4: {@code EntityDropItemEvent}. Target: the {@code addFreshEntity} of {@code
 * Entity#spawnAtLocation(ItemStack, float)}. Reason: the one site of every drop of an entity that
 * is not a death drop; those go to {@code captureDrops} and never reach this call. Hanging entities
 * override it and are not asked about, as on Paper. A condition, so
 * the idle path allocates nothing. The caller still gets the item entity when refused, because mods
 * use it without a check.
 */
@Mixin(value = Entity.class, priority = ProtectionMixinPriority.VALUE)
abstract class EntityDropItemMixin {

    @WrapWithCondition(
            method =
                    "spawnAtLocation(Lnet/minecraft/world/item/ItemStack;F)Lnet/minecraft/world/entity/item/ItemEntity;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$entityDrop(Level level, Entity item) {
        return ItemUseMixinSupport.mayDrop((Entity) (Object) this, (ItemEntity) item);
    }
}

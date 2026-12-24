// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.ItemMixinSupport;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-044: merging ({@code ItemMergeEvent}) and despawning ({@code ItemDespawnEvent}) item
 * entities. NeoForge has no event for a merge, and {@code ItemExpireEvent} only gives extra life:
 * it cannot say "not now".
 */
@Mixin(value = ItemEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class ItemEntityMixin {

    @Shadow private int age;

    @Shadow public int lifespan;

    /**
     * Target: both calls of the private four-argument {@code merge} in {@code tryToMerge}. Reason:
     * the game and the mods have agreed by then, and the arguments say which entity disappears (the
     * third) and which grows (the first).
     */
    @WrapWithCondition(
            method = "tryToMerge(Lnet/minecraft/world/entity/item/ItemEntity;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/item/ItemEntity;merge(Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/world/item/ItemStack;)V"),
            require = 2)
    private boolean eris$merge(
            ItemEntity target, ItemStack targetStack, ItemEntity item, ItemStack itemStack) {
        ItemMixinSupport.Merge handler = ItemMixinSupport.merge();
        return handler == null
                || ItemMixinSupport.mergeAllowed(handler, target, targetStack, item, itemStack);
    }

    /**
     * Target: {@code EventHooks#onItemExpire} in {@code tick}. Reason: the despawn is decided here,
     * after the mods gave their extra life. A refusal restarts the age and adds no life, because
     * {@code lifespan} is clamped and an old item no longer merges.
     */
    @ModifyExpressionValue(
            method = "tick()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/EventHooks;onItemExpire(Lnet/minecraft/world/entity/item/ItemEntity;)I"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private int eris$despawn(int extraLife) {
        ItemMixinSupport.Despawn handler = ItemMixinSupport.despawn();
        // The game's own sum and clamp: an item the mods' extra life keeps does not despawn.
        if (handler == null
                || age < Mth.clamp(lifespan + extraLife, 0, Short.MAX_VALUE - 1)
                || !ItemMixinSupport.despawnRefused(handler, (ItemEntity) (Object) this)) {
            return extraLife;
        }
        age = 0;
        return lifespan < 1 ? 1 - lifespan : 0;
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.EntityWorldMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.behavior.HarvestFarmland;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-045: a farmer villager harvests and plants ({@code EntityChangeBlockEvent}). */
@Mixin(value = HarvestFarmland.class, priority = ProtectionMixinPriority.VALUE)
abstract class HarvestFarmlandMixin {

    @Shadow private BlockPos aboveFarmlandPos;

    /**
     * Target: the {@code destroyBlock} call of {@code HarvestFarmland#tick}. Reason: a refusal
     * keeps the crop.
     */
    @WrapWithCondition(
            method =
                    "tick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/npc/Villager;J)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;destroyBlock(Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$harvest(ServerLevel level, BlockPos pos, boolean drop, Entity villager) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.change();
        return handler == null
                || !EntityWorldMixinSupport.removalRefused(
                        handler, level, villager, pos, level.getBlockState(pos));
    }

    /**
     * Target: the seed tag test of {@code HarvestFarmland#tick}. Reason: asked once per seed the
     * villager is about to plant; a refusal keeps the seed and the next slot is tried.
     */
    @ModifyExpressionValue(
            method =
                    "tick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/npc/Villager;J)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ItemStack;is(Lnet/minecraft/tags/TagKey;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$plant(
            boolean seed,
            @Local ItemStack stack,
            @Local(argsOnly = true) ServerLevel level,
            @Local(argsOnly = true) Villager villager) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.change();
        if (handler == null || !seed || !(stack.getItem() instanceof BlockItem item)) {
            return seed;
        }
        return !EntityWorldMixinSupport.changeRefused(
                handler, level, villager, aboveFarmlandPos, item.getBlock().defaultBlockState());
    }

    /**
     * Target: the {@code SpecialPlantable#villagerCanPlantItem} call of {@code
     * HarvestFarmland#tick}, NeoForge's second way of planting. Reason: a seed that is also a
     * {@code BlockItem} reaches it only when a plugin refused it above (or the seed tag does not
     * hold it), and must not be planted this way instead.
     */
    @ModifyExpressionValue(
            method =
                    "tick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/npc/Villager;J)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/common/SpecialPlantable;villagerCanPlantItem(Lnet/minecraft/world/entity/npc/Villager;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$plantOtherWay(boolean canPlant, @Local ItemStack stack) {
        if (EntityWorldMixinSupport.change() == null || !canPlant) {
            return canPlant;
        }
        return !(stack.getItem() instanceof BlockItem
                && stack.is(ItemTags.VILLAGER_PLANTABLE_SEEDS));
    }
}

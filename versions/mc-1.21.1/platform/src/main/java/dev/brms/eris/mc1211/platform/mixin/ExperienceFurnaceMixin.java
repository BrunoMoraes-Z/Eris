// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.ExperienceMixinSupport;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;

/** ADR-071 track X1: which block the experience of a furnace's stored recipes comes from. */
@Mixin(value = AbstractFurnaceBlockEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class ExperienceFurnaceMixin {

    /**
     * Target: {@code getRecipesToAwardAndPopExperience}. Reason: {@code BlockExpEvent} names the
     * furnace, and the static {@code createExperience} only knows a point.
     */
    @WrapMethod(method = "getRecipesToAwardAndPopExperience", require = 1)
    private List<RecipeHolder<?>> eris$from(
            ServerLevel level, Vec3 at, Operation<List<RecipeHolder<?>>> original) {
        if (!ExperienceMixinSupport.listensBlock()) {
            return original.call(level, at);
        }
        BlockPos previous =
                ExperienceMixinSupport.furnace(((BlockEntity) (Object) this).getBlockPos());
        try {
            return original.call(level, at);
        } finally {
            ExperienceMixinSupport.furnace(previous);
        }
    }
}

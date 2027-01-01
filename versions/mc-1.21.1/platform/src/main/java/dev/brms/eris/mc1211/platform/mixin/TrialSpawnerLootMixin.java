// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.MachineMixinSupport;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code getRandomItems} of {@code TrialSpawner#ejectReward}. Reason: {@code
 * BlockDispenseLootEvent} (ADR-071 I5); an empty list is the game's "nothing to eject". Priority:
 * the protection one.
 */
@Mixin(value = TrialSpawner.class, priority = ProtectionMixinPriority.VALUE)
abstract class TrialSpawnerLootMixin {

    @ModifyExpressionValue(
            method = "ejectReward",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/storage/loot/LootTable;getRandomItems(Lnet/minecraft/world/level/storage/loot/LootParams;)Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"),
            require = 1)
    private ObjectArrayList<ItemStack> eris$loot(
            ObjectArrayList<ItemStack> items,
            @Local(argsOnly = true) ServerLevel level,
            @Local(argsOnly = true) BlockPos pos) {
        MachineMixinSupport.Handler handler = MachineMixinSupport.loot();
        if (handler == null || items.isEmpty()) {
            return items;
        }
        List<ItemStack> answer = handler.spawnerLoot(level, pos, items);
        if (answer == items) {
            return items;
        }
        return answer == null ? new ObjectArrayList<>() : new ObjectArrayList<>(answer);
    }
}

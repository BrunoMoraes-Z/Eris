// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.LootMixinSupport;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-070 track L: {@code LootGenerateEvent}. */
@Mixin(value = LootTable.class, priority = ProtectionMixinPriority.VALUE)
abstract class LootTableMixin {

    /**
     * Target: {@code getAvailableSlots} in {@code fill}. Reason: the loot is rolled, mods' loot
     * modifiers included, and the container not yet touched, which is where Paper asks. A refused
     * fill does not read the slots: reading one rolls a table a handler put back, inside this call,
     * without end. The empty slot list also leaves nothing for an injection of a mod that adds
     * items later in {@code fill} (Lootr's filters).
     */
    @WrapOperation(
            method = "fill",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/storage/loot/LootTable;getAvailableSlots(Lnet/minecraft/world/Container;Lnet/minecraft/util/RandomSource;)Ljava/util/List;"),
            require = 1)
    private List<Integer> eris$lootGenerate(
            LootTable table,
            Container container,
            RandomSource random,
            Operation<List<Integer>> original,
            @Local LootContext context,
            @Local ObjectArrayList<ItemStack> items) {
        LootMixinSupport.Handler handler = LootMixinSupport.handler();
        if (handler == null) {
            return original.call(table, container, random);
        }
        return handler.slots(
                table, container, context, items, () -> original.call(table, container, random));
    }
}

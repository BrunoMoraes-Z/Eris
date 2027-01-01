// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import dev.brms.eris.mc1211.platform.MachineMixinSupport;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.vault.VaultConfig;
import net.minecraft.world.level.block.entity.vault.VaultSharedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code VaultBlockEntity.Server}. Reason: {@code BlockDispenseLootEvent} and {@code
 * VaultDisplayItemEvent} (ADR-071 I5). Priority: the protection one.
 */
@Mixin(
        targets = "net.minecraft.world.level.block.entity.vault.VaultBlockEntity$Server",
        priority = ProtectionMixinPriority.VALUE)
abstract class VaultServerMixin {

    /**
     * Target: the {@code resolveItemsToEject} call of {@code tryInsertKey}. Reason: the key is not
     * used yet, so a refusal keeps it; an empty list is the game's "nothing happens".
     */
    @WrapOperation(
            method = "tryInsertKey",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/entity/vault/VaultBlockEntity$Server;resolveItemsToEject(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/block/entity/vault/VaultConfig;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;)Ljava/util/List;"),
            require = 1)
    private static List<ItemStack> eris$loot(
            ServerLevel level,
            VaultConfig config,
            BlockPos pos,
            Player player,
            Operation<List<ItemStack>> original,
            @Local(argsOnly = true) ItemStack key,
            @Share("eris$emptied") LocalBooleanRef emptied) {
        List<ItemStack> items = original.call(level, config, pos, player);
        MachineMixinSupport.Handler handler = MachineMixinSupport.loot();
        if (handler == null || items.isEmpty()) {
            return items;
        }
        List<ItemStack> answer = handler.vaultLoot(level, pos, player, key, items);
        if (answer == null) {
            return List.of();
        }
        emptied.set(answer.isEmpty());
        return answer;
    }

    /**
     * Target: the emptiness test of the resolved list. Reason: a list a plugin emptied without
     * cancelling still uses the key and marks the player, as on Paper.
     */
    @ModifyExpressionValue(
            method = "tryInsertKey",
            at = @At(value = "INVOKE", target = "Ljava/util/List;isEmpty()Z"),
            require = 1)
    private static boolean eris$emptied(
            boolean empty, @Share("eris$emptied") LocalBooleanRef emptied) {
        return empty && !emptied.get();
    }

    /**
     * Target: the second {@code setDisplayItem} of {@code cycleDisplayItemFromLootTable}, the one
     * with a rolled item. Reason: a plugin may refuse or change what is shown.
     */
    @WrapOperation(
            method = "cycleDisplayItemFromLootTable",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/entity/vault/VaultSharedData;setDisplayItem(Lnet/minecraft/world/item/ItemStack;)V",
                            ordinal = 1),
            require = 1)
    private static void eris$display(
            VaultSharedData data,
            ItemStack item,
            Operation<Void> original,
            @Local(argsOnly = true) ServerLevel level,
            @Local(argsOnly = true) BlockPos pos) {
        MachineMixinSupport.Handler handler = MachineMixinSupport.display();
        ItemStack shown = handler == null ? item : handler.vaultDisplay(level, pos, item);
        if (shown != null) {
            original.call(data, shown);
        }
    }
}

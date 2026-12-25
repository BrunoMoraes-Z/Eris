// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.BlockEntityPluginData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code getUpdateTag} call of {@code
 * ClientboundLevelChunkPacketData$BlockEntityInfo#create}. Reason: as {@link
 * BlockEntityDataPacketMixin}, for the block entities of a chunk packet. The game drops an empty
 * tag after this call, so a block entity whose only entry was plugin data sends none, as on
 * official NeoForge.
 */
@Mixin(
        targets =
                "net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData$BlockEntityInfo",
        priority = ProtectionMixinPriority.VALUE)
abstract class BlockEntityInfoMixin {

    @ModifyExpressionValue(
            method =
                    "create(Lnet/minecraft/world/level/block/entity/BlockEntity;)"
                            + "Lnet/minecraft/network/protocol/game/ClientboundLevelChunkPacketData$BlockEntityInfo;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/entity/BlockEntity;getUpdateTag("
                                            + "Lnet/minecraft/core/HolderLookup$Provider;)"
                                            + "Lnet/minecraft/nbt/CompoundTag;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static CompoundTag eris$strip(
            CompoundTag tag, @Local(argsOnly = true) BlockEntity entity) {
        return BlockEntityPluginData.withoutData(entity, tag);
    }
}

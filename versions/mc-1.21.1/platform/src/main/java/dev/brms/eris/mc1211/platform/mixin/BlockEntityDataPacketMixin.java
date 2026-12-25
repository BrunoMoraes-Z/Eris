// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.BlockEntityPluginData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code BiFunction#apply} call of {@code
 * ClientboundBlockEntityDataPacket#create(BlockEntity, BiFunction)}. Reason: clients never get the
 * plugin data of a block entity (ADR-019 Amendment A), and the update tag of signs and others is a
 * full save. Runs after the wraps of mods; without data the tag is passed through as it is.
 */
@Mixin(value = ClientboundBlockEntityDataPacket.class, priority = ProtectionMixinPriority.VALUE)
abstract class BlockEntityDataPacketMixin {

    @ModifyExpressionValue(
            method =
                    "create(Lnet/minecraft/world/level/block/entity/BlockEntity;"
                            + "Ljava/util/function/BiFunction;)"
                            + "Lnet/minecraft/network/protocol/game/ClientboundBlockEntityDataPacket;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Ljava/util/function/BiFunction;apply(Ljava/lang/Object;"
                                            + "Ljava/lang/Object;)Ljava/lang/Object;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static Object eris$strip(Object tag, @Local(argsOnly = true) BlockEntity entity) {
        return tag instanceof CompoundTag compound
                ? BlockEntityPluginData.withoutData(entity, compound)
                : tag;
    }
}

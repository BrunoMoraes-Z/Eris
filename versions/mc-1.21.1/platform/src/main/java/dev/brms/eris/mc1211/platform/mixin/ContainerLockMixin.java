// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.BeaconMixinSupport;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.LockCode;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 E6: {@code BlockLockCheckEvent}. Target: the {@code canUnlock} call of {@code
 * BaseContainerBlockEntity#canOpen}. Reason: the static method does not know its block. A container
 * that refuses before this call, inside it or on top of it stays shut.
 */
@Mixin(value = BaseContainerBlockEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class ContainerLockMixin {

    @WrapOperation(
            method = "canOpen",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/entity/BaseContainerBlockEntity;canUnlock(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/LockCode;Lnet/minecraft/network/chat/Component;)Z"),
            require = 1)
    private boolean eris$lock(
            Player player, LockCode lock, Component name, Operation<Boolean> original) {
        BeaconMixinSupport.Lock handler = BeaconMixinSupport.lock();
        if (handler != null && player instanceof ServerPlayer server) {
            LockCode tested = handler.check(server, lock, name, (BlockEntity) (Object) this);
            return tested != null && original.call(player, tested, name);
        }
        return original.call(player, lock, name);
    }
}

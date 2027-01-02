// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.ItemUseMixinSupport;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.sniffer.Sniffer;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 I4: {@code EntityDropItemEvent}. Target: the {@code addFreshEntity} of {@code
 * Sniffer#dropSeed}. Reason: a sniffer's seeds.
 */
@Mixin(value = Sniffer.class, priority = ProtectionMixinPriority.VALUE)
abstract class SnifferSeedMixin {

    @WrapWithCondition(
            method = "dropSeed",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$drop(ServerLevel level, Entity item) {
        return ItemUseMixinSupport.mayDrop((Entity) (Object) this, (ItemEntity) item);
    }
}

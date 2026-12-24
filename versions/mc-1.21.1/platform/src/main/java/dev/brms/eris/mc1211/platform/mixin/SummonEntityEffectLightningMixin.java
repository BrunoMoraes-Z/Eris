// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReceiver;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.bridge.LightningStrike;
import dev.brms.eris.mc1211.platform.LightningMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantedItemInUse;
import net.minecraft.world.item.enchantment.effects.SummonEntityEffect;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-050 lightning: the cause of a channeling trident ({@code TRIDENT}) or of another enchantment
 * ({@code ENCHANTMENT}), told apart by the item as Paper does, and the player the game only credits
 * after the bolt is added. Changes nothing.
 */
@Mixin(value = SummonEntityEffect.class, priority = ProtectionMixinPriority.VALUE)
abstract class SummonEntityEffectLightningMixin {

    /**
     * Target: {@code EntityType#spawn} in {@code SummonEntityEffect#apply}, before the call.
     * Reason: the call creates and adds the bolt, so the note has to be open around it.
     */
    @ModifyReceiver(
            method =
                    "apply(Lnet/minecraft/server/level/ServerLevel;ILnet/minecraft/world/item/enchantment/EnchantedItemInUse;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/EntityType;spawn(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/MobSpawnType;)Lnet/minecraft/world/entity/Entity;"),
            require = 1)
    private EntityType<?> eris$open(
            EntityType<?> type,
            ServerLevel level,
            BlockPos pos,
            MobSpawnType spawnType,
            @Local(argsOnly = true) EnchantedItemInUse used) {
        if (LightningMixinSupport.active()) {
            LightningMixinSupport.beginSummon(
                    level,
                    used.itemStack().getItem() == Items.TRIDENT
                            ? LightningStrike.Cause.TRIDENT
                            : LightningStrike.Cause.ENCHANTMENT,
                    used.owner() instanceof ServerPlayer player ? player : null);
        }
        return type;
    }

    /** Target: the result of the same call. Reason: close the note, also when nothing spawned. */
    @ModifyExpressionValue(
            method =
                    "apply(Lnet/minecraft/server/level/ServerLevel;ILnet/minecraft/world/item/enchantment/EnchantedItemInUse;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/EntityType;spawn(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/MobSpawnType;)Lnet/minecraft/world/entity/Entity;"),
            require = 1)
    private Entity eris$close(Entity spawned) {
        LightningMixinSupport.endSummon();
        return spawned;
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.DeathMixinSupport;
import dev.brms.eris.mc1211.platform.InventoryMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-044: {@code PlayerDeathEvent}, while the player still holds the whole inventory. Before it, a
 * {@code InventoryCloseEvent} still waiting from a chunk promotion is delivered (ADR-071). After
 * it, the menu the player dies with is closed, before the game takes the drops (ADR-071).
 */
@Mixin(value = CommonHooks.class, priority = ProtectionMixinPriority.VALUE)
abstract class LivingDeathMixin {

    /**
     * Target: the result of {@code onLivingDeath}. Reason: every {@code LivingDeathEvent} listener
     * ran, so the death is certain, and the game has not yet touched the inventory or sent the
     * message. The result is never changed. Both handlers are null without a plugin listening.
     */
    @ModifyReturnValue(
            method =
                    "onLivingDeath(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/damagesource/DamageSource;)Z",
            at = @At("RETURN"),
            require = 1)
    private static boolean eris$livingDeath(
            boolean cancelled, LivingEntity entity, DamageSource source) {
        // Before the death is reported: what a waiting close gives back is part of the drops. Fake
        // players too, they have menus and inventories.
        InventoryMixinSupport.Closing closing = InventoryMixinSupport.closing();
        if (closing != null && !cancelled && entity instanceof ServerPlayer dying) {
            closing.dying(dying);
        }
        DeathMixinSupport.PlayerDeaths handler = DeathMixinSupport.playerDeaths();
        if (handler != null
                && !cancelled
                && entity instanceof ServerPlayer player
                && !(player instanceof FakePlayer)) {
            handler.died(player, source);
        }
        // Read after the death was reported: its handlers may have closed or opened a menu.
        if (closing != null
                && !cancelled
                && entity instanceof ServerPlayer dead
                && !(dead instanceof FakePlayer)) {
            closing.atDeath(dead);
        }
        return cancelled;
    }
}

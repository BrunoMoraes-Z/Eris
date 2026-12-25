// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.EntityStateMixinSupport;
import java.util.function.Consumer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-050 tame, and the timer note of conversions. */
@Mixin(value = EventHooks.class, priority = ProtectionMixinPriority.VALUE)
abstract class EventHooksEntityStateMixin {

    /**
     * Target: the result of {@code EventHooks#onAnimalTame} ("cancelled"). Reason: every taming
     * asks it, the game's and mods'.
     */
    @ModifyReturnValue(
            method =
                    "onAnimalTame(Lnet/minecraft/world/entity/animal/Animal;Lnet/minecraft/world/entity/player/Player;)Z",
            at = @At("RETURN"),
            require = 1)
    private static boolean eris$tame(
            boolean cancelled,
            @Local(argsOnly = true) Animal animal,
            @Local(argsOnly = true) Player tamer) {
        EntityStateMixinSupport.Tame handler = EntityStateMixinSupport.tame();
        return cancelled || handler != null && handler.refuses(animal, tamer);
    }

    /**
     * Target: the result of {@code EventHooks#canLivingConvert}. Reason: notes the setter of the
     * conversion timer, which a refusal needs; changes nothing.
     */
    @ModifyReturnValue(
            method =
                    "canLivingConvert(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EntityType;Ljava/util/function/Consumer;)Z",
            at = @At("RETURN"),
            require = 1)
    private static boolean eris$timer(
            boolean allowed,
            @Local(argsOnly = true) LivingEntity entity,
            @Local(argsOnly = true) Consumer<Integer> timer) {
        if (allowed && EntityStateMixinSupport.conversion() != null) {
            EntityStateMixinSupport.noteTimer(entity, timer);
        }
        return allowed;
    }
}

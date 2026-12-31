// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.ExperienceMixinSupport;
import java.util.Optional;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantedItemInUse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * ADR-071 track X1: pickup delay, gain, mending and merging of experience orbs. The pickup itself
 * is NeoForge's {@code PlayerXpEvent.PickupXp}. Value hooks only, so nothing is boxed.
 */
@Mixin(value = ExperienceOrb.class, priority = ProtectionMixinPriority.VALUE)
abstract class ExperienceOrbTouchMixin {

    private static final String TOUCH = "playerTouch(Lnet/minecraft/world/entity/player/Player;)V";

    private static final String REPAIR =
            "repairPlayerItems(Lnet/minecraft/server/level/ServerPlayer;I)I";

    /**
     * Target: the experience {@code playerTouch} hands to {@code repairPlayerItems}. Reason: marks
     * the start of a mend, whose questions are limited.
     */
    @ModifyArg(
            method = TOUCH,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/ExperienceOrb;repairPlayerItems(Lnet/minecraft/server/level/ServerPlayer;I)I"),
            index = 1,
            require = 1)
    private int eris$newMend(int experience) {
        ExperienceMixinSupport.newMend();
        return experience;
    }

    /** Target: the 2 ticks of {@code takeXpDelay}. Reason: {@code PlayerExpCooldownChangeEvent}. */
    @ModifyExpressionValue(
            method = TOUCH,
            at = @At(value = "CONSTANT", args = "intValue=2"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private int eris$cooldown(int ticks, @Local(argsOnly = true) Player player) {
        ExperienceMixinSupport.Cooldown handler = ExperienceMixinSupport.cooldown();
        return handler != null && player instanceof ServerPlayer server
                ? handler.ticks(server, ticks)
                : ticks;
    }

    /**
     * Target: the argument of {@code giveExperiencePoints} in {@code playerTouch}. Reason: {@code
     * PlayerExpChangeEvent}, which is for orbs only; mods' {@code XpChange} then sees the result.
     */
    @ModifyArg(
            method = TOUCH,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/player/Player;giveExperiencePoints(I)V"),
            require = 1)
    private int eris$gain(int amount, @Local(argsOnly = true) Player player) {
        ExperienceMixinSupport.Gain handler = ExperienceMixinSupport.gain();
        return handler != null && player instanceof ServerPlayer server
                ? handler.amount(server, (ExperienceOrb) (Object) this, amount)
                : amount;
    }

    /**
     * Target: the {@code Math.min} of {@code repairPlayerItems}, the durability to restore. Reason:
     * {@code PlayerItemMendEvent}. A refusal answers 0 and marks the call, see below.
     */
    @ModifyExpressionValue(
            method = REPAIR,
            at = @At(value = "INVOKE", target = "Ljava/lang/Math;min(II)I"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private int eris$mend(
            int repair,
            @Local(argsOnly = true) ServerPlayer player,
            @Local(argsOnly = true) int experience,
            @Local ItemStack stack,
            @Local Optional<EnchantedItemInUse> picked,
            @Local(ordinal = 1) int possible) {
        // A repair that threw may have left its flag behind.
        ExperienceMixinSupport.mendRefused(false);
        ExperienceMixinSupport.Mend handler = ExperienceMixinSupport.mend();
        if (handler == null) {
            return repair;
        }
        int answer =
                handler.repair(
                        player,
                        (ExperienceOrb) (Object) this,
                        stack,
                        picked,
                        experience,
                        possible,
                        repair);
        if (answer < 0) {
            ExperienceMixinSupport.mendRefused(true);
            return 0;
        }
        return answer;
    }

    /** Target: the damage write of {@code repairPlayerItems}. Reason: a refusal writes nothing. */
    @WrapWithCondition(
            method = REPAIR,
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/item/ItemStack;setDamageValue(I)V"),
            require = 1)
    private boolean eris$keepDamage(ItemStack stack, int damage) {
        return !ExperienceMixinSupport.mendRefused();
    }

    /**
     * Target: the returns of {@code repairPlayerItems}. Reason: a refused repair leaves all the
     * experience to the player, where the game's branch for "nothing repaired" drops it.
     */
    @ModifyReturnValue(method = REPAIR, at = @At("RETURN"), require = 1)
    private int eris$keepExperience(int left, @Local(argsOnly = true) int experience) {
        if (!ExperienceMixinSupport.mendRefused()) {
            return left;
        }
        ExperienceMixinSupport.mendRefused(false);
        return experience;
    }

    /**
     * Target: the {@code merge} of {@code scanForEntities}. Reason: {@code
     * ExperienceOrbMergeEvent}.
     */
    @WrapWithCondition(
            method = "scanForEntities",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/ExperienceOrb;merge(Lnet/minecraft/world/entity/ExperienceOrb;)V"),
            require = 1)
    private boolean eris$merge(ExperienceOrb target, ExperienceOrb source) {
        ExperienceMixinSupport.OrbMerge handler = ExperienceMixinSupport.orbMerge();
        return handler == null || handler.allowed(target, source);
    }
}

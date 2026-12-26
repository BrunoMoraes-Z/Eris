// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.brms.eris.mc1211.platform.ShearFishMixinSupport;
import java.util.List;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Targets: {@code FishingHook#catchingFish} and {@code #retrieve}. Reason (ADR-043 section 7):
 * {@code PlayerFishEvent} may send a fish away, refuse a reel-in, and change or refuse a catch.
 * NeoForge's only event, {@code ItemFishedEvent}, cannot change a catch and a cancel of it removes
 * the bobber. The catch is asked about after every mod, before anything is spawned. The call
 * ordinals are those of NeoForge 21.1.268 (docs/PORTING.md).
 */
@Mixin(value = FishingHook.class, priority = ProtectionMixinPriority.VALUE)
abstract class FishingHookMixin {

    @Shadow private int nibble;

    @ModifyExpressionValue(
            method = "catchingFish",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/util/Mth;nextInt(Lnet/minecraft/util/RandomSource;II)I",
                            ordinal = 1),
            order = ProtectionMixinPriority.VALUE_ORDER,
            require = 1)
    private int eris$lured(int wait) {
        ShearFishMixinSupport.Fishing hook = ShearFishMixinSupport.fishing();
        return hook != null && hook.refusesLure((FishingHook) (Object) this) ? 0 : wait;
    }

    @ModifyExpressionValue(
            method = "catchingFish",
            at =
                    @At(
                            value = "FIELD",
                            target =
                                    "Lnet/minecraft/world/entity/projectile/FishingHook;timeUntilHooked:I",
                            opcode = org.objectweb.asm.Opcodes.GETFIELD,
                            ordinal = 2),
            order = ProtectionMixinPriority.VALUE_ORDER,
            require = 1)
    private int eris$bite(int remaining) {
        ShearFishMixinSupport.Fishing hook = ShearFishMixinSupport.fishing();
        return hook != null && remaining <= 0 && hook.refusesBite((FishingHook) (Object) this)
                ? 1
                : remaining;
    }

    @WrapWithCondition(
            method = "catchingFish",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/network/syncher/SynchedEntityData;set(Lnet/minecraft/network/syncher/EntityDataAccessor;Ljava/lang/Object;)V",
                            ordinal = 0),
            require = 1)
    private boolean eris$failedAttempt(
            SynchedEntityData data, EntityDataAccessor<?> key, Object value) {
        ShearFishMixinSupport.Fishing hook = ShearFishMixinSupport.fishing();
        if (hook != null) {
            hook.failedAttempt((FishingHook) (Object) this);
        }
        return true;
    }

    @ModifyExpressionValue(
            method = "retrieve",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/projectile/FishingHook;shouldStopFishing(Lnet/minecraft/world/entity/player/Player;)Z"),
            order = ProtectionMixinPriority.VALUE_ORDER,
            require = 1)
    private boolean eris$reel(boolean stop, @Local(argsOnly = true) ItemStack rod) {
        ShearFishMixinSupport.Fishing hook = ShearFishMixinSupport.fishing();
        return stop
                || (hook != null
                        && hook.refusesReel((FishingHook) (Object) this, rod, this.nibble > 0));
    }

    @ModifyExpressionValue(
            method = "retrieve",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/entity/player/ItemFishedEvent;isCanceled()Z"),
            order = ProtectionMixinPriority.VALUE_ORDER,
            require = 1)
    private boolean eris$catch(
            boolean cancelled,
            @Local(argsOnly = true) ItemStack rod,
            @Local List<ItemStack> loot,
            @Share("eris$catch") LocalRef<ShearFishMixinSupport.Catch> caught) {
        ShearFishMixinSupport.Fishing hook = ShearFishMixinSupport.fishing();
        if (hook == null || cancelled) {
            return cancelled;
        }
        ShearFishMixinSupport.Catch answer = hook.catching((FishingHook) (Object) this, rod, loot);
        caught.set(answer);
        return answer != null && answer.refused();
    }

    /** A refused catch keeps the bobber: the discard of the cancelled branch does not run. */
    @WrapWithCondition(
            method = "retrieve",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/projectile/FishingHook;discard()V",
                            ordinal = 0),
            require = 1)
    private boolean eris$keepBobber(
            FishingHook self, @Share("eris$catch") LocalRef<ShearFishMixinSupport.Catch> caught) {
        return caught.get() == null || !caught.get().refused();
    }

    @ModifyExpressionValue(
            method = "retrieve",
            at =
                    @At(
                            value = "NEW",
                            target =
                                    "(Lnet/minecraft/world/level/Level;DDDLnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/entity/item/ItemEntity;"),
            order = ProtectionMixinPriority.VALUE_ORDER,
            require = 1)
    private ItemEntity eris$caughtEntity(
            ItemEntity built, @Share("eris$catch") LocalRef<ShearFishMixinSupport.Catch> caught) {
        return caught.get() == null ? built : caught.get().entity(built);
    }

    @ModifyExpressionValue(
            method = "retrieve",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/RandomSource;nextInt(I)I"),
            order = ProtectionMixinPriority.VALUE_ORDER,
            require = 1)
    private int eris$experience(
            int roll, @Share("eris$catch") LocalRef<ShearFishMixinSupport.Catch> caught) {
        return caught.get() == null ? roll : caught.get().experienceRoll(roll);
    }

    /** The second spawn of the loop is the experience orb. */
    @WrapWithCondition(
            method = "retrieve",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z",
                            ordinal = 1),
            require = 1)
    private boolean eris$experienceOrb(
            Level level,
            net.minecraft.world.entity.Entity orb,
            @Share("eris$catch") LocalRef<ShearFishMixinSupport.Catch> caught) {
        return caught.get() == null || caught.get().givesExperience();
    }

    @ModifyReturnValue(method = "retrieve", at = @At("RETURN"))
    private int eris$refusedCatch(
            int damage, @Share("eris$catch") LocalRef<ShearFishMixinSupport.Catch> caught) {
        return caught.get() != null && caught.get().refused() ? 0 : damage;
    }
}

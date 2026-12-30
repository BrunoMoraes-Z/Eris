// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.brms.eris.bridge.PotionEffectChange.Cause;
import dev.brms.eris.mc1211.platform.EffectMixinSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.EffectCure;
import net.neoforged.neoforge.common.EffectCures;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: the effect changes of {@code LivingEntity}. Reason: {@code EntityPotionEffectEvent}
 * (ADR-071 track B2); NeoForge's {@code MobEffectEvent}s cannot refuse an addition and carry no
 * cause. Every question comes after the mods' own answer, and a change a mod refused is not asked
 * about. The removals that happen while the game walks the effect map (expiry, clearing, cures) are
 * only noted inside the walk and asked after it, so a handler may add and remove effects without
 * breaking the game's iterator. With no subscriber every handler returns the game's value.
 */
@Mixin(value = LivingEntity.class, priority = 1000)
abstract class LivingEntityEffectMixin {

    @Shadow @Final private Map<Holder<MobEffect>, MobEffectInstance> activeEffects;

    @Shadow
    protected abstract void onEffectRemoved(MobEffectInstance effect);

    @ModifyExpressionValue(
            method =
                    "addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/common/CommonHooks;canMobEffectBeApplied(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$add(
            boolean applicable,
            @Local(argsOnly = true) MobEffectInstance next,
            @Share("eris$verdict") LocalRef<EffectMixinSupport.Verdict> verdict) {
        EffectMixinSupport.Handler handler = EffectMixinSupport.handler();
        if (handler == null || !applicable) {
            return applicable;
        }
        LivingEntity self = (LivingEntity) (Object) this;
        EffectMixinSupport.Verdict answer =
                handler.add(self, activeEffects.get(next.getEffect()), next);
        verdict.set(answer);
        return answer != EffectMixinSupport.Verdict.REFUSED;
    }

    @WrapOperation(
            method =
                    "addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/effect/MobEffectInstance;update(Lnet/minecraft/world/effect/MobEffectInstance;)Z"),
            require = 1)
    private boolean eris$override(
            MobEffectInstance current,
            MobEffectInstance next,
            Operation<Boolean> original,
            @Share("eris$verdict") LocalRef<EffectMixinSupport.Verdict> verdict) {
        EffectMixinSupport.Verdict answer = verdict.get();
        if (answer == EffectMixinSupport.Verdict.KEEP) {
            return false;
        }
        boolean changed = original.call(current, next);
        return changed || answer == EffectMixinSupport.Verdict.OVERRIDE;
    }

    @ModifyExpressionValue(
            method = "removeEffect",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/EventHooks;onEffectRemoved(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/core/Holder;Lnet/neoforged/neoforge/common/EffectCure;)Z"),
            require = 1)
    private boolean eris$remove(boolean refused, @Local(argsOnly = true) Holder<MobEffect> effect) {
        EffectMixinSupport.Handler handler = EffectMixinSupport.handler();
        if (handler == null || refused) {
            return refused;
        }
        MobEffectInstance instance = activeEffects.get(effect);
        if (instance == null) {
            return false;
        }
        LivingEntity self = (LivingEntity) (Object) this;
        Cause cause = handler.onServerThread() ? EffectMixinSupport.take() : Cause.UNKNOWN;
        return !handler.remove(self, instance, cause, false);
    }

    // --- Expiry ---------------------------------------------------------------------------------

    @ModifyExpressionValue(
            method = "tickEffects",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/entity/living/MobEffectEvent$Expired;isCanceled()Z"),
            require = 1)
    private boolean eris$expiring(
            boolean refused,
            @Local MobEffectInstance instance,
            @Share("eris$expired") LocalRef<List<MobEffectInstance>> expired) {
        if (EffectMixinSupport.handler() == null || refused) {
            return refused;
        }
        List<MobEffectInstance> list = expired.get();
        if (list == null) {
            list = new ArrayList<>(2);
            expired.set(list);
        }
        list.add(instance);
        // Kept for now: the question, and the removal, come after the walk.
        return true;
    }

    @Inject(
            method = "tickEffects",
            at =
                    @At(
                            value = "FIELD",
                            target = "Lnet/minecraft/world/entity/LivingEntity;effectsDirty:Z",
                            opcode = Opcodes.GETFIELD,
                            ordinal = 0),
            require = 1)
    private void eris$expired(
            CallbackInfo ci, @Share("eris$expired") LocalRef<List<MobEffectInstance>> expired) {
        List<MobEffectInstance> list = expired.get();
        if (list == null) {
            return;
        }
        LivingEntity self = (LivingEntity) (Object) this;
        EffectMixinSupport.Handler handler = EffectMixinSupport.handler();
        for (MobEffectInstance instance : list) {
            if (eris$ran(instance)
                    && (handler == null || handler.remove(self, instance, Cause.EXPIRATION, false))
                    && eris$ran(instance)) {
                activeEffects.remove(instance.getEffect());
                onEffectRemoved(instance);
            }
        }
    }

    /** Still the entity's effect, and with no time left, by the game's own test. */
    private boolean eris$ran(MobEffectInstance instance) {
        return activeEffects.get(instance.getEffect()) == instance
                && !instance.isInfiniteDuration()
                && instance.getDuration() <= 0;
    }

    // --- Clearing and cures ---------------------------------------------------------------------

    @ModifyExpressionValue(
            method = "removeAllEffects",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/EventHooks;onEffectRemoved(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/effect/MobEffectInstance;Lnet/neoforged/neoforge/common/EffectCure;)Z"),
            require = 1)
    private boolean eris$clearing(
            boolean refused,
            @Local MobEffectInstance instance,
            @Share("eris$cleared") LocalRef<List<MobEffectInstance>> cleared,
            @Share("eris$cause") LocalRef<Cause> cause) {
        EffectMixinSupport.Handler handler = EffectMixinSupport.handler();
        if (handler == null || refused) {
            return refused;
        }
        List<MobEffectInstance> list = cleared.get();
        if (list == null) {
            list = new ArrayList<>(activeEffects.size());
            cleared.set(list);
            cause.set(handler.onServerThread() ? EffectMixinSupport.take() : Cause.UNKNOWN);
        }
        list.add(instance);
        return true;
    }

    @ModifyReturnValue(method = "removeAllEffects", at = @At("RETURN"), require = 1)
    private boolean eris$clear(
            boolean result,
            @Share("eris$cleared") LocalRef<List<MobEffectInstance>> cleared,
            @Share("eris$cause") LocalRef<Cause> cause) {
        List<MobEffectInstance> list = cleared.get();
        if (list != null) {
            eris$removeAsked(list, cause.get(), true);
        }
        return result;
    }

    @ModifyExpressionValue(
            method = "removeEffectsCuredBy",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/EventHooks;onEffectRemoved(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/effect/MobEffectInstance;Lnet/neoforged/neoforge/common/EffectCure;)Z"),
            require = 1)
    private boolean eris$curing(
            boolean refused,
            @Local MobEffectInstance instance,
            @Share("eris$cured") LocalRef<List<MobEffectInstance>> cured) {
        if (EffectMixinSupport.handler() == null || refused) {
            return refused;
        }
        List<MobEffectInstance> list = cured.get();
        if (list == null) {
            list = new ArrayList<>(activeEffects.size());
            cured.set(list);
        }
        list.add(instance);
        return true;
    }

    @ModifyReturnValue(method = "removeEffectsCuredBy", at = @At("RETURN"), require = 1)
    private boolean eris$cure(
            boolean result,
            @Local(argsOnly = true) EffectCure cure,
            @Share("eris$cured") LocalRef<List<MobEffectInstance>> cured) {
        List<MobEffectInstance> list = cured.get();
        if (list == null) {
            return result;
        }
        // The causes Paper gives the items that carry these cures; honey removes one effect there.
        Cause cause =
                cure == EffectCures.MILK
                        ? Cause.MILK
                        : cure == EffectCures.PROTECTED_BY_TOTEM
                                ? Cause.TOTEM
                                : cure == EffectCures.HONEY ? Cause.FOOD : Cause.UNKNOWN;
        return eris$removeAsked(list, cause, cure != EffectCures.HONEY) || result;
    }

    /** Asks about each effect noted during a walk and removes what was not refused. */
    private boolean eris$removeAsked(List<MobEffectInstance> list, Cause cause, boolean cleared) {
        LivingEntity self = (LivingEntity) (Object) this;
        EffectMixinSupport.Handler handler = EffectMixinSupport.handler();
        boolean removed = false;
        for (MobEffectInstance instance : list) {
            if (activeEffects.get(instance.getEffect()) == instance
                    && (handler == null || handler.remove(self, instance, cause, cleared))
                    && activeEffects.get(instance.getEffect()) == instance) {
                onEffectRemoved(instance);
                activeEffects.remove(instance.getEffect());
                removed = true;
            }
        }
        return removed;
    }

    // --- Death ----------------------------------------------------------------------------------

    @WrapOperation(
            method = "triggerOnDeathMobEffects",
            at = @At(value = "INVOKE", target = "Ljava/util/Map;clear()V"),
            require = 1)
    private void eris$death(
            Map<Holder<MobEffect>, MobEffectInstance> effects, Operation<Void> original) {
        EffectMixinSupport.Handler handler = EffectMixinSupport.handler();
        if (handler != null && !effects.isEmpty()) {
            LivingEntity self = (LivingEntity) (Object) this;
            // As Paper: the event is raised, but the game drops every effect whatever it says.
            for (MobEffectInstance instance : List.copyOf(effects.values())) {
                handler.remove(self, instance, Cause.DEATH, true);
            }
        }
        original.call(effects);
    }

    // --- Causes noted by LivingEntity itself -----------------------------------------------------

    @WrapOperation(
            method = "addEatEffect",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/LivingEntity;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;)Z"),
            require = 1)
    private boolean eris$food(
            LivingEntity target, MobEffectInstance effect, Operation<Boolean> original) {
        return eris$noted(Cause.FOOD, target, effect, original);
    }

    @WrapOperation(
            method = "checkTotemDeathProtection",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/LivingEntity;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;)Z"),
            require = 3)
    private boolean eris$totem(
            LivingEntity target, MobEffectInstance effect, Operation<Boolean> original) {
        return eris$noted(Cause.TOTEM, target, effect, original);
    }

    private static boolean eris$noted(
            Cause cause,
            LivingEntity target,
            MobEffectInstance effect,
            Operation<Boolean> original) {
        if (!EffectMixinSupport.noting()) {
            return original.call(target, effect);
        }
        int previous = EffectMixinSupport.begin(cause);
        try {
            return original.call(target, effect);
        } finally {
            EffectMixinSupport.end(previous);
        }
    }
}

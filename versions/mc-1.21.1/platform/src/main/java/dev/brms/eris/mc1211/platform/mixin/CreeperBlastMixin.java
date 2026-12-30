// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.brms.eris.mc1211.platform.BlastMixinSupport;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ADR-071 B3: {@code ExplosionPrimeEvent} of a creeper. Priority below the default, so these hooks
 * are inside the wrappers of mods (Supplementaries wraps the explosion of a festive creeper).
 */
@Mixin(value = Creeper.class, priority = 500)
abstract class CreeperBlastMixin {

    @Shadow @Final private static EntityDataAccessor<Boolean> DATA_IS_IGNITED;
    @Shadow private int swell;
    @Shadow private int explosionRadius;

    @Shadow
    public abstract boolean isPowered();

    /**
     * Target: the {@code dead} write of {@code Creeper#explodeCreeper}, its first own write and
     * after the head hooks of mods. Reason: a refused creeper must stay alive and stop swelling, as
     * Paper.
     */
    @Inject(
            method = "explodeCreeper",
            at =
                    @At(
                            value = "FIELD",
                            target = "Lnet/minecraft/world/entity/monster/Creeper;dead:Z",
                            opcode = Opcodes.PUTFIELD),
            cancellable = true,
            require = 1)
    private void eris$prime(
            CallbackInfo ci, @Share("blast") LocalRef<BlastMixinSupport.Blast> blast) {
        BlastMixinSupport.Prime handler = BlastMixinSupport.prime();
        if (handler == null) {
            return;
        }
        Creeper self = (Creeper) (Object) this;
        float radius = explosionRadius * (isPowered() ? 2.0F : 1.0F);
        BlastMixinSupport.Blast answer = BlastMixinSupport.prime(handler, self, radius, false);
        if (answer == null) {
            swell = 0;
            self.getEntityData().set(DATA_IS_IGNITED, false);
            ci.cancel();
        } else {
            blast.set(answer);
        }
    }

    /**
     * Target: the explosion of {@code explodeCreeper}. Reason: the radius and fire of the event.
     */
    @WrapOperation(
            method = "explodeCreeper",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;explode(Lnet/minecraft/world/entity/Entity;DDDFLnet/minecraft/world/level/Level$ExplosionInteraction;)Lnet/minecraft/world/level/Explosion;"),
            require = 1)
    private Explosion eris$edited(
            Level level,
            Entity source,
            double x,
            double y,
            double z,
            float radius,
            Level.ExplosionInteraction interaction,
            Operation<Explosion> original,
            @Share("blast") LocalRef<BlastMixinSupport.Blast> blast) {
        BlastMixinSupport.Blast answer = blast.get();
        if (answer == null) {
            return original.call(level, source, x, y, z, radius, interaction);
        }
        if (answer.fireOr(false)) {
            return level.explode(source, x, y, z, answer.radiusOr(radius), true, interaction);
        }
        return original.call(level, source, x, y, z, answer.radiusOr(radius), interaction);
    }
}

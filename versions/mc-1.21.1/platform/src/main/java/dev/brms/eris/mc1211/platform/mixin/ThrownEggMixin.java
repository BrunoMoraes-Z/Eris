// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import dev.brms.eris.mc1211.platform.EggMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.entity.projectile.ThrownEgg;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-062 section 5: {@code PlayerEggThrowEvent}. Target: the two {@code nextInt} rolls of {@code
 * ThrownEgg#onHit}. Reason: the event carries the outcome before anything hatches. NeoForge has no
 * event. An unchanged outcome leaves the hatching to the game's own code.
 */
@Mixin(value = ThrownEgg.class, priority = ProtectionMixinPriority.VALUE)
abstract class ThrownEggMixin extends ThrowableItemProjectile {

    private ThrownEggMixin(Level level) {
        super(null, level);
    }

    @ModifyExpressionValue(
            method = "onHit",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/util/RandomSource;nextInt(I)I",
                            ordinal = 0),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private int eris$firstRoll(int first, @Share("second") LocalIntRef second) {
        EggMixinSupport.Handler handler = EggMixinSupport.egg();
        if (handler == null) {
            return first;
        }
        ThrownEgg egg = (ThrownEgg) (Object) this;
        ServerPlayer owner = EggMixinSupport.owner(egg);
        if (owner == null) {
            return first;
        }
        // Both numbers are rolled before the event, as on Paper.
        RandomSource random = this.random;
        int roll = random.nextInt(32);
        if (handler.hatched(egg, owner, first, roll)) {
            return 1; // nothing hatches: the handler did it
        }
        second.set(roll + 1); // 0 means "not rolled here"
        return first;
    }

    @ModifyExpressionValue(
            method = "onHit",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/util/RandomSource;nextInt(I)I",
                            ordinal = 1),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private int eris$secondRoll(int second, @Share("second") LocalIntRef rolled) {
        return rolled.get() == 0 ? second : rolled.get() - 1;
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.brms.eris.mc1211.platform.EggMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.entity.projectile.ThrownEgg;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-062 section 5: {@code PlayerEggThrowEvent}. Target: the two {@code nextInt} rolls of {@code
 * ThrownEgg#onHit}. Reason: the event carries the outcome before anything hatches. NeoForge has no
 * event. An unchanged outcome leaves the hatching to the game's own code.
 */
@Mixin(value = ThrownEgg.class, priority = ProtectionMixinPriority.VALUE)
abstract class ThrownEggMixin extends ThrowableItemProjectile {

    // The second roll made for the event, plus one; 0 means "not rolled here".
    @Unique private int eris$rolled;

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
    private int eris$firstRoll(int first) {
        eris$rolled = 0;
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
        eris$rolled = roll + 1;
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
    private int eris$secondRoll(int second) {
        return eris$rolled == 0 ? second : eris$rolled - 1;
    }
}

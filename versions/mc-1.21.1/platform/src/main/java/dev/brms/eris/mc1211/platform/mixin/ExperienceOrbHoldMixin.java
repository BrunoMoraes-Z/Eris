// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.BoneMealSupport;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ADR-064: experience that appears while bone meal or a growth runs is held back with the other
 * spawns, so it must be an orb of its own and not merge into one already there.
 */
@Mixin(value = ExperienceOrb.class, priority = ProtectionMixinPriority.VALUE)
abstract class ExperienceOrbHoldMixin {

    /**
     * Target: the head of {@code ExperienceOrb#tryMergeToExisting}. Reason: a merge adds no entity,
     * so nothing could be held back.
     */
    @Inject(method = "tryMergeToExisting", at = @At("HEAD"), cancellable = true, require = 1)
    private static void eris$noMerge(
            ServerLevel level, Vec3 pos, int amount, CallbackInfoReturnable<Boolean> cir) {
        if (BoneMealSupport.holding()) {
            cir.setReturnValue(false);
        }
    }
}

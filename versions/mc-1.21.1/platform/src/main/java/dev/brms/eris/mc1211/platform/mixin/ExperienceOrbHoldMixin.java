// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.brms.eris.mc1211.platform.BoneMealSupport;
import java.util.List;
import net.minecraft.world.entity.ExperienceOrb;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-064: experience that appears while bone meal or a growth runs is held back with the other
 * spawns, so it must be an orb of its own and not merge into one already there.
 */
@Mixin(value = ExperienceOrb.class, priority = ProtectionMixinPriority.VALUE)
abstract class ExperienceOrbHoldMixin {

    /**
     * Target: the {@code getEntities} call of {@code ExperienceOrb#tryMergeToExisting}. Reason: a
     * merge adds no entity, so nothing could be held back; with no orb found, a new one is added.
     */
    @ModifyExpressionValue(
            method = "tryMergeToExisting",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;getEntities(Lnet/minecraft/world/level/entity/EntityTypeTest;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"),
            require = 1)
    private static List<ExperienceOrb> eris$noMerge(List<ExperienceOrb> orbs) {
        return BoneMealSupport.holding() ? List.of() : orbs;
    }
}

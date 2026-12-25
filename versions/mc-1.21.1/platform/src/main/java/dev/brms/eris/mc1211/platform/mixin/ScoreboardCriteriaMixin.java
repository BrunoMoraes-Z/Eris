// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.ScoreboardMixinSupport;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.ScoreAccess;
import net.minecraft.world.scores.ScoreHolder;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code List#forEach} call of {@code Scoreboard#forAllObjectives}, through which the
 * game and mods update every criterion (deaths, health, statistics). Reason (ADR-058): the
 * objectives of a plugin's private scoreboard follow their criteria too, and no event covers these
 * updates. While no private scoreboard has a criterion the handler returns at once; it never stops
 * the game's own update.
 */
@Mixin(value = Scoreboard.class, priority = 1000)
abstract class ScoreboardCriteriaMixin {

    @WrapWithCondition(
            method =
                    "forAllObjectives(Lnet/minecraft/world/scores/criteria/ObjectiveCriteria;"
                            + "Lnet/minecraft/world/scores/ScoreHolder;Ljava/util/function/Consumer;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Ljava/util/List;forEach(Ljava/util/function/Consumer;)V"),
            require = 1)
    private boolean eris$privateCriteria(
            List<Objective> objectives,
            Consumer<? super Objective> each,
            ObjectiveCriteria criteria,
            ScoreHolder holder,
            Consumer<ScoreAccess> action) {
        if (ScoreboardMixinSupport.counting()) {
            ScoreboardMixinSupport.update((Scoreboard) (Object) this, criteria, holder, action);
        }
        return true;
    }
}

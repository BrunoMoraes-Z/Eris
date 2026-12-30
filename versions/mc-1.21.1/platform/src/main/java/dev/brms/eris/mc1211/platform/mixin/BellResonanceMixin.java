// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.BlockActionMixinSupport;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BellBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 B6: {@code BellResonateEvent} and {@code BellRevealRaiderEvent}. */
@Mixin(value = BellBlockEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class BellResonanceMixin {

    /**
     * Target: the {@code forEach(glow)} of {@code makeRaidersGlow}. Reason: the only place that
     * knows the bell and the raiders together. The game's own consumer still makes them glow.
     */
    @WrapOperation(
            method = "makeRaidersGlow",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Ljava/util/stream/Stream;forEach(Ljava/util/function/Consumer;)V"),
            require = 1)
    private static void eris$resonate(
            Stream<LivingEntity> raiders,
            Consumer<LivingEntity> glow,
            Operation<Void> original,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockPos pos) {
        BlockActionMixinSupport.Bell handler = BlockActionMixinSupport.bell();
        ServerLevel server = handler == null ? null : FireMixinSupport.serverLevel(level);
        if (server == null) {
            original.call(raiders, glow);
            return;
        }
        Consumer<LivingEntity> reveal =
                raider -> {
                    if (!handler.revealRefused(server, pos, raider)) {
                        glow.accept(raider);
                    }
                };
        original.call(handler.resonate(server, pos, raiders), reveal);
    }
}

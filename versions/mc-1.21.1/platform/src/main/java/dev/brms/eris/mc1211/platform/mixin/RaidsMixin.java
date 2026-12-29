// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.RaidMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raids;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** ADR-070 track R on {@code Raids}: {@code RaidTriggerEvent}. NeoForge has no raid event. */
@Mixin(value = Raids.class, priority = ProtectionMixinPriority.VALUE)
abstract class RaidsMixin {

    /**
     * Target: the first {@code isStarted} of {@code createOrExtendRaid}, after the raid was found
     * or made and before it enters the map. Reason: a refused new raid must leave nothing in the
     * save. Asked when Paper asks: a raid not started yet, or a running one with room for more
     * omen.
     */
    @Inject(
            method =
                    "createOrExtendRaid(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/entity/raid/Raid;",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/raid/Raid;isStarted()Z",
                            ordinal = 0),
            cancellable = true,
            require = 1)
    private void eris$trigger(
            ServerPlayer player, BlockPos pos, CallbackInfoReturnable<Raid> cir, @Local Raid raid) {
        RaidMixinSupport.Handler handler = RaidMixinSupport.handler();
        if (handler == null || player instanceof FakePlayer) {
            return;
        }
        boolean asks =
                !raid.isStarted()
                        || !raid.isOver()
                                && !raid.isStopped()
                                && raid.getRaidOmenLevel() < raid.getMaxRaidOmenLevel();
        if (asks && !handler.trigger(raid, player)) {
            player.removeEffect(MobEffects.RAID_OMEN);
            cir.setReturnValue(null);
        }
    }
}

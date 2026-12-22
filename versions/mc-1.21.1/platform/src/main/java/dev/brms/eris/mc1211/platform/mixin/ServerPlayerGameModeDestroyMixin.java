// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.BlockDropMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code ServerPlayerGameMode#destroyBlock(BlockPos)}, observed at its returns. Reason
 * (ADR-031 Amendment B): Bukkit's {@code BlockDropItemEvent} fires after every player break, with
 * an empty list for a creative break and for a wrong-tool break, but NeoForge's {@code
 * BlockDropsEvent} exists only when the break dropped something, so the empty event needs a site
 * after the break. The hook changes nothing: it tells the handler the result and returns it.
 *
 * <p>It is a {@code @ModifyReturnValue}, not a {@code @WrapMethod}: it needs no {@code Operation},
 * {@code CallbackInfo} or boxed value, so with no plugin runtime the cost is one volatile read and
 * the hook allocates nothing (asserted by {@code NoPluginAllocationGameTests}).
 *
 * <p>Limitation: a return that another mod adds with its own cancellable injection after {@code
 * fireBlockBreak} is not seen by this hook. A break that leaves through it gets no empty {@code
 * BlockDropItemEvent} and no plugin experience, and the pending outcome is dropped by the position
 * and tick guards of the bridge.
 */
@Mixin(value = ServerPlayerGameMode.class, priority = 1_000_000)
abstract class ServerPlayerGameModeDestroyMixin {

    @ModifyReturnValue(method = "destroyBlock", at = @At("RETURN"), require = 1)
    private boolean eris$destroyBlock(boolean broken, BlockPos pos) {
        BlockDropMixinSupport.Handler handler = BlockDropMixinSupport.handler();
        if (handler != null) {
            handler.afterBreak(pos, broken);
        }
        return broken;
    }
}

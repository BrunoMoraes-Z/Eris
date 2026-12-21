// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.BlockDropMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Target: {@code ServerPlayerGameMode#destroyBlock(BlockPos)}, wrapped as a whole. Reason (ADR-031
 * Amendment B): Bukkit's {@code BlockDropItemEvent} fires after every player break, with an empty
 * list for a creative break and for a wrong-tool break, but NeoForge's {@code BlockDropsEvent}
 * exists only when the break dropped something, so the empty event needs a site after the break.
 * The wrap changes nothing: it runs the original and tells the handler the result. With no plugin
 * runtime the handler is null and the cost is one volatile read.
 */
@Mixin(value = ServerPlayerGameMode.class, priority = 1_000_000)
abstract class ServerPlayerGameModeDestroyMixin {

    @WrapMethod(method = "destroyBlock", require = 1)
    private boolean eris$destroyBlock(BlockPos pos, Operation<Boolean> original) {
        boolean broken = original.call(pos);
        BlockDropMixinSupport.Handler handler = BlockDropMixinSupport.handler();
        if (handler != null) {
            handler.afterBreak(pos, broken);
        }
        return broken;
    }
}

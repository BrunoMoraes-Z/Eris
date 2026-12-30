// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.BlockActionMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** ADR-071 B6: {@code BlockBreakProgressUpdateEvent}. */
@Mixin(value = ServerLevel.class, priority = ProtectionMixinPriority.VALUE)
abstract class BreakProgressMixin {

    /** Target: the head of {@code destroyBlockProgress}. Reason: every crack shown passes here. */
    @Inject(method = "destroyBlockProgress", at = @At("HEAD"), require = 1)
    private void eris$progress(int breakerId, BlockPos pos, int progress, CallbackInfo ci) {
        BlockActionMixinSupport.Progress handler = BlockActionMixinSupport.progress();
        ServerLevel level = (ServerLevel) (Object) this;
        if (handler != null && level.getServer().isSameThread()) {
            handler.progress(level, breakerId, pos, progress);
        }
    }
}

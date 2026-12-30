// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.BlockActionMixinSupport;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.NoteBlock;
import net.neoforged.neoforge.event.level.NoteBlockEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 B6: {@code NotePlayEvent}, asked with what {@code NoteBlockEvent.Play} left after every
 * mod, and only when no mod cancelled it.
 */
@Mixin(value = NoteBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class NoteBlockPlayMixin {

    /** Target: the {@code isCanceled} test of {@code triggerEvent}. */
    @ModifyExpressionValue(
            method = "triggerEvent",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/level/NoteBlockEvent$Play;isCanceled()Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$play(
            boolean cancelled,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockPos pos,
            @Local NoteBlockEvent.Play event) {
        BlockActionMixinSupport.Note handler = BlockActionMixinSupport.note();
        if (cancelled || handler == null) {
            return cancelled;
        }
        ServerLevel server = FireMixinSupport.serverLevel(level);
        return server != null && handler.refused(server, pos, event);
    }
}

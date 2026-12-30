// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import dev.brms.eris.mc1211.platform.SignMixinSupport;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071: {@code PlayerSignCommandPreprocessEvent} for the commands of a clicked sign. */
@Mixin(value = SignBlockEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class SignBlockEntityCommandMixin {

    /**
     * Target: the {@code performPrefixedCommand} of a click event. Reason: the command keeps the
     * game's own source (the sign's permission level), and only its text is changed or dropped. A
     * refusal ends the click: the later lines do not run, as on Paper.
     */
    @WrapOperation(
            method = "executeClickCommandsIfPresent",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/commands/Commands;performPrefixedCommand(Lnet/minecraft/commands/CommandSourceStack;Ljava/lang/String;)V"),
            require = 1)
    private void eris$command(
            Commands commands,
            CommandSourceStack source,
            String command,
            Operation<Void> original,
            @Local(argsOnly = true) Player player,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockPos pos,
            @Local(argsOnly = true) boolean front,
            @Share("refused") LocalBooleanRef refused) {
        if (refused.get()) {
            return;
        }
        SignMixinSupport.Click handler = SignMixinSupport.click();
        if (handler == null
                || !(player instanceof ServerPlayer real)
                || real instanceof FakePlayer
                || !real.server.isSameThread()) {
            original.call(commands, source, command);
            return;
        }
        String run = handler.command(real, level, pos, front, command);
        if (run == null) {
            refused.set(true);
            return;
        }
        original.call(commands, source, run);
    }

    @ModifyReturnValue(method = "executeClickCommandsIfPresent", at = @At("RETURN"), require = 1)
    private boolean eris$ran(boolean ran, @Share("refused") LocalBooleanRef refused) {
        return ran && !refused.get();
    }
}

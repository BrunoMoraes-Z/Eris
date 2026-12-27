// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.CommandMixinSupport;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.world.level.BaseCommandBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code Commands#performPrefixedCommand} call of {@code
 * BaseCommandBlock#performCommand}, command blocks and command minecarts. Reason (ADR-067): Paper's
 * {@code ServerCommandEvent}. A command block may run every tick: idle, this is one volatile read.
 */
@Mixin(value = BaseCommandBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class BaseCommandBlockMixin {

    @WrapWithCondition(
            method = "performCommand(Lnet/minecraft/world/level/Level;)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/commands/Commands;performPrefixedCommand("
                                            + "Lnet/minecraft/commands/CommandSourceStack;"
                                            + "Ljava/lang/String;)V"),
            require = 1)
    private boolean eris$blockCommand(
            Commands commands, CommandSourceStack source, String command) {
        CommandMixinSupport.Server handler = CommandMixinSupport.server();
        return handler == null || handler.runsServer(commands, source, command, true);
    }
}

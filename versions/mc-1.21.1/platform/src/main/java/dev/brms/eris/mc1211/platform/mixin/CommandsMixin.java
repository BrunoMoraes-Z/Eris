// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.brigadier.CommandDispatcher;
import dev.brms.eris.mc1211.platform.command.ErisCommandDispatcher;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code new CommandDispatcher} in {@code Commands.<init>}. Reason: Brigadier lives in
 * the boot layer and cannot be transformed (ADR-014, Amendment A.8.1), so Eris substitutes the
 * dispatcher with an {@link ErisCommandDispatcher} whose nodes let permission providers decide
 * {@code canUse}. The dispatcher is created once per {@code Commands} (start and {@code /reload}).
 * With no provider the nodes behave like stock ones. The kill switch {@value
 * ErisCommandDispatcher#KILL_SWITCH}{@code =false} keeps the stock dispatcher; the Mixin stays
 * applied either way.
 *
 * <p>Second target: the {@code EventHooks.onCommandRegister} call at the end of {@code
 * Commands.<init>}, which posts {@code RegisterCommandsEvent}. Reason: the same-name command policy
 * (ADR-014, Amendment C) needs to know which root labels Minecraft itself registered, and the only
 * moment that is exact is right before any mod can add one; a listener cannot give that, since
 * another mod may listen earlier. It only records the label names (a copy of about ninety strings,
 * once per {@code Commands}) and then calls the original unchanged.
 */
@Mixin(value = Commands.class, priority = 1000)
abstract class CommandsMixin {

    @WrapOperation(
            method = "<init>",
            at = @At(value = "NEW", target = "com/mojang/brigadier/CommandDispatcher"),
            require = 1)
    private CommandDispatcher<CommandSourceStack> eris$dispatcher(
            Operation<CommandDispatcher<CommandSourceStack>> original) {
        if (!ErisCommandDispatcher.enabled()) {
            return original.call();
        }
        return new ErisCommandDispatcher();
    }

    @WrapOperation(
            method = "<init>",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/EventHooks;onCommandRegister(Lcom/mojang/brigadier/CommandDispatcher;Lnet/minecraft/commands/Commands$CommandSelection;Lnet/minecraft/commands/CommandBuildContext;)V"),
            require = 1)
    private void eris$sealVanilla(
            CommandDispatcher<CommandSourceStack> dispatcher,
            Commands.CommandSelection selection,
            CommandBuildContext context,
            Operation<Void> original) {
        ErisCommandDispatcher.sealVanilla(dispatcher);
        original.call(dispatcher, selection, context);
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.brms.eris.mc1211.platform.WorldEventMixinSupport;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.commands.GameRuleCommand;
import net.minecraft.world.level.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-070 track W: {@code WorldGameRuleChangeEvent} of {@code /gamerule}. */
@Mixin(value = GameRuleCommand.class, priority = ProtectionMixinPriority.VALUE)
abstract class GameRuleCommandMixin {

    /**
     * Target: {@code setFromArgument} in {@code setRule}. Reason: the command's write; a refused
     * one still reports the value that stayed, as on Paper. A rule of a type of a mod is not asked
     * about.
     */
    @WrapOperation(
            method = "setRule",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/GameRules$Value;setFromArgument(Lcom/mojang/brigadier/context/CommandContext;Ljava/lang/String;)V"),
            require = 1)
    private static void eris$gameRule(
            GameRules.Value<?> rule,
            CommandContext<CommandSourceStack> context,
            String argument,
            Operation<Void> original,
            @Local(argsOnly = true) GameRules.Key<?> key) {
        WorldEventMixinSupport.Handler handler = WorldEventMixinSupport.handler();
        if (handler != null) {
            String value = null;
            if (rule.getClass() == GameRules.BooleanValue.class) {
                value = String.valueOf(BoolArgumentType.getBool(context, argument));
            } else if (rule.getClass() == GameRules.IntegerValue.class) {
                value = String.valueOf(IntegerArgumentType.getInteger(context, argument));
            }
            if (value != null && !handler.gameRuleCommand(context.getSource(), key, value)) {
                return;
            }
        }
        original.call(rule, context, argument);
    }
}

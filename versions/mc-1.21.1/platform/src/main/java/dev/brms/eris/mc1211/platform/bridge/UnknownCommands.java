// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.UnknownCommand;
import dev.brms.eris.mc1211.platform.CommandMixinSupport;
import dev.brms.eris.mc1211.platform.mixin.CommandSourceStackAccess;
import java.util.Objects;
import java.util.function.Function;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Fires {@code command.unknown} (ADR-070) for a command line that did not parse. The message the
 * plugins see is Paper's single one, built from the game's two; while they leave it alone, the game
 * sends its two as without plugins. The Mixin switch is on only while a plugin listens. Nothing
 * here logs a command line.
 */
final class UnknownCommands implements CommandMixinSupport.Unknown {

    private final Function<CommandSourceStack, CommandSenderBridge> senders;
    private final System.Logger logger;
    private final SimpleHookPoint<UnknownCommand> hook;
    private final ActivatingHookPoint<UnknownCommand> active;
    // Guarded by this.
    private boolean closed;
    private boolean failureLogged;

    UnknownCommands(
            Function<CommandSourceStack, CommandSenderBridge> senders, System.Logger logger) {
        this.senders = senders;
        this.logger = logger;
        this.hook = new SimpleHookPoint<>("command.unknown", logger);
        this.active = new ActivatingHookPoint<>(hook, this::sync);
    }

    HookPoint<UnknownCommand> hook() {
        return active;
    }

    boolean listening() {
        return hook.hasSubscribers();
    }

    private synchronized void sync() {
        if (!closed && hook.hasSubscribers()) {
            CommandMixinSupport.setUnknown(this);
        } else {
            CommandMixinSupport.clearUnknown(this);
        }
    }

    synchronized void close() {
        closed = true;
        CommandMixinSupport.clearUnknown(this);
    }

    @Override
    public boolean keepsGameMessage(
            CommandSourceStack source,
            String line,
            Component error,
            CommandSyntaxException failure) {
        // Server thread only; a fake player is a mod's own business (ADR-016).
        if (!source.getServer().isSameThread() || source.getEntity() instanceof FakePlayer) {
            return true;
        }
        UnknownCommand event;
        String offered;
        Component replacement;
        try {
            var registries = source.getServer().registryAccess();
            offered = Texts.toJson(message(line, error, failure), registries);
            event = new UnknownCommand(senders.apply(source), line, offered);
            hook.fire(event);
            if (Objects.equals(offered, event.messageJson())) {
                return true;
            }
            replacement =
                    event.messageJson() == null
                            ? null
                            : Texts.json(event.messageJson(), registries);
        } catch (Throwable t) {
            // Before anything was sent: fail open, with the class only.
            if (!failureLogged) {
                failureLogged = true;
                logger.log(
                        System.Logger.Level.ERROR,
                        "The command.unknown hook failed; the game's message is sent: "
                                + t.getClass().getName());
            }
            return true;
        }
        // Paper's sendFailure(message, false): the plugin's colours, not the red of a failure.
        if (replacement != null
                && source.source.acceptsFailure()
                && !((CommandSourceStackAccess) source).eris$silent()) {
            source.source.sendSystemMessage(replacement);
        }
        CommandMixinSupport.silence(failure);
        return false;
    }

    /** Paper's message: in red, the game's error and, on a second line, where the parse stopped. */
    private static Component message(String line, Component error, CommandSyntaxException failure) {
        MutableComponent message = Component.empty().withStyle(ChatFormatting.RED).append(error);
        String input = failure.getInput();
        if (input == null || failure.getCursor() < 0) {
            return message;
        }
        int cursor = Math.min(input.length(), failure.getCursor());
        MutableComponent context =
                Component.empty()
                        .withStyle(ChatFormatting.GRAY)
                        .withStyle(style ->
                                style.withClickEvent(
                                        new ClickEvent(
                                                ClickEvent.Action.SUGGEST_COMMAND, "/" + line)));
        if (cursor > 10) {
            context.append(CommonComponents.ELLIPSIS);
        }
        context.append(input.substring(Math.max(0, cursor - 10), cursor));
        if (cursor < input.length()) {
            context.append(
                    Component.literal(input.substring(cursor))
                            .withStyle(ChatFormatting.RED, ChatFormatting.UNDERLINE));
        }
        context.append(
                Component.translatable("command.context.here")
                        .withStyle(ChatFormatting.RED, ChatFormatting.ITALIC));
        return message.append("\n").append(context);
    }
}

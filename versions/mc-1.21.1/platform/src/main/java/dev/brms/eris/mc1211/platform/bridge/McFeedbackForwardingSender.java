// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.SenderKind;
import java.util.function.Consumer;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;

/**
 * Runs as {@code wrapped} and hands every reply to a receiver instead (Paper's {@code
 * FeedbackForwardingSender}). Created by the platform only: no bridge-api factory builds one.
 */
final class McFeedbackForwardingSender implements CommandSenderBridge, StackSender {

    private final CommandSenderBridge wrapped;
    private final CommandSourceStack stack;
    private final Consumer<Component> receiver;

    McFeedbackForwardingSender(CommandSenderBridge wrapped, Consumer<Component> receiver) {
        this.wrapped = wrapped;
        this.receiver = receiver;
        this.stack = SenderSources.stackOf(wrapped).withSource(new Forwarding(receiver));
    }

    @Override
    public CommandSourceStack commandSource() {
        return stack;
    }

    @Override
    public String name() {
        return wrapped.name();
    }

    @Override
    public void sendMessage(String legacyText) {
        receiver.accept(Texts.legacy(legacyText));
    }

    @Override
    public void sendComponent(String componentJson) {
        receiver.accept(
                Texts.json(
                        componentJson,
                        SenderSources.stackOf(wrapped).getServer().registryAccess()));
    }

    @Override
    public boolean hasPermission(String permission) {
        return wrapped.hasPermission(permission);
    }

    @Override
    public SenderKind kind() {
        return SenderKind.FEEDBACK_FORWARDING;
    }

    private record Forwarding(Consumer<Component> receiver) implements CommandSource {
        @Override
        public void sendSystemMessage(Component message) {
            receiver.accept(message);
        }

        @Override
        public boolean acceptsSuccess() {
            return true;
        }

        @Override
        public boolean acceptsFailure() {
            return true;
        }

        @Override
        public boolean shouldInformAdmins() {
            return false;
        }
    }
}

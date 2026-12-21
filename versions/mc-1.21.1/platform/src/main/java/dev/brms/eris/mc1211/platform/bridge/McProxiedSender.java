// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.SenderKind;
import net.minecraft.commands.CommandSourceStack;

/**
 * Runs as the callee and sends its feedback to the caller (Paper's {@code ProxiedCommandSender}).
 * The stack is the callee's, with the caller's command source: entity, position, level and
 * permission level stay the callee's, the replies go where the caller's source sends them.
 */
final class McProxiedSender implements CommandSenderBridge, StackSender {

    private final CommandSenderBridge caller;
    private final CommandSenderBridge callee;
    private final CommandSourceStack stack;

    /** Both senders must map to a source; otherwise {@link IllegalArgumentException}. */
    McProxiedSender(CommandSenderBridge caller, CommandSenderBridge callee) {
        this.caller = caller;
        this.callee = callee;
        this.stack = SenderSources.stackOf(callee).withSource(SenderSources.stackOf(caller).source);
    }

    @Override
    public CommandSourceStack commandSource() {
        return stack;
    }

    @Override
    public String name() {
        return callee.name();
    }

    @Override
    public void sendMessage(String legacyText) {
        caller.sendMessage(legacyText);
    }

    @Override
    public void sendComponent(String componentJson) {
        caller.sendComponent(componentJson);
    }

    @Override
    public boolean hasPermission(String permission) {
        return callee.hasPermission(permission);
    }

    @Override
    public SenderKind kind() {
        return SenderKind.PROXIED;
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.CommandCompletionRequest;
import dev.brms.eris.bridge.CommandHandler;
import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.PlayerBridge;
import java.util.List;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ProxiedCommandSender;

/**
 * Keeps plugin commands from a mod machine that is no operator's (ADR-040 section 6, items 4a and
 * 4b). Every {@link CommandHandler} of the binding goes through {@link #guard}, and every way to
 * dispatch a line asks {@link #refuses(CommandSender)} first. A failure of the gate refuses. A
 * sender that is no machine costs one type test and, for a player, one {@code machine()} call.
 */
final class MachineGate {

    private MachineGate() {}

    /**
     * Whether no command may be dispatched as {@code sender}: the {@code Player} of a machine that
     * events hand out, always; the sender of a machine's command unless the gate is open now; and a
     * proxy with either of them on one of its sides.
     */
    static boolean refuses(CommandSender sender) {
        try {
            if (sender instanceof ErisMachinePlayer) {
                return true;
            }
            if (sender instanceof ErisMachineCommandSender machine) {
                return !machine.isOp();
            }
            if (sender instanceof ProxiedCommandSender proxied) {
                return refuses(proxied.getCaller()) || refuses(proxied.getCallee());
            }
            return false;
        } catch (VirtualMachineError e) {
            throw e;
        } catch (Throwable e) {
            return true;
        }
    }

    private static boolean refuses(ErisServer server, CommandSenderBridge sender) {
        try {
            return sender instanceof PlayerBridge player
                    && player.machine().isPresent()
                    && refuses(server.objects().sender(sender));
        } catch (VirtualMachineError e) {
            throw e;
        } catch (Throwable e) {
            return true;
        }
    }

    /**
     * {@code handler} behind the gate: a refused machine does not see the command, gets no
     * completions, and the handler is not called.
     */
    static CommandHandler guard(ErisServer server, CommandHandler handler) {
        return new CommandHandler() {
            @Override
            public boolean execute(CommandSenderBridge sender, String label, String[] args) {
                return !refuses(server, sender) && handler.execute(sender, label, args);
            }

            @Override
            public boolean testPermissionSilent(CommandSenderBridge sender) {
                return !refuses(server, sender) && handler.testPermissionSilent(sender);
            }

            @Override
            public List<String> complete(
                    CommandSenderBridge sender, CommandCompletionRequest request) {
                return refuses(server, sender) ? List.of() : handler.complete(sender, request);
            }
        };
    }
}

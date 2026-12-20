// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** The plugin-side executor of a command registered through {@link CommandBridge}. */
@FunctionalInterface
public interface CommandHandler {

    /**
     * Runs the command on the main thread.
     *
     * @param sender who ran it
     * @param label the name or alias actually typed, without the slash
     * @param args the arguments after the label
     * @return {@code false} to make the platform show the usage text
     */
    @MainThread
    boolean execute(CommandSenderBridge sender, String label, String[] args);

    /**
     * Whether {@code sender} may see and use the command, without any message: the platform asks it
     * while it builds the command tree it sends to a player and while it parses a line, and a
     * {@code false} hides the command, as Paper's Brigadier node does with {@code
     * Command#testPermissionSilent}. Must be cheap and free of side effects. If the handler throws,
     * the command stays visible (the platform catches everything but a {@code
     * VirtualMachineError}).
     *
     * @return {@code true} by default
     */
    @MainThread
    default boolean testPermissionSilent(CommandSenderBridge sender) {
        return true;
    }
}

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
}

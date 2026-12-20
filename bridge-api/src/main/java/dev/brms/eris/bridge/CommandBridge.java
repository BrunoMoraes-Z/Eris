// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** Registers plugin commands with the game's command dispatcher. */
public interface CommandBridge {

    /**
     * Registers a root command named {@code name} and an alias for each entry of {@code aliases}.
     * Names are lower case. The platform runs the handler on the main thread. A name that is
     * already registered keeps its first registration, as on Paper where the first plugin to
     * register a label keeps it; the later registration does not get that name.
     *
     * @return a handle that unregisters the name and the aliases
     */
    @MainThread
    Subscription register(String name, java.util.List<String> aliases, CommandHandler handler);
}

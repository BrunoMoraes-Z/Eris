// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** Registers plugin commands with the game's command dispatcher. */
public interface CommandBridge {

    /**
     * Registers a root command named {@code name} and an alias for each entry of {@code aliases}.
     * Names are lower case. The platform runs the handler on the main thread.
     *
     * <p>First wins, per name, as on Paper: a name (the command's or any alias, each judged on its
     * own) that is already registered keeps its first registration, and this registration simply
     * does not get that name. A refused name is not an error and is not reported to the caller; the
     * names that were free are registered. The returned handle removes only the names this
     * registration got, never a name that belongs to an earlier registration, and a name freed by
     * it is not handed to a later registration that was refused it. A plugin that registers its
     * commands also registers {@code plugin:label} for each; those are separate names, so the later
     * plugin keeps its {@code plugin:label} when its bare label is refused.
     *
     * @return a handle that unregisters the names this registration got
     */
    @MainThread
    Subscription register(String name, java.util.List<String> aliases, CommandHandler handler);
}

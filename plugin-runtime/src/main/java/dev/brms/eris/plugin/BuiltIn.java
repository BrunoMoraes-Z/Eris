// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import java.util.Objects;

/**
 * Something the server provides itself under a plugin name (ADR-021: the bundled spark profiler).
 * Three consequences, all decided here and nowhere else:
 *
 * <ul>
 *   <li>a plugin with this {@link #name()} and this {@link #refusedMain()} is not loaded (one INFO
 *       line carries {@link #refusal()});
 *   <li>{@code depend} and {@code softdepend} on {@link #name()} are satisfied;
 *   <li>nothing else: there is no {@code Plugin} object, as on Paper where the bundled spark is not
 *       a plugin either.
 * </ul>
 *
 * @param name the plugin name other plugins depend on
 * @param refusedMain the main class of the real plugin that must not load next to the built-in
 * @param refusal the log line explaining the refusal
 */
public record BuiltIn(String name, String refusedMain, String refusal) {

    public BuiltIn {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(refusedMain, "refusedMain");
        Objects.requireNonNull(refusal, "refusal");
    }
}

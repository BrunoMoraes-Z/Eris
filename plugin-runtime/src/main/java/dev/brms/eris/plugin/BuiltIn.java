// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import java.util.Objects;

/**
 * Something the game layer provides itself under a plugin name, for example a bundled profiler
 * (ADR-021). Three consequences, all decided here and nowhere else:
 *
 * <ul>
 *   <li>a plugin with this {@link #name()} and this {@link #refusedMain()} is not loaded (one INFO
 *       line carries {@link #refusal()});
 *   <li>{@code depend} and {@code softdepend} on {@link #name()} are satisfied;
 *   <li>its API packages are served to plugins by the game layer ({@link #sharedPrefixes()});
 *   <li>nothing else: there is no {@code Plugin} object, as on Paper where such a built-in is not a
 *       plugin either.
 * </ul>
 *
 * @param name the plugin name other plugins depend on
 * @param refusedMain the main class of the real plugin that must not load next to the built-in
 * @param refusal the log line explaining the refusal
 * @param sharedPrefixes class-name prefixes of the built-in's API that the plugin-layer gate sends
 *     to the game layer (ADR-007 amendment); empty for none
 */
public record BuiltIn(
        String name, String refusedMain, String refusal, java.util.List<String> sharedPrefixes) {

    public BuiltIn(String name, String refusedMain, String refusal) {
        this(name, refusedMain, refusal, java.util.List.of());
    }

    public BuiltIn {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(refusedMain, "refusedMain");
        Objects.requireNonNull(refusal, "refusal");
        sharedPrefixes = java.util.List.copyOf(sharedPrefixes);
    }
}

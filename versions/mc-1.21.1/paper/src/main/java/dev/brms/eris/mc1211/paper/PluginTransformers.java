// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.plugin.loader.PluginClassTransformer;

/**
 * Composes the class transformers of a plugin's loader through the seam of ADR-007: the legacy API
 * rewrite first (ADR-024), then the reflection redirects (ADR-017 Amendment C), so the redirects
 * see the final owners. With both off the result is {@link PluginClassTransformer#IDENTITY} itself,
 * so the loader keeps its unmodified fast path.
 */
final class PluginTransformers {

    private PluginTransformers() {}

    static PluginClassTransformer forPlugin(
            String plugin, boolean legacy, boolean reflection, System.Logger log) {
        PluginClassTransformer first = legacy ? LegacyApiRewriter.forPlugin(plugin, log) : null;
        PluginClassTransformer second =
                reflection ? ReflectionRedirects.forPlugin(plugin, log) : null;
        if (first == null && second == null) {
            return PluginClassTransformer.IDENTITY;
        }
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        return (className, bytes) -> second.transform(className, first.transform(className, bytes));
    }
}

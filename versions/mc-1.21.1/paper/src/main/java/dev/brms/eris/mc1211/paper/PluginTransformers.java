// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.plugin.loader.PluginClassTransformer;
import java.nio.file.Path;

/**
 * Composes the class transformers of a plugin's loader through the seam of ADR-007: the legacy API
 * rewrite first (ADR-024), then the reflection redirects (ADR-017 Amendment C), so the redirects
 * see the final owners, and the NMS shims last. The last order is required (ADR-012, amendment on
 * reflective members): the shim rows for {@code findGetter} and {@code findSetter} of a remapped
 * plugin match the calls the reflection redirects write. With all off the result is {@link
 * PluginClassTransformer#IDENTITY} itself, so the loader keeps its unmodified fast path.
 */
final class PluginTransformers {

    private PluginTransformers() {}

    static PluginClassTransformer forPlugin(
            String plugin, boolean legacy, boolean reflection, System.Logger log) {
        return forPlugin(plugin, legacy, reflection, false, log);
    }

    /**
     * @param nmsShims whether the plugin holds the NMS grant: its calls to members CraftBukkit adds
     *     to Minecraft's classes are rerouted to the facade ({@link NmsShimRewriter}), last
     */
    static PluginClassTransformer forPlugin(
            String plugin,
            boolean legacy,
            boolean reflection,
            boolean nmsShims,
            System.Logger log) {
        return forPlugin(plugin, legacy, reflection, nmsShims, null, log);
    }

    /**
     * @param jar the jar the plugin's classes load from, so the shims also reach calls through the
     *     plugin's own subclasses of game classes; null when there is none
     */
    static PluginClassTransformer forPlugin(
            String plugin,
            boolean legacy,
            boolean reflection,
            boolean nmsShims,
            Path jar,
            System.Logger log) {
        PluginClassTransformer first = legacy ? LegacyApiRewriter.forPlugin(plugin, log) : null;
        PluginClassTransformer second =
                reflection ? ReflectionRedirects.forPlugin(plugin, log) : null;
        PluginClassTransformer third = null;
        if (nmsShims) {
            third =
                    jar == null
                            ? new NmsShimRewriter(plugin, log)
                            : new NmsShimRewriter(plugin, new PluginClassShapes(jar), log);
        }
        PluginClassTransformer composed = null;
        for (PluginClassTransformer next : new PluginClassTransformer[] {first, second, third}) {
            if (next == null) {
                continue;
            }
            if (composed == null) {
                composed = next;
            } else {
                PluginClassTransformer before = composed;
                composed =
                        (className, bytes) ->
                                next.transform(className, before.transform(className, bytes));
            }
        }
        return composed == null ? PluginClassTransformer.IDENTITY : composed;
    }
}

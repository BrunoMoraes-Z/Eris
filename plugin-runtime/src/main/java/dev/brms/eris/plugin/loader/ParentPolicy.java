// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.loader;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * What the plugin layer may see of the game layer (ADR-007, ADR-013).
 *
 * <p>Two decisions live here and nowhere else, so the security-sensitive gate is touched in one
 * place:
 *
 * <ul>
 *   <li>the allow-list of class-name prefixes served by the game layer ({@link #shared}); every
 *       other class that is not a JDK class is invisible to the whole layer;
 *   <li>a per-plugin {@link Overlay}, an extra, narrower source of classes for one plugin only (the
 *       future per-plugin NMS grant of ADR-013). The default policy has none, so default behaviour
 *       is exactly the allow-list.
 * </ul>
 *
 * <p>Instances are immutable.
 */
public final class ParentPolicy {

    /** The prefixes the game layer shares with the plugin layer today (ADR-007). */
    public static final List<String> DEFAULT_SHARED_PREFIXES =
            List.of("dev.brms.eris.bridge.", "dev.brms.eris.plugin.");

    private static final ParentPolicy STANDARD = new ParentPolicy(DEFAULT_SHARED_PREFIXES, null);

    /** Extra classes visible to one plugin only; consulted after the layer and before its jar. */
    @FunctionalInterface
    public interface Overlay {
        /**
         * @param className binary class name
         * @return the class, or null when this overlay does not grant it
         */
        Class<?> find(String className);
    }

    private final List<String> sharedPrefixes;
    private final Function<String, Overlay> overlays;

    private ParentPolicy(List<String> sharedPrefixes, Function<String, Overlay> overlays) {
        this.sharedPrefixes = sharedPrefixes;
        this.overlays = overlays;
    }

    /** The ADR-007 policy: bridge and runtime packages shared, no overlay. */
    public static ParentPolicy standard() {
        return STANDARD;
    }

    /** A policy with the given allow-list and no overlay. */
    public static ParentPolicy of(List<String> sharedPrefixes) {
        return new ParentPolicy(List.copyOf(sharedPrefixes), null);
    }

    /**
     * A copy of this policy with a per-plugin overlay.
     *
     * @param overlays plugin name to overlay; may return null for a plugin without a grant
     */
    public ParentPolicy withOverlays(Function<String, Overlay> overlays) {
        return new ParentPolicy(sharedPrefixes, Objects.requireNonNull(overlays));
    }

    /** Whether {@code className} is served by the game layer rather than the layer's own jars. */
    public boolean shared(String className) {
        for (String prefix : sharedPrefixes) {
            if (className.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /** The overlay of {@code pluginName}, or null (the common case). */
    public Overlay overlayFor(String pluginName) {
        return overlays == null ? null : overlays.apply(pluginName);
    }
}

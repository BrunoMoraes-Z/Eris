// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.remap;

import java.util.Set;

/**
 * The detection table of ADR-017, from the {@code paperweight-mappings-namespace} main attribute of
 * a jar's manifest. It reproduces the decisions of Paper's {@code PluginRemapper} (build 133, read
 * with {@code javap}); the log wording is Eris's own.
 */
public final class MappingNamespace {

    /** The manifest main attribute Paper reads and writes. */
    public static final String MANIFEST_KEY = "paperweight-mappings-namespace";

    /** The value written into a remapped jar. */
    public static final String REMAPPED_VALUE = "mojang+yarn";

    private static final Set<String> KNOWN = Set.of("mojang", "mojang+yarn", "spigot");

    /** What a jar is, for the table. */
    public enum Kind {
        PLUGIN,
        LIBRARY
    }

    /** What to do with a jar. */
    public enum Action {
        /** The jar is Spigot-mapped, or is treated as such: remap it. */
        REMAP,
        /** The namespace says Mojang: leave it. */
        ALREADY_MOJANG,
        /** A {@code paper-plugin.yml} plugin with no namespace: treated as Mojang-mapped. */
        PAPER_PLUGIN_WITHOUT_NAMESPACE,
        /** A library with no namespace: not remapped. */
        LIBRARY_WITHOUT_NAMESPACE,
        /** The value is not one of {@code mojang}, {@code mojang+yarn}, {@code spigot}. */
        UNKNOWN
    }

    private MappingNamespace() {}

    /**
     * @param namespace the attribute value, or null when absent
     * @param kind plugin or library
     * @param hasPaperPluginYml whether the jar contains {@code paper-plugin.yml}; only read for a
     *     plugin with no attribute
     */
    public static Action decide(String namespace, Kind kind, boolean hasPaperPluginYml) {
        if (namespace != null && !KNOWN.contains(namespace)) {
            return Action.UNKNOWN;
        }
        boolean mojang = namespace != null && !namespace.equals("spigot");
        if (mojang) {
            return Action.ALREADY_MOJANG;
        }
        if (namespace == null) {
            if (kind == Kind.LIBRARY) {
                return Action.LIBRARY_WITHOUT_NAMESPACE;
            }
            return hasPaperPluginYml ? Action.PAPER_PLUGIN_WITHOUT_NAMESPACE : Action.REMAP;
        }
        return Action.REMAP; // "spigot", plugin or library
    }
}

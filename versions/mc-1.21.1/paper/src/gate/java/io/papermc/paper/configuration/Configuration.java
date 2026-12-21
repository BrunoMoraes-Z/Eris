// SPDX-License-Identifier: GPL-3.0-only

package io.papermc.paper.configuration;

/**
 * A marker for the plugins the server admin listed in {@code [plugins] paper-identity} (ADR-035
 * item 2). Plugins such as SkinsRestorer load this class by name to decide that the server is
 * Paper. The shape (name, access, the three constants) matches Paper build 133 as read with {@code
 * javap}; it has no behaviour and no link to Minecraft. The plugin loader defines it from the
 * {@code eris-gate-stubs} resource for a listed plugin only.
 */
public final class Configuration {

    public static final String VERSION_FIELD = "_version";
    public static final String LEGACY_CONFIG_VERSION_FIELD = "config-version";
    public static final int FINAL_LEGACY_VERSION = 27;

    private Configuration() {}
}

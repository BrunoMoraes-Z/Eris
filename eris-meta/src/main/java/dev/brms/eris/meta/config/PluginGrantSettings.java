// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.meta.config;

import java.util.List;
import java.util.function.Consumer;

/**
 * The six {@code [plugins]} keys that decide the NMS grant and the Paper identity of a plugin
 * (ADR-036): the two force-on lists ({@code nms-plugins}, {@code paper-identity}), the two switches
 * ({@code nms-auto}, {@code paper-identity-auto}) and the two deny lists ({@code nms-deny}, {@code
 * paper-identity-deny}). Pure data: the precedence itself (deny, force-on, database, scan) lives in
 * the binding.
 *
 * <p>Read with {@link #read(ErisConfigFile, Consumer)}. A key that is absent means its default; a
 * key with the wrong type is reported to the {@code warn} sink (one message per key) and also means
 * its default, so a bad value never stops the server.
 *
 * @param nmsAuto {@code nms-auto}
 * @param nmsPlugins {@code nms-plugins} (force-on)
 * @param nmsDeny {@code nms-deny}
 * @param paperIdentityAuto {@code paper-identity-auto}
 * @param paperIdentity {@code paper-identity} (force-on)
 * @param paperIdentityDeny {@code paper-identity-deny}
 */
public record PluginGrantSettings(
        boolean nmsAuto,
        List<String> nmsPlugins,
        List<String> nmsDeny,
        boolean paperIdentityAuto,
        List<String> paperIdentity,
        List<String> paperIdentityDeny) {

    public PluginGrantSettings {
        nmsPlugins = List.copyOf(nmsPlugins);
        nmsDeny = List.copyOf(nmsDeny);
        paperIdentity = List.copyOf(paperIdentity);
        paperIdentityDeny = List.copyOf(paperIdentityDeny);
    }

    /** Every key at its default. */
    public static PluginGrantSettings defaults() {
        return new PluginGrantSettings(
                ErisConfigDefaults.NMS_AUTO,
                ErisConfigDefaults.NMS_PLUGINS,
                ErisConfigDefaults.NMS_DENY,
                ErisConfigDefaults.PAPER_IDENTITY_AUTO,
                ErisConfigDefaults.PAPER_IDENTITY,
                ErisConfigDefaults.PAPER_IDENTITY_DENY);
    }

    /**
     * Reads the six keys.
     *
     * @param warn receives one message for each key that is present with the wrong type (the caller
     *     logs it at WARN); never {@code null}
     */
    public static PluginGrantSettings read(ErisConfigFile config, Consumer<String> warn) {
        String t = ErisConfigDefaults.PLUGINS;
        return new PluginGrantSettings(
                flag(config, t, "nms-auto", ErisConfigDefaults.NMS_AUTO, warn),
                names(config, t, "nms-plugins", ErisConfigDefaults.NMS_PLUGINS, warn),
                names(config, t, "nms-deny", ErisConfigDefaults.NMS_DENY, warn),
                flag(
                        config,
                        t,
                        "paper-identity-auto",
                        ErisConfigDefaults.PAPER_IDENTITY_AUTO,
                        warn),
                names(config, t, "paper-identity", ErisConfigDefaults.PAPER_IDENTITY, warn),
                names(
                        config,
                        t,
                        "paper-identity-deny",
                        ErisConfigDefaults.PAPER_IDENTITY_DENY,
                        warn));
    }

    private static boolean flag(
            ErisConfigFile config,
            String table,
            String key,
            boolean fallback,
            Consumer<String> warn) {
        try {
            return config.getBoolean(table, key).orElse(fallback);
        } catch (ErisConfigFile.TypeMismatch e) {
            warn.accept(
                    "["
                            + table
                            + "] "
                            + key
                            + " must be true or false; using the default "
                            + fallback);
            return fallback;
        }
    }

    private static List<String> names(
            ErisConfigFile config,
            String table,
            String key,
            List<String> fallback,
            Consumer<String> warn) {
        try {
            return config.getStringList(table, key).orElse(fallback);
        } catch (ErisConfigFile.TypeMismatch e) {
            warn.accept(
                    "["
                            + table
                            + "] "
                            + key
                            + " must be an array of plugin names; using the"
                            + " default "
                            + fallback);
            return fallback;
        }
    }
}

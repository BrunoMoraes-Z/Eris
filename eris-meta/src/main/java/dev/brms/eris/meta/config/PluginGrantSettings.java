// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.meta.config;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

/**
 * The six {@code [plugins]} keys that decide the NMS grant and the Paper identity of a plugin
 * (ADR-036): the two force-on lists ({@code nms-plugins}, {@code paper-identity}), the two switches
 * ({@code nms-auto}, {@code paper-identity-auto}) and the two deny lists ({@code nms-deny}, {@code
 * paper-identity-deny}). Pure data: the precedence itself (deny, force-on, database, scan) lives in
 * the binding.
 *
 * <p>Read with {@link #load(Path, Consumer)}. A key that is absent means its default; a key with
 * the wrong type is reported to the {@code warn} sink (one message per key) and is ignored, so a
 * bad value never stops the server. A switch or deny list that cannot be read turns the automatic
 * modes off.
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

    private static final String FAIL_CLOSED =
            "Automatic NMS grants and automatic Paper identity are off for this start: ";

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
     * Reads the six keys of {@code eris.toml}. A file that exists and cannot be read turns both
     * automatic modes off, as in {@link #read(ErisConfigFile, Consumer)}.
     */
    public static PluginGrantSettings load(Path file, Consumer<String> warn) {
        try {
            return read(ErisConfigFile.read(file), warn);
        } catch (IOException | RuntimeException unreadable) {
            warn.accept(FAIL_CLOSED + file + " cannot be read: " + unreadable);
            return new PluginGrantSettings(
                    false, List.of(), List.of(), false, List.of(), List.of());
        }
    }

    /**
     * Reads the six keys.
     *
     * <p>The automatic modes are controlled by the two switches and the two deny lists, whose
     * defaults are the permissive side. When one of these four cannot be read (wrong type, or text
     * of {@code [plugins]} that does not parse) both switches are returned off (ADR-036 Amendment
     * D): only the force-on lists then grant anything.
     *
     * @param warn receives one message for each key that is present with the wrong type, and one
     *     when the automatic modes are turned off (the caller logs it at WARN); never {@code null}
     */
    public static PluginGrantSettings read(ErisConfigFile config, Consumer<String> warn) {
        String t = ErisConfigDefaults.PLUGINS;
        boolean[] unreadable = {false};
        Consumer<String> control =
                message -> {
                    unreadable[0] = true;
                    warn.accept(message);
                };
        boolean nmsAuto = flag(config, t, "nms-auto", ErisConfigDefaults.NMS_AUTO, control);
        List<String> nmsDeny = names(config, t, "nms-deny", ErisConfigDefaults.NMS_DENY, control);
        boolean identityAuto =
                flag(
                        config,
                        t,
                        "paper-identity-auto",
                        ErisConfigDefaults.PAPER_IDENTITY_AUTO,
                        control);
        List<String> identityDeny =
                names(
                        config,
                        t,
                        "paper-identity-deny",
                        ErisConfigDefaults.PAPER_IDENTITY_DENY,
                        control);
        if (config.doubtfulAbout(t)) {
            unreadable[0] = true;
        }
        if (unreadable[0]) {
            warn.accept(
                    FAIL_CLOSED
                            + "the deny lists or switches of ["
                            + t
                            + "] in eris.toml cannot be read"
                            + (config.problems().isEmpty()
                                    ? ""
                                    : " (" + config.problems().get(0) + ")"));
            nmsAuto = false;
            identityAuto = false;
        }
        return new PluginGrantSettings(
                nmsAuto,
                names(config, t, "nms-plugins", ErisConfigDefaults.NMS_PLUGINS, warn),
                nmsDeny,
                identityAuto,
                names(config, t, "paper-identity", ErisConfigDefaults.PAPER_IDENTITY, warn),
                identityDeny);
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
            warn.accept("[" + table + "] " + key + " must be true or false");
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
                    "[" + table + "] " + key + " must be an array of plugin names; it is ignored");
            return fallback;
        }
    }
}

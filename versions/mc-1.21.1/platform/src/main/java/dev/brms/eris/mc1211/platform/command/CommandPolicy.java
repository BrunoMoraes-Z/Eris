// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.command;

import dev.brms.eris.meta.config.ErisConfigDefaults;
import dev.brms.eris.meta.config.ErisConfigFile;
import java.io.IOException;
import java.nio.file.Path;
import org.slf4j.Logger;

/**
 * Who wins when a plugin command has the name of a command that is already registered (ADR-014,
 * ADR-023). Read from the {@code [commands]} table of {@code eris.toml} (ADR-032) when the plugins
 * start; this class never creates the file, so a server without plugins touches nothing, and an
 * absent file or key means the defaults, which are Paper's for vanilla and Eris's stability rule
 * for mods:
 *
 * <pre>
 * [commands]
 * # A plugin command may take the name of a vanilla command (Paper's behaviour).
 * plugin-overrides-vanilla = true
 * # A plugin command may take the name of a mod command. Off: the mod keeps the name.
 * plugin-overrides-mod = false
 * </pre>
 *
 * @param pluginOverridesVanilla a plugin command wins against a command Minecraft registered
 * @param pluginOverridesMod a plugin command wins against a command a mod registered
 */
public record CommandPolicy(boolean pluginOverridesVanilla, boolean pluginOverridesMod) {

    /** The table of {@code eris.toml} that holds the policy. */
    public static final String TABLE = ErisConfigDefaults.COMMANDS;

    static final String VANILLA_KEY = "plugin-overrides-vanilla";
    static final String MOD_KEY = "plugin-overrides-mod";

    /** Paper for vanilla, the mod for mods. */
    public static CommandPolicy defaults() {
        return new CommandPolicy(
                ErisConfigDefaults.PLUGIN_OVERRIDES_VANILLA,
                ErisConfigDefaults.PLUGIN_OVERRIDES_MOD);
    }

    /**
     * Reads {@code [commands]} of {@code file} ({@code eris.toml}). A missing file gives the
     * defaults silently; a file that cannot be read gives the defaults and one warning; a value
     * that is not a boolean gives the default for that key and one warning.
     */
    public static CommandPolicy load(Path file, Logger logger) {
        ErisConfigFile config;
        try {
            config = ErisConfigFile.read(file);
        } catch (IOException | RuntimeException e) {
            logger.warn("Eris could not read {}; using the default command policy", file, e);
            return defaults();
        }
        CommandPolicy defaults = defaults();
        return new CommandPolicy(
                flag(config, VANILLA_KEY, defaults.pluginOverridesVanilla(), file, logger),
                flag(config, MOD_KEY, defaults.pluginOverridesMod(), file, logger));
    }

    private static boolean flag(
            ErisConfigFile config, String key, boolean fallback, Path file, Logger logger) {
        try {
            return config.getBoolean(TABLE, key).orElse(fallback);
        } catch (ErisConfigFile.TypeMismatch e) {
            logger.warn(
                    "{}: [{}] {} must be true or false, not {}; using {}",
                    file,
                    TABLE,
                    key,
                    e.found(),
                    fallback);
            return fallback;
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.command;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.toml.TomlParser;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.slf4j.Logger;

/**
 * Who wins when a plugin command has the name of a command that is already registered (ADR-014,
 * Amendment B). Read from {@code config/eris/commands.toml} when the plugins start; the file is
 * never created, so a server without plugins touches nothing and an absent file means the
 * defaults, which are Paper's for vanilla and Eris's stability rule for mods:
 *
 * <pre>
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

    /** The file below {@code config/eris}. */
    public static final String FILE = "commands.toml";

    static final String VANILLA_KEY = "plugin-overrides-vanilla";
    static final String MOD_KEY = "plugin-overrides-mod";

    /** Paper for vanilla, the mod for mods. */
    public static CommandPolicy defaults() {
        return new CommandPolicy(true, false);
    }

    /**
     * Reads {@code file}. A missing file gives the defaults silently; a file that cannot be read or
     * holds a value that is not a boolean gives the default for that key and one warning.
     */
    public static CommandPolicy load(Path file, Logger logger) {
        if (!Files.isRegularFile(file)) {
            return defaults();
        }
        Config config;
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            config = new TomlParser().parse(reader);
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
            Config config, String key, boolean fallback, Path file, Logger logger) {
        Object value = config.get(key);
        if (value == null) {
            return fallback;
        }
        if (value instanceof Boolean flag) {
            return flag;
        }
        logger.warn(
                "{}: {} must be true or false, not {}; using {}", file, key, value, fallback);
        return fallback;
    }
}

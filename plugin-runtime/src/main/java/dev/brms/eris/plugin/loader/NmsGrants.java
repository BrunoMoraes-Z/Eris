// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.loader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The plugins the server admin allowed to see Minecraft and the CraftBukkit facade (ADR-013).
 *
 * <p>The grant is an allow-list file ({@code config/eris/nms-plugins.txt}): one plugin name per
 * line, blank lines and {@code #} comments ignored, names compared case-insensitively. Only the
 * admin can grant; a plugin cannot ask for itself, because a jar that could grant itself would make
 * the isolation of ADR-007 optional. A missing file means no grants, and then none of the facade
 * machinery is built.
 *
 * <p>Instances are immutable.
 */
public final class NmsGrants {

    private static final NmsGrants NONE = new NmsGrants(Set.of());

    private final Set<String> names;

    private NmsGrants(Set<String> names) {
        this.names = names;
    }

    /** No plugin is granted. */
    public static NmsGrants none() {
        return NONE;
    }

    /** The grants listed in {@code file}; none when the file does not exist. */
    public static NmsGrants load(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            return NONE;
        }
        return parse(Files.readAllLines(file, StandardCharsets.UTF_8));
    }

    /** Parses the lines of an allow-list. */
    public static NmsGrants parse(List<String> lines) {
        Set<String> names = new HashSet<>();
        for (String line : lines) {
            int comment = line.indexOf('#');
            String name = (comment >= 0 ? line.substring(0, comment) : line).strip();
            if (!name.isEmpty()) {
                names.add(name.toLowerCase(Locale.ROOT));
            }
        }
        return names.isEmpty() ? NONE : new NmsGrants(Set.copyOf(names));
    }

    /** Whether no plugin is granted. */
    public boolean isEmpty() {
        return names.isEmpty();
    }

    /** Whether the plugin called {@code pluginName} holds the grant. */
    public boolean granted(String pluginName) {
        return names.contains(pluginName.toLowerCase(Locale.ROOT));
    }

    /** The lower-cased names, for logging. */
    public Set<String> names() {
        return names;
    }
}

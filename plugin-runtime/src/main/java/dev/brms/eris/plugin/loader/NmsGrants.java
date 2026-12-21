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
 * <p>The grant is the list {@code nms-plugins} of the {@code [plugins]} table of {@code eris.toml}
 * (ADR-032): plugin names, compared case-insensitively. This module does not read the file (it
 * imports no {@code eris-meta}); the caller passes the list to {@link #parse(List)}. Only the admin
 * can grant; a plugin cannot ask for itself, because a jar that could grant itself would make the
 * isolation of ADR-007 optional. An empty list means no grants, and then none of the facade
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

    /**
     * The grants listed in a legacy allow-list file; none when it does not exist. Kept only until
     * the platform reads {@code [plugins] nms-plugins} (ADR-032 track 2) and then removed.
     */
    public static NmsGrants load(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            return NONE;
        }
        return parse(Files.readAllLines(file, StandardCharsets.UTF_8));
    }

    /** The grants of the names in {@code [plugins] nms-plugins}; blank names are ignored. */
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

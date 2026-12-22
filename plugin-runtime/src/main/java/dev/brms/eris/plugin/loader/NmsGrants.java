// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.loader;

import java.util.Collection;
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

    private static final NmsGrants NONE = new NmsGrants(Set.of(), false);

    private final Set<String> names;
    private final boolean exact;

    private NmsGrants(Set<String> names, boolean exact) {
        this.names = names;
        this.exact = exact;
    }

    /** No plugin is granted. */
    public static NmsGrants none() {
        return NONE;
    }

    /**
     * The grants of the names in an admin list such as {@code [plugins] nms-plugins}; blank names
     * are ignored. Names are compared ignoring case, and a space equals an underscore, as the
     * descriptor parser turns the spaces of a plugin name into underscores.
     */
    public static NmsGrants parse(List<String> lines) {
        Set<String> names = new HashSet<>();
        for (String line : lines) {
            int comment = line.indexOf('#');
            String name = (comment >= 0 ? line.substring(0, comment) : line).strip();
            if (!name.isEmpty()) {
                names.add(normalise(name));
            }
        }
        return names.isEmpty() ? NONE : new NmsGrants(Set.copyOf(names), false);
    }

    /**
     * The grants of exactly these loaded plugins, by descriptor name: two plugins whose names
     * differ only in case are two plugins (ADR-036 Amendment D).
     */
    public static NmsGrants exact(Collection<String> names) {
        return names.isEmpty() ? NONE : new NmsGrants(Set.copyOf(names), true);
    }

    private static String normalise(String name) {
        return name.replace(' ', '_').toLowerCase(Locale.ROOT);
    }

    /** Whether no plugin is granted. */
    public boolean isEmpty() {
        return names.isEmpty();
    }

    /** Whether the plugin called {@code pluginName} holds the grant. */
    public boolean granted(String pluginName) {
        return names.contains(exact ? pluginName : normalise(pluginName));
    }

    /** The names, lower-cased for an admin list, for logging. */
    public Set<String> names() {
        return names;
    }
}

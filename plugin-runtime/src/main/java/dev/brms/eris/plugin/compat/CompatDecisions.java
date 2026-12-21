// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.compat;

import dev.brms.eris.plugin.loader.NmsGrants;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The compatibility decisions of one start (ADR-036), by plugin name (case-insensitive), plus the
 * one SHA-256 per jar computed for them, which the remap stage reuses. Immutable.
 *
 * <p>A plugin the pass never saw falls back to the admin lists alone, so a binding that does not
 * know the compatibility pass behaves as before ADR-036.
 */
public final class CompatDecisions {

    private final CompatSettings settings;
    private final Map<String, PluginCompat> byName;
    private final Map<Path, String> jarHashes;
    private final Set<String> nmsNames;
    private final Set<String> facadeNames;

    private CompatDecisions(
            CompatSettings settings,
            Map<String, PluginCompat> byName,
            Map<Path, String> jarHashes) {
        this.settings = settings;
        this.byName = byName;
        this.jarHashes = jarHashes;
        Set<String> names = new TreeSet<>();
        if (byName.isEmpty()) {
            for (String name : settings.nmsPlugins().names()) {
                if (!settings.nmsDeny().granted(name)) {
                    names.add(name);
                }
            }
        }
        for (PluginCompat decision : byName.values()) {
            if (decision.nms()) {
                names.add(decision.name().toLowerCase(Locale.ROOT));
            }
        }
        this.nmsNames = Set.copyOf(names);
        Set<String> facade = new TreeSet<>();
        for (PluginCompat decision : byName.values()) {
            if (decision.facadeOnly()) {
                facade.add(decision.name().toLowerCase(Locale.ROOT));
            }
        }
        this.facadeNames = Set.copyOf(facade);
    }

    /** Decisions from the admin lists alone (no pass ran). */
    public static CompatDecisions listsOnly(CompatSettings settings) {
        return new CompatDecisions(settings, Map.of(), Map.of());
    }

    /** Decisions of a pass over the plugin jars. */
    public static CompatDecisions of(
            CompatSettings settings, List<PluginCompat> decisions, Map<Path, String> jarHashes) {
        Map<String, PluginCompat> map = new HashMap<>();
        for (PluginCompat decision : decisions) {
            map.putIfAbsent(decision.name().toLowerCase(Locale.ROOT), decision);
        }
        return new CompatDecisions(settings, Map.copyOf(map), Map.copyOf(jarHashes));
    }

    /** Whether the plugin holds the NMS grant. */
    public boolean nms(String pluginName) {
        PluginCompat decision = byName.get(pluginName.toLowerCase(Locale.ROOT));
        if (decision != null) {
            return decision.nms();
        }
        return settings.nmsPlugins().granted(pluginName) && !settings.nmsDeny().granted(pluginName);
    }

    /**
     * Whether the plugin holds the facade-only tier (ADR-036 item 5): it sees the CraftBukkit
     * facade classes but not Minecraft. False for a plugin that holds the full grant.
     */
    public boolean facadeOnly(String pluginName) {
        PluginCompat decision = byName.get(pluginName.toLowerCase(Locale.ROOT));
        return decision != null && decision.facadeOnly();
    }

    /** Whether any plugin holds the facade-only tier. */
    public boolean anyFacadeOnly() {
        return !facadeNames.isEmpty();
    }

    /** The lower-cased names of the facade-only plugins. */
    public Set<String> facadeOnlyNames() {
        return facadeNames;
    }

    /** The facade-only plugins as a grant set, for the overlay lookup. */
    public NmsGrants facadeOnlyGrants() {
        return NmsGrants.parse(new ArrayList<>(facadeNames));
    }

    /** Whether the plugin is told the server is Paper. */
    public boolean identity(String pluginName) {
        PluginCompat decision = byName.get(pluginName.toLowerCase(Locale.ROOT));
        if (decision != null) {
            return decision.identity();
        }
        return settings.identityPlugins().granted(pluginName)
                && !settings.identityDeny().granted(pluginName);
    }

    /** Whether the plugin is told the server is Spigot (ADR-035 Amendment E). */
    public boolean spigotConfig(String pluginName) {
        PluginCompat decision = byName.get(pluginName.toLowerCase(Locale.ROOT));
        if (decision != null) {
            return decision.spigotConfig();
        }
        return settings.identityPlugins().granted(pluginName)
                && !settings.identityDeny().granted(pluginName);
    }

    /** Whether any plugin is told the server is Spigot. */
    public boolean anySpigotConfig() {
        if (byName.isEmpty()) {
            return !settings.identityPlugins().isEmpty();
        }
        return byName.values().stream().anyMatch(PluginCompat::spigotConfig);
    }

    /** Whether any plugin holds the NMS grant, so the facade must be built. */
    public boolean anyNms() {
        return !nmsNames.isEmpty();
    }

    /** Whether any plugin is told the server is Paper. */
    public boolean anyIdentity() {
        if (byName.isEmpty()) {
            return !settings.identityPlugins().isEmpty();
        }
        return byName.values().stream().anyMatch(PluginCompat::identity);
    }

    /** The lower-cased names of the granted plugins, for the grant set and for logging. */
    public Set<String> nmsNames() {
        return nmsNames;
    }

    /** The grants as the loader and the remap stage know them. */
    public NmsGrants nmsGrants() {
        return NmsGrants.parse(new ArrayList<>(nmsNames));
    }

    /** The decisions of the pass, in no particular order; empty for {@link #listsOnly}. */
    public List<PluginCompat> all() {
        return List.copyOf(byName.values());
    }

    /**
     * The installed plugins the database marks facade-sensitive that do not hold the grant
     * themselves: the ones an NMS grant elsewhere may break (ADR-036 items 7 and 8).
     */
    public List<String> facadeAffected() {
        return byName.values().stream()
                .filter(c -> c.facadeSensitive() && !c.nms())
                .map(PluginCompat::name)
                .sorted()
                .toList();
    }

    /** The SHA-256 computed for the jar in this start, or null when none was. */
    public String sha256(Path jar) {
        String sha = jarHashes.get(jar);
        return sha != null ? sha : jarHashes.get(jar.toAbsolutePath().normalize());
    }
}

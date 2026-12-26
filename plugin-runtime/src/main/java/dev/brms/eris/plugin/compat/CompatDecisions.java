// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.compat;

import dev.brms.eris.plugin.loader.NmsGrants;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The compatibility decisions of one start (ADR-036), plus the one SHA-256 per jar computed for
 * them, which the remap stage reuses. Immutable.
 *
 * <p>A pass decides for the plugins of the load plan only, so a jar that will not load grants
 * nothing, and it keys them by their exact descriptor name, which the load plan makes unique: a
 * second jar whose name differs only in case has its own decision (Amendment D). The admin lists
 * stay case-insensitive. Without a pass the lists alone decide, as in ADR-013.
 */
public final class CompatDecisions {

    private final CompatSettings settings;
    private final boolean passRan;
    private final Map<String, PluginCompat> byName;
    private final Map<Path, String> jarHashes;
    private final Set<String> nmsNames;
    private final Set<String> facadeNames;

    private CompatDecisions(
            CompatSettings settings,
            boolean passRan,
            Map<String, PluginCompat> byName,
            Map<Path, String> jarHashes) {
        this.settings = settings;
        this.passRan = passRan;
        this.byName = byName;
        this.jarHashes = jarHashes;
        Set<String> names = new TreeSet<>();
        if (!passRan) {
            for (String name : settings.nmsPlugins().names()) {
                if (!settings.nmsDeny().granted(name)) {
                    names.add(name);
                }
            }
        }
        for (PluginCompat decision : byName.values()) {
            if (decision.nms()) {
                names.add(decision.name());
            }
        }
        this.nmsNames = Set.copyOf(names);
        Set<String> facade = new TreeSet<>();
        for (PluginCompat decision : byName.values()) {
            if (decision.facadeOnly()) {
                facade.add(decision.name());
            }
        }
        this.facadeNames = Set.copyOf(facade);
    }

    /** Decisions from the admin lists alone (no pass ran). */
    public static CompatDecisions listsOnly(CompatSettings settings) {
        return new CompatDecisions(settings, false, Map.of(), Map.of());
    }

    /** Decisions of a pass over the plugins that will load. */
    public static CompatDecisions of(
            CompatSettings settings, List<PluginCompat> decisions, Map<Path, String> jarHashes) {
        Map<String, PluginCompat> map = new HashMap<>();
        for (PluginCompat decision : decisions) {
            map.putIfAbsent(decision.name(), decision);
        }
        return new CompatDecisions(settings, true, Map.copyOf(map), Map.copyOf(jarHashes));
    }

    /** Whether the plugin holds the NMS grant. */
    public boolean nms(String pluginName) {
        PluginCompat decision = byName.get(pluginName);
        if (decision != null) {
            return decision.nms();
        }
        return settings.nmsPlugins().granted(pluginName) && !settings.nmsDeny().granted(pluginName);
    }

    /** Whether {@code nms-plugins} gave the plugin its grant, not the database or the scan. */
    public boolean nmsForced(String pluginName) {
        PluginCompat decision = byName.get(pluginName);
        if (decision != null) {
            return decision.nms() && decision.nmsSource() == PluginCompat.Source.FORCE;
        }
        return nms(pluginName);
    }

    /** Whether the compatibility database decided that the plugin gets no NMS access. */
    public boolean refusedByDatabase(String pluginName) {
        PluginCompat decision = byName.get(pluginName);
        return decision != null
                && !decision.nms()
                && decision.nmsSource() == PluginCompat.Source.DATABASE;
    }

    /**
     * Whether the plugin holds the facade-only tier (ADR-036 item 5): it sees the CraftBukkit
     * facade classes but not Minecraft. False for a plugin that holds the full grant.
     */
    public boolean facadeOnly(String pluginName) {
        PluginCompat decision = byName.get(pluginName);
        return decision != null && decision.facadeOnly();
    }

    /** The exact descriptor names of the facade-only plugins. */
    public Set<String> facadeOnlyNames() {
        return facadeNames;
    }

    /** The facade-only plugins as a grant set, for the overlay lookup. */
    public NmsGrants facadeOnlyGrants() {
        return NmsGrants.exact(facadeNames);
    }

    /** Whether the plugin is told the server is Paper. */
    public boolean identity(String pluginName) {
        PluginCompat decision = byName.get(pluginName);
        if (decision != null) {
            return decision.identity();
        }
        return settings.identityPlugins().granted(pluginName)
                && !settings.identityDeny().granted(pluginName);
    }

    /**
     * Whether the plugin is told the server is Spigot: only a decision of the pass says so (ADR-035
     * Amendment F), never an admin list.
     */
    public boolean spigotConfig(String pluginName) {
        PluginCompat decision = byName.get(pluginName);
        return decision != null && decision.spigotConfig();
    }

    /** Whether any plugin is told the server is Spigot. */
    public boolean anySpigotConfig() {
        return byName.values().stream().anyMatch(PluginCompat::spigotConfig);
    }

    /** Whether any plugin holds the NMS grant, so the facade must be built. */
    public boolean anyNms() {
        return !nmsNames.isEmpty();
    }

    /** Whether any plugin is told the server is Paper. */
    public boolean anyIdentity() {
        if (!passRan) {
            return !settings.identityPlugins().isEmpty();
        }
        return byName.values().stream().anyMatch(PluginCompat::identity);
    }

    /** The names of the granted plugins, for logging. */
    public Set<String> nmsNames() {
        return nmsNames;
    }

    /** The grants as the loader and the remap stage know them. */
    public NmsGrants nmsGrants() {
        return passRan ? NmsGrants.exact(nmsNames) : NmsGrants.parse(new ArrayList<>(nmsNames));
    }

    /**
     * The log lines for the deny lists when no pass ran (both automatic modes off); a pass logs its
     * own lines, so this is then empty.
     */
    public List<String> denyLines(String pluginName) {
        List<String> lines = new ArrayList<>(2);
        if (!passRan && settings.nmsDeny().granted(pluginName)) {
            lines.add("NMS grant for " + pluginName + ": none (source: nms-deny)");
        }
        if (!passRan && settings.identityDeny().granted(pluginName)) {
            lines.add("Paper identity for " + pluginName + ": no (source: paper-identity-deny)");
        }
        return lines;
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

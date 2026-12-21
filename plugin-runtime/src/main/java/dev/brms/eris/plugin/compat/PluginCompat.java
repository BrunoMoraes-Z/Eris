// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.compat;

import java.util.List;
import java.util.Objects;

/**
 * The compatibility decision for one plugin (ADR-036): plain data from the loader to the platform.
 *
 * @param name the descriptor name
 * @param sha256 the SHA-256 of the jar, or null when no automatic mode ran
 * @param nms whether the plugin holds the NMS grant
 * @param facadeOnly whether the plugin holds the facade-only tier (ADR-036 item 5): the CraftBukkit
 *     facade classes but no Minecraft, no shims and no remap. Never true together with {@code nms}.
 * @param nmsSource where the NMS verdict came from
 * @param nmsDetail the database entry or the first signals; empty when there is none
 * @param identity whether the plugin is told the server is Paper
 * @param identitySource where the identity verdict came from
 * @param spigotConfig whether the plugin is told the server is Spigot (ADR-035 Amendment E)
 * @param facadeSensitive whether the database marks the plugin as broken by the CraftBukkit facade
 * @param match the database match (verified or assumed), or null when the database did not decide
 */
public record PluginCompat(
        String name,
        String sha256,
        boolean nms,
        boolean facadeOnly,
        Source nmsSource,
        List<String> nmsDetail,
        boolean identity,
        Source identitySource,
        boolean spigotConfig,
        boolean facadeSensitive,
        CompatPolicy.Match match) {

    /** What decided a verdict, in precedence order (ADR-036 item 2). */
    public enum Source {
        DENY,
        FORCE,
        DATABASE,
        SCAN,
        NONE,
        AUTO_OFF;

        /** Whether an admin list decided it (the plugin keeps the pre-ADR-036 log line). */
        public boolean adminList() {
            return this == DENY || this == FORCE;
        }
    }

    /** A decision without the facade-only tier. */
    public PluginCompat(
            String name,
            String sha256,
            boolean nms,
            Source nmsSource,
            List<String> nmsDetail,
            boolean identity,
            Source identitySource,
            boolean facadeSensitive,
            CompatPolicy.Match match) {
        this(
                name,
                sha256,
                nms,
                false,
                nmsSource,
                nmsDetail,
                identity,
                identitySource,
                facadeSensitive,
                match);
    }

    public PluginCompat {
        if (nms && facadeOnly) {
            throw new IllegalArgumentException("nms and facadeOnly are exclusive: " + name);
        }
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(nmsSource, "nmsSource");
        Objects.requireNonNull(identitySource, "identitySource");
        nmsDetail = List.copyOf(nmsDetail);
    }

    /**
     * Whether auto mode took part in the decision, so the plugin gets its INFO line: the NMS
     * verdict came from the database, the scan or neither (auto looked and found nothing), or the
     * database decided the identity. A plugin the admin lists decided keeps the pre-ADR-036 line.
     */
    public boolean autoTookPart() {
        return !nmsSource.adminList() && nmsSource != Source.AUTO_OFF
                || identitySource == Source.DATABASE;
    }

    /** The ADR-036 item 6 line. */
    public String describe() {
        return "NMS grant for "
                + name
                + ": "
                + (nms ? "granted" : facadeOnly ? "facade-only" : "none")
                + " (source: "
                + label(nmsSource, "nms-deny", "nms-plugins")
                + (nmsDetail.isEmpty() ? "" : "; " + String.join(", ", nmsDetail))
                + "); Paper identity: "
                + (identity ? "yes" : "no")
                + " (source: "
                + label(identitySource, "paper-identity-deny", "paper-identity")
                + "); Spigot config: "
                + (spigotConfig ? "yes" : "no");
    }

    private String label(Source source, String deny, String force) {
        return switch (source) {
            case DENY -> deny;
            case FORCE -> force;
            case DATABASE -> match == null ? "database" : "database " + match.label();
            case SCAN -> "scan";
            case NONE -> "none";
            case AUTO_OFF -> "auto-off";
        };
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.compat;

import dev.brms.eris.plugin.compat.PluginCompat.Source;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * The precedence of ADR-036 item 2, decided independently for the NMS grant and the Paper identity:
 * deny list, force-on list, curated database, then (NMS only) the scan, then nothing. It is pure
 * logic over two ports: the database and the scan live in the Paper binding, so this module imports
 * neither ASM nor any Minecraft type.
 */
public final class CompatPolicy {

    /** One database verdict, as the loader needs it. */
    public record Verdict(
            Nms nms,
            boolean identity,
            boolean facadeSensitive,
            String describe,
            boolean spigotConfig) {

        /** A verdict without the Spigot marker (ADR-035 Amendment E). */
        public Verdict(Nms nms, boolean identity, boolean facadeSensitive, String describe) {
            this(nms, identity, facadeSensitive, describe, false);
        }

        /** The NMS value of an entry. {@code OFF} and {@code UNVERIFIED} are final. */
        public enum Nms {
            ON,
            OFF,
            FACADE,
            UNVERIFIED
        }
    }

    /** What the scan found in one jar. */
    public record ScanResult(boolean grant, List<String> signals) {

        public ScanResult {
            signals = List.copyOf(signals);
        }
    }

    /** What the loader knows of a plugin jar (ADR-036 Amendment A1). */
    public record PluginIdentity(String name, String main, String version, String sha256) {}

    /**
     * A database match. {@code assumed} is false for an exact jar hash (verified) and true for the
     * same plugin at a newer version inside the bound (Amendment A1).
     *
     * @param tested the version the verdict was verified on
     * @param found the version of the jar (equal to {@code tested} when verified by hash is not
     *     implied: the jar's own version)
     * @param identityDropped an assumed match whose entry has identity on; the identity is not
     *     carried over (Amendment A4)
     */
    public record Match(
            Verdict verdict,
            boolean assumed,
            String tested,
            String found,
            boolean identityDropped) {

        /** The source token of the log line, for example {@code verified (tested 5.5.96)}. */
        public String label() {
            return assumed
                    ? "assumed (tested " + tested + ", found " + found + ")"
                    : "verified (tested " + tested + ")";
        }
    }

    /**
     * The curated database. The matching rule (verified by hash, assumed by name, main class and
     * version bound) lives behind this port so it can change without touching the precedence.
     */
    public interface Database {

        /** The entry that covers the jar, or empty when the jar is not in the database. */
        Optional<Match> match(PluginIdentity jar);

        /**
         * Why a known plugin name did not match (older than tested, beyond until, main class
         * differs, version not comparable), or empty when the name is not in the database.
         */
        default Optional<String> whyNotMatched(PluginIdentity jar) {
            return Optional.empty();
        }

        /**
         * Why the scan must not grant a jar that {@link #match} does not cover: its name and main
         * class are those of an entry that says the plugin needs no NMS, at a version outside the
         * entry's range (ADR-036 Amendment D). Empty when the scan may decide.
         */
        default Optional<String> scanVeto(PluginIdentity jar) {
            return Optional.empty();
        }
    }

    /**
     * The conservative bytecode scan, run only for a plugin the lists and the database left open.
     */
    public interface Scanner {

        ScanResult scan(Path jar, String sha256) throws IOException;
    }

    private CompatPolicy() {}

    /**
     * @param plugin the descriptor name, main class, version and jar hash; the hash may be null
     *     only when neither auto key is on
     * @param database the database, or null when it could not be read
     * @param scanner the scan
     */
    public static PluginCompat decide(
            CompatSettings settings,
            String name,
            Path jar,
            PluginIdentity plugin,
            Database database,
            Scanner scanner) {
        String sha256 = plugin.sha256();
        Match match =
                (database == null || sha256 == null) ? null : database.match(plugin).orElse(null);
        Verdict entry = match == null ? null : match.verdict();
        String veto =
                entry != null || database == null || sha256 == null
                        ? null
                        : database.scanVeto(plugin).orElse(null);
        boolean nms;
        boolean facadeOnly = false;
        Source nmsSource;
        List<String> nmsDetail = List.of();
        if (settings.nmsDeny().granted(name)) {
            nms = false;
            nmsSource = Source.DENY;
        } else if (settings.nmsPlugins().granted(name)) {
            nms = true;
            nmsSource = Source.FORCE;
        } else if (!settings.nmsAuto()) {
            nms = false;
            nmsSource = Source.AUTO_OFF;
        } else if (entry != null) {
            // A database verdict is final: off and unverified are never overridden by the scan.
            nms = entry.nms() == Verdict.Nms.ON;
            // ADR-036 item 5: the facade-only tier, for a plugin that only reflects on the
            // CraftBukkit classes (LuckPerms). Denied by nms-deny above like a full grant.
            facadeOnly = entry.nms() == Verdict.Nms.FACADE;
            nmsSource = Source.DATABASE;
        } else if (veto != null) {
            nms = false;
            nmsSource = Source.DATABASE;
            nmsDetail = List.of(veto);
        } else {
            ScanResult scan = scan(scanner, jar, sha256);
            nms = scan.grant();
            nmsSource = nms ? Source.SCAN : Source.NONE;
            nmsDetail = scan.signals();
        }
        boolean identity;
        Source identitySource;
        if (settings.identityDeny().granted(name)) {
            identity = false;
            identitySource = Source.DENY;
        } else if (settings.identityPlugins().granted(name)) {
            identity = true;
            identitySource = Source.FORCE;
        } else if (!settings.identityAuto()) {
            identity = false;
            identitySource = Source.AUTO_OFF;
        } else if (entry != null) {
            // Amendment A4: identity on is carried by an exact-hash match only.
            identity = entry.identity() && !match.assumed();
            identitySource = Source.DATABASE;
        } else {
            identity = false;
            identitySource = Source.NONE;
        }
        // ADR-035 Amendment F: only the database field grants the Spigot marker; the switches can
        // block it and the force list is not read. Unlike identity, an assumed match carries it
        // (Amendment E): the stub opens no Paper-only path.
        boolean spigotConfig =
                !settings.identityDeny().granted(name)
                        && settings.identityAuto()
                        && entry != null
                        && entry.spigotConfig();
        return new PluginCompat(
                name,
                sha256,
                nms,
                facadeOnly,
                nmsSource,
                nmsDetail,
                identity,
                identitySource,
                spigotConfig,
                entry != null && entry.facadeSensitive(),
                match);
    }

    private static ScanResult scan(Scanner scanner, Path jar, String sha256) {
        try {
            return scanner.scan(jar, sha256);
        } catch (IOException | RuntimeException e) {
            // A jar that cannot be scanned is not granted: the safe verdict.
            return new ScanResult(false, List.of("scan failed: " + e));
        }
    }
}

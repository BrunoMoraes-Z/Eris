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
    public record Verdict(Nms nms, boolean identity, boolean facadeSensitive, String describe) {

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

    /** The curated database, matched by jar SHA-256 only. */
    public interface Database {

        /** The entry of a jar, or empty when the jar is not in the database. */
        Optional<Verdict> bySha256(String sha256);
    }

    /**
     * The conservative bytecode scan, run only for a plugin the lists and the database left open.
     */
    public interface Scanner {

        ScanResult scan(Path jar, String sha256) throws IOException;
    }

    private CompatPolicy() {}

    /**
     * @param sha256 the jar hash; may be null only when neither auto key is on
     * @param database the database, or null when it could not be read
     * @param scanner the scan
     */
    public static PluginCompat decide(
            CompatSettings settings,
            String name,
            Path jar,
            String sha256,
            Database database,
            Scanner scanner) {
        Verdict entry =
                (database == null || sha256 == null)
                        ? null
                        : database.bySha256(sha256).orElse(null);
        boolean nms;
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
            nmsSource = Source.DATABASE;
            nmsDetail = List.of(entry.describe());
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
            identity = entry.identity();
            identitySource = Source.DATABASE;
        } else {
            identity = false;
            identitySource = Source.NONE;
        }
        return new PluginCompat(
                name,
                sha256,
                nms,
                nmsSource,
                nmsDetail,
                identity,
                identitySource,
                entry != null && entry.facadeSensitive());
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

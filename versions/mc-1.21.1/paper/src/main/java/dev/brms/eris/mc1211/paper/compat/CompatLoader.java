// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.compat;

import dev.brms.eris.plugin.compat.CompatDecisions;
import dev.brms.eris.plugin.compat.CompatPolicy;
import dev.brms.eris.plugin.compat.CompatSettings;
import dev.brms.eris.plugin.compat.PluginCompat;
import dev.brms.eris.plugin.descriptor.DescriptorParser;
import dev.brms.eris.plugin.descriptor.PluginDescriptor;
import dev.brms.eris.plugin.descriptor.YamlTreeParser;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * The compatibility pass of ADR-036: one SHA-256 per plugin jar, the database lookup, the scan, the
 * precedence of {@link CompatPolicy}, and the log lines. It runs only when an {@code *-auto} key is
 * on and plugin jars exist; the caller never reaches it with no plugins.
 */
public final class CompatLoader {

    private CompatLoader() {}

    /**
     * @param pluginsDirectory where the jars are
     * @param settings the six keys
     * @param yaml the descriptor parser (snakeyaml lives in the plugin layer)
     * @param database the curated database, or null when it could not be read
     * @param scanner the scan
     */
    public static CompatDecisions decide(
            Path pluginsDirectory,
            CompatSettings settings,
            YamlTreeParser yaml,
            CompatDatabase database,
            CompatPolicy.Scanner scanner,
            System.Logger log) {
        List<Path> jars = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(pluginsDirectory, "*.jar")) {
            stream.forEach(jars::add);
        } catch (IOException e) {
            log.log(System.Logger.Level.WARNING, "Eris could not list the plugin jars", e);
            return CompatDecisions.listsOnly(settings);
        }
        if (jars.isEmpty()) {
            return CompatDecisions.listsOnly(settings);
        }
        jars.sort(null);
        List<PluginCompat> decisions = new ArrayList<>();
        Map<Path, String> hashes = new HashMap<>();
        long hashNanos = 0;
        long decideNanos = 0;
        for (Path jar : jars) {
            PluginDescriptor descriptor;
            try {
                descriptor = DescriptorParser.readJar(jar, yaml);
            } catch (Exception invalid) {
                continue; // the runtime reports an invalid descriptor when it loads the jar
            }
            String sha = null;
            long t0 = System.nanoTime();
            try {
                sha = sha256(jar);
            } catch (IOException e) {
                log.log(System.Logger.Level.WARNING, "Eris could not hash " + jar.getFileName(), e);
            }
            long t1 = System.nanoTime();
            hashNanos += t1 - t0;
            if (sha != null) {
                hashes.put(jar, sha);
                hashes.put(jar.toAbsolutePath().normalize(), sha);
            }
            CompatPolicy.PluginIdentity identity =
                    new CompatPolicy.PluginIdentity(
                            descriptor.name(), descriptor.main(), descriptor.version(), sha);
            PluginCompat decision;
            try {
                decision =
                        CompatPolicy.decide(
                                settings, descriptor.name(), jar, identity, database, scanner);
            } catch (RuntimeException | Error e) {
                // One jar must not take the decisions of the others with it: lists only for it.
                log.log(
                        System.Logger.Level.WARNING,
                        "Eris could not inspect "
                                + jar.getFileName()
                                + "; only the admin lists apply to it: "
                                + e);
                decision =
                        CompatPolicy.decide(
                                listsOnly(settings), descriptor.name(), jar, identity, null, null);
            }
            decideNanos += System.nanoTime() - t1;
            decisions.add(decision);
            report(decision, identity, database, log);
        }
        log.log(
                System.Logger.Level.DEBUG,
                "Compatibility pass: "
                        + decisions.size()
                        + " plugin(s), hash "
                        + hashNanos / 1_000_000
                        + " ms, database and scan "
                        + decideNanos / 1_000_000
                        + " ms");
        return CompatDecisions.of(settings, decisions, hashes);
    }

    private static CompatSettings listsOnly(CompatSettings s) {
        return new CompatSettings(
                false, s.nmsPlugins(), s.nmsDeny(), false, s.identityPlugins(), s.identityDeny());
    }

    private static void report(
            PluginCompat decision,
            CompatPolicy.PluginIdentity plugin,
            CompatDatabase database,
            System.Logger log) {
        if (decision.autoTookPart()) {
            // A pure "none, none" (nothing granted, nothing decided by the database or a list) is
            // not news on a server full of ordinary plugins: DEBUG.
            boolean news =
                    decision.nms()
                            || decision.identity()
                            || decision.spigotConfig()
                            || decisive(decision.nmsSource())
                            || decisive(decision.identitySource());
            log.log(
                    news ? System.Logger.Level.INFO : System.Logger.Level.DEBUG,
                    decision.describe());
        }
        CompatPolicy.Match match = decision.match();
        if (match != null && match.assumed()) {
            log.log(
                    System.Logger.Level.INFO,
                    plugin.name()
                            + " "
                            + plugin.version()
                            + " is newer than the tested "
                            + match.tested()
                            + "; Eris presumes the same compatibility but has not verified it."
                            + " Override with nms-deny / paper-identity-deny, or force with"
                            + " nms-plugins / paper-identity."
                            + (match.identityDropped()
                                    ? " Paper identity was not carried over (verified builds only)."
                                    : ""));
        } else if (match == null && database != null) {
            database.whyNotMatched(plugin)
                    .ifPresent(why ->
                            log.log(
                                    System.Logger.Level.INFO,
                                    "Plugin "
                                            + plugin.name()
                                            + " is a known plugin, unknown build ("
                                            + why
                                            + "): it is not in the compatibility"
                                            + " database, so the scan decides"));
        }
    }

    private static boolean decisive(PluginCompat.Source source) {
        return source == PluginCompat.Source.DATABASE || source.adminList();
    }

    static String sha256(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[1 << 16];
            int n;
            while ((n = in.read(buffer)) > 0) {
                digest.update(buffer, 0, n);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.compat;

import dev.brms.eris.plugin.BuiltIn;
import dev.brms.eris.plugin.PluginDiscovery;
import dev.brms.eris.plugin.compat.CompatDecisions;
import dev.brms.eris.plugin.compat.CompatPolicy;
import dev.brms.eris.plugin.compat.CompatSettings;
import dev.brms.eris.plugin.compat.PluginCompat;
import dev.brms.eris.plugin.descriptor.PluginDescriptor;
import dev.brms.eris.plugin.descriptor.YamlTreeParser;
import dev.brms.eris.plugin.loader.ClassReadLimits;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.zip.ZipFile;

/**
 * The compatibility pass of ADR-036: one SHA-256 per plugin jar, the database lookup, the scan, the
 * precedence of {@link CompatPolicy}, and the log lines. It runs only when an {@code *-auto} key is
 * on and plugin jars exist; the caller never reaches it with no plugins.
 */
public final class CompatLoader {

    private CompatLoader() {}

    /** A pass where the server provides nothing under a plugin name. */
    public static CompatDecisions decide(
            Path pluginsDirectory,
            CompatSettings settings,
            YamlTreeParser yaml,
            CompatDatabase database,
            CompatPolicy.Scanner scanner,
            System.Logger log) {
        return decide(pluginsDirectory, settings, yaml, database, scanner, Set.of(), log);
    }

    /**
     * @param pluginsDirectory where the jars are
     * @param settings the six keys
     * @param yaml the descriptor parser (snakeyaml lives in the plugin layer)
     * @param database the curated database, or null when it could not be read
     * @param scanner the scan
     * @param builtIns what the server provides under plugin names
     */
    public static CompatDecisions decide(
            Path pluginsDirectory,
            CompatSettings settings,
            YamlTreeParser yaml,
            CompatDatabase database,
            CompatPolicy.Scanner scanner,
            Set<BuiltIn> builtIns,
            System.Logger log) {
        // Only what will load is decided: the runtime plans the same way, and logs the rest.
        PluginDiscovery.Result found;
        try {
            found = PluginDiscovery.discover(pluginsDirectory, yaml, builtIns);
        } catch (IOException e) {
            log.log(System.Logger.Level.WARNING, "Eris could not list the plugin jars", e);
            return CompatDecisions.listsOnly(settings);
        }
        List<PluginCompat> decisions = new ArrayList<>();
        Map<Path, String> hashes = new HashMap<>();
        long hashNanos = 0;
        long decideNanos = 0;
        for (PluginDescriptor descriptor : found.plan().order()) {
            Path jar = found.jars().get(descriptor.name());
            warnIfTooNew(jar, descriptor, log);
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
            CompatDatabase consulted = database;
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
                consulted = null; // no follow-up line: nothing was inspected
            }
            decideNanos += System.nanoTime() - t1;
            decisions.add(decision);
            report(decision, identity, consulted, log);
        }
        if (!decisions.isEmpty()) {
            log.log(
                    System.Logger.Level.DEBUG,
                    "Compatibility pass: "
                            + decisions.size()
                            + " plugin(s), hash "
                            + hashNanos / 1_000_000
                            + " ms, database and scan "
                            + decideNanos / 1_000_000
                            + " ms");
        }
        return CompatDecisions.of(settings, decisions, hashes);
    }

    /**
     * One WARN for a plugin whose main class was compiled for a later Java than this one; other
     * newer classes are skipped silently by the scan. Anything else wrong with the class is left to
     * the plugin loader to report.
     */
    private static void warnIfTooNew(Path jar, PluginDescriptor plugin, System.Logger log) {
        int running = Runtime.version().feature();
        // The versioned view: what a class loader would take from a multi-release jar.
        try (JarFile file =
                new JarFile(jar.toFile(), false, ZipFile.OPEN_READ, Runtime.version())) {
            JarEntry main = file.getJarEntry(plugin.main().replace('.', '/') + ".class");
            if (main == null) {
                return;
            }
            int needed;
            try (InputStream in = file.getInputStream(main)) {
                needed = ClassReadLimits.requiredJava(in.readNBytes(8));
            }
            if (needed > running) {
                log.log(
                        System.Logger.Level.WARNING,
                        "Plugin "
                                + plugin.name()
                                + " "
                                + plugin.version()
                                + " cannot load on this Java: its main class needs Java "
                                + needed
                                + " or newer, and the server runs Java "
                                + running
                                + ". Use a build of the plugin made for Java "
                                + running
                                + ".");
            }
        } catch (IOException | RuntimeException e) {
            log.log(System.Logger.Level.DEBUG, "Eris could not read the main class of " + jar, e);
        }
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
        if (decision.loggedByPass()) {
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
        if (match != null) {
            if (match.assumed() && applied(decision)) {
                log.log(System.Logger.Level.INFO, presumed(decision, plugin, match));
            }
        } else if (database != null) {
            database.whyNotMatched(plugin)
                    .ifPresent(why ->
                            log.log(
                                    System.Logger.Level.INFO,
                                    "Plugin "
                                            + plugin.name()
                                            + " is a known plugin, unknown build ("
                                            + why
                                            + "): it is not in the compatibility"
                                            + " database; "
                                            + outcome(decision)));
        }
    }

    /** Whether a verdict of the database is part of the final decision. */
    private static boolean applied(PluginCompat decision) {
        return decision.nmsSource() == PluginCompat.Source.DATABASE
                || decision.identitySource() == PluginCompat.Source.DATABASE
                        && decision.nmsSource() != PluginCompat.Source.DENY;
    }

    private static String presumed(
            PluginCompat decision, CompatPolicy.PluginIdentity plugin, CompatPolicy.Match match) {
        boolean sameVersion =
                CompatVersion.parse(match.found()).equals(CompatVersion.parse(match.tested()));
        return plugin.name()
                + " "
                + plugin.version()
                + (sameVersion
                        ? " is another build of the tested version " + match.tested()
                        : " is newer than the tested " + match.tested())
                + "; Eris presumes the same compatibility but has not verified it. Override with"
                + " nms-deny / paper-identity-deny, or force with nms-plugins / paper-identity."
                + (match.identityDropped()
                                && decision.identitySource() == PluginCompat.Source.DATABASE
                        ? " Paper identity was not carried over (verified builds only)."
                        : "");
    }

    private static String outcome(PluginCompat decision) {
        boolean notScanned =
                decision.nmsDetail().stream().anyMatch(d -> d.startsWith("not scanned"));
        return switch (decision.nmsSource()) {
            case SCAN -> "the scan decided";
            case NONE -> notScanned ? "the jar could not be scanned" : "the scan decided";
            case DATABASE -> "its verdict of no NMS access still holds, so no scan ran";
            case DENY -> "nms-deny decided, so no scan ran";
            case FORCE -> "nms-plugins decided, so no scan ran";
            case AUTO_OFF -> "nms-auto is off, so no scan ran";
        };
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

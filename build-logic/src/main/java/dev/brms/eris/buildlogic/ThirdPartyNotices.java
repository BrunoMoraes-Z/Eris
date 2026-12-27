// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.buildlogic;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Compares what the built distribution jar holds, nested jars included, with its {@code
 * THIRD-PARTY-NOTICES}. The notices name each third-party jar on a {@code File:} line (with an
 * optional {@code sha256:} pin), each third-party class packed inside a first-party jar on a {@code
 * Class:} line, and each licence text on a {@code Licence-Text:} line. A section (a title underlined
 * with dashes) that holds a {@code File:} or {@code Class:} line states a {@code Licence:}.
 *
 * <p>Not seen: code shaded inside a third-party jar, and a class under Eris's own packages whose
 * name is also the name of a class the build compiled.
 */
public final class ThirdPartyNotices {

    static final String NOTICES = "THIRD-PARTY-NOTICES";

    /** The jars Eris builds itself. Deliberately a full list: eris-spark.jar is third-party. */
    private static final Pattern FIRST_PARTY =
            Pattern.compile("eris-(platform|craftbukkit|meta|paper-binding)(-\\d[\\w.+-]*)?\\.jar");

    private static final Pattern LINE =
            Pattern.compile("(File|Class|Licence-Text): (\\S+)(?: sha256:([0-9a-f]{64}))?");

    /** Anything that looks meant as a marker line; it must then match {@link #LINE} exactly. */
    private static final Pattern MARKER = Pattern.compile("(?i)\\s*(file|class|licen[cs]e-text)\\s*:.*");

    private static final Pattern UNDERLINE = Pattern.compile("-{3,}");

    private static final Pattern LICENCE = Pattern.compile("Licence:\\s*\\S.*");

    /** Entries of the outer jar, which also receives the merged bootstrap runtime class path. */
    private static final Pattern OUTER_RESOURCE =
            Pattern.compile("META-INF/MANIFEST\\.MF|META-INF/services/dev\\.brms\\.eris\\..*"
                    + "|eris-(release\\.json|version\\.properties|platform\\.properties)"
                    + "|THIRD-PARTY-NOTICES|LICENSE|licenses/.*");

    /** Entries of the first-party jars nested in it, classes and jars aside. */
    private static final Pattern NESTED_RESOURCE = Pattern.compile(
            "META-INF/(MANIFEST\\.MF|accesstransformer\\.cfg|neoforge\\.mods\\.toml"
                    + "|services/(dev\\.brms\\.eris|io\\.papermc|org\\.bukkit)\\..*"
                    // Eris's provider of Adventure's boss bar extension point (ADR-053).
                    + "|services/net\\.kyori\\.adventure\\.bossbar\\.BossBarImplementation\\$Provider)"
                    // The second config holds the optional hooks into mods (ADR-067 A).
                    + "|eris(-compat)?\\.mixins\\.json|eris-version\\.properties"
                    + "|eris/(craftbukkit/facade|plugin-layer/layer)\\.sha256"
                    + "|eris-plugin-compat/[^/]+\\.toml|served-defaults/[^/]+\\.yml"
                    + "|dev/brms/eris/mc1211/paper/block-data\\.tsv");

    private ThirdPartyNotices() {}

    /**
     * Returns one message per problem; an empty list means the notices match the jar.
     *
     * @param compiledClasses the class files the build compiled, as {@code a/b/C.class}; a class
     *     in one of Eris's packages must be one of them
     */
    public static List<String> check(Path distributionJar, Set<String> compiledClasses) throws IOException {
        var found = new Contents(compiledClasses);
        found.walk(Files.readAllBytes(distributionJar), "", true);
        List<String> problems = new ArrayList<>(found.problems);
        if (found.notices == null) {
            problems.add("The jar has no " + NOTICES);
            return problems;
        }

        Map<String, String> files = new LinkedHashMap<>();
        Set<String> classes = new HashSet<>();
        Set<String> texts = new HashSet<>();
        readMarkers(found.notices, files, classes, texts, problems);

        found.jars.forEach((name, hashes) -> {
            if (hashes.size() > 1) {
                problems.add("The jar holds different files named " + name + ": sha256 " + hashes);
            }
            if (!files.containsKey(name)) {
                problems.add("No entry in " + NOTICES + " for the third-party jar " + name);
                return;
            }
            String pin = files.get(name);
            if (pin == null && (name.equals("eris-spark.jar") || name.contains("SNAPSHOT"))) {
                problems.add("The entry for " + name + " needs a sha256: pin, its name does not change with its content");
            } else if (pin != null && !hashes.equals(Set.of(pin))) {
                problems.add(name + " is not the file the notices describe: sha256 " + hashes + ", notices " + pin);
            }
        });
        files.keySet().stream()
                .filter(name -> !found.jars.containsKey(name))
                .forEach(name -> problems.add("Stale entry: the jar holds no " + name));

        found.foreignClasses.stream()
                .filter(name -> !classes.contains(name))
                .forEach(name -> problems.add("No entry in " + NOTICES + " for the third-party class " + name));
        classes.stream()
                .filter(name -> !found.foreignClasses.contains(name))
                .forEach(name -> problems.add("Stale entry: the jar holds no third-party class " + name));

        if (!found.outerEntries.contains("LICENSE")) {
            problems.add("The jar has no LICENSE");
        }
        texts.stream()
                .filter(text -> !found.outerEntries.contains(text))
                .forEach(text -> problems.add("The notices name " + text + ", which is not in the jar"));
        texts.add("LICENSE");
        texts.stream()
                .filter(found.blankTexts::contains)
                .forEach(text -> problems.add("The licence text " + text + " is empty"));
        return problems;
    }

    private static void readMarkers(
            String notices,
            Map<String, String> files,
            Set<String> classes,
            Set<String> texts,
            List<String> problems) {
        List<String> lines = notices.lines().toList();
        List<String> unlicensed = new ArrayList<>();
        boolean licensed = false;
        for (int i = 0; i < lines.size(); i++) {
            String text = lines.get(i);
            if (i + 1 < lines.size() && UNDERLINE.matcher(lines.get(i + 1)).matches()) {
                reportUnlicensed(unlicensed, licensed, problems);
                licensed = false;
            }
            licensed |= LICENCE.matcher(text).matches();
            Matcher line = LINE.matcher(text);
            if (!line.matches()) {
                if (MARKER.matcher(text).matches()) {
                    problems.add("Malformed line " + (i + 1) + " of " + NOTICES + ": '" + text + "'");
                }
                continue;
            }
            switch (line.group(1)) {
                case "File" -> files.put(line.group(2), line.group(3));
                case "Class" -> classes.add(line.group(2));
                default -> texts.add(line.group(2));
            }
            if (!line.group(1).equals("Licence-Text")) {
                unlicensed.add(line.group(2));
            }
        }
        reportUnlicensed(unlicensed, licensed, problems);
    }

    private static void reportUnlicensed(List<String> entries, boolean licensed, List<String> problems) {
        if (!licensed) {
            entries.forEach(entry -> problems.add("The entry for " + entry + " states no Licence:"));
        }
        entries.clear();
    }

    private static final class Contents {
        private final Map<String, Set<String>> jars = new LinkedHashMap<>();
        private final Set<String> foreignClasses = new HashSet<>();
        private final Set<String> outerEntries = new HashSet<>();
        private final Set<String> blankTexts = new HashSet<>();
        private final List<String> problems = new ArrayList<>();
        private final Set<String> compiledClasses;
        private String notices;

        private Contents(Set<String> compiledClasses) {
            this.compiledClasses = compiledClasses;
        }

        /** @param firstParty the first-party jar's file name, empty for the distribution jar */
        private void walk(byte[] jar, String firstParty, boolean outer) throws IOException {
            try (var zip = new ZipInputStream(new ByteArrayInputStream(jar))) {
                for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                    if (!entry.isDirectory()) {
                        visit(entry.getName(), zip, firstParty, outer);
                    }
                }
            }
        }

        private void visit(String name, InputStream content, String firstParty, boolean outer) throws IOException {
            if (outer) {
                outerEntries.add(name);
                if (name.equals(NOTICES)) {
                    notices = new String(content.readAllBytes(), StandardCharsets.UTF_8).replace("\r", "");
                } else if (name.equals("LICENSE") || name.startsWith("licenses/")) {
                    if (new String(content.readAllBytes(), StandardCharsets.UTF_8).isBlank()) {
                        blankTexts.add(name);
                    }
                }
            }
            if (name.endsWith(".jar")) {
                byte[] bytes = content.readAllBytes();
                String file = name.substring(name.lastIndexOf('/') + 1);
                if (FIRST_PARTY.matcher(file).matches()) {
                    walk(bytes, file, false);
                } else {
                    jars.computeIfAbsent(file, key -> new HashSet<>()).add(sha256(bytes));
                    nestedOnly(bytes);
                }
            } else if (name.endsWith(".class")) {
                String path = name.replaceFirst("^META-INF/versions/\\d+/", "");
                if (!ours(path, firstParty)) {
                    foreignClasses.add(name);
                } else if (!compiledClasses.contains(path.replaceFirst("^eris-gate-stubs/", ""))) {
                    problems.add("A class in an Eris package that the build did not compile: " + name);
                }
            } else if (!(outer ? OUTER_RESOURCE : NESTED_RESOURCE).matcher(name).matches()) {
                problems.add("Unexpected file in " + (outer ? "the distribution jar" : firstParty)
                        + ", from a dependency? " + name);
            }
        }

        /** A third-party jar's classes are covered by its entry; jars inside it need their own. */
        private void nestedOnly(byte[] jar) throws IOException {
            try (var zip = new ZipInputStream(new ByteArrayInputStream(jar))) {
                for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                    String name = entry.getName();
                    if (name.endsWith(".jar")) {
                        byte[] bytes = zip.readAllBytes();
                        jars.computeIfAbsent(name.substring(name.lastIndexOf('/') + 1), key -> new HashSet<>())
                                .add(sha256(bytes));
                        nestedOnly(bytes);
                    }
                }
            }
        }

        private static boolean ours(String name, String firstParty) {
            return name.startsWith("dev/brms/eris/")
                    || firstParty.startsWith("eris-craftbukkit") && name.startsWith("org/bukkit/craftbukkit/")
                    || firstParty.startsWith("eris-craftbukkit") && name.equals("org/spigotmc/WatchdogThread.class")
                    || firstParty.startsWith("eris-paper-binding") && name.startsWith("eris-gate-stubs/");
        }

        private static String sha256(byte[] bytes) {
            try {
                return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}

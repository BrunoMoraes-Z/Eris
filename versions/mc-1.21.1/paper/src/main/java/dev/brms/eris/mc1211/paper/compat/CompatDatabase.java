// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.compat;

import dev.brms.eris.plugin.compat.CompatPolicy;
import dev.brms.eris.plugin.compat.CompatPolicy.Match;
import dev.brms.eris.plugin.compat.CompatPolicy.PluginIdentity;
import dev.brms.eris.plugin.compat.CompatPolicy.Verdict;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The curated compatibility database of ADR-036 item 3: a resource of the Paper binding, matched by
 * jar SHA-256, or by descriptor name, main class and version range (Amendment A), strictly parsed.
 * A malformed file throws {@link IOException}; the loader then logs one ERROR and runs without the
 * database.
 *
 * <p>The file is a small TOML subset: comments, {@code [[plugin]]} tables, and {@code key =
 * "string"} or {@code key = true|false} lines. Anything else is an error with its line number.
 */
public final class CompatDatabase implements CompatPolicy.Database {

    /** The classpath resource of the 1.21.1 database. */
    public static final String RESOURCE = "/eris-plugin-compat/mc-1.21.1.toml";

    private static final Set<String> KEYS =
            Set.of(
                    "sha256",
                    "name",
                    "main",
                    "version",
                    "tested",
                    "until",
                    "assume",
                    "nms",
                    "identity",
                    "spigot-config",
                    "facade-sensitive",
                    "evidence",
                    "needs",
                    "verified");

    /**
     * One entry; the loader reads the verdicts and {@code facadeSensitive}, the rest is for people.
     */
    public record Entry(
            String sha256,
            String name,
            String main,
            String version,
            String tested,
            String until,
            boolean assume,
            Verdict.Nms nms,
            boolean identity,
            boolean spigotConfig,
            boolean facadeSensitive,
            String evidence,
            String needs,
            String verified) {

        Verdict verdict() {
            return new Verdict(
                    nms,
                    identity,
                    facadeSensitive,
                    name + " " + tested + " (nms=" + nms.name().toLowerCase(Locale.ROOT) + ")",
                    spigotConfig);
        }
    }

    private final List<Entry> entries;
    private final Map<String, Entry> bySha;
    private final Set<String> names;

    private CompatDatabase(List<Entry> entries) {
        this.entries = List.copyOf(entries);
        Map<String, Entry> map = new HashMap<>();
        Set<String> lower = new HashSet<>();
        for (Entry entry : entries) {
            map.put(entry.sha256(), entry);
            lower.add(entry.name().toLowerCase(Locale.ROOT));
        }
        this.bySha = Map.copyOf(map);
        this.names = Set.copyOf(lower);
    }

    /** Reads the bundled resource. */
    public static CompatDatabase load() throws IOException {
        try (InputStream in = CompatDatabase.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IOException("The binding jar has no " + RESOURCE);
            }
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    /** Strictly parses a database text. */
    public static CompatDatabase parse(String text) throws IOException {
        List<Map<String, Object>> tables = new ArrayList<>();
        Map<String, Object> current = null;
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = stripComment(lines[i]).strip();
            int number = i + 1;
            if (line.isEmpty()) {
                continue;
            }
            if (line.equals("[[plugin]]")) {
                current = new LinkedHashMap<>();
                tables.add(current);
                continue;
            }
            if (line.startsWith("[") || current == null) {
                throw new IOException("line " + number + ": expected [[plugin]], got: " + line);
            }
            int eq = line.indexOf('=');
            if (eq < 0) {
                throw new IOException("line " + number + ": expected key = value: " + line);
            }
            String key = line.substring(0, eq).strip();
            String raw = line.substring(eq + 1).strip();
            if (!KEYS.contains(key)) {
                throw new IOException("line " + number + ": unknown key " + key);
            }
            if (current.containsKey(key)) {
                throw new IOException("line " + number + ": duplicate key " + key);
            }
            current.put(key, value(raw, number));
        }
        List<Entry> entries = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Map<String, Object> table : tables) {
            Entry entry = entry(table);
            validateVersions(entry);
            if (!seen.add(entry.sha256())) {
                throw new IOException("duplicate sha256 " + entry.sha256());
            }
            for (Entry other : entries) {
                if (other.name().equalsIgnoreCase(entry.name())
                        && other.tested().equals(entry.tested())) {
                    throw new IOException(
                            "two entries for " + entry.name() + " share tested " + entry.tested());
                }
            }
            entries.add(entry);
        }
        return new CompatDatabase(entries);
    }

    private static void validateVersions(Entry entry) throws IOException {
        Optional<CompatVersion> tested = CompatVersion.parse(entry.tested());
        if (entry.assume() && tested.isEmpty()) {
            throw new IOException(
                    entry.name()
                            + ": tested '"
                            + entry.tested()
                            + "' is not comparable; assume must be false");
        }
        if (entry.until() != null) {
            Optional<CompatVersion> until = CompatVersion.parse(entry.until());
            if (until.isEmpty() || tested.isPresent() && until.get().compareTo(tested.get()) <= 0) {
                throw new IOException(entry.name() + ": until must parse and exceed tested");
            }
        }
    }

    private static Entry entry(Map<String, Object> table) throws IOException {
        String sha = string(table, "sha256");
        if (!sha.matches("[0-9a-f]{64}")) {
            throw new IOException("sha256 is not 64 lower-case hex digits: " + sha);
        }
        Verdict.Nms nms;
        try {
            nms = Verdict.Nms.valueOf(string(table, "nms").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IOException("nms must be on, off, facade or unverified: " + table.get("nms"));
        }
        String identity = string(table, "identity");
        if (!identity.equals("on") && !identity.equals("off")) {
            throw new IOException("identity must be on or off: " + identity);
        }
        if (identity.equals("on") && nms == Verdict.Nms.UNVERIFIED) {
            throw new IOException("identity = on requires a verified nms verdict: " + sha);
        }
        // ADR-035 Amendment E: optional, default off.
        String spigot = table.containsKey("spigot-config") ? string(table, "spigot-config") : "off";
        if (!spigot.equals("on") && !spigot.equals("off")) {
            throw new IOException("spigot-config must be on or off: " + spigot);
        }
        Object sensitive = table.get("facade-sensitive");
        if (!(sensitive instanceof Boolean flag)) {
            throw new IOException("facade-sensitive must be true or false: " + sha);
        }
        return new Entry(
                sha,
                string(table, "name"),
                string(table, "main"),
                string(table, "version"),
                string(table, "tested"),
                table.containsKey("until") ? string(table, "until") : null,
                !table.containsKey("assume") || assume(table),
                nms,
                identity.equals("on"),
                spigot.equals("on"),
                flag,
                string(table, "evidence"),
                string(table, "needs"),
                string(table, "verified"));
    }

    private static boolean assume(Map<String, Object> table) throws IOException {
        if (table.get("assume") instanceof Boolean flag) {
            return flag;
        }
        throw new IOException("assume must be true or false");
    }

    private static String string(Map<String, Object> table, String key) throws IOException {
        Object value = table.get(key);
        if (!(value instanceof String s) || s.isBlank()) {
            throw new IOException("missing or non-string key " + key);
        }
        return s;
    }

    private static Object value(String raw, int line) throws IOException {
        if (raw.equals("true")) {
            return Boolean.TRUE;
        }
        if (raw.equals("false")) {
            return Boolean.FALSE;
        }
        if (raw.length() >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
            StringBuilder out = new StringBuilder();
            for (int i = 1; i < raw.length() - 1; i++) {
                char c = raw.charAt(i);
                if (c == '\\') {
                    char next = ++i < raw.length() - 1 ? raw.charAt(i) : '\0';
                    switch (next) {
                        case '"' -> out.append('"');
                        case '\\' -> out.append('\\');
                        default -> throw new IOException("line " + line + ": bad escape in " + raw);
                    }
                } else if (c == '"') {
                    throw new IOException("line " + line + ": unescaped quote in " + raw);
                } else {
                    out.append(c);
                }
            }
            return out.toString();
        }
        throw new IOException("line " + line + ": expected a string or boolean: " + raw);
    }

    private static String stripComment(String line) {
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\\' && quoted) {
                i++;
            } else if (c == '"') {
                quoted = !quoted;
            } else if (c == '#' && !quoted) {
                return line.substring(0, i);
            }
        }
        return line;
    }

    /** Every entry, in file order. */
    public List<Entry> entries() {
        return entries;
    }

    @Override
    public Optional<Match> match(PluginIdentity jar) {
        Entry exact = bySha.get(jar.sha256());
        if (exact != null) {
            return Optional.of(
                    new Match(exact.verdict(), false, exact.tested(), jar.version(), false));
        }
        Optional<CompatVersion> found = CompatVersion.parse(jar.version());
        if (found.isEmpty()) {
            return Optional.empty();
        }
        Entry best = null;
        CompatVersion bestTested = null;
        for (Entry entry : entries) {
            if (!candidate(entry, jar)) {
                continue;
            }
            CompatVersion tested = CompatVersion.parse(entry.tested()).orElseThrow();
            if (found.get().compareTo(tested) < 0
                    || found.get().compareTo(bound(entry, tested)) >= 0) {
                continue;
            }
            if (best == null || tested.compareTo(bestTested) > 0) {
                best = entry;
                bestTested = tested;
            }
        }
        return best == null
                ? Optional.empty()
                : Optional.of(
                        new Match(
                                best.verdict(),
                                true,
                                best.tested(),
                                jar.version(),
                                best.identity()));
    }

    private static boolean candidate(Entry entry, PluginIdentity jar) {
        return entry.assume()
                && entry.name().equalsIgnoreCase(jar.name())
                && entry.main().equals(jar.main());
    }

    private static CompatVersion bound(Entry entry, CompatVersion tested) {
        return entry.until() == null
                ? tested.defaultBound()
                : CompatVersion.parse(entry.until()).orElseThrow();
    }

    @Override
    public Optional<String> whyNotMatched(PluginIdentity jar) {
        List<Entry> named = new ArrayList<>();
        for (Entry entry : entries) {
            if (entry.name().equalsIgnoreCase(jar.name())) {
                named.add(entry);
            }
        }
        if (named.isEmpty()) {
            return Optional.empty();
        }
        Optional<CompatVersion> found = CompatVersion.parse(jar.version());
        List<Entry> sameMain = named.stream().filter(e -> e.main().equals(jar.main())).toList();
        if (sameMain.isEmpty()) {
            return Optional.of("main class differs");
        }
        if (found.isEmpty()) {
            return Optional.of("version not comparable");
        }
        Entry lowest = null;
        for (Entry entry : sameMain) {
            Optional<CompatVersion> tested = CompatVersion.parse(entry.tested());
            if (tested.isEmpty() || !entry.assume()) {
                continue;
            }
            if (found.get().compareTo(tested.get()) >= 0
                    && found.get().compareTo(bound(entry, tested.get())) >= 0) {
                return Optional.of(
                        "at or beyond "
                                + (entry.until() != null
                                        ? "until " + entry.until()
                                        : "the next major" + " of tested " + entry.tested()));
            }
            if (lowest == null
                    || tested.get().compareTo(CompatVersion.parse(lowest.tested()).orElseThrow())
                            < 0) {
                lowest = entry;
            }
        }
        return Optional.of(
                lowest == null ? "version not comparable" : "older than tested " + lowest.tested());
    }

    @Override
    public Optional<String> scanVeto(PluginIdentity jar) {
        Optional<CompatVersion> found = CompatVersion.parse(jar.version());
        // The entry nearest to the version: the highest tested one not above it, else the lowest.
        Entry below = null;
        Entry lowest = null;
        Entry notNeeded = null;
        for (Entry entry : entries) {
            if (!entry.name().equalsIgnoreCase(jar.name()) || !entry.main().equals(jar.main())) {
                continue;
            }
            if (refusesNms(entry)) {
                notNeeded = entry;
            }
            Optional<CompatVersion> tested = CompatVersion.parse(entry.tested());
            if (tested.isEmpty() || found.isEmpty()) {
                continue;
            }
            if (lowest == null || tested.get().compareTo(version(lowest)) < 0) {
                lowest = entry;
            }
            if (tested.get().compareTo(found.get()) <= 0
                    && (below == null || tested.get().compareTo(version(below)) > 0)) {
                below = entry;
            }
        }
        Entry nearest = below != null ? below : lowest;
        // With no comparable version, any such entry holds.
        Entry deciding = nearest == null ? notNeeded : refusesNms(nearest) ? nearest : null;
        return deciding == null
                ? Optional.empty()
                : Optional.of(
                        deciding.verdict().describe()
                                + " needs no grant; version "
                                + jar.version()
                                + " is outside its range, so no scan");
    }

    private static boolean refusesNms(Entry entry) {
        // A facade entry too: the scan could give more than the entry ever meant (Amendment D3).
        return entry.nms() == Verdict.Nms.OFF
                || entry.nms() == Verdict.Nms.UNVERIFIED
                || entry.nms() == Verdict.Nms.FACADE;
    }

    private static CompatVersion version(Entry entry) {
        return CompatVersion.parse(entry.tested()).orElseThrow();
    }

    /** Whether some entry has this plugin name. */
    public boolean knowsName(String pluginName) {
        return names.contains(pluginName.toLowerCase(Locale.ROOT));
    }
}

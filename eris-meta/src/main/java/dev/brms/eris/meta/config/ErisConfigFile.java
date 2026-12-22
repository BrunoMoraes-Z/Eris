// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.meta.config;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * The one reader and writer of {@code eris.toml} (ADR-032).
 *
 * <p>It understands the TOML subset Eris uses: {@code [table]} and {@code [dotted.table]} headers,
 * {@code key = value} lines, and as values booleans, integers, basic and literal strings and arrays
 * of strings (an array may span lines). Comments and blank lines are ignored by the readers and
 * kept by the writer. Anything else (inline tables, multi-line strings, floats, dates, dotted keys)
 * is parsed as an opaque value: it is visible to {@link #raw}, fails the typed getters with a
 * {@link TypeMismatch}, and is never rewritten.
 *
 * <p>An instance is an immutable snapshot of one text. The class imports nothing from Minecraft,
 * NeoForge or Paper, so the bootstrap, the platform and the Paper binding can all use it.
 *
 * <p><b>Reading.</b> {@link #parse(String)} and {@link #read(Path)} never throw for bad content;
 * lines they cannot understand are skipped and listed by {@link #problems()}. A missing file is an
 * empty configuration, so every key has its default. Two getter families exist for every type:
 *
 * <ul>
 *   <li>{@code getX(table, key)} returns an {@link Optional}: empty when the key is absent, a
 *       {@link TypeMismatch} when it is present with another type. The bootstrap uses these to
 *       refuse to start on a bad value.
 *   <li>{@code getX(table, key, fallback)} returns the fallback when the key is absent or has
 *       another type. Everything that reads at run time uses these.
 * </ul>
 *
 * <p>The root table (keys before the first header) is {@code ""}. A dotted header such as {@code
 * [plugins.veto]} is the table {@code "plugins.veto"}.
 *
 * <p><b>Writing.</b> {@link #set(Path, String, String, Value)} and {@link #apply(Path, List)} edit
 * the file line by line: an existing key's value is replaced in place (its trailing comment stays),
 * a missing key is inserted at the end of its table, a missing table is appended, and comments,
 * blank lines and order are never touched. The result goes to a temporary file in the same
 * directory and is then moved over the original (atomically where the file system allows it). On
 * any failure the file is left as it was and a {@code SEVERE} record is logged. {@link
 * #edited(String, List)} is the same edit on a string, without I/O.
 */
public final class ErisConfigFile {

    /** The file name, in the server root next to {@code server.properties}. */
    public static final String FILE_NAME = "eris.toml";

    private static final Object WRITE_LOCK = new Object();
    private static final String BARE_CHARS =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-";
    private static final Pattern BARE_KEY = Pattern.compile("[A-Za-z0-9_-]+");
    private static final Pattern INTEGER = Pattern.compile("[+-]?[0-9]+(_[0-9]+)*");

    /**
     * One {@code key = value} pair as found in the text.
     *
     * @param table the table it belongs to, {@code ""} for the root
     * @param key the key, unquoted
     * @param line the 1-based line the key is on
     * @param endLine the 1-based line the value ends on (greater than {@code line} only for an
     *     array spanning lines or a multi-line string)
     * @param valueColumn the 0-based column where the value starts on {@code line}
     * @param raw the value as written, without comments; lines of an array are joined by a space
     * @param supported whether {@link ErisConfigFile} can rewrite the value (a boolean, integer,
     *     string or array of strings, written on one or more lines)
     */
    public record Entry(
            String table,
            String key,
            int line,
            int endLine,
            int valueColumn,
            String raw,
            boolean supported) {}

    /** A value to write, already rendered as TOML. */
    public record Value(String toml) {

        public Value {
            Objects.requireNonNull(toml, "toml");
            if (toml.isBlank() || toml.indexOf('\n') >= 0 || toml.indexOf('\r') >= 0) {
                throw new IllegalArgumentException("A TOML value must be one non-blank line");
            }
        }

        public static Value ofBoolean(boolean value) {
            return new Value(Boolean.toString(value));
        }

        public static Value ofInteger(long value) {
            return new Value(Long.toString(value));
        }

        public static Value ofString(String value) {
            return new Value(quote(value));
        }

        public static Value ofStringList(List<String> values) {
            StringBuilder out = new StringBuilder("[");
            for (int i = 0; i < values.size(); i++) {
                out.append(i == 0 ? "" : ", ").append(quote(values.get(i)));
            }
            return new Value(out.append(']').toString());
        }

        /** A value copied from another file as written; the caller vouches that it is TOML. */
        public static Value ofRaw(String toml) {
            return new Value(toml.strip());
        }
    }

    /** One change: set {@code key} of {@code table} to {@code value}. */
    public record Edit(String table, String key, Value value) {

        public Edit {
            Objects.requireNonNull(table, "table");
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(value, "value");
        }
    }

    /** A key is present but its value has another type than the getter asked for. */
    public static final class TypeMismatch extends RuntimeException {

        private static final long serialVersionUID = 1L;

        private final String table;
        private final String key;
        private final String expected;
        private final String found;

        TypeMismatch(String table, String key, String expected, String found) {
            super(describe(table, key) + " must be " + expected + ", got " + found);
            this.table = table;
            this.key = key;
            this.expected = expected;
            this.found = found;
        }

        public String table() {
            return table;
        }

        public String key() {
            return key;
        }

        /** What the key must be, for example {@code true or false}. */
        public String expected() {
            return expected;
        }

        /** The value as written. */
        public String found() {
            return found;
        }
    }

    /** A requested edit that cannot be applied; the text or file is left unchanged. */
    public static final class EditFailure extends RuntimeException {

        private static final long serialVersionUID = 1L;

        EditFailure(String message) {
            super(message);
        }
    }

    private final List<String> lines;
    private final List<String> eols;
    private final String defaultEol;
    private final boolean bom;
    private final List<Entry> entries;
    private final Map<String, Integer> tableLines;
    private final List<Integer> headerIndexes;
    private final java.util.Set<String> rejectedTables;
    private final List<String> problems;
    // Tables a problem may have taken keys from; "*" when it may have taken any.
    private final java.util.Set<String> doubtfulTables;

    private ErisConfigFile(
            List<String> lines,
            List<String> eols,
            String defaultEol,
            boolean bom,
            List<Entry> entries,
            Map<String, Integer> tableLines,
            List<Integer> headerIndexes,
            java.util.Set<String> rejectedTables,
            List<String> problems,
            java.util.Set<String> doubtfulTables) {
        this.lines = lines;
        this.eols = eols;
        this.defaultEol = defaultEol;
        this.bom = bom;
        this.entries = entries;
        this.tableLines = tableLines;
        this.headerIndexes = headerIndexes;
        this.rejectedTables = rejectedTables;
        this.problems = problems;
        this.doubtfulTables = doubtfulTables;
    }

    // ---- Reading -------------------------------------------------------------------------

    /** An empty configuration: every key has its default. */
    public static ErisConfigFile empty() {
        return parse("");
    }

    /**
     * Reads the file.
     *
     * @return the parsed file, or {@link #empty()} when it does not exist
     * @throws IOException if it exists and cannot be read
     */
    public static ErisConfigFile read(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            return empty();
        }
        return parse(Files.readString(file, StandardCharsets.UTF_8));
    }

    /** Parses the text. Never throws; see {@link #problems()}. */
    public static ErisConfigFile parse(String text) {
        boolean bom = text.startsWith("\uFEFF");
        String body = bom ? text.substring(1) : text;
        List<String> lines = new ArrayList<>();
        List<String> eols = new ArrayList<>();
        String firstEol = null;
        int start = 0;
        for (int nl = body.indexOf('\n'); nl >= 0; nl = body.indexOf('\n', start)) {
            boolean crlf = nl > start && body.charAt(nl - 1) == '\r';
            lines.add(body.substring(start, crlf ? nl - 1 : nl));
            eols.add(crlf ? "\r\n" : "\n");
            firstEol = firstEol == null ? eols.get(eols.size() - 1) : firstEol;
            start = nl + 1;
        }
        if (start < body.length()) {
            lines.add(body.substring(start));
            eols.add("");
        }
        List<Entry> entries = new ArrayList<>();
        Map<String, Integer> tables = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        String table = "";
        boolean skipping = false;
        List<Integer> headers = new ArrayList<>();
        java.util.Set<String> rejected = new java.util.HashSet<>();
        java.util.Set<String> doubtful = new java.util.HashSet<>();
        int i = 0;
        while (i < lines.size()) {
            String code = stripComment(lines.get(i));
            String trimmed = code.strip();
            int number = i + 1;
            if (trimmed.isEmpty()) {
                i++;
                continue;
            }
            if (trimmed.startsWith("[")) {
                headers.add(i);
                String name = headerName(trimmed);
                if (name == null) {
                    problems.add(
                            "line "
                                    + number
                                    + ": not a supported table header, its keys are ignored: "
                                    + trimmed);
                    skipping = true;
                    // A broken [plugins] header hides that table's keys.
                    if (trimmed.toLowerCase(java.util.Locale.ROOT).contains("plugin")) {
                        doubtful.add(ErisConfigDefaults.PLUGINS);
                    }
                    String other = rejectedName(trimmed);
                    if (other != null) {
                        rejected.add(other);
                    }
                } else {
                    skipping = false;
                    table = name;
                    if (tables.putIfAbsent(table, i) != null) {
                        problems.add("line " + number + ": table [" + table + "] appears twice");
                        doubtful.add(table);
                    }
                }
                i++;
                continue;
            }
            int eq = equalsIndex(code);
            if (skipping) {
                // Keys of a header this parser does not understand belong to no known table.
                ValueSpan skipped = scanValue(lines, i, Math.max(eq + 1, 0));
                if (skipped.problem != null) {
                    doubtful.add("*"); // it may have swallowed the headers that follow
                }
                i = skipped.endIndex + 1;
                continue;
            }
            if (eq < 0) {
                problems.add("line " + number + ": expected key = value, got: " + trimmed);
                doubtful.add(table);
                i++;
                continue;
            }
            String key = keyName(code.substring(0, eq).strip());
            if (key == null) {
                problems.add(
                        "line "
                                + number
                                + ": unsupported key (only plain or quoted keys): "
                                + code.substring(0, eq).strip());
                doubtful.add(table);
                i++;
                continue;
            }
            int column = eq + 1;
            while (column < code.length() && Character.isWhitespace(code.charAt(column))) {
                column++;
            }
            ValueSpan span = scanValue(lines, i, column);
            if (span.problem != null) {
                problems.add("line " + number + ": " + span.problem);
                doubtful.add(table);
                doubtful.add("*"); // unterminated: it may have swallowed what follows
            }
            Entry entry =
                    new Entry(
                            table,
                            key,
                            number,
                            span.endIndex + 1,
                            column,
                            span.raw,
                            span.problem == null && isSupported(span.raw));
            if (entries.stream()
                    .anyMatch(
                            e -> e.table().equals(entry.table()) && e.key().equals(entry.key()))) {
                problems.add(
                        "line "
                                + number
                                + ": duplicate key "
                                + describe(entry.table(), entry.key())
                                + "; the first one is used");
                doubtful.add(entry.table());
            } else {
                entries.add(entry);
            }
            i = span.endIndex + 1;
        }
        return new ErisConfigFile(
                List.copyOf(lines),
                List.copyOf(eols),
                firstEol == null ? "\n" : firstEol,
                bom,
                List.copyOf(entries),
                java.util.Collections.unmodifiableMap(tables),
                List.copyOf(headers),
                java.util.Set.copyOf(rejected),
                List.copyOf(problems),
                java.util.Set.copyOf(doubtful));
    }

    /** Every key in file order. */
    public List<Entry> entries() {
        return entries;
    }

    /** The 1-based line of each table header, for the tables that have one. */
    public Map<String, Integer> tableLines() {
        Map<String, Integer> out = new LinkedHashMap<>();
        tableLines.forEach((name, index) -> out.put(name, index + 1));
        return out;
    }

    /** One human-readable line per piece of text that could not be understood, with its line. */
    public List<String> problems() {
        return problems;
    }

    /**
     * Whether some text could not be understood that may have held keys of {@code table}, so an
     * absent key there does not prove that the owner did not write it.
     */
    public boolean doubtfulAbout(String table) {
        return doubtfulTables.contains(table) || doubtfulTables.contains("*");
    }

    /** Whether the key is present, whatever its value. */
    public boolean contains(String table, String key) {
        return find(table, key) != null;
    }

    /** The value as written, without comments; empty when the key is absent. */
    public Optional<String> raw(String table, String key) {
        Entry entry = find(table, key);
        return entry == null ? Optional.empty() : Optional.of(entry.raw());
    }

    /**
     * The keys that sit under a table Eris knows but are not an Eris key, as {@code table.key}. The
     * tables themselves may also hold nothing Eris reads: unknown tables are not reported.
     */
    public List<String> unknownKeys() {
        List<String> out = new ArrayList<>();
        for (Entry entry : entries) {
            if (ErisConfigDefaults.isKnownTable(entry.table())
                    && !ErisConfigDefaults.isKnownKey(entry.table(), entry.key())) {
                out.add(entry.table() + "." + entry.key());
            }
        }
        return out;
    }

    /**
     * @return the boolean, or empty when the key is absent
     * @throws TypeMismatch if the key is present and is not {@code true} or {@code false}
     */
    public Optional<Boolean> getBoolean(String table, String key) {
        Entry entry = find(table, key);
        if (entry == null) {
            return Optional.empty();
        }
        return switch (entry.raw()) {
            case "true" -> Optional.of(true);
            case "false" -> Optional.of(false);
            default -> throw new TypeMismatch(table, key, "true or false", entry.raw());
        };
    }

    /** The boolean, or {@code fallback} when the key is absent or not a boolean. */
    public boolean getBoolean(String table, String key, boolean fallback) {
        try {
            return getBoolean(table, key).orElse(fallback);
        } catch (TypeMismatch e) {
            return fallback;
        }
    }

    /**
     * @return the integer, or empty when the key is absent
     * @throws TypeMismatch if the key is present and is not a whole number
     */
    public Optional<Long> getInteger(String table, String key) {
        Entry entry = find(table, key);
        if (entry == null) {
            return Optional.empty();
        }
        if (INTEGER.matcher(entry.raw()).matches()) {
            try {
                return Optional.of(Long.parseLong(entry.raw().replace("_", "")));
            } catch (NumberFormatException tooBig) {
                // Falls through to the mismatch.
            }
        }
        throw new TypeMismatch(table, key, "a whole number", entry.raw());
    }

    /**
     * The integer, or {@code fallback} when the key is absent, not a whole number or not an int.
     */
    public int getInt(String table, String key, int fallback) {
        try {
            Optional<Long> value = getInteger(table, key);
            if (value.isPresent()
                    && value.get() >= Integer.MIN_VALUE
                    && value.get() <= Integer.MAX_VALUE) {
                return value.get().intValue();
            }
        } catch (TypeMismatch e) {
            // The fallback applies.
        }
        return fallback;
    }

    /**
     * @return the string, or empty when the key is absent
     * @throws TypeMismatch if the key is present and is not a quoted string
     */
    public Optional<String> getString(String table, String key) {
        Entry entry = find(table, key);
        if (entry == null) {
            return Optional.empty();
        }
        String value = stringValue(entry.raw());
        if (value == null) {
            throw new TypeMismatch(table, key, "a string", entry.raw());
        }
        return Optional.of(value);
    }

    /** The string, or {@code fallback} when the key is absent or not a string. */
    public String getString(String table, String key, String fallback) {
        try {
            return getString(table, key).orElse(fallback);
        } catch (TypeMismatch e) {
            return fallback;
        }
    }

    /**
     * @return the strings of the array, or empty when the key is absent
     * @throws TypeMismatch if the key is present and is not an array of strings
     */
    public Optional<List<String>> getStringList(String table, String key) {
        Entry entry = find(table, key);
        if (entry == null) {
            return Optional.empty();
        }
        List<String> values = stringArray(entry.raw());
        if (values == null) {
            throw new TypeMismatch(table, key, "an array of strings", entry.raw());
        }
        return Optional.of(values);
    }

    /** The strings, or {@code fallback} when the key is absent or not an array of strings. */
    public List<String> getStringList(String table, String key, List<String> fallback) {
        try {
            return getStringList(table, key).orElse(fallback);
        } catch (TypeMismatch e) {
            return fallback;
        }
    }

    private Entry find(String rawTable, String key) {
        String table = rawTable;
        if (rawTable.indexOf('"') >= 0 || rawTable.indexOf('\'') >= 0) {
            String canonical = canonicalTable(rawTable);
            table = canonical == null ? rawTable : canonical;
        }
        for (Entry entry : entries) {
            if (entry.table().equals(table) && entry.key().equals(key)) {
                return entry;
            }
        }
        return null;
    }

    // ---- Writing -------------------------------------------------------------------------

    /**
     * Sets one key in the file; see {@link #apply(Path, List)}.
     *
     * @return whether the file now holds the value (false when nothing was changed)
     */
    public static boolean set(Path file, String table, String key, Value value) {
        return apply(file, List.of(new Edit(table, key, value)));
    }

    /**
     * Applies the edits in order and writes the result once, through a temporary file in the same
     * directory and a move over the original. A missing file is created from {@link
     * ErisConfigTemplate#defaultText()}, so a new key lands in a documented file. Calls are
     * serialised in this JVM; the file is read again right before it is written, so a hand edit
     * made earlier is never lost.
     *
     * @return {@code true} when the file was written; {@code false} when it was left unchanged
     *     because an edit could not be applied or the file could not be read or written (logged as
     *     {@code SEVERE} on the logger {@code Eris})
     */
    public static boolean apply(Path file, List<Edit> edits) {
        try {
            applyOrThrow(file, edits);
            return true;
        } catch (IOException | RuntimeException e) {
            Logger.getLogger("Eris")
                    .log(Level.SEVERE, "Eris could not update " + file + "; it is unchanged", e);
            return false;
        }
    }

    /**
     * Same as {@link #apply(Path, List)} for a caller that reports failures itself: nothing is
     * logged, the failure is thrown, and the file is unchanged when it is.
     *
     * @throws IOException if the file cannot be read or written, or is not a regular file
     * @throws EditFailure if an edit cannot be applied
     */
    public static void applyOrThrow(Path file, List<Edit> edits) throws IOException {
        synchronized (WRITE_LOCK) {
            FileChannel lock = lockFile(file);
            try {
                writeLocked(file, edits);
            } catch (IOException | RuntimeException e) {
                try {
                    lock.close();
                } catch (IOException suppressed) {
                    e.addSuppressed(suppressed);
                }
                throw e;
            }
            try {
                lock.close();
            } catch (IOException ignored) {
                // The write is done; the OS drops the lock with the channel.
            }
        }
    }

    /** How long a writer waits for the lock of another writer; a test seam. */
    static volatile long lockTimeoutMillis = 5_000;

    /**
     * Takes the OS lock on {@code <file>.lock}. The game layer and the plugin layer each hold their
     * own copy of this class, so the static lock above cannot serialise them; the JVM keeps one
     * file-lock table for both, and the second {@code tryLock} throws {@link
     * OverlappingFileLockException} instead of blocking, which is retried like a null result. The
     * lock file is never deleted.
     */
    private static FileChannel lockFile(Path file) throws IOException {
        Path directory = file.toAbsolutePath().getParent();
        Files.createDirectories(directory);
        Path lock = directory.resolve(file.getFileName() + ".lock");
        long deadline = System.nanoTime() + lockTimeoutMillis * 1_000_000L;
        while (true) {
            FileChannel channel =
                    FileChannel.open(lock, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            try {
                if (channel.tryLock() != null) {
                    return channel;
                }
            } catch (OverlappingFileLockException busy) {
                // Held by the other copy of this class in this JVM.
            } catch (IOException | RuntimeException e) {
                channel.close();
                throw e;
            }
            channel.close();
            if (System.nanoTime() - deadline >= 0) {
                throw new EditFailure("Timed out waiting for the lock " + lock);
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new EditFailure("Interrupted while waiting for the lock " + lock);
            }
        }
    }

    private static void writeLocked(Path file, List<Edit> edits) throws IOException {
        if (Files.exists(file) && !Files.isRegularFile(file)) {
            throw new IOException(file + " is not a regular file");
        }
        String current =
                Files.exists(file)
                        ? Files.readString(file, StandardCharsets.UTF_8)
                        : ErisConfigTemplate.defaultText();
        String updated = edited(current, edits);
        Path directory = file.toAbsolutePath().getParent();
        Path temp = Files.createTempFile(directory, FILE_NAME + ".", ".tmp");
        try {
            Files.writeString(temp, updated, StandardCharsets.UTF_8);
            try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            if (Files.exists(file)) {
                try {
                    // createTempFile gives mode 600 on POSIX: keep the file's own permissions.
                    Files.setPosixFilePermissions(temp, Files.getPosixFilePermissions(file));
                } catch (UnsupportedOperationException notPosix) {
                    // Windows: nothing to copy.
                }
            }
            moveOver(temp, file);
        } finally {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException ignored) {
                // A stray temporary file is harmless.
            }
        }
    }

    /** Atomic move; on Windows a reader holding the target open makes it fail briefly, so retry. */
    private static void moveOver(Path temp, Path file) throws IOException {
        for (int attempt = 1; ; attempt++) {
            try {
                try {
                    Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
                }
                return;
            } catch (AccessDeniedException e) {
                if (attempt >= 10) {
                    throw e;
                }
                try {
                    Thread.sleep(20L * attempt);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    /**
     * The text with the edits applied, in order. Never touches the file system.
     *
     * @throws EditFailure if an edit names an invalid table or key, or would overwrite a value this
     *     class does not rewrite (an inline table, a multi-line string)
     */
    public static String edited(String text, List<Edit> edits) {
        String current = text;
        for (Edit edit : edits) {
            current = parse(current).withEdit(edit);
        }
        return current;
    }

    /** The lines of a file and the line end of each, edited together. */
    private static final class Buffer {
        private final List<String> lines;
        private final List<String> eols;
        private final String fallback;

        Buffer(List<String> lines, List<String> eols, String fallback) {
            this.lines = new ArrayList<>(lines);
            this.eols = new ArrayList<>(eols);
            this.fallback = fallback;
        }

        void insert(int at, List<String> added) {
            boolean atEnd = at == lines.size();
            boolean unterminated = atEnd && !lines.isEmpty() && eols.get(at - 1).isEmpty();
            String eol = at > 0 && !eols.get(at - 1).isEmpty() ? eols.get(at - 1) : fallback;
            if (unterminated) {
                eols.set(at - 1, fallback);
            }
            for (int i = 0; i < added.size(); i++) {
                lines.add(at + i, added.get(i));
                eols.add(at + i, unterminated && i == added.size() - 1 ? "" : eol);
            }
        }

        void replace(int from, int toInclusive, String line) {
            String eol = eols.get(toInclusive);
            for (int i = toInclusive; i >= from; i--) {
                lines.remove(i);
                eols.remove(i);
            }
            lines.add(from, line);
            eols.add(from, eol);
        }

        void append(String line) {
            insert(lines.size(), List.of(line));
        }

        int size() {
            return lines.size();
        }

        String last() {
            return lines.get(lines.size() - 1);
        }
    }

    private String withEdit(Edit edit) {
        String table = edit.table().isEmpty() ? "" : canonicalTable(edit.table());
        String key = edit.key();
        if (table == null) {
            throw new EditFailure("Not a valid table name: " + edit.table());
        }
        if (key.isEmpty()) {
            throw new EditFailure("A key must not be empty");
        }
        Buffer out = new Buffer(lines, eols, defaultEol);
        Entry existing = find(table, key);
        if (existing != null) {
            if (!existing.supported()) {
                throw new EditFailure(
                        describe(table, key)
                                + " holds a value Eris does not rewrite: "
                                + existing.raw());
            }
            String first = lines.get(existing.line() - 1);
            String last = lines.get(existing.endLine() - 1);
            String code = stripComment(last);
            String suffix = last.substring(code.stripTrailing().length());
            String replaced = first.substring(0, existing.valueColumn()) + edit.value().toml();
            out.replace(existing.line() - 1, existing.endLine() - 1, replaced + suffix);
            return join(out);
        }
        Integer header = tableLines.get(table);
        if (header == null && rejectedTables.contains(table)) {
            throw new EditFailure(
                    "[" + table + "] exists in a form Eris does not understand; fix its header");
        }
        List<String> added = new ArrayList<>();
        List<String> keyComment = ErisConfigTemplate.keyComment(table, key);
        if (!keyComment.isEmpty() && !lines.contains(keyComment.get(0))) {
            added.addAll(keyComment);
        }
        added.add(keyText(key) + " = " + edit.value().toml());
        if (header != null) {
            out.insert(insertionPoint(table, header), added);
        } else if (table.isEmpty()) {
            int firstHeader = headerIndexes.stream().min(Integer::compare).orElse(out.size());
            if (firstHeader < out.size()) {
                added.add("");
            }
            out.insert(firstHeader, added);
        } else {
            List<String> block = new ArrayList<>();
            if (out.size() > 0 && !out.last().isBlank()) {
                block.add("");
            }
            block.addAll(ErisConfigTemplate.tableComment(table));
            block.add("[" + table + "]");
            block.addAll(added);
            out.insert(out.size(), block);
        }
        return join(out);
    }

    /** Where a new key goes in an existing table: after its last key or trailing comment. */
    private int insertionPoint(String table, int headerIndex) {
        int lastKeyEnd = -1;
        for (Entry entry : entries) {
            if (entry.table().equals(table)) {
                lastKeyEnd = Math.max(lastKeyEnd, entry.endLine());
            }
        }
        if (lastKeyEnd >= 0) {
            return lastKeyEnd;
        }
        int next = lines.size();
        for (int index : headerIndexes) {
            if (index > headerIndex && index < next) {
                next = index;
            }
        }
        int end = next;
        if (next < lines.size()) {
            while (end - 1 > headerIndex && lines.get(end - 1).stripLeading().startsWith("#")) {
                end--;
            }
        }
        while (end - 1 > headerIndex && lines.get(end - 1).isBlank()) {
            end--;
        }
        return end;
    }

    private String join(Buffer out) {
        StringBuilder text = new StringBuilder(bom ? "\uFEFF" : "");
        for (int i = 0; i < out.lines.size(); i++) {
            text.append(out.lines.get(i)).append(out.eols.get(i));
        }
        return text.toString();
    }

    // ---- Parsing helpers -----------------------------------------------------------------

    private record ValueSpan(int endIndex, String raw, String problem) {}

    /** The value that starts at {@code column} of line {@code index}, which may span lines. */
    private static ValueSpan scanValue(List<String> lines, int index, int column) {
        String code = stripComment(lines.get(index));
        String head = code.substring(Math.min(column, code.length())).strip();
        if (head.startsWith("\"\"\"") || head.startsWith("'''")) {
            String delimiter = head.substring(0, 3);
            if (head.indexOf(delimiter, 3) >= 0) {
                return new ValueSpan(index, head, null);
            }
            for (int i = index + 1; i < lines.size(); i++) {
                if (lines.get(i).contains(delimiter)) {
                    return new ValueSpan(i, head + " ...", null);
                }
            }
            return new ValueSpan(index, head, "unterminated multi-line string");
        }
        if (!head.startsWith("[")) {
            return new ValueSpan(index, head, null);
        }
        StringBuilder raw = new StringBuilder();
        int depth = 0;
        int i = index;
        String part = head;
        while (true) {
            int cut = closingIndex(part, depth);
            if (cut >= 0) {
                raw.append(part, 0, cut + 1);
                return new ValueSpan(i, raw.toString().strip(), null);
            }
            raw.append(part).append(' ');
            depth = depthAfter(part, depth);
            i++;
            if (i >= lines.size()) {
                return new ValueSpan(
                        lines.size() - 1, raw.toString().strip(), "unterminated array");
            }
            part = stripComment(lines.get(i)).strip();
        }
    }

    /** Index of the bracket that closes the array when the text ends it, else -1. */
    private static int closingIndex(String text, int depthBefore) {
        int depth = depthBefore;
        char quote = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (c == '\\' && quote == '"') {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '[') {
                depth++;
            } else if (c == ']') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static int depthAfter(String text, int depthBefore) {
        int depth = depthBefore;
        char quote = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (c == '\\' && quote == '"') {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '[') {
                depth++;
            } else if (c == ']') {
                depth--;
            }
        }
        return depth;
    }

    private static String headerName(String trimmed) {
        if (trimmed.startsWith("[[") || !trimmed.endsWith("]")) {
            return null;
        }
        return canonicalTable(trimmed.substring(1, trimmed.length() - 1));
    }

    /** A key as written: bare when it can be, else a basic string. */
    static String keyText(String key) {
        return BARE_KEY.matcher(key).matches() ? key : quote(key);
    }

    /**
     * The canonical text of a table name, or null if it is not one. Segments are separated by dots;
     * a segment is bare ({@code A-Za-z0-9_-}) or a basic or literal string. A segment that could be
     * bare is written bare, so {@code ["spark"]} and {@code spark} are the same table; any other
     * segment is written as a basic string, so {@code permissions.nodes."a.b"} is stable.
     */
    static String canonicalTable(String text) {
        List<String> segments = new ArrayList<>();
        int i = 0;
        int n = text.length();
        while (true) {
            while (i < n && Character.isWhitespace(text.charAt(i))) {
                i++;
            }
            if (i >= n) {
                return null;
            }
            char c = text.charAt(i);
            String segment;
            if (c == '"' || c == '\'') {
                int j = i + 1;
                while (j < n && text.charAt(j) != c) {
                    j += c == '"' && text.charAt(j) == '\\' ? 2 : 1;
                }
                if (j >= n) {
                    return null;
                }
                segment = stringValue(text.substring(i, j + 1));
                if (segment == null) {
                    return null;
                }
                i = j + 1;
            } else {
                int j = i;
                while (j < n && BARE_CHARS.indexOf(text.charAt(j)) >= 0) {
                    j++;
                }
                if (j == i) {
                    return null;
                }
                segment = text.substring(i, j);
                i = j;
            }
            segments.add(segment);
            while (i < n && Character.isWhitespace(text.charAt(i))) {
                i++;
            }
            if (i >= n) {
                break;
            }
            if (text.charAt(i) != '.') {
                return null;
            }
            i++;
        }
        StringBuilder out = new StringBuilder();
        for (String segment : segments) {
            out.append(out.length() == 0 ? "" : ".").append(keyText(segment));
        }
        return out.toString();
    }

    /** The table a header the parser rejects most likely names (quotes and brackets removed). */
    private static String rejectedName(String trimmed) {
        return canonicalTable(trimmed.replaceAll("^\\[+\\s*|\\s*\\]+$", ""));
    }

    private static String keyName(String text) {
        if (BARE_KEY.matcher(text).matches()) {
            return text;
        }
        String quoted = stringValue(text);
        return quoted != null && !quoted.isEmpty() ? quoted : null;
    }

    /** Index of the first {@code =} outside quotes, or -1. */
    private static int equalsIndex(String code) {
        char quote = 0;
        for (int i = 0; i < code.length(); i++) {
            char c = code.charAt(i);
            if (quote != 0) {
                if (c == '\\' && quote == '"') {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '=') {
                return i;
            }
        }
        return -1;
    }

    private static boolean isSupported(String raw) {
        return raw.equals("true")
                || raw.equals("false")
                || INTEGER.matcher(raw).matches()
                || stringValue(raw) != null
                || stringArray(raw) != null;
    }

    /** Removes a trailing {@code # comment}, ignoring a {@code #} inside a quoted string. */
    static String stripComment(String line) {
        char quote = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quote != 0) {
                if (c == '\\' && quote == '"') {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '#') {
                return line.substring(0, i);
            }
        }
        return line;
    }

    /** The content of a one-line basic or literal string, escapes decoded, or null. */
    private static String stringValue(String raw) {
        String v = raw.strip();
        if (v.length() < 2 || v.charAt(v.length() - 1) != v.charAt(0)) {
            return null;
        }
        char quote = v.charAt(0);
        String body = v.substring(1, v.length() - 1);
        if (quote == '\'') {
            return body.indexOf('\'') >= 0 ? null : body;
        }
        if (quote != '"') {
            return null;
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c == '"') {
                return null;
            }
            if (c != '\\') {
                out.append(c);
                continue;
            }
            if (++i >= body.length()) {
                return null;
            }
            char e = body.charAt(i);
            switch (e) {
                case 'b' -> out.append('\b');
                case 't' -> out.append('\t');
                case 'n' -> out.append('\n');
                case 'f' -> out.append('\f');
                case 'r' -> out.append('\r');
                case '"' -> out.append('"');
                case '\\' -> out.append('\\');
                case 'u', 'U' -> {
                    int length = e == 'u' ? 4 : 8;
                    if (i + 1 + length > body.length()) {
                        return null;
                    }
                    try {
                        int codePoint = Integer.parseInt(body.substring(i + 1, i + 1 + length), 16);
                        out.appendCodePoint(codePoint);
                    } catch (RuntimeException bad) {
                        return null;
                    }
                    i += length;
                }
                default -> {
                    return null;
                }
            }
        }
        return out.toString();
    }

    /** The strings of {@code ["a", 'b']} (trailing comma allowed), or null if it is not that. */
    private static List<String> stringArray(String raw) {
        String v = raw.strip();
        if (v.length() < 2 || v.charAt(0) != '[' || v.charAt(v.length() - 1) != ']') {
            return null;
        }
        String body = v.substring(1, v.length() - 1).strip();
        List<String> out = new ArrayList<>();
        int i = 0;
        while (i < body.length()) {
            char c = body.charAt(i);
            if (c == '"' || c == '\'') {
                int end = i + 1;
                while (end < body.length() && body.charAt(end) != c) {
                    end += c == '"' && body.charAt(end) == '\\' ? 2 : 1;
                }
                if (end >= body.length()) {
                    return null;
                }
                String text = stringValue(body.substring(i, end + 1));
                if (text == null) {
                    return null;
                }
                out.add(text);
                i = end + 1;
                while (i < body.length() && Character.isWhitespace(body.charAt(i))) {
                    i++;
                }
                if (i < body.length()) {
                    if (body.charAt(i) != ',') {
                        return null;
                    }
                    i++;
                }
            } else if (Character.isWhitespace(c)) {
                i++;
            } else {
                return null;
            }
        }
        return List.copyOf(out);
    }

    /** A basic string literal for the text. */
    static String quote(String text) {
        StringBuilder out = new StringBuilder("\"");
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20 || c == 0x7f) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }

    static String describe(String table, String key) {
        return table.isEmpty() ? key : "[" + table + "] " + key;
    }
}

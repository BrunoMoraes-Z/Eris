// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.bukkit.NamespacedKey;

/**
 * The names given to the {@code Material} constants of mods' items and blocks (ADR-029 Amendment A,
 * A3), kept in {@code <server>/.eris/material-names.tsv} as {@code key<TAB>name} rows. A row stays
 * when its mod is removed: the name is never given to another key, and saved items that carry it
 * still load (A4, rule 2). The row order is the order of the constants, so a new mod comes last.
 *
 * <p>Nothing here may touch {@code Material}: it runs before the enum initialises and from its
 * initialiser.
 */
final class MaterialNameTable {

    /** One constant: the name of a key. */
    record Row(String key, String name) {}

    /** A constant's derived key is {@code minecraft:<name>}, which Bukkit limits. */
    private static final int MAX_NAME = 32767 - "minecraft:".length() - 1;

    private final Path file;
    private final System.Logger logger;

    /** The rows by key, in file order. Guarded by this. */
    private final Map<String, String> rows = new LinkedHashMap<>();

    /** Every name this run knows, written to disk or not. */
    private final Map<String, String> keysByName = new java.util.concurrent.ConcurrentHashMap<>();

    /** The file could not be read, so nothing is written and names are not held to the disk. */
    private boolean unreadable;

    /** The file must not be replaced: its damaged content could not be copied aside. */
    private boolean readOnly;

    /** Damaged rows were dropped, so the file is rewritten even without a new key. */
    private boolean damaged;

    private MaterialNameTable(Path file, System.Logger logger) {
        this.file = file;
        this.logger = logger;
    }

    /** Reads the table; a missing file is an empty one. Never throws. */
    static MaterialNameTable read(Path file, System.Logger logger) {
        MaterialNameTable table = new MaterialNameTable(file, logger);
        if (file == null) {
            table.unreadable = true;
            return table;
        }
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(file);
        } catch (NoSuchFileException e) {
            return table;
        } catch (IOException | RuntimeException e) {
            table.unreadable = true;
            logger.log(
                    System.Logger.Level.ERROR,
                    "Eris cannot read "
                            + file
                            + " and leaves it as it is. Items saved under the name of a mod that is"
                            + " no longer installed cannot be loaded until the file is readable",
                    e);
            return table;
        }
        table.parse(new String(bytes, StandardCharsets.UTF_8));
        return table;
    }

    private void parse(String text) {
        int invalid = 0;
        // Eris ends every row and writes no empty file: anything else was cut short.
        boolean cut = !text.endsWith("\n");
        for (String line : text.split("\n")) {
            String row = line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
            if (row.isEmpty()) {
                continue;
            }
            String[] fields = row.split("\t", -1);
            if (fields.length != 2
                    || !validKey(fields[0])
                    || !validName(fields[0], fields[1])
                    || rows.containsKey(fields[0])
                    || keysByName.containsKey(fields[1])) {
                invalid++;
                continue;
            }
            rows.put(fields[0], fields[1]);
            keysByName.put(fields[1], fields[0]);
        }
        if (invalid > 0 || cut) {
            keepDamagedCopy(
                    invalid > 0 ? invalid + " damaged row(s), which are dropped" : "no final line");
        }
    }

    private static boolean validKey(String key) {
        try {
            NamespacedKey parsed = NamespacedKey.fromString(key);
            return parsed != null && parsed.toString().equals(key);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Only a name Eris can have given to the key: a row cut inside its name would otherwise keep a
     * shorter one, and items saved under the real name would no longer load.
     */
    private static boolean validName(String key, String name) {
        NamespacedKey parsed = NamespacedKey.fromString(key);
        String derived = ModdedEnums.constantName(parsed);
        return name.length() <= MAX_NAME
                && (name.equals(derived) || name.equals(derived + "_" + hash(parsed)));
    }

    private static String hash(NamespacedKey key) {
        try {
            return ModdedEnums.hash(key);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Copies the damaged file beside itself, never over an earlier copy. */
    private void keepDamagedCopy(String damage) {
        damaged = true;
        Path copy = file.resolveSibling(file.getFileName() + ".bak");
        for (int i = 1; Files.exists(copy); i++) {
            copy = file.resolveSibling(file.getFileName() + ".bak." + i);
        }
        try {
            Files.copy(file, copy);
            logger.log(
                    System.Logger.Level.ERROR,
                    file
                            + " is damaged ("
                            + damage
                            + "); the file as it was is kept as "
                            + copy.getFileName()
                            + ". Items saved under a dropped name of a mod that is no longer"
                            + " installed cannot be loaded");
        } catch (IOException | RuntimeException e) {
            readOnly = true;
            logger.log(
                    System.Logger.Level.ERROR,
                    file + " has damaged rows and cannot be copied aside; it is left as it is",
                    e);
        }
    }

    /** The key a name was given to, or null. */
    String keyOf(String name) {
        return keysByName.get(name);
    }

    /**
     * Names the live keys that have no row, writes the table when it changed, and answers the
     * constants to add in row order. When the table cannot be written, only the keys whose rows are
     * on disk get a constant: the others stay placeholders, which save and load without a name.
     * When it could not be read, every live key gets one, so that saved items still find theirs.
     */
    synchronized List<Row> assign(Set<String> liveKeys, Set<String> vanillaNames) {
        Set<String> taken = new HashSet<>(vanillaNames);
        taken.addAll(rows.values());
        Map<String, String> onDisk = new HashMap<>(rows);
        boolean changed = damaged;
        for (Map.Entry<String, String> row : rows.entrySet()) {
            // A newer Paper has a constant of this name (ADR-029 section 2).
            if (vanillaNames.contains(row.getValue())) {
                String old = row.getValue();
                String name = free(row.getKey(), taken, vanillaNames);
                if (name == null) {
                    continue;
                }
                logger.log(
                        System.Logger.Level.WARNING,
                        "Paper now has a material named "
                                + old
                                + "; "
                                + row.getKey()
                                + " is renamed to "
                                + name);
                row.setValue(name);
                onDisk.remove(row.getKey());
                changed = true;
            }
        }
        for (String key : new TreeSet<>(liveKeys)) {
            if (!rows.containsKey(key)) {
                String name = free(key, taken, vanillaNames);
                if (name != null) {
                    rows.put(key, name);
                    changed = true;
                }
            }
        }
        rows.forEach((key, name) -> keysByName.put(name, key));
        boolean saved = !changed || (!unreadable && !readOnly && save());
        List<Row> constants = new ArrayList<>();
        rows.forEach((key, name) -> {
            if (liveKeys.contains(key)
                    && !vanillaNames.contains(name)
                    && (saved || unreadable || name.equals(onDisk.get(key)))) {
                constants.add(new Row(key, name));
            }
        });
        return constants;
    }

    /** The name of ADR-029 section 2, suffixed when taken; null when both are. */
    private String free(String key, Set<String> taken, Set<String> vanillaNames) {
        NamespacedKey parsed = NamespacedKey.fromString(key);
        String name = ModdedEnums.constantName(parsed);
        if (taken.contains(name)) {
            String suffixed = name + "_" + hash(parsed);
            if (!vanillaNames.contains(name)) {
                logger.log(
                        System.Logger.Level.WARNING,
                        "Two items or blocks give the material name "
                                + name
                                + "; "
                                + key
                                + " is named "
                                + suffixed);
            }
            name = suffixed;
        }
        if (name.length() > MAX_NAME || !taken.add(name)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "No free material name for " + key + "; plugins see it as unnamed");
            return null;
        }
        return name;
    }

    private boolean save() {
        StringBuilder text = new StringBuilder();
        rows.forEach((key, name) -> text.append(key).append('\t').append(name).append('\n'));
        Path temp = null;
        try {
            if (rows.isEmpty()) {
                Files.deleteIfExists(file);
                return true;
            }
            Path directory = file.toAbsolutePath().getParent();
            Files.createDirectories(directory);
            temp = Files.createTempFile(directory, "material-names", ".tmp");
            try (FileChannel out = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                ByteBuffer buffer = StandardCharsets.UTF_8.encode(text.toString());
                while (buffer.hasRemaining()) {
                    out.write(buffer);
                }
                out.force(true);
            }
            try {
                Files.move(
                        temp,
                        file,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException | RuntimeException e) {
            logger.log(
                    System.Logger.Level.ERROR,
                    "Eris cannot write "
                            + file
                            + "; mod items and blocks without a row there have no material"
                            + " constant in this run",
                    e);
            return false;
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // A left-over temporary file is harmless.
                }
            }
        }
    }
}

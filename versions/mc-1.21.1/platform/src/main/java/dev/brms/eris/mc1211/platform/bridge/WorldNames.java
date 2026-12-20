// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.WorldEnvironment;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * World naming, environment and UID rules in one place (ADR-015, ADR-009). No Minecraft types, so
 * the rules are unit tested and can change in one class.
 *
 * <p>Accepted decisions (user, 2026-12-19):
 *
 * <ul>
 *   <li>The base name is the world folder name, which is {@code level-name} of {@code
 *       server.properties}, as in Paper ({@code MinecraftServer.loadWorld0(levelId)}).
 *   <li>Vanilla: {@code <base>}, {@code <base>_nether}, {@code <base>_the_end} (Paper builds these
 *       from the lowercase {@code Environment} name).
 *   <li>Every other dimension: {@code namespace_path} ({@code :} and {@code /} become {@code _}).
 *       Paper itself prefixes the level name ({@code <base>_namespace_path}); Eris does not, see
 *       {@link #MOD_PREFIX_WITH_BASE}. A collision with an assigned or vanilla name gets a short
 *       hash suffix. Assignments are persisted in a table file so a name never changes once given.
 *   <li>Environment from the dimension type's {@code effects} key: overworld NORMAL, the_nether
 *       NETHER, the_end THE_END, anything else CUSTOM.
 *   <li>The UID is read from {@code uid.dat} in the world folder (two big-endian longs, most then
 *       least significant bits, like Paper's {@code WorldUUID}) or generated and written.
 * </ul>
 */
final class WorldNames {

    static final String OVERWORLD = "minecraft:overworld";
    static final String NETHER = "minecraft:the_nether";
    static final String END = "minecraft:the_end";

    /**
     * Where a world sits in {@code Server#getWorlds}: overworld, nether, end, then every other
     * dimension in the order it loaded. Vanilla's own order follows the dimension registry, which
     * is not stable between runs, while Paper lists the three vanilla worlds in that fixed order
     * and plugins use {@code getWorlds().get(0)} as the main world.
     */
    static int rank(String key) {
        return switch (key) {
            case OVERWORLD -> 0;
            case NETHER -> 1;
            case END -> 2;
            default -> 3;
        };
    }

    /** Paper prefixes mod dimension names with the level name; Eris follows the user's decision. */
    static final boolean MOD_PREFIX_WITH_BASE = false;

    static final String UID_FILE = "uid.dat";

    private final String base;
    private final Path tableFile;
    private final Map<String, String> assigned = new HashMap<>();
    private final Map<String, String> owners = new HashMap<>(); // lower-case name -> key

    /**
     * @param base the world folder name
     * @param tableFile where mod dimension assignments persist; {@code null} keeps them in memory
     */
    WorldNames(String base, Path tableFile) {
        this.base = base;
        this.tableFile = tableFile;
        load();
    }

    /** The Bukkit name of a dimension key; stable for the life of the table file. */
    synchronized String nameFor(String key) {
        String vanilla = vanillaName(key);
        if (vanilla != null) {
            return vanilla;
        }
        String existing = assigned.get(key);
        if (existing != null) {
            return existing;
        }
        String candidate = flatten(key);
        if (MOD_PREFIX_WITH_BASE) {
            candidate = base + "_" + candidate;
        }
        if (taken(candidate, key)) {
            String withHash =
                    candidate + "_" + String.format(Locale.ROOT, "%04x", key.hashCode() & 0xffff);
            candidate = withHash;
            int counter = 2;
            while (taken(candidate, key)) {
                candidate = withHash + "_" + counter++;
            }
        }
        assigned.put(key, candidate);
        owners.put(candidate.toLowerCase(Locale.ROOT), key);
        save();
        return candidate;
    }

    private String vanillaName(String key) {
        return switch (key) {
            case OVERWORLD -> base;
            case NETHER -> base + "_nether";
            case END -> base + "_the_end";
            default -> null;
        };
    }

    private boolean taken(String name, String key) {
        String lower = name.toLowerCase(Locale.ROOT);
        for (String vanillaKey : List.of(OVERWORLD, NETHER, END)) {
            if (!vanillaKey.equals(key)
                    && vanillaName(vanillaKey).toLowerCase(Locale.ROOT).equals(lower)) {
                return true;
            }
        }
        String owner = owners.get(lower);
        return owner != null && !owner.equals(key);
    }

    static String flatten(String key) {
        return key.replace(':', '_').replace('/', '_');
    }

    /** The environment for a dimension type's {@code effects} key. */
    static WorldEnvironment environment(String effectsKey) {
        return switch (effectsKey) {
            case "minecraft:overworld" -> WorldEnvironment.NORMAL;
            case "minecraft:the_nether" -> WorldEnvironment.NETHER;
            case "minecraft:the_end" -> WorldEnvironment.THE_END;
            default -> WorldEnvironment.CUSTOM;
        };
    }

    private void load() {
        if (tableFile == null || !Files.isRegularFile(tableFile)) {
            return;
        }
        try {
            for (String line : Files.readAllLines(tableFile, StandardCharsets.UTF_8)) {
                int tab = line.indexOf('\t');
                if (tab > 0 && !line.startsWith("#")) {
                    String key = line.substring(0, tab);
                    String name = line.substring(tab + 1);
                    assigned.put(key, name);
                    owners.put(name.toLowerCase(Locale.ROOT), key);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the world name table " + tableFile, e);
        }
    }

    private void save() {
        if (tableFile == null) {
            return;
        }
        StringBuilder text = new StringBuilder("# Eris world names: dimension key, tab, name\n");
        assigned.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(e ->
                        text.append(e.getKey()).append('\t').append(e.getValue()).append('\n'));
        try {
            Path tmp = tableFile.resolveSibling(tableFile.getFileName() + ".tmp");
            Files.writeString(tmp, text, StandardCharsets.UTF_8);
            try {
                Files.move(
                        tmp,
                        tableFile,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(tmp, tableFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write the world name table " + tableFile, e);
        }
    }

    /**
     * Reads {@code uid.dat} of a world folder, or generates a UUID and writes the file (when {@code
     * write}). An unreadable file is replaced like Paper does.
     */
    static UUID readOrCreateUid(Path worldDir, boolean write) {
        Path file = worldDir.resolve(UID_FILE);
        if (Files.isRegularFile(file)) {
            try (DataInputStream in = new DataInputStream(Files.newInputStream(file))) {
                return new UUID(in.readLong(), in.readLong());
            } catch (IOException e) {
                // fall through: Paper logs a warning and generates a new one
            }
        }
        UUID uuid = UUID.randomUUID();
        if (write) {
            try {
                Files.createDirectories(worldDir);
                try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(file))) {
                    out.writeLong(uuid.getMostSignificantBits());
                    out.writeLong(uuid.getLeastSignificantBits());
                }
            } catch (IOException e) {
                // the UUID is still valid for this run, as in Paper
            }
        }
        return uuid;
    }
}

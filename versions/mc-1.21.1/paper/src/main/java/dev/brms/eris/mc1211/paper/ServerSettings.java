// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.meta.config.ErisConfigFile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;

/**
 * The binding's read side of the Bukkit, Spigot and Paper values that live in {@code eris.toml}
 * (ADR-032 Amendment A). The parsed file is cached and re-read only when its modification time or
 * size changes, so a getter that a plugin calls often costs one {@code stat}. A missing file, a
 * missing key, a wrong type or an unreadable file all mean the default. Nothing here reaches plugin
 * code.
 */
final class ServerSettings {

    private record Snapshot(long modified, long size, ErisConfigFile config) {}

    private final Path file;
    private volatile Snapshot snapshot;

    /**
     * @param file {@code eris.toml}, or {@code null} when the server root is unknown
     */
    ServerSettings(Path file) {
        this.file = file;
    }

    /** The parsed file as it is on disk now. */
    ErisConfigFile config() {
        if (file == null) {
            return ErisConfigFile.empty();
        }
        long modified = -1;
        long size = -1;
        try {
            BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
            modified = attributes.lastModifiedTime().toMillis();
            size = attributes.size();
        } catch (IOException | RuntimeException missing) {
            // No file: the defaults.
        }
        Snapshot current = snapshot;
        if (current != null && current.modified == modified && current.size == size) {
            return current.config;
        }
        ErisConfigFile parsed;
        try {
            parsed = ErisConfigFile.read(file);
        } catch (IOException | RuntimeException unreadable) {
            parsed = ErisConfigFile.empty();
        }
        snapshot = new Snapshot(modified, size, parsed);
        return parsed;
    }

    /** Forgets the cached text; the next read looks at the disk. */
    void invalidate() {
        snapshot = null;
    }

    /** The path of {@code eris.toml}, or {@code null}. Never handed to plugins. */
    Path file() {
        return file;
    }

    boolean bool(String table, String key, boolean fallback) {
        return config().getBoolean(table, key, fallback);
    }

    int integer(String table, String key, int fallback) {
        return config().getInt(table, key, fallback);
    }

    String string(String table, String key, String fallback) {
        return config().getString(table, key, fallback);
    }

    List<String> list(String table, String key, List<String> fallback) {
        return config().getStringList(table, key, fallback);
    }
}

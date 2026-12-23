// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

/**
 * What the test pack tests change in the shared Eris server directory, and how it is undone. A run
 * that is killed never reaches its {@code finally}, so each change is recorded on disk before it is
 * made, and {@link #restore} is called both at the end of a run and at the start of the next one.
 *
 * <p>Only what the record names is undone, and nothing a person put there is lost: without a record
 * {@link #restore} does nothing, a jar that was already there is never overwritten, and a file that
 * is no longer what the test left is moved aside under another name instead of being deleted or
 * replaced.
 */
public final class PackFixtureState {

    private static final String RECORD = ".testkit-state";
    private static final String ORIGINAL = "original.toml";
    private static final String WRITTEN = "written.toml";
    private static final String JARS = "jars";

    private PackFixtureState() {}

    /**
     * Starts a record: {@code eris.toml} as it is now, or that there is none. Call {@link #restore}
     * first; an earlier record is never overwritten.
     */
    public static void begin(Path serverDirectory) throws IOException {
        Path record = serverDirectory.resolve(RECORD);
        if (Files.exists(record)) {
            throw new IllegalStateException("Restore the earlier state first: " + serverDirectory);
        }
        // Built beside the record and renamed, so that a record is always complete.
        Path partial = serverDirectory.resolve(RECORD + ".part");
        delete(partial);
        Files.createDirectories(partial.resolve(JARS));
        Path toml = serverDirectory.resolve("eris.toml");
        if (Files.isRegularFile(toml)) {
            Files.copy(toml, partial.resolve(ORIGINAL));
        }
        Files.move(partial, record, StandardCopyOption.ATOMIC_MOVE);
    }

    /**
     * Copies a fixture plugin into {@code plugins/}.
     *
     * @throws IllegalStateException if a file of that name is already there
     */
    public static void placeJar(Path serverDirectory, Path source, String name) throws IOException {
        Path record = requireRecord(serverDirectory);
        Path target = Files.createDirectories(serverDirectory.resolve("plugins")).resolve(name);
        if (Files.exists(target)) {
            throw new IllegalStateException(
                    "Not placed by this run, so not overwritten; move it away: " + target);
        }
        Files.writeString(record.resolve(JARS).resolve(name), hash(source), StandardCharsets.UTF_8);
        Files.copy(source, target);
    }

    /** {@link ErisTomlFixture#grantNms} on the server, recorded. */
    public static void grantNms(Path serverDirectory, String... plugins) throws IOException {
        Path record = requireRecord(serverDirectory);
        Path toml = serverDirectory.resolve("eris.toml");
        Path stage = Files.createDirectories(record.resolve("stage"));
        if (Files.isRegularFile(toml)) {
            Files.copy(toml, stage.resolve("eris.toml"), StandardCopyOption.REPLACE_EXISTING);
        }
        ErisTomlFixture.grantNms(stage, plugins);
        // What will be written is on record before it is written.
        Files.move(
                stage.resolve("eris.toml"),
                record.resolve(WRITTEN),
                StandardCopyOption.ATOMIC_MOVE);
        put(record.resolve(WRITTEN), toml);
    }

    /** Undoes what the record names, if there is one. */
    public static void restore(Path serverDirectory) throws IOException {
        Path record = serverDirectory.resolve(RECORD);
        if (!Files.isDirectory(record)) {
            return;
        }
        List<Path> jars;
        try (Stream<Path> files = Files.list(record.resolve(JARS))) {
            jars = files.toList();
        }
        for (Path jar : jars) {
            Path target = serverDirectory.resolve("plugins").resolve(jar.getFileName().toString());
            if (!Files.isRegularFile(target)) {
                continue;
            }
            if (hash(target).equals(Files.readString(jar, StandardCharsets.UTF_8))) {
                Files.delete(target);
            } else {
                moveAside(target);
            }
        }
        // A run that never wrote eris.toml has nothing to take back.
        if (Files.exists(record.resolve(WRITTEN))) {
            restoreToml(serverDirectory.resolve("eris.toml"), record);
        }
        // Renamed first: a half-deleted record must not be read as "there was no eris.toml".
        Path done = serverDirectory.resolve(RECORD + ".done");
        delete(done);
        Files.move(record, done, StandardCopyOption.ATOMIC_MOVE);
        delete(done);
    }

    private static void restoreToml(Path toml, Path record) throws IOException {
        Path original = record.resolve(ORIGINAL);
        boolean present = Files.isRegularFile(toml);
        boolean existed = Files.isRegularFile(original);
        if (present == existed && (!present || Files.mismatch(toml, original) < 0)) {
            return;
        }
        if (present && Files.mismatch(toml, record.resolve(WRITTEN)) >= 0) {
            moveAside(toml);
        }
        if (existed) {
            put(original, toml);
        } else {
            Files.deleteIfExists(toml);
        }
    }

    private static Path requireRecord(Path serverDirectory) {
        Path record = serverDirectory.resolve(RECORD);
        if (!Files.isDirectory(record)) {
            throw new IllegalStateException("Call begin first: " + serverDirectory);
        }
        return record;
    }

    /** Replaces {@code target} with a copy of {@code source} in one step. */
    private static void put(Path source, Path target) throws IOException {
        Path partial = target.resolveSibling(target.getFileName() + ".part");
        Files.copy(source, partial, StandardCopyOption.REPLACE_EXISTING);
        Files.move(partial, target, StandardCopyOption.ATOMIC_MOVE);
    }

    private static void moveAside(Path file) throws IOException {
        String name = file.getFileName() + ".moved-aside";
        Path aside = file.resolveSibling(name);
        for (int n = 2; Files.exists(aside); n++) {
            aside = file.resolveSibling(name + "-" + n);
        }
        Files.move(file, aside);
        System.out.println("Changed since the test left it, kept as " + aside);
    }

    private static String hash(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(Files.readAllBytes(file)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void delete(Path directory) throws IOException {
        if (!Files.exists(directory)) {
            return;
        }
        try (Stream<Path> files = Files.walk(directory)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(file);
            }
        }
    }
}

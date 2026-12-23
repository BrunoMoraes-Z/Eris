// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * What the test pack tests change in the shared Eris server directory, and how it is undone. A run
 * that is killed never reaches its {@code finally}, so the state to return to is written to disk
 * before {@code eris.toml} is touched, and {@link #restore} is called both at the end of a run and
 * at the start of the next one.
 */
public final class PackFixtureState {

    /** The fixture plugins the pack tests copy into {@code plugins/}. Other jars are left alone. */
    public static final List<String> JARS = List.of("hello.jar", "login.jar", "nms-granted.jar");

    private static final String SAVED = "eris.toml.before-test";
    private static final String ABSENT = "eris.toml.absent-before-test";

    private PackFixtureState() {}

    /**
     * Records {@code eris.toml} of the server as it is now, or that it does not exist. Call {@link
     * #restore} first: a record left by an earlier run is never overwritten.
     */
    public static void save(Path serverDirectory) throws IOException {
        Path saved = serverDirectory.resolve(SAVED);
        Path absent = serverDirectory.resolve(ABSENT);
        if (Files.exists(saved) || Files.exists(absent)) {
            throw new IllegalStateException("Restore the earlier state first: " + serverDirectory);
        }
        Path toml = serverDirectory.resolve("eris.toml");
        if (Files.isRegularFile(toml)) {
            // A copy cut short by a kill must never be mistaken for the saved file.
            Path partial = serverDirectory.resolve(SAVED + ".part");
            Files.copy(toml, partial, StandardCopyOption.REPLACE_EXISTING);
            Files.move(partial, saved, StandardCopyOption.ATOMIC_MOVE);
        } else {
            Files.createFile(absent);
        }
    }

    /** Removes the fixture jars and puts {@code eris.toml} back to the recorded state, if any. */
    public static void restore(Path serverDirectory) throws IOException {
        for (String jar : JARS) {
            Files.deleteIfExists(serverDirectory.resolve("plugins").resolve(jar));
        }
        Path toml = serverDirectory.resolve("eris.toml");
        Path saved = serverDirectory.resolve(SAVED);
        Path absent = serverDirectory.resolve(ABSENT);
        if (Files.exists(saved)) {
            Files.move(saved, toml, StandardCopyOption.REPLACE_EXISTING);
        } else if (Files.exists(absent)) {
            Files.deleteIfExists(toml);
            Files.delete(absent);
        }
    }
}

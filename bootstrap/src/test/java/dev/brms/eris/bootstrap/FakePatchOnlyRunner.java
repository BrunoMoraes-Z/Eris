// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** In-memory {@link PatchOnlyRunner}: writes a scripted patched jar, or fails, and records runs. */
final class FakePatchOnlyRunner implements PatchOnlyRunner {

    /** What one run saw before it did anything. */
    record Run(Path launcher, Path workDir, List<String> cacheFiles, List<byte[]> cacheContents) {}

    private final byte[] tiny;
    private final String failure;
    private final List<Run> runs = new ArrayList<>();

    /** A runner that produces a patched jar holding {@code tiny}. */
    FakePatchOnlyRunner(byte[] tiny) {
        this(tiny, null);
    }

    private FakePatchOnlyRunner(byte[] tiny, String failure) {
        this.tiny = tiny;
        this.failure = failure;
    }

    static FakePatchOnlyRunner failing(String message) {
        return new FakePatchOnlyRunner(new byte[0], message);
    }

    List<Run> runs() {
        return List.copyOf(runs);
    }

    @Override
    public void run(Path launcherJar, Path workDir, Path log) throws IOException {
        List<String> names = new ArrayList<>();
        List<byte[]> contents = new ArrayList<>();
        Path cache = workDir.resolve("cache");
        if (Files.isDirectory(cache)) {
            try (Stream<Path> files = Files.list(cache)) {
                for (Path file : (Iterable<Path>) files::iterator) {
                    names.add(file.getFileName().toString());
                    contents.add(Files.readAllBytes(file));
                }
            }
        }
        runs.add(new Run(launcherJar, workDir, names, contents));
        Files.writeString(log, "fake paperclip log\n");
        if (failure != null) {
            throw new IOException(failure);
        }
        Path jar = workDir.resolve("versions").resolve(TestJars.PATCHED_JAR_PATH);
        Files.createDirectories(jar.getParent());
        TestJars.zip(jar, Map.of(TestJars.PATCHED_ENTRY, tiny));
    }
}

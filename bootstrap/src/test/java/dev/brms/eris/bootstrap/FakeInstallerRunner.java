// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.ErisException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** {@link InstallerRunner} that produces the expected tree without running anything. */
final class FakeInstallerRunner implements InstallerRunner {

    static final String ARGS_FILE = "libraries/net/neoforged/neoforge/21.1.268/unix_args.txt";

    private final List<Boolean> runs = new ArrayList<>();
    private boolean fail;

    void failNextRun() {
        fail = true;
    }

    /** One entry per run: the value of the {@code offline} flag. */
    List<Boolean> runs() {
        return List.copyOf(runs);
    }

    @Override
    public void run(
            Path installerJar, Path serverDirectory, boolean offline, Consumer<String> output) {
        runs.add(offline);
        output.accept("fake installer running");
        if (fail) {
            fail = false;
            throw new ErisException.InstallerFailed("fake installer failed", null);
        }
        try {
            write(serverDirectory, ARGS_FILE, "-p libraries/x.jar");
            write(serverDirectory, "libraries/x.jar", "x");
            write(serverDirectory, "libraries/sub/y.jar", "y");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void write(Path root, String relative, String content) throws IOException {
        Path file = root.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }
}

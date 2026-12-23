// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PackFixtureStateTest {

    /** A run that was killed: it saved, granted and copied its jars, and never cleaned up. */
    private static void killedRun(Path server) throws IOException {
        PackFixtureState.save(server);
        ErisTomlFixture.grantNms(server, "NmsGranted");
        Path plugins = Files.createDirectories(server.resolve("plugins"));
        for (String jar : PackFixtureState.JARS) {
            Files.writeString(plugins.resolve(jar), "jar");
        }
    }

    @Test
    void theNextRunUndoesAKilledRun(@TempDir Path server) throws IOException {
        Path toml = server.resolve("eris.toml");
        Files.writeString(toml, "# mine\r\n[plugins]\r\nnms-plugins = []\r\n");
        byte[] before = Files.readAllBytes(toml);
        Path foreign = Files.createDirectories(server.resolve("plugins")).resolve("mine.jar");
        Files.writeString(foreign, "jar");
        killedRun(server);
        assertThat(toml).content().contains("NmsGranted");

        PackFixtureState.restore(server);
        PackFixtureState.restore(server);

        assertThat(Files.readAllBytes(toml)).isEqualTo(before);
        try (var jars = Files.list(server.resolve("plugins"))) {
            assertThat(jars).containsExactly(foreign);
        }
        try (var files = Files.list(server)) {
            assertThat(files).containsExactlyInAnyOrder(toml, server.resolve("plugins"));
        }
    }

    @Test
    void aFileThatDidNotExistIsRemovedAgain(@TempDir Path server) throws IOException {
        killedRun(server);

        PackFixtureState.restore(server);

        assertThat(server.resolve("eris.toml")).doesNotExist();
    }

    @Test
    void anEarlierRecordIsNeverOverwritten(@TempDir Path server) throws IOException {
        killedRun(server);

        assertThatThrownBy(() -> PackFixtureState.save(server))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void restoringAServerThatNoTestTouchedChangesNothing(@TempDir Path server) throws IOException {
        Files.writeString(server.resolve("eris.toml"), "[spark]\n");

        PackFixtureState.restore(server);

        assertThat(server.resolve("eris.toml")).content().isEqualTo("[spark]\n");
    }
}

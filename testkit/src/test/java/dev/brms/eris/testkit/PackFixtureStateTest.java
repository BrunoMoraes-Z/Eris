// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PackFixtureStateTest {

    private static final String MINE = "# mine\r\n[plugins]\r\nnms-plugins = []\r\n";

    @TempDir Path temp;

    private Path server;
    private Path toml;
    private Path fixture;

    @BeforeEach
    void directories() throws IOException {
        server = Files.createDirectories(temp.resolve("server"));
        toml = server.resolve("eris.toml");
        fixture = Files.writeString(temp.resolve("fixture.jar"), "fixture");
    }

    /** A run that was killed: it recorded, placed and granted, and never cleaned up. */
    private void killedRun() throws IOException {
        PackFixtureState.begin(server);
        PackFixtureState.placeJar(server, fixture, "hello.jar");
        PackFixtureState.grantNms(server, "NmsGranted");
    }

    private Path userJar(String name) throws IOException {
        Path plugins = Files.createDirectories(server.resolve("plugins"));
        return Files.writeString(plugins.resolve(name), "mine");
    }

    @Test
    void theNextRunUndoesAKilledRun() throws IOException {
        Files.writeString(toml, MINE);
        Path other = userJar("mine.jar");
        killedRun();
        assertThat(toml).content().contains("NmsGranted");

        PackFixtureState.restore(server);
        PackFixtureState.restore(server);

        assertThat(toml).content().isEqualTo(MINE);
        try (var jars = Files.list(server.resolve("plugins"))) {
            assertThat(jars).containsExactly(other);
        }
        try (var files = Files.list(server)) {
            assertThat(files).containsExactlyInAnyOrder(toml, server.resolve("plugins"));
        }
    }

    @Test
    void aFileThatDidNotExistIsRemovedAgain() throws IOException {
        killedRun();

        PackFixtureState.restore(server);

        assertThat(toml).doesNotExist();
    }

    @Test
    void withoutARecordNothingIsTouched() throws IOException {
        Files.writeString(toml, MINE);
        Path hello = userJar("hello.jar");
        Path login = userJar("login.jar");
        Path granted = userJar("nms-granted.jar");

        PackFixtureState.restore(server);

        assertThat(toml).content().isEqualTo(MINE);
        assertThat(hello).content().isEqualTo("mine");
        assertThat(login).exists();
        assertThat(granted).exists();
    }

    @Test
    void aJarThatWasAlreadyThereIsNeitherOverwrittenNorRemoved() throws IOException {
        Path hello = userJar("hello.jar");
        PackFixtureState.begin(server);

        assertThatThrownBy(() -> PackFixtureState.placeJar(server, fixture, "hello.jar"))
                .isInstanceOf(IllegalStateException.class);
        PackFixtureState.restore(server);

        assertThat(hello).content().isEqualTo("mine");
    }

    @Test
    void aJarReplacedAfterAKilledRunIsKept() throws IOException {
        killedRun();
        Path hello = userJar("hello.jar");

        PackFixtureState.restore(server);

        assertThat(hello).doesNotExist();
        assertThat(hello.resolveSibling("hello.jar.moved-aside")).content().isEqualTo("mine");
    }

    @Test
    void anEditAfterAKilledRunIsMovedAside() throws IOException {
        Files.writeString(toml, MINE);
        killedRun();
        Files.writeString(toml, "# edited later\n");
        Files.writeString(server.resolve("eris.toml.moved-aside"), "an older one");

        PackFixtureState.restore(server);

        assertThat(toml).content().isEqualTo(MINE);
        assertThat(server.resolve("eris.toml.moved-aside")).content().isEqualTo("an older one");
        assertThat(server.resolve("eris.toml.moved-aside-2"))
                .content()
                .isEqualTo("# edited later\n");
    }

    @Test
    void aFileWrittenAfterAKilledRunThatHadNoneIsMovedAside() throws IOException {
        killedRun();
        Files.writeString(toml, "# written later\n");

        PackFixtureState.restore(server);

        assertThat(toml).doesNotExist();
        assertThat(server.resolve("eris.toml.moved-aside"))
                .content()
                .isEqualTo("# written later\n");
    }

    @Test
    void aRunThatNeverWroteTheFileLeavesItAlone() throws IOException {
        PackFixtureState.begin(server);
        PackFixtureState.placeJar(server, fixture, "hello.jar");
        Files.writeString(toml, "# written later\n");

        PackFixtureState.restore(server);

        assertThat(toml).content().isEqualTo("# written later\n");
        assertThat(server.resolve("plugins/hello.jar")).doesNotExist();
    }

    @Test
    void anEarlierRecordIsNeverOverwritten() throws IOException {
        killedRun();

        assertThatThrownBy(() -> PackFixtureState.begin(server))
                .isInstanceOf(IllegalStateException.class);
    }
}

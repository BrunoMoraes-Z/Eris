// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@link ErisTomlFixture} on a file that Eris has already written from its template. */
class ErisTomlFixtureTest {

    @TempDir Path server;

    @Test
    void aKeyTheTableAlreadyHasIsReplacedNotRepeated() throws Exception {
        Path file = server.resolve("eris.toml");
        Files.writeString(
                file,
                """
                [plugins]
                # nms-plugins = ["Example"]
                nms-plugins = []
                nms-auto = true
                [other]
                nms-plugins = []
                """);

        ErisTomlFixture.grantNms(server, "NmsGranted");

        assertThat(Files.readString(file))
                .isEqualTo(
                        """
                        [plugins]
                        nms-plugins = ['NmsGranted']
                        # nms-plugins = ["Example"]
                        nms-auto = true
                        [other]
                        nms-plugins = []
                        """);
    }
}

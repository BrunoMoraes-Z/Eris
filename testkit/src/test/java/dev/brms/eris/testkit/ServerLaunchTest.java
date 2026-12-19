// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerLaunchTest {

    @TempDir Path dir;

    private ServerLaunch launch(LaunchMode mode) {
        return new ServerLaunch(
                dir, mode, Path.of("java"), Path.of("eris.jar"), List.of("-Xmx1G"), List.of(), "x");
    }

    @Test
    void erisModesRunTheDistributionJar() {
        assertThat(launch(LaunchMode.ERIS).command())
                .containsExactly("java", "-Xmx1G", "-jar", "eris.jar", "nogui");
        assertThat(launch(LaunchMode.ERIS_NO_PLATFORM).command())
                .containsExactly(
                        "java", "-Xmx1G", "-jar", "eris.jar", "--eris-no-platform", "nogui");
    }

    @Test
    void theOfficialModeUsesTheInstallersArgumentFiles() throws Exception {
        Files.createDirectories(dir.resolve("libraries/net/neoforged/neoforge/21.1.268"));
        List<String> command = launch(LaunchMode.OFFICIAL).command();
        assertThat(command.subList(0, 3)).containsExactly("java", "-Xmx1G", "@user_jvm_args.txt");
        assertThat(command.get(3))
                .startsWith("@libraries/net/neoforged/neoforge/21.1.268/")
                .endsWith("_args.txt");
        assertThat(command.get(4)).isEqualTo("nogui");
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The one start-up line about mods that ask through NeoForge's {@code PermissionAPI} (ADR-014,
 * Amendment D.8): logged once when a permission plugin is installed and NeoForge's default
 * permission handler is active, and not with another handler or without a permission plugin (Eris
 * only). A server without any plugin starts no plugin layer, so the line's code never runs there.
 */
class LuckPermsNoticeTest {

    private static final String NOTICE = "mods that ask through NeoForge's PermissionAPI";

    private static List<String> boot(FixtureScript.Builder script, String name) throws Exception {
        DifferentialRun.Observed eris =
                DifferentialRun.run(script.stop().build(), DifferentialRun.Target.ERIS);
        assertThat(eris.observations())
                .allMatch(o -> o.status() == DifferentialRun.Status.OBSERVED);
        assertThat(eris.exitCode()).isZero();
        return notices("diff-" + name + "-eris");
    }

    private static List<String> notices(String server) throws IOException {
        return LuckPermsDifferentialTest.lines(server, NOTICE);
    }

    @Test
    void aPermissionPluginWithTheDefaultHandlerIsToldOnce() throws Exception {
        List<String> lines =
                boot(
                        LuckPermsDifferentialTest.base("luckperms-notice")
                                .awaitConsole("enabled", "Successfully enabled\\."),
                        "luckperms-notice");

        assertThat(lines).hasSize(1);
        assertThat(lines.get(0)).contains("eris:bridge");
        LuckPermsDifferentialTest.assertQuietLog("diff-luckperms-notice-eris");
    }

    @Test
    void theBridgeHandlerNeedsNoNotice() throws Exception {
        List<String> lines =
                boot(
                        LuckPermsDifferentialTest.base("luckperms-notice-bridge")
                                .file(
                                        "config/neoforge-server.toml",
                                        "permissionHandler = \"eris:bridge\"\n")
                                .awaitConsole("enabled", "Successfully enabled\\."),
                        "luckperms-notice-bridge");

        assertThat(lines).isEmpty();
        // The handler really was selected, so the line's absence means something.
        assertThat(
                        LuckPermsDifferentialTest.lines(
                                "diff-luckperms-notice-bridge-eris", "eris:bridge"))
                .isNotEmpty();
    }

    @Test
    void anOrdinaryPluginCausesNoNotice() throws Exception {
        List<String> lines =
                boot(
                        FixtureScript.named("luckperms-notice-none")
                                .plugin(TestEnvironment.helloPlugin())
                                .awaitConsole("enabled", "hello: enabled"),
                        "luckperms-notice-none");

        assertThat(lines).isEmpty();
    }
}

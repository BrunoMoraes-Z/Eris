// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.Boots.Boot;
import dev.brms.eris.testkit.Boots.Command;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * The F4 acceptance test (ARCHITECTURE 16): the F3 stress mod set plus the hello fixture plugin on
 * Eris. The server boots, the plugin answers on the console, {@code stop} exits 0, and compared
 * with the same mod set on Eris without plugins the log has no new WARN/ERROR and no extra line
 * except the plugin's own, which are listed here explicitly.
 */
class PluginAcceptanceTest {

    /** The only lines a plugin boot may add to the log of the same server without plugins. */
    static final List<Pattern> PLUGIN_LINES =
            List.of(
                    // The plugin's own console message (onEnable) and its scheduled task.
                    Pattern.compile("INFO \\[[^\\]]+\\] hello: enabled"),
                    Pattern.compile("INFO \\[[^\\]]+\\] hello: scheduled task ran"),
                    Pattern.compile("INFO \\[[^\\]]+\\] hello: disabled"),
                    // The platform's summary of the plugin lifecycle.
                    Pattern.compile("INFO \\[eris/\\] Eris enabled 1 of 1 plugin\\(s\\)"),
                    // The Paper binding's own start-up and shutdown lines.
                    Pattern.compile(
                            "INFO \\[eris/\\] This server is running Eris version .* \\(Implementing"
                                    + " API version [^)]+\\)"),
                    Pattern.compile("INFO \\[eris/\\] Disabling Hello \\(server shutdown\\)"),
                    // The plugin logger's own lines (Paper prints the same two).
                    Pattern.compile(
                            "INFO \\[eris/\\] \\[Hello\\] "
                                    + "(Enabling Hello v1\\.0\\.0|Loading server plugin Hello v1\\.0\\.0)"),
                    // The reply to the commands this test sends (only the first line of a reply
                    // is removed from the log by the harness).
                    Pattern.compile("INFO \\[[^\\]]+\\] Plugins \\(1\\):"),
                    Pattern.compile("INFO \\[[^\\]]+\\] Hello 1\\.0\\.0 \\[ENABLED\\].*"));

    @Test
    void stressModsPlusHelloPluginBootLikeTheSameServerWithoutPlugins() throws Exception {
        // Both servers are warmed up without plugins so the world is the same; the plugin jar is
        // copied in afterwards.
        Path plain = Boots.prepared("accept-plain", LaunchMode.ERIS, true);
        Path withPlugin = Boots.prepared("accept-plugin", LaunchMode.ERIS, true);
        Path plugins = Files.createDirectories(withPlugin.resolve("plugins"));
        Files.copy(TestEnvironment.helloPlugin(), plugins.resolve("hello.jar"));

        Boot baseline =
                Boots.boot(plain, LaunchMode.ERIS, "plain", MixinAuditTest.VERIFY, List.of());
        Boot boot =
                Boots.boot(
                        withPlugin,
                        LaunchMode.ERIS,
                        "plugin",
                        MixinAuditTest.VERIFY,
                        List.of(
                                new Command("hello", line -> line.contains("Hello, ")),
                                new Command(
                                        "eris plugins",
                                        line -> line.contains("Hello 1.0.0 [ENABLED]"))));

        assertThat(baseline.exitCode()).as("exit code without plugins").isZero();
        assertThat(boot.exitCode()).as("exit code with the plugin").isZero();
        // No grant, no facade: nothing of the CraftBukkit facade is extracted (ADR-012, ADR-013).
        assertThat(withPlugin.resolve(".eris").resolve("runtime").resolve("craftbukkit"))
                .as("facade extraction directory without a grant")
                .doesNotExist();
        assertThat(boot.answers().get(0)).as("console hello").contains("Hello, ");
        assertThat(boot.answers().get(1)).as("eris plugins").contains("Hello 1.0.0 [ENABLED]");

        ParityComparison comparison =
                ParityComparison.compare(baseline.entries(), boot.entries(), false);
        assertThat(comparison.newProblems()).as("new WARN/ERROR with the plugin").isEmpty();
        assertThat(comparison.missing()).as("lines the plugin run lost").isEmpty();
        assertThat(comparison.extra())
                .as("extra lines must all be the plugin's own")
                .allSatisfy(line ->
                        assertThat(PLUGIN_LINES.stream().anyMatch(p -> p.matcher(line).matches()))
                                .as(line)
                                .isTrue());
        // The lifecycle lines really are there: the plugin was enabled and disabled in this run.
        assertThat(comparison.extra())
                .anyMatch(line -> line.endsWith("hello: enabled"))
                .anyMatch(line -> line.endsWith("hello: disabled"))
                .anyMatch(line -> line.contains("Eris enabled 1 of 1 plugin(s)"));
    }
}

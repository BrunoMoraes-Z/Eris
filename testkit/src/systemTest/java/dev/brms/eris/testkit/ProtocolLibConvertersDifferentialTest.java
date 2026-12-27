// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ProtocolLib 5.3.0's particle, sound, effect and trade converters, which look up CraftBukkit
 * classes by name, against Paper build 133 (fixture {@code plibprobe}, mode {@code converters}).
 * The values they produce must be the same on both servers, on the server thread and off it. The
 * named differences are asserted one by one.
 */
class ProtocolLibConvertersDifferentialTest {

    private static final String ADVANCEMENT = "converter advancement ";
    private static final String TRADES_BACK = "converter trades-specific ";
    private static final String LEGACY_DATA = "converter legacy-data ";

    private static List<String> lines(String server) throws IOException {
        return PlibSupport.logLines(server).stream()
                .filter(line ->
                        line.contains("plibprobe: converter ")
                                || line.contains("plibprobe: adventure "))
                .map(line -> line.substring(line.indexOf("plibprobe: ") + "plibprobe: ".length()))
                .toList();
    }

    private static List<String> comparable(List<String> lines) {
        return lines.stream()
                .filter(line -> !line.startsWith(ADVANCEMENT))
                .filter(line -> !line.startsWith(TRADES_BACK))
                .filter(line -> !line.startsWith(LEGACY_DATA))
                .filter(line -> !line.startsWith("adventure "))
                .toList();
    }

    private static String only(List<String> lines, String prefix) {
        List<String> found = lines.stream().filter(line -> line.startsWith(prefix)).toList();
        assertThat(found).as(prefix).hasSize(1);
        return found.get(0).substring(prefix.length());
    }

    @Test
    void convertersMatchPaper() throws Exception {
        FixtureScript script =
                PlibSupport.script(
                                "plib-converters",
                                true,
                                List.of("PlibProbe"),
                                TestEnvironment.plibProbePlugin(),
                                TestEnvironment.placeholderApiPlugin())
                        .file("plugins/PlibProbe/config.yml", "mode: converters\n")
                        // No update check, eCloud or metrics: the run must not use the network.
                        .file(
                                "plugins/PlaceholderAPI/config.yml",
                                "check_updates: false\ncloud_enabled: false\n")
                        .file("plugins/bStats/config.yml", "enabled: false\n")
                        .awaitConsole("probe enabled", "plibprobe: enabled mode=converters")
                        .stop()
                        .build();
        Result result = DifferentialRun.both(script);
        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();

        List<String> paper = lines("diff-plib-converters-paper");
        List<String> eris = lines("diff-plib-converters-eris");
        System.out.println("Paper:\n" + String.join("\n", paper));
        System.out.println("Eris:\n" + String.join("\n", eris));

        assertThat(comparable(eris)).containsExactlyElementsOf(comparable(paper));
        assertThat(comparable(paper))
                .as("the converters really answered")
                .hasSizeGreaterThan(30)
                .noneMatch(line -> line.contains(" ! "));

        // Neither server converts an advancement: ProtocolLib wants a constructor Paper no longer
        // has, and Eris has no Server#getAdvancement.
        assertThat(only(paper, ADVANCEMENT)).startsWith("! NoSuchMethodException");
        assertThat(only(eris, ADVANCEMENT)).startsWith("! UnsupportedOperationException");
        // Eris has no pre-1.13 data tables.
        assertThat(only(paper, LEGACY_DATA)).isEqualTo("= 0");
        assertThat(only(eris, LEGACY_DATA)).startsWith("! UnsupportedOperationException");
        // Reading offers back needs MerchantOffer#asBukkit, which CraftBukkit adds to the game.
        assertThat(only(paper, TRADES_BACK)).startsWith("= [");
        assertThat(only(eris, TRADES_BACK)).startsWith("! ");
        // PlaceholderAPI holds no grant, so its Adventure sees no CraftBukkit class and uses the
        // Bukkit API instead.
        assertThat(only(paper, "adventure CraftRegistry ")).isEqualTo("found=true");
        assertThat(only(eris, "adventure CraftRegistry ")).isEqualTo("found=false");
        assertThat(only(paper, "adventure boss.CraftBossBar ")).isEqualTo("found=true");
        assertThat(only(eris, "adventure boss.CraftBossBar ")).isEqualTo("found=false");
        assertThat(only(paper, "adventure MinecraftComponentSerializer "))
                .isEqualTo("supported=true");
        assertThat(only(eris, "adventure MinecraftComponentSerializer "))
                .isEqualTo("supported=false");
        assertThat(only(eris, "adventure CraftBukkitAccess$Book_1_20_5 "))
                .isEqualTo(only(paper, "adventure CraftBukkitAccess$Book_1_20_5 "));
    }
}

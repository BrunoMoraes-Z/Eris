// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Observation;
import dev.brms.eris.testkit.DifferentialRun.Observed;
import dev.brms.eris.testkit.DifferentialRun.Result;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * ADR-019 Amendment A with EssentialsX 2.21.0 (black box): a trade sign stores its owner in the
 * sign's persistent data. The owner and another player click it after a restart and hear what they
 * hear on Paper.
 */
class EssentialsSignDifferentialTest {

    private static final String SIGN = "800 100 804";

    @Test
    void aTradeSignKeepsItsOwnerAfterARestartAsOnPaper() throws Exception {
        String data = "data get block " + SIGN + " PublicBukkitValues";
        String text = "data get block " + SIGN + " front_text.messages";
        String answer = ".*has the following block data: .*|Found no elements matching .*";
        FixtureScript script =
                FixtureScript.named("essentials-sign")
                        .plugin(TestEnvironment.essentialsPlugin())
                        .plugin(TestEnvironment.blockDataPlugin())
                        // EssentialsX enables no sign by default.
                        .file(
                                "plugins/Essentials/config.yml",
                                "enabledSigns:\n  - trade\nstarting-balance: 100\nupdate-check: false\n")
                        .file("ops.json", "[" + op("Signer") + "," + op("Stranger") + "]")
                        .awaitConsole("essentials enabled", ".*Using .* permissions\\..*")
                        .awaitConsole("fixture enabled", ".*blockdata: enabled.*")
                        .console("forceload add 798 798 815 809", "force loaded")
                        .consoleUntil("execute if loaded " + SIGN, "Test passed.*", "Test failed")
                        .console("fill 798 99 798 815 99 809 minecraft:stone", "[Ff]illed .*")
                        .console("setblock " + SIGN + " minecraft:oak_sign", "Changed the block.*")
                        .joinAndWalk("Signer", Duration.ofMinutes(2), "blockdata: visit done")
                        .console(data, answer)
                        .console(text, answer)
                        .restart()
                        .consoleUntil("execute if loaded " + SIGN, "Test passed.*", "Test failed")
                        .console(data, answer)
                        .console(text, answer)
                        // The owner clicks, then another player: EssentialsX 2.21.0 writes the
                        // owner into the plugin data when the sign is used, not when it is made.
                        .joinAndWalk("Signer", Duration.ofMinutes(2), "blockdata: visit done")
                        .console(data, answer)
                        .joinAndWalk("Stranger", Duration.ofMinutes(2), "blockdata: visit done")
                        .console(data, answer)
                        .restart()
                        .consoleUntil("execute if loaded " + SIGN, "Test passed.*", "Test failed")
                        .console(data, answer)
                        .joinAndWalk("Stranger", Duration.ofMinutes(2), "blockdata: visit done")
                        .joinAndWalk("Signer", Duration.ofMinutes(2), "blockdata: visit done")
                        .console(data, answer)
                        .stop()
                        .build();

        Result result = DifferentialRun.both(script);
        System.out.println(result.markdown());

        assertThat(result.failures()).isEmpty();
        assertThat(comparable(result.eris()))
                .containsExactlyElementsOf(comparable(result.reference()));
        // An accepted sign has a dark blue first line; the owner is in the plugin data, and is
        // there again after the restart that follows its first write.
        List<String> seen =
                result.eris().observations().stream().map(Observation::description).toList();
        assertThat(seen)
                .anyMatch(line -> line.startsWith("command " + text) && line.contains("dark_blue"));
        int lastRestart = seen.lastIndexOf("restart: exit 0");
        assertThat(seen.subList(0, lastRestart))
                .anyMatch(line ->
                        line.startsWith("command " + data)
                                && line.contains("essentials:sign-owner"));
        assertThat(seen.get(lastRestart + 2))
                .startsWith("command " + data)
                .contains("essentials:sign-owner");
        // Three boots, so what EssentialsX logs once per boot appears three times.
        assertThat(QuietLog.ofErisRun(script.name(), KnownLogs.essentials(3)))
                .as("Eris log")
                .isEmpty();
    }

    /**
     * Without the time of day in EssentialsX's join text, which depends on how long a boot took.
     */
    private static List<String> comparable(Observed observed) {
        return BlockEntityDataDifferentialTest.sorted(observed).stream()
                .map(line -> line.replaceAll("World time: \\d+:\\d+ [AP]M", "World time: <time>"))
                .toList();
    }

    private static UUID uuid(String player) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + player).getBytes(StandardCharsets.UTF_8));
    }

    private static String op(String player) {
        return "{\"uuid\":\""
                + uuid(player)
                + "\",\"name\":\""
                + player
                + "\",\"level\":4,\"bypassesPlayerLimit\":false}";
    }
}

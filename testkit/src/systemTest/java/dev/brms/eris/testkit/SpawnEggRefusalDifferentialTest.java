// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import org.junit.jupiter.api.Test;

/**
 * WorldGuard {@code deny-spawn cow}: a player using a cow spawn egg keeps it, on Paper and on Eris;
 * a pig egg, not denied, is used up.
 */
class SpawnEggRefusalDifferentialTest {

    private static final String BOT = "EggUser";

    private static FixtureScript script() {
        return FixtureScript.named("spawn-egg-refused")
                .plugin(TestEnvironment.worldEditPlugin())
                .plugin(TestEnvironment.worldGuardPlugin())
                .file("plugins/WorldEdit/config.yml", WorldEditDifferentialTest.OPT_IN)
                .file("ops.json", "[" + op() + "]")
                .awaitConsole("worldguard enabled", ".*Enabling WorldGuard.*")
                .awaitConsole("region data", ".*\\[WorldGuard\\] Loading region data\\.\\.\\.")
                .console("forceload add 96 96 111 111", ".*force loaded")
                .console("fill 96 100 96 111 100 111 minecraft:stone", "[Ff]illed .*")
                .console(
                        "rg flag -w world __global__ deny-spawn cow",
                        ".*Region flag deny-spawn set on.*")
                .client("egg", SpawnEggRefusalDifferentialTest::useEggs)
                .stop()
                .build();
    }

    private static List<String> useEggs(int port) throws Exception {
        try (MinimalClient client = join(port)) {
            List<String> seen = new ArrayList<>();
            client.sendChatCommand("tp @s 100.5 101 100.5");
            seen.addAll(use(client, "cow", 100, 102));
            seen.addAll(use(client, "pig", 102, 102));
            return seen.stream().filter(line -> line.startsWith("egg: ")).toList();
        }
    }

    /** Uses an egg of {@code mob} on the top of a platform block and reports what is left. */
    private static List<String> use(MinimalClient client, String mob, int x, int z)
            throws Exception {
        client.sendChatCommand(
                "item replace entity @s weapon.mainhand with minecraft:" + mob + "_spawn_egg 2");
        client.sendChatCommand("tellraw @s \"wg: use " + x + " 100 " + z + " 1\"");
        client.play(
                List.of("wg: use"), Duration.ofSeconds(30), SpawnEggRefusalDifferentialTest::cue);
        String left = "execute if entity @s[nbt={SelectedItem:{count:%d}}] run ";
        for (int count = 1; count <= 2; count++) {
            client.sendChatCommand(
                    String.format(left, count)
                            + "tellraw @s \"egg: "
                            + mob
                            + " eggs left "
                            + count
                            + "\"");
        }
        for (String[] test : new String[][] {{"if", "a "}, {"unless", "no "}}) {
            client.sendChatCommand(
                    "execute "
                            + test[0]
                            + " entity @e[type=minecraft:"
                            + mob
                            + "] run tellraw @s \"egg: "
                            + test[1]
                            + mob
                            + "\"");
        }
        client.sendChatCommand("tellraw @s \"egg: " + mob + " done\"");
        List<String> chat =
                client.play(
                        List.of("egg: " + mob + " done"),
                        Duration.ofSeconds(30),
                        SpawnEggRefusalDifferentialTest::cue);
        return chat;
    }

    private static MinimalClient.Walk cue(String text) {
        Matcher use = FixtureScript.USE_CUE.matcher(text);
        return use.matches()
                ? MinimalClient.Walk.use(
                        Integer.parseInt(use.group(1)),
                        Integer.parseInt(use.group(2)),
                        Integer.parseInt(use.group(3)),
                        Integer.parseInt(use.group(4)))
                : null;
    }

    private static MinimalClient join(int port) throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 20; attempt++) {
            MinimalClient client = null;
            try {
                client = MinimalClient.connect("127.0.0.1", port, Duration.ofSeconds(20));
                MinimalClient.JoinResult result = client.join("127.0.0.1", port, BOT);
                if (!result.joined()) {
                    throw new IllegalStateException("refused: " + result.disconnectReason());
                }
                return client;
            } catch (Exception e) {
                if (client != null) {
                    client.close();
                }
                last = e;
                Thread.sleep(250);
            }
        }
        throw last;
    }

    @Test
    void aDeniedSpawnEggIsKeptAsOnPaper() throws Exception {
        Result result = DifferentialRun.both(script());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        // The two servers name the world differently in the forceload answer.
        assertThat(result.differences()).allMatch(line -> line.contains("forceload"));
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            List<String> rows =
                    side.observations().stream().map(DifferentialRun.Observation::text).toList();
            assertThat(rows)
                    .as("%s", side.target())
                    .anyMatch(row -> row.endsWith("cow eggs left 2"))
                    .anyMatch(row -> row.endsWith("no cow"))
                    .anyMatch(row -> row.endsWith("pig eggs left 1"))
                    .anyMatch(row -> row.endsWith("a pig"));
        }
    }

    private static String op() {
        UUID uuid =
                UUID.nameUUIDFromBytes(("OfflinePlayer:" + BOT).getBytes(StandardCharsets.UTF_8));
        return "{\"uuid\":\""
                + uuid
                + "\",\"name\":\""
                + BOT
                + "\",\"level\":4,\"bypassesPlayerLimit\":false}";
    }
}

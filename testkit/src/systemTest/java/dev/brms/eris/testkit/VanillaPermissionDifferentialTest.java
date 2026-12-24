// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * ADR-014 Amendment F: with a plugin installed, the vanilla commands follow the same permission
 * defaults on Paper build 133 and on Eris. A non-operator and operators of level 1 to 4 join; for
 * each, the vanilla labels of the command tree the client receives and, for every {@code
 * minecraft.command.*} name, the declared default and {@code hasPermission} are compared.
 */
class VanillaPermissionDifferentialTest {

    /** The bot of each operator level; index 0 is not an operator. */
    private static final List<String> BOTS =
            List.of("ErisBot", "ErisOp1", "ErisOp2", "ErisOp3", "ErisOp4");

    /** The root labels of the dedicated server's commands, aliases included. */
    private static final Set<String> VANILLA =
            Set.of(
                    ("advancement attribute ban ban-ip banlist bossbar clear clone damage data"
                                    + " datapack debug defaultgamemode deop difficulty effect"
                                    + " enchant execute experience fill fillbiome forceload"
                                    + " function gamemode gamerule give help item jfr kick kill"
                                    + " list locate loot me msg op pardon pardon-ip particle perf"
                                    + " place playsound random recipe reload return ride save-all"
                                    + " save-off save-on say schedule scoreboard seed setblock"
                                    + " setidletimeout setworldspawn spawnpoint spectate"
                                    + " spreadplayers stop stopsound summon tag team teammsg"
                                    + " teleport tell tellraw tick time title tm tp transfer"
                                    + " trigger w weather whitelist worldborder xp")
                            .split(" "));

    private static final Set<String> EVERYBODY =
            Set.of("help", "me", "msg", "tell", "w", "teammsg", "tm", "trigger");

    /** The operator that is denied {@code minecraft.command.gamemode} by a plugin. */
    private static final String DENIED = "ErisOp4: denied /gamemode creative -> ";

    private static String opsJson() {
        List<String> entries = new ArrayList<>();
        for (int level = 1; level < BOTS.size(); level++) {
            String name = BOTS.get(level);
            UUID id =
                    UUID.nameUUIDFromBytes(
                            ("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
            entries.add(
                    "{\"uuid\":\""
                            + id
                            + "\",\"name\":\""
                            + name
                            + "\",\"level\":"
                            + level
                            + ",\"bypassesPlayerLimit\":false}");
        }
        return "[" + String.join(",", entries) + "]\n";
    }

    private static List<String> drive(int port) throws Exception {
        List<String> seen = new ArrayList<>();
        for (String name : BOTS) {
            try (PermissionBot bot = PermissionBot.join(port, name)) {
                SortedSet<String> roots = new TreeSet<>(bot.roots());
                roots.retainAll(VANILLA);
                seen.add(name + ": tree " + roots);
                for (String line : bot.type("permdrive report")) {
                    seen.add(name + ": " + line);
                }
            }
        }
        // An explicit denial against an operator (F.7), and the same against a command that has
        // no level requirement.
        try (PermissionBot bot = PermissionBot.join(port, "ErisOp4")) {
            bot.type("permdrive deny minecraft.command.gamemode");
            seen.add(DENIED + bot.answer("gamemode creative"));
            bot.type("permdrive deny minecraft.command.list");
            seen.add("ErisOp4: denied /list -> " + bot.answer("list"));
        }
        try (PermissionBot bot = PermissionBot.join(port, "ErisBot")) {
            seen.add("ErisBot: /list -> " + bot.answer("list"));
            bot.type("permdrive grant minecraft.command.list");
            seen.add("ErisBot: granted /list -> " + bot.answer("list"));
        }
        return seen;
    }

    @Test
    void vanillaCommandsFollowTheSameDefaults() throws Exception {
        FixtureScript script =
                FixtureScript.named("vanilla-permissions")
                        .plugin(TestEnvironment.permdrivePlugin())
                        .file("ops.json", opsJson())
                        .client("perms", VanillaPermissionDifferentialTest::drive)
                        .stop()
                        .build();
        Result result = DifferentialRun.both(script);
        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        List<String> paper = texts(result.reference());
        List<String> eris = texts(result.eris());
        // Operators below level 4 are seeded, so Eris says once what the rule gives them.
        java.nio.file.Path log =
                java.nio.file.Path.of(
                        System.getProperty("eris.test.work"),
                        "servers",
                        "diff-vanilla-permissions-eris",
                        "logs",
                        "latest.log");
        assertThat(java.nio.file.Files.readAllLines(log))
                .filteredOn(line ->
                        line.contains("Plugins are present: vanilla commands follow Paper's"))
                .hasSize(1);

        // The known difference: on Paper the level is enough, on Eris the denial binds (F.7).
        String deniedOnPaper = only(paper, DENIED);
        String deniedOnEris = only(eris, DENIED);
        assertThat(deniedOnPaper).contains("commands.gamemode.success");
        assertThat(deniedOnEris).contains("command.unknown.command");
        eris.set(eris.indexOf(deniedOnEris), deniedOnPaper);
        assertThat(eris).containsExactlyElementsOf(paper);

        // Equal runs would also pass if nothing had been reported.
        for (List<String> rows : List.of(paper, texts(result.eris()))) {
            assertThat(rows)
                    .filteredOn(row -> row.contains("ErisBot: permdrive: minecraft/command"))
                    .hasSize(79);
            assertThat(only(rows, "ErisBot: tree "))
                    .isEqualTo("perms: ErisBot: tree " + new TreeSet<>(EVERYBODY));
            for (String operator : BOTS.subList(1, BOTS.size())) {
                assertThat(only(rows, operator + ": tree "))
                        .contains(" stop,")
                        .contains(" random,")
                        .contains(" tp,");
            }
            assertThat(only(rows, "ErisBot: /list -> ")).contains("command.unknown.command");
            assertThat(only(rows, "ErisBot: granted /list -> ")).contains("commands.list.players");
            assertThat(only(rows, "ErisOp4: denied /list -> ")).contains("command.unknown.command");
        }
    }

    /** ADR-014 F.8: a real plugin's {@code /list} takes the label from vanilla on both. */
    @Test
    void essentialsListShadowsTheVanillaOneOnBoth() throws Exception {
        FixtureScript script =
                FixtureScript.named("vanilla-permissions-essentials")
                        .plugin(TestEnvironment.essentialsPlugin())
                        .plugin(TestEnvironment.permdrivePlugin())
                        .client(
                                "list",
                                port -> {
                                    try (PermissionBot bot = PermissionBot.join(port, "ErisBot")) {
                                        return List.of("/list -> " + bot.answer("list"));
                                    }
                                })
                        .stop()
                        .build();
        Result result = DifferentialRun.both(script);
        System.out.println(result.markdown());
        result.requireMatch();
        assertThat(texts(result.eris()))
                .anyMatch(row -> row.contains("/list -> You do not have access"));
    }

    private static List<String> texts(DifferentialRun.Observed side) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                .collect(Collectors.toCollection(ArrayList::new));
    }

    private static String only(List<String> rows, String marker) {
        List<String> found = rows.stream().filter(row -> row.contains(marker)).toList();
        assertThat(found).as(marker).hasSize(1);
        return found.get(0);
    }
}

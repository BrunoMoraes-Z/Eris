// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Acceptance of LuckPerms 5.5.96 (Bukkit loader jar, roadmap F5 target list), used as a black box
 * with its default configuration (H2 storage, no messaging service): the real plugin enables on
 * Paper build 133 and on Eris, the player {@code ErisBot} joins, and the {@code lpdrive} fixture
 * runs {@code /lp} commands from the console while it probes {@code Player#hasPermission} and
 * {@code isPermissionSet}: a user node, a group chain with inheritance, a denial, a wildcard and
 * {@code /lp sync}. Eris is started with no configuration at all: the compatibility database
 * (ADR-036) puts LuckPerms on the facade-only tier, which is what lets its permissible injection
 * find {@code CraftHumanEntity#perm}.
 *
 * <p>LuckPerms downloads its own libraries (H2, HikariCP, caffeine, commodore and more, about 15
 * MB) on its first start from Maven Central. The first run of this test fetches them on the Paper
 * server and keeps them in {@code local/cache/luckperms-libs-5.5.96}; every later server of this
 * test is seeded from there, so the Eris run and later runs need no network.
 */
class LuckPermsDifferentialTest {

    static final String BOT = "ErisBot";

    /** The labels the fixture prints, in order; each is one compared console line. */
    static final List<String> STEPS =
            List.of(
                    "initial",
                    "user set x.y",
                    "user unset x.y",
                    "create staff",
                    "staff perk",
                    "create admin",
                    "admin inherits staff",
                    "admin perk",
                    "user joins admin",
                    "admin drops staff",
                    "admin takes staff again",
                    "user denies staff.perk",
                    "user unset staff.perk",
                    "user wildcard",
                    "user sets x.y again",
                    "sync",
                    "user leaves admin");

    private static Path libsCache() {
        return Path.of(System.getProperty("eris.test.work"))
                .getParent()
                .resolve("cache")
                .resolve("luckperms-libs-5.5.96");
    }

    static FixtureScript.Builder base(String name) {
        return FixtureScript.named(name)
                .plugin(TestEnvironment.luckPermsPlugin())
                .plugin(TestEnvironment.lpDrivePlugin())
                .prepare((target, directory) -> seedLibraries(directory));
    }

    /** LuckPerms without the drive fixture, whose scenarios change the bot's permissions. */
    private static FixtureScript.Builder luckPermsOnly(String name) {
        return FixtureScript.named(name)
                .plugin(TestEnvironment.luckPermsPlugin())
                .prepare((target, directory) -> seedLibraries(directory));
    }

    static final FixtureScript SCENARIO = scenario();

    private static FixtureScript scenario() {
        FixtureScript.Builder script =
                base("luckperms-scenario")
                        .awaitConsole("luckperms enabled", "Successfully enabled\\.")
                        .awaitConsole("drive enabled", "lpdrive: enabled")
                        .joinAndStay(
                                "ErisBot",
                                Duration.ofMinutes(4),
                                "lpdrive: welcome",
                                "lpdrive: scenario done");
        for (String step : STEPS) {
            script.awaitConsole(step, "lpdrive: " + java.util.regex.Pattern.quote(step) + ":.*");
        }
        return script.awaitConsole("h2 storage", "lpdrive: h2 file .*")
                .awaitConsole("scenario done", "lpdrive: scenario done")
                .stop()
                .build();
    }

    @Test
    void luckPermsDoesTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(SCENARIO);
        System.out.println(result.markdown());
        keepLibraries("diff-luckperms-scenario-paper");

        result.requireMatch();
        // Every probe must have reached the value the step expects, on both servers: a shared
        // timeout would compare equal.
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            assertThat(side.observations())
                    .as(side.target() + " probes")
                    .filteredOn(o -> o.description().contains("lpdrive: "))
                    .filteredOn(o -> o.description().contains("TIMEOUT"))
                    .isEmpty();
        }
        // The H2 file exists and holds data on both.
        assertThat(result.eris().observations())
                .anyMatch(o ->
                        o.description().contains("lpdrive: h2 file exists=true nonEmpty=true"));
        assertThat(errorLines("diff-luckperms-scenario-paper")).isEmpty();
        assertQuietLog("diff-luckperms-scenario-eris");
    }

    /**
     * ADR-014, both directions on a real permission plugin (Eris only: Paper has no mod side). The
     * player is not an operator, so vanilla {@code /gamemode} refuses it. LuckPerms grants the
     * mod-owned node {@code command.gamemode}: the game's command check asks the permission bridge,
     * which asks LuckPerms, and the command runs. LuckPerms then revokes it while the player stays
     * online: the next typed command must be refused again, so the bridge does not keep a stale
     * answer. Both changes are made by {@code /lp} while the player is connected, with no rejoin.
     */
    static final List<String> BRIDGE_STEPS =
            List.of(
                    "bridge initial: gamemode=SURVIVAL ok",
                    "bridge grant: command.gamemode=true ok",
                    "bridge granted: gamemode=CREATIVE ok",
                    "bridge reset: gamemode=SURVIVAL ok",
                    "bridge revoke: command.gamemode=false ok",
                    "bridge revoked: gamemode=SURVIVAL ok");

    @Test
    void aNodeLuckPermsGrantsAndRevokesReachesTheGamesCommandCheck() throws Exception {
        FixtureScript.Builder script =
                base("luckperms-bridge")
                        .file("plugins/LpDrive/mode.txt", "bridge")
                        .awaitConsole("luckperms enabled", "Successfully enabled\\.")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(3),
                                "lpdrive: welcome",
                                "lpdrive: scenario done");
        for (String step : BRIDGE_STEPS) {
            script.awaitConsole(step, "lpdrive: " + java.util.regex.Pattern.quote(step));
        }
        DifferentialRun.Observed eris =
                DifferentialRun.run(script.stop().build(), DifferentialRun.Target.ERIS);
        keepLibraries("diff-luckperms-bridge-eris");

        assertThat(eris.exitCode()).isZero();
        assertThat(eris.observations())
                .extracting(DifferentialRun.Observation::text)
                .containsSubsequence(
                        BRIDGE_STEPS.stream().map(step -> "console: lpdrive: " + step).toList());
        assertQuietLog("diff-luckperms-bridge-eris");
    }

    /** One cell of the vanilla command matrix: what to tell LuckPerms, then what to type. */
    private static final List<List<String>> VANILLA_CELLS =
            List.of(
                    List.of(),
                    List.of(
                            "permission set minecraft.command.list true",
                            "permission set minecraft.command.random true",
                            "permission set minecraft.command.teleport true"),
                    List.of(
                            "permission set minecraft.command.list false",
                            "permission set minecraft.command.random false",
                            "permission set minecraft.command.teleport false"),
                    List.of(
                            "permission unset minecraft.command.list",
                            "permission unset minecraft.command.random",
                            "permission unset minecraft.command.teleport",
                            "permission set minecraft.command true"));

    private static final List<String> VANILLA_CELL_NAMES =
            List.of("unset", "granted", "denied", "parent");

    private static final List<String> VANILLA_LINES =
            List.of("list", "random value 5..6", "tp ErisBot");

    private static List<String> vanillaCommands(int port) throws Exception {
        List<String> seen = new java.util.ArrayList<>();
        try (PermissionBot player = PermissionBot.join(port, "ErisBot");
                PermissionBot operator = PermissionBot.join(port, "ErisOp")) {
            for (int cell = 0; cell < VANILLA_CELLS.size(); cell++) {
                for (String user : List.of("ErisBot", "ErisOp")) {
                    for (String change : VANILLA_CELLS.get(cell)) {
                        operator.type("permdrive console lp user " + user + " " + change);
                    }
                }
                Thread.sleep(2000);
                // Drop what the changes and the other player's commands left behind.
                player.type("permdrive");
                operator.type("permdrive");
                for (String line : VANILLA_LINES) {
                    seen.add(
                            VANILLA_CELL_NAMES.get(cell)
                                    + " ErisBot /"
                                    + line
                                    + " -> "
                                    + plain(player.type(line)));
                    seen.add(
                            VANILLA_CELL_NAMES.get(cell)
                                    + " ErisOp /"
                                    + line
                                    + " -> "
                                    + plain(operator.type(line)));
                }
            }
        }
        return seen;
    }

    /** Whether the command ran or was refused, read from the translation keys of the answer. */
    private static String plain(List<String> chat) {
        String all = String.join("", chat);
        // First: a refusal echoes the typed line.
        if (all.contains("command.unknown.")) {
            return "refused";
        }
        if (all.contains("commands.list.players")
                || all.contains("commands.random.sample")
                || all.contains("commands.teleport.success")) {
            return "ran";
        }
        return "other " + chat;
    }

    /**
     * ADR-014 Amendment F with the real LuckPerms: {@code /list} (no level), {@code /random} (none)
     * and {@code /tp} (level 2) for a non-operator and an operator, with nothing set, granted,
     * denied, and granted through the parent {@code minecraft.command}. The one known difference
     * (F.7) is an explicit denial against an operator of a command with a level.
     */
    @Test
    void vanillaCommandsUnderLuckPermsAreTheSameOnPaperAndOnEris() throws Exception {
        java.util.UUID op =
                java.util.UUID.nameUUIDFromBytes(
                        "OfflinePlayer:ErisOp".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        FixtureScript script =
                luckPermsOnly("luckperms-vanilla")
                        .plugin(TestEnvironment.permdrivePlugin())
                        .file(
                                "ops.json",
                                "[{\"uuid\":\""
                                        + op
                                        + "\",\"name\":\"ErisOp\",\"level\":4,"
                                        + "\"bypassesPlayerLimit\":false}]\n")
                        .awaitConsole("luckperms enabled", "Successfully enabled\\.")
                        .client("vanilla", LuckPermsDifferentialTest::vanillaCommands)
                        .stop()
                        .build();
        Result result = DifferentialRun.both(script);
        System.out.println(result.markdown());
        keepLibraries("diff-luckperms-vanilla-paper");

        assertThat(result.failures()).isEmpty();
        List<String> paper =
                new java.util.ArrayList<>(
                        result.reference().observations().stream()
                                .map(DifferentialRun.Observation::text)
                                .toList());
        List<String> eris =
                new java.util.ArrayList<>(
                        result.eris().observations().stream()
                                .map(DifferentialRun.Observation::text)
                                .toList());
        String row = "vanilla: denied ErisOp /tp ErisBot -> ";
        assertThat(paper).contains(row + "ran");
        assertThat(eris).contains(row + "refused");
        eris.set(eris.indexOf(row + "refused"), row + "ran");
        assertThat(eris).containsExactlyElementsOf(paper);
        assertThat(paper)
                .contains(
                        "vanilla: unset ErisBot /list -> refused",
                        "vanilla: unset ErisOp /list -> ran",
                        "vanilla: granted ErisBot /list -> ran",
                        "vanilla: granted ErisBot /tp ErisBot -> ran",
                        "vanilla: denied ErisOp /list -> refused",
                        "vanilla: parent ErisBot /list -> ran")
                .noneMatch(line -> line.contains(" -> other "));
    }

    /** ADR-041 with the real plugin: {@code /lp} completes its arguments as on Paper. */
    @Test
    void lpCompletesItsArgumentsOnPaperAndOnEris() throws Exception {
        java.util.UUID op =
                java.util.UUID.nameUUIDFromBytes(
                        "OfflinePlayer:ErisOp".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        FixtureScript script =
                luckPermsOnly("luckperms-complete")
                        .file(
                                "ops.json",
                                "[{\"uuid\":\""
                                        + op
                                        + "\",\"name\":\"ErisOp\",\"level\":4,"
                                        + "\"bypassesPlayerLimit\":false}]\n")
                        .awaitConsole("luckperms enabled", "Successfully enabled\\.")
                        .client(
                                "complete",
                                port -> {
                                    try (PermissionBot bot = PermissionBot.join(port, "ErisOp")) {
                                        List<String> seen = new java.util.ArrayList<>();
                                        for (String line :
                                                List.of(
                                                        "/lp ",
                                                        "/lp us",
                                                        "/lp user ErisOp ",
                                                        "/lp user ErisOp permission ")) {
                                            seen.add("'" + line + "' -> " + bot.complete(line));
                                        }
                                        return seen;
                                    }
                                })
                        .stop()
                        .build();
        Result result = DifferentialRun.both(script);
        System.out.println(result.markdown());
        keepLibraries("diff-luckperms-complete-paper");

        result.requireMatch();
        assertThat(result.eris().observations())
                .extracting(DifferentialRun.Observation::text)
                .anyMatch(row -> row.startsWith("complete: '/lp ' -> [") && row.contains("user"));
    }

    /** The report phases of the {@code defaults} scenario, in order. */
    private static final List<String> PHASES =
            List.of(
                    "non-op join",
                    "non-op runtime changes",
                    "op by command",
                    "deop by command",
                    "op by api",
                    "deop by api");

    /**
     * ADR-014 Amendment D.7: a non-operator and an operator over nodes declared true, false, op and
     * not op, true, false and undeclared children, permissions added in {@code onEnable} and after
     * LuckPerms injected, {@code setDefault}, {@code removePermission}, the permission
     * subscriptions, and operator changes by command and by API. Every value LuckPerms' permissible
     * gives must be the same on Paper and on Eris.
     */
    @Test
    void pluginDefaultsAreTheSameOnPaperAndOnEris() throws Exception {
        FixtureScript.Builder script =
                base("luckperms-defaults")
                        .file("plugins/LpDrive/mode.txt", "defaults")
                        .awaitConsole("luckperms enabled", "Successfully enabled\\.")
                        .joinAndStay(
                                "ErisBot",
                                Duration.ofMinutes(4),
                                "lpdrive: welcome",
                                "lpdrive: scenario done");
        for (String phase : PHASES) {
            script.awaitConsole(phase, "lpdrive: " + phase + ": reported ok");
        }
        script.awaitConsole("values", "lpdrive: .* lpd\\.[a-z.]+ has=.*")
                .awaitConsole("scenario done", "lpdrive: scenario done");
        Result result = DifferentialRun.both(script.stop().build());
        System.out.println(result.markdown());
        keepLibraries("diff-luckperms-defaults-paper");
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            String root =
                    "diff-luckperms-defaults-" + (side == result.reference() ? "paper" : "eris");
            for (String line : lines(root, "lpdrive: ")) {
                System.out.println("DEFAULTS " + side.target() + " " + line);
            }
        }

        assertThat(lines("diff-luckperms-defaults-eris", "lpdrive: "))
                .as("every value on Eris equals Paper")
                .containsExactlyElementsOf(lines("diff-luckperms-defaults-paper", "lpdrive: "));
        result.requireMatch();
        assertQuietLog("diff-luckperms-defaults-eris");
    }

    /** The mod nodes of the {@code mods} scenario, each really registered on the test server. */
    private static final List<String> MOD_NODES =
            List.of(
                    "neoforge.use_entity_selectors",
                    "command.kick",
                    "command.ban",
                    "command.stop",
                    "command.weather",
                    "command.whitelist");

    /** The steps of the {@code mods} scenario with what each must print. */
    private static final List<String> MOD_STEPS =
            List.of(
                    "mod registers: lpd.false=false",
                    "silent plugin, mod grants, non-op: neoforge.use_entity_selectors=true command.kick=true"
                            + " lpd.false=true",
                    "op: lpd.op=true",
                    "silent plugin, mod denies, op: neoforge.use_entity_selectors=false command.kick=false"
                            + " lpd.op=false",
                    "deop: lpd.false=true",
                    "explicit grant beats a mod denial: neoforge.use_entity_selectors=true command.kick=true"
                            + " lpd.false=true",
                    "explicit denial beats a mod grant: command.stop=false command.ban=false"
                            + " lpd.true=false",
                    "gate grant: command.gamemode=true",
                    "gate runs: gamemode=CREATIVE",
                    "wildcard grant beats a mod denial: command.weather=true command.whitelist=true"
                            + " lpd.wild=true");

    /**
     * ADR-014 Amendment D, Eris only: a mod provider against the real LuckPerms on a mod node, a
     * command node and a plugin node. An explicit LuckPerms grant or denial, a wildcard included,
     * beats the mod; where LuckPerms says nothing the mod decides, for a non-operator and for an
     * operator.
     */
    @Test
    void theRealLuckPermsGovernsAgainstAModProviderWhereItHasAnOpinion() throws Exception {
        FixtureScript.Builder script =
                base("luckperms-mods")
                        .file("plugins/LpDrive/mode.txt", "mods")
                        .awaitConsole("luckperms enabled", "Successfully enabled\\.")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(3),
                                "lpdrive: welcome",
                                "lpdrive: scenario done");
        for (String step : MOD_STEPS) {
            String label = step.substring(0, step.indexOf(':'));
            script.awaitConsole(label, "lpdrive: " + java.util.regex.Pattern.quote(label) + ":.*");
        }
        for (String node : MOD_NODES) {
            script.awaitConsole(
                    "registered " + node,
                    "lpdrive: mod node " + node.replace(".", "\\.") + " registered=true");
        }
        script.awaitConsole("scenario done", "lpdrive: scenario done");
        DifferentialRun.Observed eris =
                DifferentialRun.run(script.stop().build(), DifferentialRun.Target.ERIS);
        keepLibraries("diff-luckperms-mods-eris");

        assertThat(eris.exitCode()).isZero();
        assertThat(eris.observations())
                .filteredOn(o -> o.description().contains(" registered="))
                .hasSize(MOD_NODES.size())
                .allMatch(o -> o.status() == DifferentialRun.Status.OBSERVED);
        assertThat(eris.observations())
                .extracting(DifferentialRun.Observation::text)
                .containsSubsequence(
                        MOD_STEPS.stream()
                                .map(step -> "console: lpdrive: " + step + " ok")
                                .toList());
        assertQuietLog("diff-luckperms-mods-eris");
    }

    /**
     * ADR-036 Amendment C.6: a server whose only tier is facade-only downloads no mappings file and
     * arms no negotiation guard. The output must be quiet ({@link QuietLog}).
     */
    static void assertQuietLog(String server) throws IOException {
        Path root = Path.of(System.getProperty("eris.test.work"), "servers", server);
        assertThat(root.resolve(".eris/mappings")).doesNotExist();
        assertThat(lines(server, "has been in the CONFIGURATION phase")).isEmpty();
        assertThat(QuietLog.problems(QuietLog.output(root)))
                .as(server + " ERROR, UnsupportedOperationException and stack trace lines")
                .isEmpty();
    }

    /** The log lines containing {@code marker}, from the marker on. */
    static List<String> lines(String server, String marker) throws IOException {
        return logOf(server).stream()
                .filter(line -> line.contains(marker))
                .map(line -> line.substring(line.indexOf(marker)))
                .toList();
    }

    private static List<String> logOf(String server) throws IOException {
        return QuietLog.output(Path.of(System.getProperty("eris.test.work"), "servers", server));
    }

    /** The ERROR lines of one server's log (the file the run left behind). */
    static List<String> errorLines(String server) throws IOException {
        return logOf(server).stream()
                .filter(line -> line.contains("/ERROR]") || line.contains(" ERROR]"))
                .toList();
    }

    /** Copies the cached libraries into the server's LuckPerms folder, when there are any. */
    static void seedLibraries(Path serverDirectory) {
        Path cache = libsCache();
        if (!Files.isDirectory(cache)) {
            return;
        }
        copyTree(cache, serverDirectory.resolve("plugins/LuckPerms/libs"));
    }

    /** Keeps the libraries a server downloaded, once. */
    static void keepLibraries(String server) throws IOException {
        Path cache = libsCache();
        Path downloaded =
                Path.of(System.getProperty("eris.test.work"), "servers", server)
                        .resolve("plugins/LuckPerms/libs");
        if (!Files.isDirectory(cache) && Files.isDirectory(downloaded)) {
            copyTree(downloaded, cache);
        }
    }

    private static void copyTree(Path from, Path to) {
        try (Stream<Path> files = Files.walk(from)) {
            for (Path source : (Iterable<Path>) files::iterator) {
                Path target = to.resolve(from.relativize(source).toString());
                if (Files.isDirectory(source)) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(source, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

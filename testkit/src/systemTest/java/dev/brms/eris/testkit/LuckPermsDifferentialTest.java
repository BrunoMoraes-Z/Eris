// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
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
        for (String server :
                List.of("diff-luckperms-scenario-paper", "diff-luckperms-scenario-eris")) {
            assertThat(errorLines(server)).as(server + " ERROR lines").isEmpty();
        }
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
        assertThat(errorLines("diff-luckperms-bridge-eris")).isEmpty();
    }

    /** The ERROR lines of one server's log (the file the run left behind). */
    static List<String> errorLines(String server) throws IOException {
        Path root = Path.of(System.getProperty("eris.test.work"), "servers", server);
        Path log =
                Files.isRegularFile(root.resolve("test-logs/differential.log"))
                        ? root.resolve("test-logs/differential.log")
                        : root.resolve("logs/latest.log");
        return Files.readAllLines(log, StandardCharsets.UTF_8).stream()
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

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Observation;
import dev.brms.eris.testkit.DifferentialRun.Observed;
import dev.brms.eris.testkit.DifferentialRun.Result;
import dev.brms.eris.testkit.DifferentialRun.Target;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/**
 * ADR-026 acceptance: the same fixture plugins on the pinned Paper reference and on Eris, with a
 * Maven repository on 127.0.0.1, so no network is needed on either server.
 *
 * <ul>
 *   <li>{@code libraries:} of {@code plugin.yml} is hard-wired to Maven Central on Paper, so both
 *       servers get the fixture library pre-seeded under repository id {@code central} (the
 *       local-repository marker), Paper in {@code libraries/}, Eris in {@code
 *       .eris/plugin-libraries/};
 *   <li>a {@code paper-plugin.yml} {@code loader:} names its own repository, so it downloads from
 *       the local server on both, and a second plugin whose library has a wrong checksum fails on
 *       both while the first one carries on.
 * </ul>
 *
 * Eris-only runs cover what has no Paper counterpart: the mirror setting, the download path and the
 * request timeout.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PluginLibrariesDifferentialTest {

    private static final String LIB = "dev/brms/eris/test/fixture-lib/1.0/";
    private static final String DEP = "dev/brms/eris/test/fixture-lib-dep/1.0/";

    private LocalRepositoryServer repository;

    @BeforeAll
    void startRepository() throws IOException {
        repository = new LocalRepositoryServer(TestEnvironment.fixtureRepository());
    }

    @AfterAll
    void stopRepository() {
        repository.close();
    }

    /** What Paper and Eris print about the plugin's own view of its libraries must match. */
    private static final String LIBRARY_VIEW =
            "(?<=LibUser enable: )describe=fixture-lib 1\\.0 \\+ fixture-lib-dep 1\\.0 .*"
                    + "allResources=\\[plugin, library\\]";

    /**
     * Paper keeps plugin libraries in {@code libraries/}, Eris in {@code .eris/plugin-libraries}.
     */
    private static Path localRepository(Target target, Path server) {
        return target == Target.PAPER
                ? server.resolve("libraries")
                : server.resolve(".eris").resolve("plugin-libraries");
    }

    /** Copies the fixture library into a local repository directory as Central's artifacts. */
    private static void seedAsCentral(Path localRepository, String... directories)
            throws IOException {
        for (String directory : directories) {
            Path target = Files.createDirectories(localRepository.resolve(directory));
            StringBuilder markers =
                    new StringBuilder(
                            "#NOTE: This is a Maven Resolver internal implementation file, its"
                                    + " format can be changed without prior notice.\n");
            try (var files = Files.list(TestEnvironment.fixtureRepository().resolve(directory))) {
                for (Path file : files.toList()) {
                    String name = file.getFileName().toString();
                    if (name.endsWith(".jar") || name.endsWith(".pom")) {
                        Files.copy(file, target.resolve(name));
                        markers.append(name).append(">central=\n");
                    }
                }
            }
            Files.writeString(target.resolve("_remote.repositories"), markers.toString());
        }
    }

    private FixtureScript librariesScript() {
        return FixtureScript.named("pluginlibraries")
                .plugin(TestEnvironment.libUserPlugin())
                .prepare((target, directory) ->
                        seedAsCentral(localRepository(target, directory), LIB, DEP))
                .awaitConsole("count", "Loading 1 libraries\\.\\.\\. please wait")
                // The console messages are normalised: a path is "<path>", so the jar names are
                // compared through the plugin's own report below.
                .awaitConsole("loaded", "Loaded library <path>")
                .awaitConsole("onLoad", "LibUser load: library class visible")
                .awaitConsole("view", LIBRARY_VIEW)
                .stop()
                .build();
    }

    @Test
    void pluginYmlLibrariesBehaveTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(librariesScript());
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(result.reference().exitCode()).as("Paper exit code").isZero();
        assertThat(result.eris().exitCode()).as("Eris exit code").isZero();
    }

    private static final String DRIVER = "dev/brms/eris/test/fixture-driver/1.0/";

    @Test
    void jdbcDriversAreTheSameForAPluginOnPaperAndOnEris() throws Exception {
        FixtureScript script =
                FixtureScript.named("plugindrivers")
                        .plugin(TestEnvironment.driverLibPlugin())
                        .prepare((target, directory) ->
                                seedAsCentral(localRepository(target, directory), DRIVER))
                        // onLoad: the server's drivers must already be registered. MySQL is found
                        // and fails to connect to port 1; "No suitable driver" would be the bug.
                        .awaitConsole(
                                "onLoad",
                                "(?<=DriverLib load: )mysql=CommunicationsException: Communications link failure")
                        // A library's driver is only there after Class.forName, as on Paper.
                        .awaitConsole(
                                "view",
                                "(?<=DriverLib enable: )mysql=.* sqlite=answered 42 fixtureBeforeForName=No suitable driver found for jdbc:fixture:x fixtureAfterForName=fixture driver reached")
                        .stop()
                        .build();

        Result result = DifferentialRun.both(script);
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(result.reference().exitCode()).as("Paper exit code").isZero();
        assertThat(result.eris().exitCode()).as("Eris exit code").isZero();
    }

    private FixtureScript loaderScript() {
        return FixtureScript.named("pluginloader")
                .plugin(TestEnvironment.loaderUserPlugin())
                .plugin(TestEnvironment.loaderFailPlugin())
                .file("fixture-repo-url.txt", repository.url() + "\n")
                .awaitConsole("onLoad", "LoaderUser load: library class visible")
                .awaitConsole(
                        "view",
                        "(?<=LoaderUser enable: )describe=fixture-lib 1\\.0 \\+ fixture-lib-dep 1\\.0 .*"
                                + "allResources=\\[plugin, library\\] loaderFailPlugin=false"
                                + " bundled=bundled 1\\.0@bundled\\.jar")
                .awaitConsole("failure", "Error resolving libraries")
                .stop()
                .build();
    }

    @Test
    void paperPluginLoadersBehaveTheSameAndAFailingOneDoesNotStopTheOthers() throws Exception {
        Result result = DifferentialRun.both(loaderScript());
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(result.reference().exitCode()).as("Paper exit code").isZero();
        assertThat(result.eris().exitCode()).as("Eris exit code").isZero();
    }

    @Test
    void theMirrorDownloadsIntoErisOwnDirectoryAndNeverTouchesLibraries() throws Exception {
        FixtureScript script =
                FixtureScript.named("pluginlibrariesmirror")
                        .plugin(TestEnvironment.libUserPlugin())
                        .prepare((target, directory) ->
                                Files.writeString(
                                        Files.createDirectories(
                                                        directory.resolve("config").resolve("eris"))
                                                .resolve("libraries.toml"),
                                        "mirror = \"" + repository.url() + "\"\n"))
                        .awaitConsole("count", "Loading 1 libraries\\.\\.\\. please wait")
                        // The normaliser turns "p://..." (a Windows drive pattern) into "<path>",
                        // so the
                        // URL is not matched; the file itself is checked below, in the cache and in
                        // the repository's request log.
                        .awaitConsole("download", "Downloading htt")
                        .awaitConsole("view", LIBRARY_VIEW)
                        .stop()
                        .build();

        Observed eris = DifferentialRun.run(script, Target.ERIS);

        assertThat(eris.observations())
                .allSatisfy(o -> assertThat(o.status()).isEqualTo(DifferentialRun.Status.OBSERVED));
        assertThat(eris.exitCode()).isZero();
        Path server =
                TestEnvironment.workRoot()
                        .resolve("servers")
                        .resolve("diff-pluginlibrariesmirror-eris");
        Path cache = server.resolve(".eris").resolve("plugin-libraries");
        assertThat(cache.resolve(LIB + "fixture-lib-1.0.jar")).isRegularFile();
        assertThat(cache.resolve(DEP + "fixture-lib-dep-1.0.jar")).isRegularFile();
        // NeoForge's directory is untouched, and so is the lock that walks it.
        assertThat(server.resolve("libraries").resolve("dev")).doesNotExist();
        assertThat(repository.requests())
                .anyMatch(path -> path.endsWith("fixture-lib-1.0.jar.sha1"));
    }

    @Test
    void aStalledRepositoryFailsOnlyThePluginWithinTheRequestTimeoutAndBootContinues()
            throws Exception {
        try (LocalRepositoryServer stalled =
                new LocalRepositoryServer(TestEnvironment.fixtureRepository())) {
            stalled.delay(120_000);
            FixtureScript script =
                    FixtureScript.named("pluginlibrariesstall")
                            .plugin(TestEnvironment.libUserPlugin())
                            .plugin(TestEnvironment.helloPlugin())
                            .prepare((target, directory) ->
                                    Files.writeString(
                                            Files.createDirectories(
                                                            directory
                                                                    .resolve("config")
                                                                    .resolve("eris"))
                                                    .resolve("libraries.toml"),
                                            "mirror = \""
                                                    + stalled.url()
                                                    + "\"\nrequest-timeout-seconds = 3\n"))
                            .awaitConsole("failure", "Error resolving libraries")
                            .awaitConsole("other plugin", "hello: enabled")
                            .stop()
                            .build();

            long started = System.nanoTime();
            Observed eris = DifferentialRun.run(script, Target.ERIS);
            long seconds = (System.nanoTime() - started) / 1_000_000_000L;

            List<Observation> seen = eris.observations();
            assertThat(seen)
                    .allSatisfy(
                            o -> assertThat(o.status()).isEqualTo(DifferentialRun.Status.OBSERVED));
            assertThat(eris.exitCode()).isZero();
            // Two boots with a 3 s timeout are far below the 120 s the server would have waited.
            assertThat(seconds).isLessThan(600);
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.Boots.Boot;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-026 track C: what the library support costs a server that does not use it, and how the boot
 * behaves when a repository is slow. Eris only; the repository is on 127.0.0.1.
 *
 * <ul>
 *   <li>A plugin that declares no libraries must not load the resolver, the drivers or the HTTP
 *       client, must not create {@code .eris/plugin-libraries}, and must not make the layer's slf4j
 *       print its "no provider" notice;
 *   <li>a plugin that does declare libraries pays for them and nobody else does;
 *   <li>a download slower than the server's {@code max-tick-time} does not trip the watchdog,
 *       because plugins load before the watchdog thread starts.
 * </ul>
 */
class PluginLibrariesBootTest {

    private static final String LIB = "dev/brms/eris/test/fixture-lib/1.0/";
    private static final String DEP = "dev/brms/eris/test/fixture-lib-dep/1.0/";

    private static long loaded(Path classLog, String prefix) throws IOException {
        try (var lines = Files.lines(classLog)) {
            return lines.filter(line -> line.contains(" " + prefix)).count();
        }
    }

    private static long classCount(Path classLog) throws IOException {
        try (var lines = Files.lines(classLog)) {
            return lines.filter(line -> line.contains("source:")).count();
        }
    }

    private static long slf4jNotices(Boot boot) {
        return boot.lines().stream().filter(line -> line.contains("No SLF4J providers")).count();
    }

    private static void seedAsCentral(Path cache) throws IOException {
        for (String directory : List.of(LIB, DEP)) {
            Path target = Files.createDirectories(cache.resolve(directory));
            StringBuilder markers = new StringBuilder("#NOTE: resolver internal file\n");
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

    @Test
    void aPluginWithoutLibrariesLoadsNothingOfTheLibrarySupportAndStaysQuiet() throws Exception {
        Path plain = Boots.prepared("libboot-plain", LaunchMode.ERIS, false);
        Path hello = Boots.prepared("libboot-hello", LaunchMode.ERIS, false);
        Files.copy(
                TestEnvironment.helloPlugin(),
                Files.createDirectories(hello.resolve("plugins")).resolve("hello.jar"));
        Path helloLog = hello.resolve("classes.log");
        Path plainLog = plain.resolve("classes.log");

        Boot withoutPlugins =
                Boots.boot(
                        plain,
                        LaunchMode.ERIS,
                        "libboot-plain",
                        List.of("-Xlog:class+load:file=" + plainLog),
                        List.of());
        Boot withHello =
                Boots.boot(
                        hello,
                        LaunchMode.ERIS,
                        "libboot-hello",
                        List.of("-Xlog:class+load:file=" + helloLog),
                        List.of());

        assertThat(withHello.exitCode()).isZero();
        for (String prefix :
                List.of(
                        "org.eclipse.aether.",
                        "org.apache.maven.repository.",
                        "org.apache.maven.model.",
                        "org.apache.http.",
                        "com.mysql.",
                        "com.google.protobuf.",
                        "org.sqlite.")) {
            assertThat(loaded(helloLog, prefix)).as(prefix + " classes loaded").isZero();
        }
        assertThat(hello.resolve(".eris").resolve("plugin-libraries")).doesNotExist();
        assertThat(slf4jNotices(withHello)).as("slf4j notices").isZero();
        System.out.println(
                "BOOT-NUMBERS no plugin: "
                        + classCount(plainLog)
                        + " classes, "
                        + withoutPlugins.bootTime().toMillis()
                        + " ms; hello plugin without libraries: "
                        + classCount(helloLog)
                        + " classes, "
                        + withHello.bootTime().toMillis()
                        + " ms");
    }

    @Test
    void aPluginThatDeclaresLibrariesPaysForThemAndOnlyThen() throws Exception {
        Path server = Boots.prepared("libboot-libs", LaunchMode.ERIS, false);
        Files.copy(
                TestEnvironment.libUserPlugin(),
                Files.createDirectories(server.resolve("plugins")).resolve("libuser.jar"));
        seedAsCentral(server.resolve(".eris").resolve("plugin-libraries"));
        Path classLog = server.resolve("classes.log");

        Boot boot =
                Boots.boot(
                        server,
                        LaunchMode.ERIS,
                        "libboot-libs",
                        List.of("-Xlog:class+load:file=" + classLog),
                        List.of());

        assertThat(boot.exitCode()).isZero();
        assertThat(loaded(classLog, "org.eclipse.aether.")).as("resolver classes").isPositive();
        assertThat(loaded(classLog, "com.mysql.")).as("mysql classes").isZero();
        assertThat(loaded(classLog, "org.sqlite.")).as("sqlite classes").isZero();
        // The layer's slf4j has a no-op provider: no "no provider" notice, not even for the
        // resolver.
        assertThat(slf4jNotices(boot)).as("slf4j notices with libraries").isZero();
        // From the cache: no repository was asked, so no download line.
        assertThat(boot.lines()).noneMatch(line -> line.contains("Downloading "));
        System.out.println(
                "BOOT-NUMBERS plugin with libraries from the cache: "
                        + classCount(classLog)
                        + " classes, "
                        + boot.bootTime().toMillis()
                        + " ms, slf4j notices "
                        + slf4jNotices(boot));
    }

    @Test
    void aDownloadSlowerThanTheWatchdogLimitDoesNotTripTheWatchdog() throws Exception {
        try (LocalRepositoryServer slow =
                new LocalRepositoryServer(TestEnvironment.fixtureRepository())) {
            // max-tick-time is 60 s by default; the first pom takes 70 s to arrive.
            slow.delay(70_000, path -> path.endsWith("fixture-lib-1.0.pom"));
            FixtureScript script =
                    FixtureScript.named("libwatchdog")
                            .plugin(TestEnvironment.libUserPlugin())
                            .prepare((target, directory) ->
                                    Files.writeString(
                                            Files.createDirectories(
                                                            directory
                                                                    .resolve("config")
                                                                    .resolve("eris"))
                                                    .resolve("libraries.toml"),
                                            "mirror = \""
                                                    + slow.url()
                                                    + "\"\nrequest-timeout-seconds = 180\n"))
                            .awaitConsole("count", "Loading 1 libraries\\.\\.\\. please wait")
                            .awaitConsole("enabled", "LibUser enable: describe=fixture-lib 1\\.0")
                            .stop()
                            .build();

            long started = System.nanoTime();
            DifferentialRun.Observed eris =
                    DifferentialRun.run(script, DifferentialRun.Target.ERIS);
            Duration took = Duration.ofNanos(System.nanoTime() - started);

            assertThat(eris.observations())
                    .allSatisfy(
                            o -> assertThat(o.status()).isEqualTo(DifferentialRun.Status.OBSERVED));
            assertThat(eris.exitCode()).isZero();
            assertThat(slow.requests()).anyMatch(path -> path.endsWith("fixture-lib-1.0.pom"));
            System.out.println(
                    "BOOT-NUMBERS slow repository run (two boots): " + took.toSeconds() + " s");
        }
    }
}

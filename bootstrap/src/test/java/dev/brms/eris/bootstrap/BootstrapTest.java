// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bootstrap.core.Checksum;
import dev.brms.eris.bootstrap.core.ErisException;
import dev.brms.eris.bootstrap.core.LaunchRequest;
import dev.brms.eris.bootstrap.core.LockJson;
import dev.brms.eris.bootstrap.core.PinnedComponent;
import dev.brms.eris.bootstrap.core.ReleaseManifest;
import dev.brms.eris.bootstrap.core.ServerLauncher;
import dev.brms.eris.meta.ErisVersion;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The whole bootstrap flow with fake ports: no network, no installer, no server. */
class BootstrapTest {

    private static final byte[] SERVER = "server bytes".getBytes(StandardCharsets.UTF_8);
    private static final byte[] INSTALLER = "installer bytes".getBytes(StandardCharsets.UTF_8);
    private static final URI SERVER_URI = URI.create("https://mojang.invalid/server.jar");
    private static final URI INSTALLER_URI = URI.create("https://maven.invalid/installer.jar");

    private static final byte[] PLATFORM_JAR = "platform jar".getBytes(StandardCharsets.UTF_8);
    private static final EmbeddedPlatform PLATFORM = platformOf(PLATFORM_JAR);

    @TempDir Path serverDir;

    private final FakeArtifactDownloader downloader = new FakeArtifactDownloader();
    private final FakeInstallerRunner installer = new FakeInstallerRunner();
    private final RecordingLauncher launcher = new RecordingLauncher("1.21.1");
    private final ByteArrayOutputStream console = new ByteArrayOutputStream();
    private ReleaseManifest release;
    private Optional<EmbeddedPlatform> platform = Optional.of(PLATFORM);
    private Optional<EmbeddedPlatform.Content> sparkJar = Optional.empty();

    @BeforeEach
    void setUp() {
        release = release(SERVER, INSTALLER);
        downloader.serve(SERVER_URI, SERVER);
        downloader.serve(INSTALLER_URI, INSTALLER);
    }

    @Test
    void prepareOnlyDownloadsInstallsAndLocksButDoesNotLaunch() throws IOException {
        run("--eris-prepare-only", "--eris-no-banner");

        assertThat(downloader.requests()).containsExactlyInAnyOrder(SERVER_URI, INSTALLER_URI);
        assertThat(installer.runs()).containsExactly(false);
        assertThat(launcher.requests).isEmpty();
        assertThat(serverDir.resolve(release.serverJar().relativePath())).hasBinaryContent(SERVER);
        assertThat(serverDir.resolve(release.installer().relativePath()))
                .hasBinaryContent(INSTALLER);
        var lock = LockJson.parse(Files.readString(serverDir.resolve(".eris/lock.json")));
        assertThat(lock.release()).isEqualTo(release.fingerprint());
        assertThat(lock.files())
                .extracting(f -> f.path())
                .contains(
                        FakeInstallerRunner.ARGS_FILE,
                        "libraries/x.jar",
                        "libraries/sub/y.jar",
                        release.serverJar().relativePath());
        assertThat(console.toString(StandardCharsets.UTF_8)).doesNotContain("Eris 0.");
    }

    @Test
    void secondBootTouchesNeitherNetworkNorInstallerAndLaunches() {
        run("--eris-prepare-only", "--eris-no-banner");
        FakeArtifactDownloader offline = new FakeArtifactDownloader(); // serves nothing
        FakeInstallerRunner noInstall = new FakeInstallerRunner();

        bootstrap(offline, noInstall, List.of(launcher)).run(List.of("nogui", "--eris-no-banner"));

        assertThat(offline.requests()).isEmpty();
        assertThat(noInstall.runs()).isEmpty();
        assertThat(launcher.requests).hasSize(1);
        LaunchRequest request = launcher.requests.get(0);
        assertThat(request.serverArguments()).containsExactly("nogui");
        assertThat(request.platforms()).hasSize(1);
        assertThat(request.platforms().get(0).coordinate())
                .isEqualTo("dev.brms.eris:eris-platform:1.2.3");
        assertThat(request.platforms().get(0).mavenRoot())
                .isEqualTo(serverDir.toAbsolutePath().normalize().resolve(".eris/runtime/maven"));
        assertThat(platformFile()).hasBinaryContent(PLATFORM_JAR);
        assertThat(request.minecraftVersion()).isEqualTo("1.21.1");
        assertThat(request.neoForgeVersion()).isEqualTo("21.1.268");
        assertThat(request.serverDirectory()).isEqualTo(serverDir.toAbsolutePath().normalize());
    }

    @Test
    void noPlatformExtractsNothingAndSaysNothing() {
        run("--eris-no-banner", "--eris-no-platform", "nogui");

        assertThat(launcher.requests.get(0).platforms()).isEmpty();
        assertThat(serverDir.resolve(".eris/runtime")).doesNotExist();
        assertThat(console.toString(StandardCharsets.UTF_8)).doesNotContain("platform");
    }

    @Test
    void noPlatformCreatesAndMigratesNoConfigurationFile() throws IOException {
        Files.createDirectories(serverDir.resolve("config/eris"));
        Files.writeString(
                serverDir.resolve("config/eris/commands.toml"), "plugin-overrides-mod = true\n");

        run("--eris-no-banner", "--eris-no-platform", "nogui");

        assertThat(serverDir.resolve("eris.toml")).doesNotExist();
        assertThat(serverDir.resolve("config/eris/commands.toml")).exists();
        assertThat(console.toString(StandardCharsets.UTF_8))
                .doesNotContain("migrated")
                .doesNotContain("eris.toml");
    }

    @Test
    void aStartWithThePlatformWritesTheCommentedDefaultWithoutALogLine() throws IOException {
        run("--eris-no-banner", "nogui");

        assertThat(serverDir.resolve("eris.toml")).exists();
        assertThat(Files.readString(serverDir.resolve("eris.toml")))
                .startsWith("# Eris configuration");
        assertThat(console.toString(StandardCharsets.UTF_8)).doesNotContain("eris.toml");
    }

    @Test
    void prepareOnlyAndVerifyWriteNoConfigurationFile() {
        run("--eris-no-banner", "--eris-prepare-only");
        run("--eris-no-banner", "--eris-verify");

        assertThat(serverDir.resolve("eris.toml")).doesNotExist();
    }

    @Test
    void aBuildWithoutAPlatformStartsOfficialNeoForgeAndSaysSoOnce() {
        platform = Optional.empty();
        run("--eris-no-banner", "nogui");

        assertThat(launcher.requests.get(0).platforms()).isEmpty();
        assertThat(erisLines())
                .contains(
                        "[Eris] This build has no embedded platform; starting official NeoForge only.");
    }

    @Test
    void aFullyPreparedBootPrintsOnlyTheBanner() {
        run("--eris-prepare-only", "--eris-no-banner");
        console.reset();
        String banner =
                dev.brms.eris.meta.Banner.render(
                                new ErisVersion("9.9.9"),
                                dev.brms.eris.meta.BannerInfo.of(
                                        release.minecraft(), release.neoForge()))
                        + System.lineSeparator()
                        + System.lineSeparator();

        run("nogui");
        assertThat(console.toString(StandardCharsets.UTF_8)).isEqualTo(banner);

        // The platform is already extracted now; the next boot is just as quiet.
        console.reset();
        run("nogui");
        assertThat(console.toString(StandardCharsets.UTF_8)).isEqualTo(banner);
    }

    @Test
    void platformIsOnlyRewrittenWhenMissingOrDifferent() throws IOException {
        run("--eris-no-banner");
        Path file = platformFile();
        FileTime marker = FileTime.fromMillis(1_000_000_000_000L);
        Files.setLastModifiedTime(file, marker);

        run("--eris-no-banner"); // Same content: untouched.
        assertThat(Files.getLastModifiedTime(file)).isEqualTo(marker);

        Files.writeString(file, "tampered"); // Different content: restored.
        run("--eris-no-banner");
        assertThat(file).hasBinaryContent(PLATFORM_JAR);

        Files.delete(file); // Missing: extracted again.
        run("--eris-no-banner");
        assertThat(file).hasBinaryContent(PLATFORM_JAR);
        assertThat(file.getParent()).isDirectoryContaining(p -> p.equals(file));
        try (var left = Files.list(file.getParent())) {
            assertThat(left.count()).isEqualTo(1); // No temp file left behind.
        }
    }

    @Test
    void anEmbeddedPlatformThatDoesNotMatchItsHashIsRejected() {
        platform =
                Optional.of(
                        new EmbeddedPlatform(
                                "1.2.3",
                                PLATFORM.sha256(),
                                () ->
                                        new java.io.ByteArrayInputStream(
                                                "other".getBytes(StandardCharsets.UTF_8))));

        assertThatThrownBy(() -> run("--eris-no-banner"))
                .isInstanceOf(ErisException.ChecksumMismatch.class);
        assertThat(platformFile()).doesNotExist();
        assertThat(launcher.requests).isEmpty();
    }

    @Test
    void staleTemporaryFilesAreRemovedAtPrepareStart() throws IOException {
        Path cache = Files.createDirectories(serverDir.resolve(".eris/cache/sha1"));
        Path part = Files.writeString(cache.resolve("download-1.part"), "x");
        Path tmp = Files.writeString(cache.resolve("y.tmp"), "x");
        Path serverJar = serverDir.resolve(release.serverJar().relativePath());
        Files.createDirectories(serverJar.getParent());
        Path placed =
                Files.writeString(serverJar.resolveSibling("server-1.21.1.jar.eris-tmp"), "x");

        run("--eris-prepare-only", "--eris-no-banner");

        assertThat(part).doesNotExist();
        assertThat(tmp).doesNotExist();
        assertThat(placed).doesNotExist();
    }

    @Test
    void noPlatformKeepsThePlatformEmptyAndEverythingElseGoesToTheServerUntouched() {
        run("--eris-no-banner", "--eris-no-platform", "--port", "25570", "nogui");

        assertThat(launcher.requests.get(0).serverArguments())
                .containsExactly("--port", "25570", "nogui");
        assertThat(launcher.requests.get(0).platforms()).isEmpty();
    }

    @Test
    void bannerIsPrintedUnlessDisabled() {
        run("--eris-prepare-only");

        assertThat(console.toString(StandardCharsets.UTF_8))
                .contains("Eris 9.9.9 | Minecraft 1.21.1 | NeoForge 21.1.268");
    }

    @Test
    void downloadsRunInParallel() {
        CountDownLatch bothStarted = new CountDownLatch(2);
        AtomicBoolean overlapped = new AtomicBoolean();
        FakeArtifactDownloader slow =
                new FakeArtifactDownloader() {
                    @Override
                    public void download(URI source, Path target, long maxBytes) {
                        bothStarted.countDown();
                        try {
                            overlapped.set(bothStarted.await(5, TimeUnit.SECONDS));
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        super.download(source, target, maxBytes);
                    }
                };
        slow.serve(SERVER_URI, SERVER);
        slow.serve(INSTALLER_URI, INSTALLER);

        bootstrap(slow, installer, List.of())
                .run(List.of("--eris-prepare-only", "--eris-no-banner"));

        assertThat(overlapped).isTrue();
    }

    @Test
    void corruptedDownloadIsAChecksumMismatchAndNothingIsInstalled() {
        downloader.serve(SERVER_URI, "tampered".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> run("--eris-prepare-only", "--eris-no-banner"))
                .isInstanceOf(ErisException.ChecksumMismatch.class);
        assertThat(installer.runs()).isEmpty();
        assertThat(serverDir.resolve(".eris/lock.json")).doesNotExist();
    }

    @Test
    void sameSizeWrongHashIsAlsoRejected() {
        byte[] sameSize = "SERVER BYTES".getBytes(StandardCharsets.UTF_8);
        assertThat(sameSize).hasSameSizeAs(SERVER);
        downloader.serve(SERVER_URI, sameSize);

        assertThatThrownBy(() -> run("--eris-prepare-only", "--eris-no-banner"))
                .isInstanceOf(ErisException.ChecksumMismatch.class)
                .hasMessageContaining("pinned hash");
    }

    @Test
    void networkFailureHasItsOwnExitCode() {
        FakeArtifactDownloader empty = new FakeArtifactDownloader();

        assertThatThrownBy(() ->
                        bootstrap(empty, installer, List.of())
                                .run(List.of("--eris-prepare-only", "--eris-no-banner")))
                .isInstanceOf(ErisException.NetworkFailure.class)
                .extracting(e -> ((ErisException) e).exitCode())
                .isEqualTo(20);
    }

    @Test
    void installerFailureHasItsOwnExitCodeAndWritesNoLock() {
        installer.failNextRun();

        assertThatThrownBy(() -> run("--eris-prepare-only", "--eris-no-banner"))
                .isInstanceOf(ErisException.InstallerFailed.class)
                .extracting(e -> ((ErisException) e).exitCode())
                .isEqualTo(30);
        assertThat(serverDir.resolve(".eris/lock.json")).doesNotExist();
    }

    @Test
    void verifyPassesOnAPreparedRuntime() {
        run("--eris-prepare-only", "--eris-no-banner");

        run("--eris-verify", "--eris-no-banner");

        assertThat(console.toString(StandardCharsets.UTF_8)).contains("Verified 4 files");
        assertThat(launcher.requests).isEmpty();
    }

    @Test
    void verifyFailsBeforeAnyPreparation() {
        assertThatThrownBy(() -> run("--eris-verify", "--eris-no-banner"))
                .isInstanceOf(ErisException.RuntimeNotPrepared.class)
                .extracting(e -> ((ErisException) e).exitCode())
                .isEqualTo(22);
    }

    @Test
    void verifyDetectsCorruptionThatKeepsSizeAndTimestamp() throws IOException {
        run("--eris-prepare-only", "--eris-no-banner");
        Path file = serverDir.resolve("libraries/x.jar");
        FileTime time = Files.getLastModifiedTime(file);
        Files.writeString(file, "z"); // same size ("x" -> "z"), same timestamp restored below
        Files.setLastModifiedTime(file, time);

        // The fast check cannot see it by design...
        run("--eris-no-banner");
        // ...the full check can.
        assertThatThrownBy(() -> run("--eris-verify", "--eris-no-banner"))
                .isInstanceOf(ErisException.ChecksumMismatch.class)
                .extracting(e -> ((ErisException) e).exitCode())
                .isEqualTo(21);
    }

    @Test
    void fastCheckDetectsAChangedSizeAndAChangedTimestampWithDifferentContent() throws IOException {
        run("--eris-prepare-only", "--eris-no-banner");
        Path file = serverDir.resolve("libraries/x.jar");
        Files.writeString(file, "longer content");

        assertThatThrownBy(() -> run("--eris-no-banner"))
                .isInstanceOf(ErisException.ChecksumMismatch.class);
        assertThat(launcher.requests).isEmpty();

        Files.writeString(file, "x"); // original content again, newer timestamp
        Files.setLastModifiedTime(file, FileTime.fromMillis(System.currentTimeMillis() + 5000));
        run("--eris-no-banner"); // same hash: accepted
        assertThat(launcher.requests).hasSize(1);

        Files.writeString(file, "y"); // same size, different content, different timestamp
        Files.setLastModifiedTime(file, FileTime.fromMillis(System.currentTimeMillis() + 9000));
        assertThatThrownBy(() -> run("--eris-no-banner"))
                .isInstanceOf(ErisException.ChecksumMismatch.class);
    }

    @Test
    void missingLockedFileIsRepairedFromTheCacheWithoutNetwork() throws IOException {
        run("--eris-prepare-only", "--eris-no-banner");
        Files.delete(serverDir.resolve("libraries/x.jar"));
        FakeArtifactDownloader offline = new FakeArtifactDownloader();
        FakeInstallerRunner reinstall = new FakeInstallerRunner();

        bootstrap(offline, reinstall, List.of(launcher)).run(List.of("--eris-no-banner"));

        assertThat(offline.requests()).isEmpty();
        assertThat(reinstall.runs()).hasSize(1);
        assertThat(serverDir.resolve("libraries/x.jar")).exists();
        assertThat(launcher.requests).hasSize(1);
    }

    @Test
    void aChangedReleaseInstallsAgain() {
        run("--eris-prepare-only", "--eris-no-banner");
        byte[] newServer = "newer server".getBytes(StandardCharsets.UTF_8);
        release = release(newServer, INSTALLER);
        downloader.serve(SERVER_URI, newServer);
        FakeInstallerRunner second = new FakeInstallerRunner();

        bootstrap(downloader, second, List.of())
                .run(List.of("--eris-prepare-only", "--eris-no-banner"));

        assertThat(second.runs()).hasSize(1);
        assertThat(serverDir.resolve(release.serverJar().relativePath()))
                .hasBinaryContent(newServer);
    }

    @Test
    void missingLauncherIsAClearErrorWithItsOwnExitCode() {
        assertThatThrownBy(() ->
                        bootstrap(downloader, installer, List.of())
                                .run(List.of("--eris-no-banner")))
                .isInstanceOf(ErisException.LauncherNotFound.class)
                .hasMessageContaining("1.21.1")
                .extracting(e -> ((ErisException) e).exitCode())
                .isEqualTo(40);
    }

    @Test
    void launcherForAnotherMinecraftVersionIsNotUsed() {
        RecordingLauncher other = new RecordingLauncher("26.1");

        assertThatThrownBy(() ->
                        bootstrap(downloader, installer, List.of(other))
                                .run(List.of("--eris-no-banner")))
                .isInstanceOf(ErisException.LauncherNotFound.class)
                .hasMessageContaining("26.1");
        assertThat(other.requests).isEmpty();
    }

    @Test
    void matchingLauncherIsPickedAmongSeveral() {
        RecordingLauncher other = new RecordingLauncher("26.1");

        bootstrap(downloader, installer, List.of(other, launcher)).run(List.of("--eris-no-banner"));

        assertThat(other.requests).isEmpty();
        assertThat(launcher.requests).hasSize(1);
    }

    @Test
    void launcherFailureIsWrapped() {
        launcher.failure = new IllegalStateException("boom");

        assertThatThrownBy(() -> run("--eris-no-banner"))
                .isInstanceOf(ErisException.LaunchFailed.class)
                .hasMessageContaining("boom")
                .extracting(e -> ((ErisException) e).exitCode())
                .isEqualTo(41);
    }

    @Test
    void oldJavaIsRejectedBeforeAnythingElse() {
        Bootstrap old =
                new Bootstrap(
                        release,
                        serverDir,
                        downloader,
                        installer,
                        List.of(launcher),
                        Optional.of(PLATFORM),
                        new ErisVersion("9.9.9"),
                        17,
                        clock(),
                        new PrintStream(console));

        assertThatThrownBy(() -> old.run(List.of("--eris-no-banner")))
                .isInstanceOf(ErisException.UnsupportedJava.class)
                .hasMessageContaining("Java 21")
                .extracting(e -> ((ErisException) e).exitCode())
                .isEqualTo(10);
        assertThat(downloader.requests()).isEmpty();
    }

    @Test
    void workingDirectoryMustBeADirectory() throws IOException {
        Path file = Files.writeString(serverDir.resolve("not-a-dir"), "x");
        Bootstrap bad =
                new Bootstrap(
                        release,
                        file,
                        downloader,
                        installer,
                        List.of(launcher),
                        Optional.of(PLATFORM),
                        new ErisVersion("9.9.9"),
                        21,
                        clock(),
                        new PrintStream(console));

        assertThatThrownBy(() -> bad.run(List.of("--eris-no-banner")))
                .isInstanceOf(ErisException.InvalidServerDirectory.class);
    }

    @Test
    void unknownErisOptionsAndConflictsAreUsageErrors() {
        assertThatThrownBy(() -> run("--eris-bogus"))
                .isInstanceOf(ErisException.UsageError.class)
                .hasMessageContaining("--eris-bogus");
        assertThatThrownBy(() -> run("--eris-verify", "--eris-prepare-only"))
                .isInstanceOf(ErisException.UsageError.class);
    }

    // --- eris.toml encoding ---

    @Test
    void anErisTomlSavedAsAnsiStopsTheStartAndSaysHowToFixIt() throws IOException {
        withSpark();
        byte[] ansi =
                "[spark]\nenabled = true\n# configura\u00e7\u00e3o\n"
                        .getBytes(StandardCharsets.ISO_8859_1);
        Files.write(serverDir.resolve("eris.toml"), ansi);

        assertThatThrownBy(() -> run("--eris-no-banner", "nogui"))
                .isInstanceOfSatisfying(
                        ErisException.UsageError.class, e -> assertThat(e.exitCode()).isEqualTo(12))
                .hasMessageContaining("eris.toml is not valid UTF-8")
                .hasMessageContaining("line 3")
                .hasMessageContaining("UTF-8 encoding");

        assertThat(launcher.requests).isEmpty();
        assertThat(console.toString(StandardCharsets.UTF_8)).doesNotContain("MalformedInput");
        assertThat(serverDir.resolve("eris.toml")).hasBinaryContent(ansi);
    }

    @Test
    void anErisTomlWithAccentsSavedAsUtf8IsRead() throws IOException {
        withSpark();
        Files.writeString(
                serverDir.resolve("eris.toml"),
                "\uFEFF# configura\u00e7\u00e3o\n[spark]\nenabled = false\n");

        run("--eris-no-banner", "nogui");

        assertThat(launcher.requests.get(0).platforms()).hasSize(1);
    }

    @Test
    void noPlatformNeverReadsErisToml() throws IOException {
        withPaperMappings();
        Files.write(
                serverDir.resolve("eris.toml"),
                "# configura\u00e7\u00e3o\n".getBytes(StandardCharsets.ISO_8859_1));

        run("--eris-no-banner", "--eris-no-platform", "nogui");

        assertThat(launcher.requests.get(0).reobfTiny()).isSameAs(LaunchRequest.NO_MAPPINGS);
    }

    // --- bundled spark (ADR-021) ---

    private static final byte[] SPARK_JAR = "spark jar".getBytes(StandardCharsets.UTF_8);

    private void withSpark() {
        ReleaseManifest base = release;
        release =
                new ReleaseManifest(
                        base.minecraft(),
                        base.neoForge(),
                        base.javaMajor(),
                        base.serverJar(),
                        base.installer(),
                        base.trackedRoots(),
                        Optional.of(
                                new dev.brms.eris.bootstrap.core.BundledMod(
                                        "spark",
                                        "1.10.124",
                                        "me.lucko",
                                        "spark",
                                        URI.create("https://spark.invalid/spark.jar"),
                                        SPARK_JAR.length,
                                        platformOf(SPARK_JAR).sha256(),
                                        "509aa7ac42023a536bc173bbe3ce75ef600c71c1")));
        sparkJar = Optional.of(() -> new java.io.ByteArrayInputStream(SPARK_JAR));
    }

    private Path sparkFile() {
        return serverDir.resolve(".eris/runtime/maven/me/lucko/spark/1.10.124/spark-1.10.124.jar");
    }

    @Test
    void sparkIsOfferedAsASecondEntryAndItsConfigIsSeededOnce() throws IOException {
        withSpark();
        run("--eris-no-banner", "nogui");

        LaunchRequest request = launcher.requests.get(0);
        assertThat(request.platforms())
                .extracting(LaunchRequest.PlatformEntry::coordinate)
                .containsExactly("dev.brms.eris:eris-platform:1.2.3", "me.lucko:spark:1.10.124");
        assertThat(sparkFile()).hasBinaryContent(SPARK_JAR);
        assertThat(serverDir.resolve("config/spark/config.json"))
                .content()
                .contains("\"backgroundProfiler\": false");
        assertThat(sparkLines()).containsExactly("[Eris] INFO bundled spark 1.10.124 enabled");
    }

    @Test
    void aCorruptedExtractedSparkJarIsRewrittenFromTheEmbeddedOne() throws IOException {
        withSpark();
        run("--eris-no-banner", "nogui");
        Files.writeString(sparkFile(), "tampered");

        run("--eris-no-banner", "nogui");

        assertThat(sparkFile()).hasBinaryContent(SPARK_JAR);
    }

    @Test
    void anEmbeddedSparkJarThatDoesNotMatchItsPinIsAChecksumError() {
        withSpark();
        sparkJar =
                Optional.of(() ->
                        new java.io.ByteArrayInputStream("other".getBytes(StandardCharsets.UTF_8)));

        assertThatThrownBy(() -> run("--eris-no-banner", "nogui"))
                .isInstanceOf(ErisException.ChecksumMismatch.class)
                .hasMessageContaining("bundled spark");
    }

    @Test
    void anExistingSparkConfigIsNeverTouched() throws IOException {
        withSpark();
        Files.createDirectories(serverDir.resolve("config/spark"));
        Files.writeString(
                serverDir.resolve("config/spark/config.json"), "{\"backgroundProfiler\": true}");

        run("--eris-no-banner", "nogui");

        assertThat(serverDir.resolve("config/spark/config.json"))
                .content()
                .isEqualTo("{\"backgroundProfiler\": true}");
    }

    @Test
    void aSparkModInModsStepsAsideAndLeavesNoTrace() throws IOException {
        withSpark();
        Files.createDirectories(serverDir.resolve("mods"));
        TestJars.zip(
                serverDir.resolve("mods/renamed.jar"),
                "META-INF/neoforge.mods.toml",
                "[[mods]]\nmodId=\"spark\"\nversion=\"1.9.0\"\n");

        run("--eris-no-banner", "nogui");

        assertThat(launcher.requests.get(0).platforms()).hasSize(1);
        assertThat(sparkFile()).doesNotExist();
        assertThat(serverDir.resolve("config")).doesNotExist();
        assertThat(sparkLines())
                .containsExactly(
                        "[Eris] INFO spark mod found in mods/ (renamed.jar, 1.9.0): the bundled"
                                + " spark 1.10.124 is not used.");
    }

    @Test
    void aDisabledSparkJarDoesNotCountAsTheMod() throws IOException {
        withSpark();
        Files.createDirectories(serverDir.resolve("mods"));
        TestJars.zip(
                serverDir.resolve("mods/spark.jar.disabled"),
                "META-INF/neoforge.mods.toml",
                "[[mods]]\nmodId=\"spark\"\n");

        run("--eris-no-banner", "nogui");

        assertThat(launcher.requests.get(0).platforms()).hasSize(2);
    }

    @Test
    void anUnreadableJarInModsWarnsAndOffersNoBundledCopy() throws IOException {
        withSpark();
        Files.createDirectories(serverDir.resolve("mods"));
        Files.writeString(serverDir.resolve("mods/broken.jar"), "not a zip");

        run("--eris-no-banner", "nogui");

        assertThat(launcher.requests.get(0).platforms()).hasSize(1);
        assertThat(sparkLines())
                .singleElement()
                .asString()
                .startsWith("[Eris] WARN")
                .contains("broken.jar");
    }

    @Test
    void theSwitchAndNoPlatformBothDropSpark() throws IOException {
        withSpark();
        Files.writeString(serverDir.resolve("eris.toml"), "[spark]\nenabled = false\n");
        run("--eris-no-banner", "nogui");
        assertThat(launcher.requests.get(0).platforms()).hasSize(1);
        assertThat(sparkFile()).doesNotExist();
        assertThat(sparkLines()).isEmpty();

        Files.delete(serverDir.resolve("eris.toml"));
        run("--eris-no-banner", "--eris-no-platform", "nogui");
        assertThat(launcher.requests.get(1).platforms()).isEmpty();
        assertThat(sparkLines()).isEmpty();
    }

    @Test
    void aMalformedSwitchIsAUsageError() throws IOException {
        withSpark();
        Files.writeString(serverDir.resolve("eris.toml"), "[spark]\nenabled = maybe\n");

        assertThatThrownBy(() -> run("--eris-no-banner", "nogui"))
                .isInstanceOf(ErisException.UsageError.class);
    }

    private List<String> sparkLines() {
        return erisLines().stream()
                .filter(l -> l.contains("spark") || l.contains("mods/"))
                .toList();
    }

    // --- Paper mappings pin (ADR-017) ---

    private static final URI PAPER_URI = URI.create("https://paper.invalid/paper.jar");

    private void withPaperMappings() throws IOException {
        byte[] jar = TestJars.zipBytes("META-INF/mappings/reobf.tiny", "tiny 2 0 a b\n");
        downloader.serve(PAPER_URI, jar);
        release =
                new ReleaseManifest(
                        release.minecraft(),
                        release.neoForge(),
                        release.javaMajor(),
                        release.serverJar(),
                        release.installer(),
                        release.trackedRoots(),
                        Optional.empty(),
                        Optional.of(
                                new dev.brms.eris.bootstrap.core.PinnedEntry(
                                        new PinnedComponent(
                                                "paper-mappings-source",
                                                PAPER_URI,
                                                jar.length,
                                                Checksum.sha256(sha256(jar)),
                                                ".eris/mappings/paper.jar"),
                                        "META-INF/mappings/reobf.tiny",
                                        Checksum.sha256(
                                                sha256(
                                                        "tiny 2 0 a b\n"
                                                                .getBytes(
                                                                        StandardCharsets
                                                                                .UTF_8))))));
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void aPinnedPaperMappingsEntryChangesNeitherPrepareNorTheLock() throws IOException {
        String plainFingerprint = release.fingerprint();
        withPaperMappings();

        run("--eris-prepare-only", "--eris-no-banner");

        assertThat(downloader.requests()).containsExactlyInAnyOrder(SERVER_URI, INSTALLER_URI);
        assertThat(LockJson.parse(Files.readString(serverDir.resolve(".eris/lock.json"))).release())
                .isEqualTo(plainFingerprint);
        assertThat(serverDir.resolve(".eris/mappings")).doesNotExist();
        assertThat(erisLines()).noneMatch(line -> line.contains("WARN"));

        downloader.requests(); // A second boot with the prepared runtime stays off the network.
        int before = downloader.requests().size();
        run("--eris-no-banner");
        assertThat(downloader.requests()).hasSize(before);
        assertThat(serverDir.resolve(".eris/mappings")).doesNotExist();
    }

    @Test
    void theMappingsProviderIsEmptyWithoutAPinAndLazyWithOne() throws IOException {
        assertThat(bootstrap(downloader, installer, List.of(launcher)).mappingsProvider())
                .isEmpty();
        withPaperMappings();

        PaperMappingsProvider provider =
                bootstrap(downloader, installer, List.of(launcher))
                        .mappingsProvider()
                        .orElseThrow();

        assertThat(downloader.requests()).isEmpty();
        assertThat(serverDir.resolve(".eris")).doesNotExist();
        assertThat(provider.reobfTiny()).isPresent();
        assertThat(downloader.requests()).containsExactly(PAPER_URI);
    }

    @Test
    void theRequestCarriesALazyMappingsSourceOnlyWhenThePinExists() throws IOException {
        run("--eris-no-banner");
        assertThat(launcher.requests.get(0).reobfTiny()).isSameAs(LaunchRequest.NO_MAPPINGS);

        launcher.requests.clear();
        withPaperMappings();
        run("--eris-no-banner");
        LaunchRequest request = launcher.requests.get(0);

        assertThat(request.reobfTiny()).isNotSameAs(LaunchRequest.NO_MAPPINGS);
        assertThat(downloader.requests()).doesNotContain(PAPER_URI);
        assertThat(serverDir.resolve(".eris/mappings")).doesNotExist();
        assertThat(request.reobfTiny().get()).isPresent();
        assertThat(downloader.requests()).contains(PAPER_URI);
    }

    // --- helpers ---

    private Path platformFile() {
        return serverDir.resolve(
                ".eris/runtime/maven/dev/brms/eris/eris-platform/1.2.3/eris-platform-1.2.3.jar");
    }

    private List<String> erisLines() {
        return console.toString(StandardCharsets.UTF_8)
                .lines()
                .filter(l -> l.startsWith("[Eris]"))
                .toList();
    }

    private static EmbeddedPlatform platformOf(byte[] jar) {
        try {
            String hex = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(jar));
            return new EmbeddedPlatform(
                    "1.2.3", Checksum.sha256(hex), () -> new java.io.ByteArrayInputStream(jar));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void run(String... args) {
        bootstrap(downloader, installer, List.of(launcher)).run(List.of(args));
    }

    private Bootstrap bootstrap(
            ArtifactDownloader downloads, InstallerRunner runner, List<ServerLauncher> launchers) {
        return new Bootstrap(
                release,
                serverDir,
                downloads,
                runner,
                launchers,
                platform,
                sparkJar,
                new ErisVersion("9.9.9"),
                21,
                clock(),
                new PrintStream(console, true, StandardCharsets.UTF_8));
    }

    private static Clock clock() {
        return Clock.fixed(Instant.parse("2026-12-19T12:00:00Z"), ZoneOffset.UTC);
    }

    private static ReleaseManifest release(byte[] server, byte[] installer) {
        return new ReleaseManifest(
                "1.21.1",
                "21.1.268",
                21,
                component(
                        "minecraft-server",
                        SERVER_URI,
                        server,
                        "libraries/net/minecraft/server/1.21.1/server-1.21.1.jar"),
                component(
                        "neoforge-installer",
                        INSTALLER_URI,
                        installer,
                        ".eris/installer/installer.jar"),
                List.of("libraries"));
    }

    private static PinnedComponent component(String id, URI uri, byte[] bytes, String path) {
        try {
            String hex = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes));
            return new PinnedComponent(id, uri, bytes.length, Checksum.sha1(hex), path);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static final class RecordingLauncher implements ServerLauncher {
        private final String version;
        final List<LaunchRequest> requests = new ArrayList<>();
        Exception failure;

        RecordingLauncher(String version) {
            this.version = version;
        }

        @Override
        public String minecraftVersion() {
            return version;
        }

        @Override
        public void launch(LaunchRequest request) throws Exception {
            if (failure != null) {
                throw failure;
            }
            requests.add(request);
        }
    }
}

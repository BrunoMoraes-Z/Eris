// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bootstrap.core.Checksum;
import dev.brms.eris.bootstrap.core.ErisSettings;
import dev.brms.eris.bootstrap.core.PinnedComponent;
import dev.brms.eris.bootstrap.core.PinnedEntry;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The on-demand Spigot mappings (ADR-017, Amendment E): fake transport, runner and jars. */
class PaperMappingsProviderTest {

    private static final String BUNDLE_ENTRY = "data/mojang+yarn-spigot-reobf.tiny";
    private static final String PATCHED_ENTRY = "META-INF/mappings/reobf.tiny";
    private static final byte[] TINY =
            "tiny\t2\t0\tmojang+yarn\tspigot\n".getBytes(StandardCharsets.UTF_8);
    private static final URI BUNDLE_URI = URI.create("https://paper.invalid/dev-bundle.zip");
    private static final URI LAUNCHER_URI = URI.create("https://paper.invalid/launcher.jar");
    private static final byte[] MOJANG =
            "pretend mojang server jar".getBytes(StandardCharsets.UTF_8);

    @TempDir Path serverDir;

    private final FakeArtifactDownloader downloader = new FakeArtifactDownloader();
    private final ByteArrayOutputStream console = new ByteArrayOutputStream();
    private byte[] bundle;
    private byte[] launcher;
    private PinnedEntry pin;
    private FakePatchOnlyRunner runner = new FakePatchOnlyRunner(TINY);

    @BeforeEach
    void setUp() throws IOException {
        bundle = TestJars.zipBytes(Map.of(BUNDLE_ENTRY, TINY, "other.txt", new byte[] {1}));
        launcher = TestJars.launcherBytes();
        downloader.serve(BUNDLE_URI, bundle);
        downloader.serve(LAUNCHER_URI, launcher);
        pin = pinFor(bundle, TINY, BUNDLE_URI, Optional.of(componentFor(launcher, LAUNCHER_URI)));
        Files.writeString(serverDir.resolve("minecraft_server.jar"), "x");
        Files.write(serverDir.resolve("minecraft_server.jar"), MOJANG);
    }

    private PaperMappingsProvider provider(ErisSettings settings) {
        return new PaperMappingsProvider(
                new ServerDirectory(serverDir),
                downloader,
                pin,
                new PinnedComponent(
                        "minecraft-server",
                        URI.create("https://mojang.invalid/server.jar"),
                        MOJANG.length,
                        Checksum.sha1("a".repeat(40)),
                        "minecraft_server.jar"),
                settings,
                new PrintStream(console, true, StandardCharsets.UTF_8),
                runner);
    }

    private PaperMappingsProvider provider() {
        return provider(ErisSettings.defaults());
    }

    private Path mappingsDir() {
        return serverDir.resolve(".eris/mappings");
    }

    private List<String> lines() {
        return console.toString(StandardCharsets.UTF_8).lines().toList();
    }

    private List<String> warnings() {
        return lines().stream().filter(l -> l.contains("WARN")).toList();
    }

    private List<String> errors() {
        return lines().stream().filter(l -> l.contains("ERROR")).toList();
    }

    private void assertMappingsDirHoldsOnlyTheResult() throws IOException {
        try (Stream<Path> files = Files.list(mappingsDir())) {
            assertThat(files.map(p -> p.getFileName().toString())).containsExactly("reobf.tiny");
        }
    }

    private void assertMappingsDirEmpty() throws IOException {
        try (Stream<Path> files = Files.list(mappingsDir())) {
            assertThat(files).isEmpty();
        }
    }

    @Test
    void constructingAndNotCallingTouchesNothing() {
        provider();

        assertThat(downloader.requests()).isEmpty();
        assertThat(serverDir.resolve(".eris")).doesNotExist();
        assertThat(lines()).isEmpty();
    }

    // ---- download route (dev-bundle) -------------------------------------------------------

    @Test
    void downloadsExtractsTheEntryAndDeletesTheArchive() throws IOException {
        Optional<Path> file = provider().reobfTiny();

        assertThat(file).contains(mappingsDir().resolve("reobf.tiny"));
        assertThat(file.orElseThrow()).hasBinaryContent(TINY);
        assertThat(downloader.requests()).containsExactly(BUNDLE_URI);
        assertMappingsDirHoldsOnlyTheResult();
        assertThat(runner.runs()).isEmpty();
        assertThat(warnings()).hasSize(1);
        assertThat(warnings().get(0))
                .contains("PaperMC")
                .contains(BUNDLE_URI.toString())
                .contains(pin.archive().checksum().hex())
                .contains("complete and unmodified")
                .contains("remap-spigot = false");
        assertThat(lines()).noneMatch(l -> l.contains("INFO") || l.contains("ERROR"));
    }

    @Test
    void theLauncherIsNeverRequestedWhenTheDevBundleWorks() {
        provider().reobfTiny();

        assertThat(downloader.requests()).doesNotContain(LAUNCHER_URI);
    }

    @Test
    void theResultIsRememberedAndAWarmFileIsNotDownloadedAgain() {
        PaperMappingsProvider first = provider();
        first.reobfTiny();
        first.reobfTiny();
        assertThat(downloader.requests()).hasSize(1);

        PaperMappingsProvider nextBoot = provider();
        assertThat(nextBoot.reobfTiny()).isPresent();

        assertThat(downloader.requests()).hasSize(1);
        assertThat(warnings()).hasSize(1);
    }

    @Test
    void aCorruptedExtractedFileIsFetchedAgain() throws IOException {
        provider().reobfTiny();
        Files.writeString(mappingsDir().resolve("reobf.tiny"), "tampered");

        assertThat(provider().reobfTiny()).isPresent();

        assertThat(mappingsDir().resolve("reobf.tiny")).hasBinaryContent(TINY);
        assertThat(downloader.requests()).hasSize(2);
    }

    @Test
    void aWarmCacheHitMakesNoRequestAndNoLogAndNoNewFiles() throws IOException {
        Files.createDirectories(mappingsDir());
        Files.write(mappingsDir().resolve("reobf.tiny"), TINY);

        assertThat(provider().reobfTiny()).isPresent();

        assertThat(downloader.requests()).isEmpty();
        assertThat(lines()).isEmpty();
        assertMappingsDirHoldsOnlyTheResult();
    }

    // ---- refusals without a launcher -------------------------------------------------------

    @Test
    void anEntryWithAnotherHashIsRefusedAndLeavesNothingBehind() throws IOException {
        pin = withoutLauncher(pin);
        byte[] other = "tiny\t2\t0\tother\n".getBytes(StandardCharsets.UTF_8);
        byte[] zip = TestJars.zipBytes(Map.of(BUNDLE_ENTRY, other));
        downloader.serve(BUNDLE_URI, zip);
        pin = pinFor(zip, other, BUNDLE_URI, Optional.empty(), pin.entryChecksum());

        assertThat(provider().reobfTiny()).isEmpty();

        assertMappingsDirEmpty();
        assertThat(errors()).hasSize(1);
        assertThat(errors().get(0)).contains(BUNDLE_ENTRY);
    }

    @Test
    void anArchiveWithoutTheEntryIsRefusedWithOneErrorAndNothingOnDisk() throws IOException {
        // The original bug: a launcher-shaped zip where the dev-bundle should be.
        byte[] zip = TestJars.launcherBytes();
        downloader.serve(BUNDLE_URI, zip);
        pin = pinFor(zip, TINY, BUNDLE_URI, Optional.empty());

        assertThat(provider().reobfTiny()).isEmpty();

        assertMappingsDirEmpty();
        assertThat(errors()).hasSize(1);
        assertThat(errors().get(0)).contains("no entry");
        assertThat(warnings()).isEmpty();
    }

    @Test
    void aDownloadThatDoesNotMatchTheArchivePinIsRefusedBeforeExtraction() throws IOException {
        pin = withoutLauncher(pin);
        downloader.serve(BUNDLE_URI, flipped(bundle));

        assertThat(provider().reobfTiny()).isEmpty();

        assertMappingsDirEmpty();
        assertThat(errors()).hasSize(1);
        assertThat(warnings()).isEmpty();
    }

    @Test
    void aFailedFetchIsNotRetriedInTheSameRun() {
        pin =
                pinFor(
                        bundle,
                        TINY,
                        URI.create("https://paper.invalid/missing.zip"),
                        Optional.empty());
        PaperMappingsProvider provider = provider();

        assertThat(provider.reobfTiny()).isEmpty();
        assertThat(provider.reobfTiny()).isEmpty();

        assertThat(downloader.requests()).hasSize(1);
        assertThat(errors()).hasSize(1);
    }

    @Test
    void plainHttpIsRefusedWithoutAnyRequest() {
        pin = pinFor(bundle, TINY, URI.create("http://paper.invalid/b.zip"), Optional.empty());

        assertThat(provider().reobfTiny()).isEmpty();

        assertThat(downloader.requests()).isEmpty();
    }

    @Test
    void switchedOffMeansNoNetworkAndNoFile() {
        ErisSettings off = new ErisSettings(true, false, Optional.empty());

        assertThat(provider(off).reobfTiny()).isEmpty();

        assertThat(downloader.requests()).isEmpty();
        assertThat(serverDir.resolve(".eris")).doesNotExist();
        assertThat(lines()).isEmpty();
    }

    // ---- fallback to the pinned launcher ---------------------------------------------------

    @Test
    void aMissingDevBundleFallsBackToTheLauncherAndLeavesOnlyTheResult() throws IOException {
        downloader.remove(BUNDLE_URI);

        Optional<Path> file = provider().reobfTiny();

        assertThat(file.orElseThrow()).hasBinaryContent(TINY);
        assertThat(downloader.requests()).containsExactly(BUNDLE_URI, LAUNCHER_URI);
        assertThat(runner.runs()).hasSize(1);
        assertMappingsDirHoldsOnlyTheResult();
        assertThat(
                        lines().stream()
                                .filter(l -> l.contains("INFO: the Paper mappings could not"))
                                .toList())
                .hasSize(1)
                .allSatisfy(l ->
                        assertThat(l)
                                .contains(BUNDLE_URI.toString())
                                .contains("HTTP 404")
                                .contains(
                                        "falling back to the Paper 1.21.1 build 133 launcher"
                                                + " (about 49 MB, run once in a child"
                                                + " process)."));
        assertThat(warnings()).hasSize(1);
        assertThat(warnings().get(0))
                .contains("the Paperclip launcher " + LAUNCHER_URI)
                .contains("sha256 " + pin.launcher().orElseThrow().checksum().hex())
                .contains("patched locally by running it once")
                .doesNotContain(BUNDLE_URI.toString());
        assertThat(errors()).isEmpty();
    }

    @Test
    void theFallbackSeedsTheLauncherCacheWithTheVerifiedMojangJar() {
        downloader.remove(BUNDLE_URI);

        provider().reobfTiny();

        FakePatchOnlyRunner.Run run = runner.runs().get(0);
        assertThat(run.cacheFiles()).containsExactly("mojang_x.jar");
        assertThat(run.cacheContents().get(0)).isEqualTo(MOJANG);
        assertThat(run.workDir().getFileName().toString()).startsWith("work-");
        assertThat(run.workDir().toString()).doesNotContain("!");
        assertThat(run.workDir()).doesNotExist();
        assertThat(lines()).anyMatch(l -> l.contains("INFO") && l.contains("no extra download"));
    }

    @Test
    void withoutAServerJarTheLauncherIsNotSeededAndSaysItWillDownload() throws IOException {
        downloader.remove(BUNDLE_URI);
        Files.delete(serverDir.resolve("minecraft_server.jar"));

        provider().reobfTiny();

        assertThat(runner.runs().get(0).cacheFiles()).isEmpty();
        assertThat(lines())
                .anyMatch(l -> l.contains("INFO") && l.contains("download the Mojang server jar"));
    }

    @Test
    void aDevBundleWithAnotherSha256FallsBack() throws IOException {
        downloader.serve(BUNDLE_URI, flipped(bundle));

        assertThat(provider().reobfTiny().orElseThrow()).hasBinaryContent(TINY);

        assertThat(downloader.requests()).containsExactly(BUNDLE_URI, LAUNCHER_URI);
        assertMappingsDirHoldsOnlyTheResult();
        assertThat(warnings()).hasSize(1);
        assertThat(warnings().get(0)).contains("Paperclip launcher");
    }

    @Test
    void aDevBundleWithoutTheEntryFallsBack() throws IOException {
        byte[] zip = TestJars.zipBytes(Map.of("other.txt", new byte[] {1}));
        downloader.serve(BUNDLE_URI, zip);
        pin = pinFor(zip, TINY, BUNDLE_URI, pin.launcher());

        assertThat(provider().reobfTiny().orElseThrow()).hasBinaryContent(TINY);

        assertThat(runner.runs()).hasSize(1);
        assertMappingsDirHoldsOnlyTheResult();
        assertThat(warnings()).hasSize(1);
    }

    @Test
    void aDevBundleEntryWithAnotherHashFallsBack() throws IOException {
        byte[] other = "tiny\t2\t0\tother\n".getBytes(StandardCharsets.UTF_8);
        byte[] zip = TestJars.zipBytes(Map.of(BUNDLE_ENTRY, other));
        downloader.serve(BUNDLE_URI, zip);
        pin = pinFor(zip, other, BUNDLE_URI, pin.launcher(), pin.entryChecksum());

        assertThat(provider().reobfTiny().orElseThrow()).hasBinaryContent(TINY);

        assertMappingsDirHoldsOnlyTheResult();
    }

    @Test
    void bothSourcesFailingGivesOneErrorNoExceptionNoLeftoversAndIsRemembered() throws IOException {
        downloader.remove(BUNDLE_URI);
        downloader.serve(LAUNCHER_URI, flipped(launcher));
        PaperMappingsProvider provider = provider();

        assertThat(provider.reobfTiny()).isEmpty();
        assertThat(provider.reobfTiny()).isEmpty();

        assertThat(errors()).hasSize(1);
        assertThat(errors().get(0))
                .startsWith("[Eris] ERROR: the Spigot plugin mappings are unavailable: ")
                .contains("HTTP 404")
                .contains("; fallback: ")
                .endsWith(
                        ". Set [plugins] remap-spigot-paper-jar to a local Paper jar, or [plugins]"
                                + " remap-spigot = false.");
        assertThat(warnings()).isEmpty();
        assertMappingsDirEmpty();
        assertThat(downloader.requests()).hasSize(2);
        assertThat(runner.runs()).isEmpty();
    }

    @Test
    void aFailingPatchOnlyRunAfterTheFallbackIsOneErrorAndCleansUp() throws IOException {
        downloader.remove(BUNDLE_URI);
        runner = FakePatchOnlyRunner.failing("the Paper launcher exited with code 3");

        assertThat(provider().reobfTiny()).isEmpty();

        assertThat(errors()).hasSize(1);
        assertThat(errors().get(0)).contains("fallback: the Paper launcher exited with code 3");
        assertThat(warnings()).isEmpty();
        assertMappingsDirEmpty();
        assertThat(runner.runs().get(0).workDir()).doesNotExist();
    }

    @Test
    void aLauncherThatProducesTheWrongMappingsIsRefused() throws IOException {
        downloader.remove(BUNDLE_URI);
        runner = new FakePatchOnlyRunner("not the pinned file".getBytes(StandardCharsets.UTF_8));

        assertThat(provider().reobfTiny()).isEmpty();

        assertThat(errors()).hasSize(1);
        assertMappingsDirEmpty();
    }

    @Test
    void withoutALauncherPinAFailingDevBundleIsOneErrorAndNoException() throws IOException {
        pin = withoutLauncher(pin);
        downloader.remove(BUNDLE_URI);

        assertThat(provider().reobfTiny()).isEmpty();

        assertThat(errors()).hasSize(1);
        assertThat(errors().get(0)).doesNotContain("fallback");
        assertThat(runner.runs()).isEmpty();
        assertMappingsDirEmpty();
    }

    @Test
    void aWorkDirectoryPathWithABangIsReportedNotRun() throws IOException {
        Path bang = Files.createDirectories(serverDir.resolve("a!b"));
        Files.write(bang.resolve("minecraft_server.jar"), MOJANG);
        downloader.remove(BUNDLE_URI);
        PaperMappingsProvider provider =
                new PaperMappingsProvider(
                        new ServerDirectory(bang),
                        downloader,
                        pin,
                        new PinnedComponent(
                                "minecraft-server",
                                URI.create("https://mojang.invalid/server.jar"),
                                MOJANG.length,
                                Checksum.sha1("a".repeat(40)),
                                "minecraft_server.jar"),
                        ErisSettings.defaults(),
                        new PrintStream(console, true, StandardCharsets.UTF_8),
                        runner);

        assertThat(provider.reobfTiny()).isEmpty();

        assertThat(runner.runs()).isEmpty();
        assertThat(errors()).hasSize(1);
        assertThat(errors().get(0)).contains("'!'");
    }

    // ---- local jar -------------------------------------------------------------------------

    private PaperMappingsProvider withLocal(String name) {
        return provider(new ErisSettings(true, true, Optional.of(name)));
    }

    @Test
    void aLocalPatchedJarNeedsNoNetwork() throws IOException {
        Path local = serverDir.resolve("my-paper.jar");
        Files.write(local, TestJars.zipBytes(Map.of(PATCHED_ENTRY, TINY, "x", new byte[] {9})));

        Optional<Path> file = withLocal("my-paper.jar").reobfTiny();

        assertThat(file.orElseThrow()).hasBinaryContent(TINY);
        assertThat(downloader.requests()).isEmpty();
        assertThat(local).exists();
        assertThat(warnings()).hasSize(1);
        assertThat(warnings().get(0)).contains("my-paper.jar").contains("complete and unmodified");
    }

    @Test
    void aLocalDevBundleNeedsNoNetwork() throws IOException {
        Files.write(serverDir.resolve("bundle.zip"), bundle);

        assertThat(withLocal("bundle.zip").reobfTiny().orElseThrow()).hasBinaryContent(TINY);

        assertThat(downloader.requests()).isEmpty();
        assertThat(runner.runs()).isEmpty();
        assertThat(warnings().get(0)).contains("the local Paper jar");
    }

    @Test
    void aLocalLauncherIsRunPatchOnlyThenCleanedUp() throws IOException {
        Files.write(serverDir.resolve("paperclip.jar"), launcher);

        assertThat(withLocal("paperclip.jar").reobfTiny().orElseThrow()).hasBinaryContent(TINY);

        assertThat(downloader.requests()).isEmpty();
        assertThat(runner.runs()).hasSize(1);
        assertThat(runner.runs().get(0).cacheFiles()).containsExactly("mojang_x.jar");
        assertThat(runner.runs().get(0).workDir()).doesNotExist();
        assertMappingsDirHoldsOnlyTheResult();
        assertThat(serverDir.resolve("paperclip.jar")).exists();
        assertThat(warnings()).hasSize(1);
    }

    @Test
    void aFailingLocalLauncherFallsBackToTheDownloadAndCleansUp() throws IOException {
        Files.write(serverDir.resolve("paperclip.jar"), launcher);
        runner = FakePatchOnlyRunner.failing("exited with code 2");

        // The dev-bundle then serves the result, as for any other failed local jar.
        assertThat(withLocal("paperclip.jar").reobfTiny().orElseThrow()).hasBinaryContent(TINY);

        assertThat(runner.runs()).hasSize(1);
        assertThat(lines())
                .anyMatch(l -> l.contains("paperclip.jar") && l.contains("automatic download"));
        assertThat(downloader.requests()).containsExactly(BUNDLE_URI);
        assertMappingsDirHoldsOnlyTheResult();
    }

    @Test
    void anInvalidConfiguredPathFallsBackToTheDownloadAndNeverThrows() {
        // NUL is an invalid path character on every platform.
        assertThat(withLocal("a\0b.jar").reobfTiny().orElseThrow()).hasBinaryContent(TINY);

        assertThat(lines())
                .anyMatch(l -> l.contains("Cannot use") && l.contains("automatic download"));
        assertThat(lines()).noneMatch(l -> l.contains("null"));
        assertThat(downloader.requests()).containsExactly(BUNDLE_URI);
    }

    @Test
    void aRuntimeExceptionFromTheDownloaderStillFallsBackToTheLauncher() throws IOException {
        ArtifactDownloader flaky =
                (source, target, maxBytes) -> {
                    if (source.equals(BUNDLE_URI)) {
                        throw new IllegalStateException("transport blew up");
                    }
                    downloader.download(source, target, maxBytes);
                };

        assertThat(providerWith(flaky).reobfTiny().orElseThrow()).hasBinaryContent(TINY);

        assertThat(runner.runs()).hasSize(1);
        assertThat(lines()).anyMatch(l -> l.contains("INFO") && l.contains("transport blew up"));
        assertMappingsDirHoldsOnlyTheResult();
    }

    @Test
    void bothSourcesThrowingRuntimeExceptionsGiveOneErrorAndNoException() throws IOException {
        ArtifactDownloader broken =
                (source, target, maxBytes) -> {
                    throw new IllegalStateException(
                            source.equals(BUNDLE_URI) ? "bundle broke" : "launcher broke");
                };

        assertThat(providerWith(broken).reobfTiny()).isEmpty();

        assertThat(errors()).hasSize(1);
        assertThat(errors().get(0)).contains("bundle broke").contains("fallback: launcher broke");
        assertMappingsDirEmpty();
    }

    private PaperMappingsProvider providerWith(ArtifactDownloader custom) {
        return new PaperMappingsProvider(
                new ServerDirectory(serverDir),
                custom,
                pin,
                new PinnedComponent(
                        "minecraft-server",
                        URI.create("https://mojang.invalid/server.jar"),
                        MOJANG.length,
                        Checksum.sha1("a".repeat(40)),
                        "minecraft_server.jar"),
                ErisSettings.defaults(),
                new PrintStream(console, true, StandardCharsets.UTF_8),
                runner);
    }

    @Test
    void aLocalJarWithAnotherEntryHashFallsBackToTheDownload() throws IOException {
        Path local = serverDir.resolve("my-paper.jar");
        Files.write(
                local,
                TestJars.zipBytes(
                        Map.of(PATCHED_ENTRY, "different".getBytes(StandardCharsets.UTF_8))));

        Optional<Path> file = withLocal("my-paper.jar").reobfTiny();

        assertThat(file.orElseThrow()).hasBinaryContent(TINY);
        assertThat(downloader.requests()).containsExactly(BUNDLE_URI);
        assertThat(lines())
                .anyMatch(l -> l.contains("my-paper.jar") && l.contains("automatic download"));
        assertThat(warnings()).hasSize(1);
        assertThat(local).exists();
    }

    @Test
    void aLocalJarWithNoKnownLayoutOrNotAZipOrMissingFallsBack() throws IOException {
        Files.write(serverDir.resolve("empty.jar"), TestJars.zipBytes(Map.of("x", new byte[] {1})));
        Files.writeString(serverDir.resolve("garbage.jar"), "not a zip");

        for (String name : List.of("empty.jar", "garbage.jar", "missing.jar")) {
            assertThat(withLocal(name).reobfTiny()).isPresent();
            Files.delete(mappingsDir().resolve("reobf.tiny"));
        }

        assertThat(downloader.requests()).hasSize(3);
        assertThat(lines())
                .anyMatch(l ->
                        l.contains("empty.jar")
                                && l.contains(
                                        "has none of the known Paper layouts (patched"
                                                + " server jar, dev-bundle, Paperclip"
                                                + " launcher)"));
    }

    @Test
    void classifyTellsTheFourLayoutsApart() throws IOException {
        Path patched = serverDir.resolve("a.jar");
        Files.write(patched, TestJars.zipBytes(Map.of(PATCHED_ENTRY, TINY)));
        Path dev = serverDir.resolve("b.zip");
        Files.write(dev, bundle);
        Path paperclip = serverDir.resolve("c.jar");
        Files.write(paperclip, launcher);
        // patches.list but another Main-Class is not a Paperclip launcher.
        Path lookalike = serverDir.resolve("d.jar");
        Files.write(lookalike, TestJars.zipBytes(Map.of("META-INF/patches.list", new byte[] {1})));

        assertThat(PaperMappingsProvider.classify(patched))
                .isEqualTo(PaperMappingsProvider.Layout.PATCHED_JAR);
        assertThat(PaperMappingsProvider.classify(dev))
                .isEqualTo(PaperMappingsProvider.Layout.DEV_BUNDLE);
        assertThat(PaperMappingsProvider.classify(paperclip))
                .isEqualTo(PaperMappingsProvider.Layout.LAUNCHER);
        assertThat(PaperMappingsProvider.classify(lookalike))
                .isEqualTo(PaperMappingsProvider.Layout.NONE);
    }

    @Test
    void aRealChildProcessLauncherEndToEnd() throws IOException {
        Path jar = TestJars.fakeLauncher(serverDir, "real-launcher", TINY, 0, false);
        PaperMappingsProvider provider =
                new PaperMappingsProvider(
                        new ServerDirectory(serverDir),
                        downloader,
                        pin,
                        new PinnedComponent(
                                "minecraft-server",
                                URI.create("https://mojang.invalid/server.jar"),
                                MOJANG.length,
                                Checksum.sha1("a".repeat(40)),
                                "minecraft_server.jar"),
                        new ErisSettings(true, true, Optional.of(jar.getFileName().toString())),
                        new PrintStream(console, true, StandardCharsets.UTF_8));

        assertThat(provider.reobfTiny().orElseThrow()).hasBinaryContent(TINY);

        assertThat(downloader.requests()).isEmpty();
        assertMappingsDirHoldsOnlyTheResult();
    }

    // ---- leftovers -------------------------------------------------------------------------

    @Test
    void staleWorkDirectoriesAndArchivesAreRemovedAndOtherFilesKept() throws IOException {
        Path stale = Files.createDirectories(mappingsDir().resolve("work-deadbeef/cache"));
        Files.writeString(stale.resolve("x.jar"), "x");
        Files.writeString(mappingsDir().resolve("paper-dev-bundle-1.21.1-99.zip"), "x");
        Files.writeString(mappingsDir().resolve("paper-dev-bundle-1.21.1-128.zip.eris-tmp"), "x");
        Files.writeString(mappingsDir().resolve("paper-1.21.1-133.jar"), "x");
        Files.writeString(mappingsDir().resolve("reobf.tiny.eris-tmp"), "x");
        Files.writeString(mappingsDir().resolve("notes.txt"), "keep me");
        Files.createDirectories(mappingsDir().resolve("workshop"));

        assertThat(provider().reobfTiny()).isPresent();

        try (Stream<Path> files = Files.list(mappingsDir())) {
            assertThat(files.map(p -> p.getFileName().toString()))
                    .containsExactlyInAnyOrder("reobf.tiny", "notes.txt", "workshop");
        }
    }

    // ---- helpers ---------------------------------------------------------------------------

    private static PinnedEntry withoutLauncher(PinnedEntry entry) {
        return new PinnedEntry(entry.archive(), entry.entry(), entry.entryChecksum());
    }

    private static PinnedComponent componentFor(byte[] bytes, URI source) {
        return new PinnedComponent(
                "paper-mappings-launcher",
                source,
                bytes.length,
                Checksum.sha256(sha256(bytes)),
                ".eris/mappings/paper-1.21.1-133.jar");
    }

    private static PinnedEntry pinFor(
            byte[] zip, byte[] entry, URI source, Optional<PinnedComponent> launcher) {
        return pinFor(zip, entry, source, launcher, Checksum.sha256(sha256(entry)));
    }

    private static PinnedEntry pinFor(
            byte[] zip,
            byte[] entry,
            URI source,
            Optional<PinnedComponent> launcher,
            Checksum entryChecksum) {
        return new PinnedEntry(
                new PinnedComponent(
                        "paper-mappings-source",
                        source,
                        zip.length,
                        Checksum.sha256(sha256(zip)),
                        ".eris/mappings/paper-dev-bundle-1.21.1-128.zip"),
                BUNDLE_ENTRY,
                entryChecksum,
                launcher);
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Same length, one byte different. */
    private static byte[] flipped(byte[] bytes) {
        byte[] copy = bytes.clone();
        copy[copy.length - 1] ^= 1;
        return copy;
    }
}

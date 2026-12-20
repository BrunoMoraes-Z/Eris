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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The on-demand Spigot mappings (ADR-017): fake transport, synthetic jars, no real Paper. */
class PaperMappingsProviderTest {

    private static final String ENTRY = "META-INF/mappings/reobf.tiny";
    private static final byte[] TINY =
            "tiny\t2\t0\tmojang+yarn\tspigot\n".getBytes(StandardCharsets.UTF_8);
    private static final URI PAPER_URI = URI.create("https://paper.invalid/paper.jar");

    @TempDir Path serverDir;

    private final FakeArtifactDownloader downloader = new FakeArtifactDownloader();
    private final ByteArrayOutputStream console = new ByteArrayOutputStream();
    private byte[] paperJar;
    private PinnedEntry pin;

    @BeforeEach
    void setUp() throws IOException {
        paperJar = TestJars.zipBytes(Map.of(ENTRY, TINY, "other.txt", new byte[] {1}));
        downloader.serve(PAPER_URI, paperJar);
        pin = pinFor(paperJar, TINY, PAPER_URI);
    }

    private PaperMappingsProvider provider(ErisSettings settings) {
        return new PaperMappingsProvider(
                new ServerDirectory(serverDir),
                downloader,
                pin,
                settings,
                new PrintStream(console, true, StandardCharsets.UTF_8));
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

    @Test
    void constructingAndNotCallingTouchesNothing() {
        provider();

        assertThat(downloader.requests()).isEmpty();
        assertThat(serverDir.resolve(".eris")).doesNotExist();
        assertThat(lines()).isEmpty();
    }

    @Test
    void downloadsExtractsTheEntryAndDeletesTheJar() throws IOException {
        Optional<Path> file = provider().reobfTiny();

        assertThat(file).contains(mappingsDir().resolve("reobf.tiny"));
        assertThat(file.orElseThrow()).hasBinaryContent(TINY);
        assertThat(downloader.requests()).containsExactly(PAPER_URI);
        try (var files = Files.list(mappingsDir())) {
            assertThat(files.map(p -> p.getFileName().toString())).containsExactly("reobf.tiny");
        }
        assertThat(warnings()).hasSize(1);
        assertThat(warnings().get(0))
                .contains("PaperMC")
                .contains("paper.invalid")
                .contains(pin.archive().checksum().hex())
                .contains("complete and unmodified")
                .contains("remap-spigot = false");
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
    void anEntryWithAnotherHashIsRefusedAndLeavesNothingBehind() throws IOException {
        byte[] other = "tiny\t2\t0\tother\n".getBytes(StandardCharsets.UTF_8);
        byte[] jar = TestJars.zipBytes(Map.of(ENTRY, other));
        downloader.serve(PAPER_URI, jar);
        pin = new PinnedEntry(pinFor(jar, other, PAPER_URI).archive(), ENTRY, pin.entryChecksum());

        assertThat(provider().reobfTiny()).isEmpty();

        assertThat(mappingsDir().resolve("reobf.tiny")).doesNotExist();
        try (var files = Files.list(mappingsDir())) {
            assertThat(files).isEmpty();
        }
        assertThat(lines()).anyMatch(l -> l.contains("ERROR") && l.contains(ENTRY));
    }

    @Test
    void aJarWithoutTheEntryIsRefused() throws IOException {
        byte[] jar = TestJars.zipBytes(Map.of("other.txt", new byte[] {1}));
        downloader.serve(PAPER_URI, jar);
        pin = new PinnedEntry(pinFor(jar, TINY, PAPER_URI).archive(), ENTRY, pin.entryChecksum());

        assertThat(provider().reobfTiny()).isEmpty();

        assertThat(mappingsDir().resolve("reobf.tiny")).doesNotExist();
        assertThat(lines()).anyMatch(l -> l.contains("no entry"));
    }

    @Test
    void aDownloadThatDoesNotMatchTheArchivePinIsRefused() {
        downloader.serve(PAPER_URI, TestJarsBytes.flipped(paperJar));

        assertThat(provider().reobfTiny()).isEmpty();

        assertThat(mappingsDir().resolve("reobf.tiny")).doesNotExist();
        assertThat(lines()).anyMatch(l -> l.contains("ERROR"));
    }

    @Test
    void aFailedFetchIsNotRetriedInTheSameRun() {
        pin = pinFor(paperJar, TINY, URI.create("https://paper.invalid/missing.jar"));
        PaperMappingsProvider provider = provider();

        assertThat(provider.reobfTiny()).isEmpty();
        assertThat(provider.reobfTiny()).isEmpty();

        assertThat(downloader.requests()).hasSize(1);
    }

    @Test
    void plainHttpIsRefusedWithoutAnyRequest() {
        pin = pinFor(paperJar, TINY, URI.create("http://paper.invalid/paper.jar"));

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

    @Test
    void aLocalJarWithTheRightEntryHashNeedsNoNetwork() throws IOException {
        Path local = serverDir.resolve("my-paper.jar");
        Files.write(local, TestJars.zipBytes(Map.of(ENTRY, TINY, "x", new byte[] {9})));
        ErisSettings settings = new ErisSettings(true, true, Optional.of("my-paper.jar"));

        Optional<Path> file = provider(settings).reobfTiny();

        assertThat(file.orElseThrow()).hasBinaryContent(TINY);
        assertThat(downloader.requests()).isEmpty();
        assertThat(local).exists();
        assertThat(warnings()).hasSize(1);
        assertThat(warnings().get(0)).contains("my-paper.jar").contains("complete and unmodified");
    }

    @Test
    void aLocalJarWithAnotherEntryHashFallsBackToTheDownload() throws IOException {
        Path local = serverDir.resolve("my-paper.jar");
        Files.write(
                local,
                TestJars.zipBytes(Map.of(ENTRY, "different".getBytes(StandardCharsets.UTF_8))));
        ErisSettings settings = new ErisSettings(true, true, Optional.of("my-paper.jar"));

        Optional<Path> file = provider(settings).reobfTiny();

        assertThat(file.orElseThrow()).hasBinaryContent(TINY);
        assertThat(downloader.requests()).containsExactly(PAPER_URI);
        assertThat(lines())
                .anyMatch(l -> l.contains("my-paper.jar") && l.contains("automatic download"));
        assertThat(warnings()).hasSize(1);
        assertThat(local).exists();
    }

    @Test
    void aLocalJarWithoutTheEntryOrThatIsNotAZipFallsBack() throws IOException {
        Files.write(serverDir.resolve("empty.jar"), TestJars.zipBytes(Map.of("x", new byte[] {1})));
        Files.writeString(serverDir.resolve("garbage.jar"), "not a zip");

        for (String name : List.of("empty.jar", "garbage.jar", "missing.jar")) {
            PaperMappingsProvider provider =
                    provider(new ErisSettings(true, true, Optional.of(name)));
            assertThat(provider.reobfTiny()).isPresent();
            Files.delete(mappingsDir().resolve("reobf.tiny"));
        }

        assertThat(downloader.requests()).hasSize(3);
    }

    private static PinnedEntry pinFor(byte[] jar, byte[] entry, URI source) {
        return new PinnedEntry(
                new PinnedComponent(
                        "paper-mappings-source",
                        source,
                        jar.length,
                        Checksum.sha256(sha256(jar)),
                        ".eris/mappings/paper.jar"),
                ENTRY,
                Checksum.sha256(sha256(entry)));
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Same length, one byte different. */
    private static final class TestJarsBytes {
        static byte[] flipped(byte[] bytes) {
            byte[] copy = bytes.clone();
            copy[copy.length - 1] ^= 1;
            return copy;
        }
    }
}

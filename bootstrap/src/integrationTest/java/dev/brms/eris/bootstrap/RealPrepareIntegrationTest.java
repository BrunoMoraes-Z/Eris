// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bootstrap.core.ErisException;
import dev.brms.eris.bootstrap.core.Lock;
import dev.brms.eris.bootstrap.core.LockJson;
import dev.brms.eris.bootstrap.core.ReleaseManifest;
import dev.brms.eris.bootstrap.core.ReleaseManifestJson;
import dev.brms.eris.meta.ErisVersion;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Downloads the real Mojang server jar and NeoForge installer, runs the real installer in a child
 * process and checks the lock. Needs network and several minutes; run with {@code ./gradlew
 * :bootstrap:integrationTest} (not part of {@code check}).
 */
class RealPrepareIntegrationTest {

    @TempDir Path serverDir;

    @Test
    void preparesARealServerDirectoryThenBootsAgainWithoutNetwork() throws IOException {
        ReleaseManifest release =
                ReleaseManifestJson.parse(
                        Files.readString(
                                Path.of(System.getProperty("eris.release.file")),
                                StandardCharsets.UTF_8));
        ByteArrayOutputStream console = new ByteArrayOutputStream();
        PrintStream out = new PrintStream(console, true, StandardCharsets.UTF_8);

        long start = System.nanoTime();
        bootstrap(release, new HttpArtifactDownloader(), out)
                .run(List.of("--eris-prepare-only", "--eris-no-banner"));
        long seconds = (System.nanoTime() - start) / 1_000_000_000L;
        System.out.println(console.toString(StandardCharsets.UTF_8));
        System.out.println("[integration] first prepare took " + seconds + " s");

        Lock lock = LockJson.parse(Files.readString(serverDir.resolve(".eris/lock.json")));
        List<String> paths = lock.files().stream().map(Lock.LockedFile::path).toList();
        System.out.println("[integration] lock covers " + paths.size() + " files");
        assertThat(lock.release()).isEqualTo(release.fingerprint());
        assertThat(paths)
                .contains(
                        "libraries/net/neoforged/neoforge/21.1.268/unix_args.txt",
                        "libraries/net/neoforged/neoforge/21.1.268/win_args.txt",
                        release.serverJar().relativePath());
        assertThat(paths).anyMatch(p -> p.contains("bootstraplauncher-2.0.2.jar"));
        assertThat(serverDir.resolve(release.serverJar().relativePath()))
                .hasSize(release.serverJar().size());

        // Second boot: nothing may touch the network, and a full verification must pass.
        ArtifactDownloader forbidden =
                (source, target, maxBytes) -> {
                    throw new AssertionError("The second boot used the network: " + source);
                };
        bootstrap(release, forbidden, out).run(List.of("--eris-verify", "--eris-no-banner"));

        // A corrupted file is detected with its own exit code.
        Path args = serverDir.resolve("libraries/net/neoforged/neoforge/21.1.268/unix_args.txt");
        Files.writeString(args, Files.readString(args) + "# tampered\n");
        assertThatThrownBy(() ->
                        bootstrap(release, forbidden, out)
                                .run(List.of("--eris-verify", "--eris-no-banner")))
                .isInstanceOf(ErisException.ChecksumMismatch.class);
    }

    private Bootstrap bootstrap(
            ReleaseManifest release, ArtifactDownloader downloader, PrintStream out) {
        return new Bootstrap(
                release,
                serverDir,
                downloader,
                new ProcessInstallerRunner(),
                List.of(),
                java.util.Optional.empty(),
                new ErisVersion("integration"),
                Runtime.version().feature(),
                Clock.systemUTC(),
                out);
    }
}

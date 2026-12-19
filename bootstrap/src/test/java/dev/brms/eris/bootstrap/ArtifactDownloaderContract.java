// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bootstrap.core.ErisException;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Behaviour every {@link ArtifactDownloader} must have; run against the fake and the real one. */
abstract class ArtifactDownloaderContract {

    @TempDir Path tmp;

    abstract ArtifactDownloader downloader();

    /** Makes {@code bytes} available at the returned URI. */
    abstract URI serve(String path, byte[] bytes);

    /** A URI nothing serves. */
    abstract URI unknown();

    @Test
    void writesTheServedBytesToTheTarget() throws IOException {
        byte[] bytes = "hello contract".getBytes(StandardCharsets.UTF_8);
        URI uri = serve("/a.bin", bytes);
        Path target = tmp.resolve("a.bin");

        downloader().download(uri, target, 1024);

        assertThat(target).hasBinaryContent(bytes);
    }

    @Test
    void replacesAnExistingTarget() throws IOException {
        byte[] bytes = "new".getBytes(StandardCharsets.UTF_8);
        URI uri = serve("/b.bin", bytes);
        Path target = tmp.resolve("b.bin");
        Files.writeString(target, "old content that is longer");

        downloader().download(uri, target, 1024);

        assertThat(target).hasBinaryContent(bytes);
    }

    @Test
    void unknownSourceFailsWithNetworkFailureAndLeavesNoFile() {
        Path target = tmp.resolve("missing.bin");

        assertThatThrownBy(() -> downloader().download(unknown(), target, 1024))
                .isInstanceOf(ErisException.NetworkFailure.class);
        assertThat(target).doesNotExist();
    }

    @Test
    void bodyLongerThanTheLimitIsRejectedAndLeavesNoFile() {
        URI uri = serve("/big.bin", new byte[100]);
        Path target = tmp.resolve("big.bin");

        assertThatThrownBy(() -> downloader().download(uri, target, 10))
                .isInstanceOf(ErisException.NetworkFailure.class);
        assertThat(target).doesNotExist();
    }

    @Test
    void bodyExactlyAtTheLimitIsAccepted() {
        URI uri = serve("/exact.bin", new byte[10]);
        Path target = tmp.resolve("exact.bin");

        downloader().download(uri, target, 10);

        assertThat(target).hasSize(10);
    }
}

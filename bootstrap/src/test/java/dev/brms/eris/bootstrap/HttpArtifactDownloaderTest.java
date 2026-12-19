// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import dev.brms.eris.bootstrap.core.ErisException;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The real downloader against a local HTTP server. */
class HttpArtifactDownloaderTest extends ArtifactDownloaderContract {

    private HttpServer server;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Override
    ArtifactDownloader downloader() {
        return new HttpArtifactDownloader();
    }

    @Override
    URI serve(String path, byte[] bytes) {
        server.createContext(
                path,
                exchange -> {
                    exchange.sendResponseHeaders(200, bytes.length);
                    try (OutputStream body = exchange.getResponseBody()) {
                        body.write(bytes);
                    }
                });
        return base().resolve(path);
    }

    @Override
    URI unknown() {
        return base().resolve("/nothing-here");
    }

    @Test
    void chunkedBodyWithoutContentLengthIsCutOffAtTheLimit(@TempDir Path dir) {
        server.createContext(
                "/chunked",
                exchange -> {
                    exchange.sendResponseHeaders(200, 0); // Chunked: no Content-Length.
                    try (OutputStream body = exchange.getResponseBody()) {
                        body.write(new byte[100_000]);
                    } catch (IOException ignored) {
                        // The client hangs up once the limit is exceeded.
                    }
                });
        Path target = dir.resolve("chunked.bin");

        assertThatThrownBy(() ->
                        new HttpArtifactDownloader()
                                .download(base().resolve("/chunked"), target, 1000))
                .isInstanceOf(ErisException.NetworkFailure.class);
        assertThat(target).doesNotExist();
        assertThat(dir).isEmptyDirectory();
    }

    private URI base() {
        try {
            return new URI(
                    "http", null, "127.0.0.1", server.getAddress().getPort(), "/", null, null);
        } catch (java.net.URISyntaxException e) {
            throw new UncheckedIOException(new IOException(e));
        }
    }
}

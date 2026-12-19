// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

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

    private URI base() {
        try {
            return new URI(
                    "http", null, "127.0.0.1", server.getAddress().getPort(), "/", null, null);
        } catch (java.net.URISyntaxException e) {
            throw new UncheckedIOException(new IOException(e));
        }
    }
}

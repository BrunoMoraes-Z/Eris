// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.buildlogic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PinnedDownloadTest {

    private static final byte[] BODY = "the pinned jar".getBytes(StandardCharsets.UTF_8);

    @TempDir Path root;

    private final AtomicInteger requests = new AtomicInteger();
    private int failures;
    private byte[] served = BODY;
    private HttpServer server;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext(
                "/a.jar",
                exchange -> {
                    if (requests.incrementAndGet() <= failures) {
                        exchange.sendResponseHeaders(503, -1);
                    } else {
                        exchange.sendResponseHeaders(200, served.length);
                        exchange.getResponseBody().write(served);
                    }
                    exchange.close();
                });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private Path target() {
        return root.resolve("cache/a.jar");
    }

    private void fetch() throws Exception {
        String sha =
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(BODY));
        URI uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/a.jar");
        PinnedDownload.fetch(uri, target(), sha, "test", 3, Duration.ofMillis(1));
    }

    @Test
    void aFailedDownloadIsRetried() throws Exception {
        failures = 2;

        fetch();

        assertThat(target()).hasBinaryContent(BODY);
        assertThat(requests).hasValue(3);
    }

    @Test
    void theAttemptsAreBounded() {
        failures = 100;

        assertThatThrownBy(this::fetch).hasMessageContaining("in 3 attempts");

        assertThat(requests).hasValue(3);
        assertThat(target()).doesNotExist();
        assertThat(root.resolve("cache/a.jar.part")).doesNotExist();
    }

    @Test
    void wrongBytesAreNeverInstalled() {
        served = "something else".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(this::fetch).hasMessageContaining("SHA-256 mismatch");

        assertThat(target()).doesNotExist();
        assertThat(root.resolve("cache/a.jar.part")).doesNotExist();
    }

    @Test
    void aMatchingFileIsNotDownloadedAndAChangedOneIsReplaced() throws Exception {
        fetch();
        fetch();
        assertThat(requests).hasValue(1);

        Files.writeString(target(), "tampered");
        fetch();

        assertThat(target()).hasBinaryContent(BODY);
        assertThat(requests).hasValue(2);
    }
}

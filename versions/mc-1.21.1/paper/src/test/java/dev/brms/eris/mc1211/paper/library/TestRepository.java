// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.library;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/**
 * A Maven repository on 127.0.0.1 backed by a directory (the fixture libraries). It records every
 * request path, can hide checksum files, and can stall: the tests need no network.
 */
final class TestRepository implements AutoCloseable {

    private final HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private volatile Predicate<String> hidden = path -> false;
    private volatile long stallMillis;

    TestRepository(Path root) throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> handle(root, exchange));
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** Request paths seen so far. */
    List<String> requests() {
        return requests;
    }

    /** Answers 404 for the paths that match. */
    void hide(Predicate<String> predicate) {
        this.hidden = predicate;
    }

    /** Waits this long before answering any request. */
    void stall(long millis) {
        this.stallMillis = millis;
    }

    private void handle(Path root, HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        requests.add(path);
        try {
            if (stallMillis > 0) {
                Thread.sleep(stallMillis);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        Path file = root.resolve(path.substring(1)).normalize();
        if (hidden.test(path) || !file.startsWith(root) || !Files.isRegularFile(file)) {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
            return;
        }
        byte[] body = Files.readAllBytes(file);
        exchange.sendResponseHeaders(
                200, "HEAD".equals(exchange.getRequestMethod()) ? -1 : body.length);
        if (!"HEAD".equals(exchange.getRequestMethod())) {
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        }
        exchange.close();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}

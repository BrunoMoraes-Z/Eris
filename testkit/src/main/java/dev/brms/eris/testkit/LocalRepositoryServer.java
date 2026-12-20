// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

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
import java.util.concurrent.Executors;

/**
 * A Maven repository on {@code 127.0.0.1} backed by a directory, so plugin library tests need no
 * network (ADR-026). It is plain HTTP on purpose: Paper's {@code libraries.list} has no {@code
 * maven-resolver-transport-file}, so a {@code file://} repository would fail on the reference
 * server. It records the paths asked for and can delay every answer to look stalled.
 */
public final class LocalRepositoryServer implements AutoCloseable {

    private final HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private volatile long delayMillis;
    private volatile java.util.function.Predicate<String> delayed = path -> true;

    public LocalRepositoryServer(Path root) throws IOException {
        Path base = root.toAbsolutePath().normalize();
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> handle(base, exchange));
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
    }

    /** {@code http://127.0.0.1:<port>}, no trailing slash. */
    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** The paths requested so far, in arrival order. */
    public List<String> requests() {
        return requests;
    }

    /** Waits this long before answering each request (0 to stop). */
    public void delay(long millis) {
        this.delayMillis = millis;
    }

    /** Waits {@code millis} before answering only the requests whose path matches. */
    public void delay(long millis, java.util.function.Predicate<String> paths) {
        this.delayMillis = millis;
        this.delayed = paths;
    }

    private void handle(Path root, HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        requests.add(path);
        try {
            if (delayMillis > 0 && delayed.test(path)) {
                Thread.sleep(delayMillis);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        Path file = root.resolve(path.substring(1)).normalize();
        if (!file.startsWith(root) || !Files.isRegularFile(file)) {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
            return;
        }
        byte[] body = Files.readAllBytes(file);
        boolean head = "HEAD".equals(exchange.getRequestMethod());
        exchange.sendResponseHeaders(200, head ? -1 : body.length);
        if (!head) {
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

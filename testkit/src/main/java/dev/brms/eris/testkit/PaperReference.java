// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

/**
 * The pinned Paper build used as the reference of the differential tests (ADR-011, tier C: a
 * black-box comparison, never a source). The build number, the size and the SHA-256 are pinned in
 * {@code fixtures/paper-reference.properties}; the jar is downloaded into the test cache, verified
 * on every use, and never committed or redistributed. The Paper EULA is accepted only in the
 * gitignored test directories, the same rule as for Eris ({@link TestEnvironment#workRoot()}).
 */
public final class PaperReference {

    private static final String PIN = "/fixtures/paper-reference.properties";
    private static Path preparedBase;

    private final String minecraft;
    private final int build;
    private final String sha256;
    private final String url;

    private PaperReference(Properties pin) {
        this.minecraft = pin.getProperty("minecraft");
        this.build = Integer.parseInt(pin.getProperty("build"));
        this.sha256 = pin.getProperty("sha256");
        this.url = pin.getProperty("url");
    }

    /** The pinned build. */
    public static PaperReference pinned() throws IOException {
        Properties pin = new Properties();
        try (InputStream in = PaperReference.class.getResourceAsStream(PIN)) {
            if (in == null) {
                throw new IllegalStateException("Missing resource " + PIN);
            }
            pin.load(in);
        }
        return new PaperReference(pin);
    }

    public String minecraftVersion() {
        return minecraft;
    }

    public int build() {
        return build;
    }

    public String sha256() {
        return sha256;
    }

    /** The jar in the test cache, downloaded when missing or when its hash is wrong. */
    public Path jar() throws IOException, InterruptedException {
        Path cache = Files.createDirectories(TestEnvironment.workRoot().resolve("cache/paper"));
        Path cached = cache.resolve("paper-" + minecraft + "-" + build + ".jar");
        if (Files.isRegularFile(cached) && sha256(cached).equals(sha256)) {
            return cached;
        }
        Path temp = cached.resolveSibling(cached.getFileName() + ".part");
        HttpClient client =
                HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .connectTimeout(Duration.ofSeconds(30))
                        .build();
        HttpRequest request =
                HttpRequest.newBuilder(URI.create(url))
                        .header("User-Agent", "eris-testkit (development test harness)")
                        .timeout(Duration.ofMinutes(5))
                        .build();
        HttpResponse<Path> response = client.send(request, HttpResponse.BodyHandlers.ofFile(temp));
        if (response.statusCode() != 200) {
            Files.deleteIfExists(temp);
            throw new IOException("HTTP " + response.statusCode() + " for " + url);
        }
        String actual = sha256(temp);
        if (!actual.equals(sha256)) {
            Files.deleteIfExists(temp);
            throw new IOException(
                    "SHA-256 mismatch for the Paper reference build "
                            + build
                            + ": expected "
                            + sha256
                            + ", got "
                            + actual);
        }
        Files.move(temp, cached, StandardCopyOption.REPLACE_EXISTING);
        return cached;
    }

    /**
     * A directory holding the jar and what Paper's launcher unpacks on its first run (the vanilla
     * server jar is fetched from Mojang by Paper itself, and patched). Prepared once per Gradle run
     * with {@code -Dpaperclip.patchonly=true}, which makes the launcher exit after patching.
     */
    public synchronized Path preparedBase() throws IOException, InterruptedException {
        if (preparedBase != null) {
            return preparedBase;
        }
        Path base = TestEnvironment.workRoot().resolve("paper-base");
        Files.createDirectories(base);
        Files.copy(jar(), base.resolve("paper.jar"), StandardCopyOption.REPLACE_EXISTING);
        Process process =
                new ProcessBuilder(
                                TestEnvironment.java().toString(),
                                "-Dpaperclip.patchonly=true",
                                "-jar",
                                "paper.jar")
                        .directory(base.toFile())
                        .redirectErrorStream(true)
                        .redirectOutput(base.resolve("prepare.log").toFile())
                        .start();
        if (!process.waitFor(15, TimeUnit.MINUTES)) {
            process.destroyForcibly().waitFor();
            failedPrepare(base);
            throw new IllegalStateException("Preparing Paper timed out");
        }
        if (process.exitValue() != 0) {
            int exit = process.exitValue();
            String log = Files.readString(base.resolve("prepare.log"));
            failedPrepare(base);
            throw new IllegalStateException(
                    "Preparing Paper failed with exit code " + exit + ":\n" + log);
        }
        preparedBase = base;
        return base;
    }

    /** Removes a half-prepared base so the next run starts clean instead of reusing it. */
    private static void failedPrepare(Path base) throws IOException {
        TestEnvironment.deleteRecursively(base);
    }

    /**
     * A fresh Paper server directory with the EULA accepted (test directories only) and the same
     * {@code server.properties} the Eris test servers get.
     */
    public Path newServer(String name, Map<String, String> properties)
            throws IOException, InterruptedException {
        Path base = preparedBase();
        Path directory = TestEnvironment.workRoot().resolve("servers").resolve(name);
        TestEnvironment.deleteRecursively(directory);
        TestEnvironment.copy(base, directory);
        TestEnvironment.writeServerProperties(directory, properties);
        Files.writeString(directory.resolve("eula.txt"), "eula=true\n");
        return directory;
    }

    /** The command line that starts the Paper server in {@code directory}. */
    public List<String> command() {
        List<String> command = new ArrayList<>();
        command.add(TestEnvironment.java().toString());
        command.addAll(TestEnvironment.baseJvmArgs());
        // Paper's console appender builds a JLine terminal on the logging thread; its Jansi
        // isatty call has been seen to hang (RUNNABLE in native code) under piped stdio on
        // Windows, which blocks the shutdown hook so the server never exits. The property
        // (TerminalConsoleAppender.JLINE_OVERRIDE_PROPERTY, read from the library's class) makes it
        // read the console without JLine; the harness never had a terminal anyway.
        command.add("-Dterminal.jline=false");
        command.addAll(List.of("-jar", "paper.jar", "nogui"));
        return command;
    }

    /** Lower-case hex SHA-256 of a file. */
    public static String sha256(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[1 << 16];
            int read;
            while ((read = in.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

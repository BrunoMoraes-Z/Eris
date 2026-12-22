// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * The pinned mod set used for stress boots. Each entry is a Modrinth project version with the file
 * URL and the SHA-512 Modrinth reports; jars are downloaded into a cache and verified, never
 * checked in.
 */
public final class ModFixtures {

    /** The checked-in list, relative to the class path. */
    public static final String STRESS_SET = "/fixtures/stress-mods.tsv";

    /** Mods that reach into game members Eris also touches, relative to the class path. */
    public static final String CONFLICT_SET = "/fixtures/conflict-mods.tsv";

    private static final String CDN_PREFIX = "https://cdn.modrinth.com/";

    /**
     * One pinned file.
     *
     * @param project Modrinth project slug
     * @param versionId Modrinth version id
     * @param versionNumber human readable version
     * @param fileName name of the jar
     * @param url download URL (Modrinth CDN only)
     * @param size size in bytes
     * @param sha512 lower-case hex SHA-512 of the jar
     * @param role why it is in the set ({@code mod} or {@code library})
     */
    public record Mod(
            String project,
            String versionId,
            String versionNumber,
            String fileName,
            String url,
            long size,
            String sha512,
            String role) {

        public Mod {
            if (!url.startsWith(CDN_PREFIX)) {
                throw new IllegalArgumentException("Mod files must come from " + CDN_PREFIX);
            }
            if (!fileName.matches("[A-Za-z0-9._+()\\- ]+\\.jar")) {
                throw new IllegalArgumentException("Unsafe file name: " + fileName);
            }
            if (!sha512.matches("[0-9a-f]{128}")) {
                throw new IllegalArgumentException("Invalid SHA-512 for " + project);
            }
        }
    }

    private final List<Mod> mods;

    private ModFixtures(List<Mod> mods) {
        this.mods = List.copyOf(mods);
    }

    /** Parses a fixture list. */
    public static ModFixtures parse(String text) {
        List<Mod> mods = new ArrayList<>();
        for (String line : text.split("\\R")) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] f = line.split("\t", -1);
            if (f.length != 8) {
                throw new IllegalArgumentException("Expected 8 tab separated fields: " + line);
            }
            mods.add(new Mod(f[0], f[1], f[2], f[3], f[4], Long.parseLong(f[5]), f[6], f[7]));
        }
        return new ModFixtures(mods);
    }

    /** Loads the checked-in stress set. */
    public static ModFixtures stressSet() throws IOException {
        return load(STRESS_SET);
    }

    /** Loads the checked-in conflict set. */
    public static ModFixtures conflictSet() throws IOException {
        return load(CONFLICT_SET);
    }

    private static ModFixtures load(String resource) throws IOException {
        try (InputStream in = ModFixtures.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("Missing resource " + resource);
            }
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    public List<Mod> mods() {
        return mods;
    }

    /**
     * Makes every jar available in {@code cache}, downloading and hash-checking what is missing or
     * wrong, and copies them into {@code modsDir}.
     */
    public void install(Path cache, Path modsDir) throws IOException, InterruptedException {
        Files.createDirectories(cache);
        Files.createDirectories(modsDir);
        HttpClient client =
                HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .connectTimeout(Duration.ofSeconds(30))
                        .build();
        for (Mod mod : mods) {
            Path cached = cache.resolve(mod.sha512().substring(0, 16) + "-" + mod.fileName());
            if (!Files.isRegularFile(cached) || !sha512(cached).equals(mod.sha512())) {
                download(client, mod, cached);
            }
            Files.copy(
                    cached, modsDir.resolve(mod.fileName()), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void download(HttpClient client, Mod mod, Path target)
            throws IOException, InterruptedException {
        Path temp = target.resolveSibling(target.getFileName() + ".part");
        HttpRequest request =
                HttpRequest.newBuilder(URI.create(mod.url()))
                        .header("User-Agent", "eris-testkit (development test harness)")
                        .timeout(Duration.ofMinutes(5))
                        .build();
        HttpResponse<Path> response = client.send(request, HttpResponse.BodyHandlers.ofFile(temp));
        if (response.statusCode() != 200) {
            Files.deleteIfExists(temp);
            throw new IOException("HTTP " + response.statusCode() + " for " + mod.url());
        }
        String actual = sha512(temp);
        if (!actual.equals(mod.sha512())) {
            Files.deleteIfExists(temp);
            throw new IOException(
                    "SHA-512 mismatch for "
                            + mod.fileName()
                            + ": expected "
                            + mod.sha512()
                            + ", got "
                            + actual);
        }
        Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
    }

    /** Lower-case hex SHA-512 of a file. */
    public static String sha512(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-512");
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

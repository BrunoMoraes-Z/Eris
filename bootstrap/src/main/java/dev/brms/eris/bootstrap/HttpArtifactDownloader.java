// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.ErisException;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;

/** Real {@link ArtifactDownloader} backed by {@link HttpClient}. */
public final class HttpArtifactDownloader implements ArtifactDownloader {

    private final HttpClient client;

    public HttpArtifactDownloader() {
        this.client =
                HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .connectTimeout(Duration.ofSeconds(20))
                        .build();
    }

    @Override
    public void download(URI source, Path target) {
        HttpRequest request =
                HttpRequest.newBuilder(source)
                        .timeout(Duration.ofMinutes(10))
                        .header("User-Agent", "eris-bootstrap")
                        .GET()
                        .build();
        Path partial = target.resolveSibling(target.getFileName() + ".tmp");
        try {
            HttpResponse<InputStream> response =
                    client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                if (response.statusCode() != 200) {
                    throw new ErisException.NetworkFailure(
                            "Download of " + source + " failed: HTTP " + response.statusCode(),
                            null);
                }
                Files.copy(body, partial, StandardCopyOption.REPLACE_EXISTING);
            }
            Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new ErisException.NetworkFailure("Download of " + source + " failed: " + e, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ErisException.NetworkFailure("Download of " + source + " interrupted", e);
        } finally {
            try {
                Files.deleteIfExists(partial);
            } catch (IOException ignored) {
                // Nothing useful to do; the file is in the cache directory and harmless.
            }
        }
    }
}

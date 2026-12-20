// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.ErisException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** In-memory {@link ArtifactDownloader}: serves scripted bytes and records requests. */
class FakeArtifactDownloader implements ArtifactDownloader {

    private final Map<URI, byte[]> content = new ConcurrentHashMap<>();
    private final List<URI> requests = new CopyOnWriteArrayList<>();

    void serve(URI source, byte[] bytes) {
        content.put(source, bytes);
    }

    void remove(URI source) {
        content.remove(source);
    }

    List<URI> requests() {
        return List.copyOf(requests);
    }

    @Override
    public void download(URI source, Path target, long maxBytes) {
        requests.add(source);
        byte[] bytes = content.get(source);
        if (bytes == null) {
            throw new ErisException.NetworkFailure(
                    "Download of " + source + " failed: HTTP 404", null);
        }
        if (bytes.length > maxBytes) {
            throw new ErisException.NetworkFailure(
                    "Download of " + source + " failed: more than " + maxBytes + " bytes", null);
        }
        try {
            Files.write(target, bytes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

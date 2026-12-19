// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import java.net.URI;

class FakeArtifactDownloaderTest extends ArtifactDownloaderContract {

    private final FakeArtifactDownloader fake = new FakeArtifactDownloader();

    @Override
    ArtifactDownloader downloader() {
        return fake;
    }

    @Override
    URI serve(String path, byte[] bytes) {
        URI uri = URI.create("https://fake.invalid" + path);
        fake.serve(uri, bytes);
        return uri;
    }

    @Override
    URI unknown() {
        return URI.create("https://fake.invalid/unknown");
    }
}

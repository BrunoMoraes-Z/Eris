// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.ErisException;
import dev.brms.eris.bootstrap.core.ReleaseManifest;
import dev.brms.eris.bootstrap.core.ReleaseManifestJson;
import dev.brms.eris.bootstrap.core.ServerLauncher;
import dev.brms.eris.meta.ErisVersion;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

/** Entry point of the Eris jar ({@code java -jar eris-1.21.1-x.y.z.jar nogui}). */
public final class Main {

    /** Class path resource that holds the release data (see {@code release.json}). */
    public static final String RELEASE_RESOURCE = "eris-release.json";

    private Main() {}

    public static void main(String[] args) {
        try {
            Bootstrap bootstrap =
                    new Bootstrap(
                            loadRelease(),
                            Path.of("").toAbsolutePath(),
                            new HttpArtifactDownloader(),
                            new ProcessInstallerRunner(),
                            launchers(),
                            ErisVersion.current(),
                            Runtime.version().feature(),
                            Clock.systemUTC(),
                            System.out);
            bootstrap.run(List.of(args));
        } catch (ErisException e) {
            System.err.println("[Eris] Error " + e.exitCode() + ": " + e.getMessage());
            if (e.getCause() != null && System.getProperty("eris.debug") != null) {
                e.getCause().printStackTrace();
            }
            System.exit(e.exitCode());
        }
    }

    static ReleaseManifest loadRelease() {
        try (InputStream in = Main.class.getClassLoader().getResourceAsStream(RELEASE_RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException(
                        "Missing resource '" + RELEASE_RESOURCE + "' (corrupted jar?)");
            }
            return ReleaseManifestJson.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Iterable<ServerLauncher> launchers() {
        // Resolved lazily so a broken provider is reported by the flow, not at class load.
        return () -> {
            List<ServerLauncher> all = new ArrayList<>();
            ServiceLoader.load(ServerLauncher.class).forEach(all::add);
            return all.iterator();
        };
    }
}

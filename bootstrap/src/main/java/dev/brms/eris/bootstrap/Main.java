// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.Checksum;
import dev.brms.eris.bootstrap.core.ErisException;
import dev.brms.eris.bootstrap.core.ReleaseManifest;
import dev.brms.eris.bootstrap.core.ReleaseManifestJson;
import dev.brms.eris.bootstrap.core.ServerLauncher;
import dev.brms.eris.meta.ErisVersion;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.ServiceLoader;

/** Entry point of the Eris jar ({@code java -jar eris-1.21.1-x.y.z.jar nogui}). */
public final class Main {

    /** Class path resource that holds the release data (see {@code release.json}). */
    public static final String RELEASE_RESOURCE = "eris-release.json";

    /** Class path resource of the embedded spark jar; its hash is pinned in the release data. */
    public static final String SPARK_RESOURCE = "eris-spark.jar";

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
                            loadPlatform(),
                            loadSpark(),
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

    /** The embedded platform, or empty when this jar was built without one. */
    static Optional<EmbeddedPlatform> loadPlatform() {
        return loadPlatform(Main.class.getClassLoader());
    }

    static Optional<EmbeddedPlatform> loadPlatform(ClassLoader loader) {
        try (InputStream in = loader.getResourceAsStream(EmbeddedPlatform.PROPERTIES_RESOURCE)) {
            if (in == null || loader.getResource(EmbeddedPlatform.JAR_RESOURCE) == null) {
                return Optional.empty();
            }
            Properties properties = new Properties();
            properties.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            return Optional.of(
                    new EmbeddedPlatform(
                            properties.getProperty("version", ""),
                            Checksum.sha256(properties.getProperty("sha256", "")),
                            () -> {
                                InputStream jar =
                                        loader.getResourceAsStream(EmbeddedPlatform.JAR_RESOURCE);
                                if (jar == null) {
                                    throw new IOException("Missing resource eris-platform.jar");
                                }
                                return jar;
                            }));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The embedded spark jar (ADR-021), or empty when this jar was built without one. */
    static Optional<EmbeddedPlatform.Content> loadSpark() {
        ClassLoader loader = Main.class.getClassLoader();
        if (loader.getResource(SPARK_RESOURCE) == null) {
            return Optional.empty();
        }
        return Optional.of(
                () -> {
                    InputStream jar = loader.getResourceAsStream(SPARK_RESOURCE);
                    if (jar == null) {
                        throw new IOException("Missing resource " + SPARK_RESOURCE);
                    }
                    return jar;
                });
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

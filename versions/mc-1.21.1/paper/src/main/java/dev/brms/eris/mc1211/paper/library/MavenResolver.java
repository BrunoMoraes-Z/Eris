// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.library;

import dev.brms.eris.plugin.loader.LibraryConfig;
import dev.brms.eris.plugin.loader.LibraryCoordinates;
import dev.brms.eris.plugin.loader.LibraryResolutionException;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.apache.maven.repository.internal.MavenRepositorySystemUtils;
import org.eclipse.aether.DefaultRepositorySystemSession;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.collection.CollectRequest;
import org.eclipse.aether.connector.basic.BasicRepositoryConnectorFactory;
import org.eclipse.aether.graph.Dependency;
import org.eclipse.aether.impl.DefaultServiceLocator;
import org.eclipse.aether.repository.LocalRepository;
import org.eclipse.aether.repository.RemoteRepository;
import org.eclipse.aether.resolution.ArtifactResult;
import org.eclipse.aether.resolution.DependencyRequest;
import org.eclipse.aether.resolution.DependencyResolutionException;
import org.eclipse.aether.resolution.DependencyResult;
import org.eclipse.aether.spi.connector.RepositoryConnectorFactory;
import org.eclipse.aether.spi.connector.transport.TransporterFactory;
import org.eclipse.aether.transfer.AbstractTransferListener;
import org.eclipse.aether.transfer.TransferEvent;
import org.eclipse.aether.transport.http.HttpTransporterFactory;

/**
 * The one place Eris talks to Maven Resolver (ADR-026). It sets up the same chain Paper does for
 * {@code libraries:} and for {@code MavenLibraryResolver}: the basic connector over the HTTP
 * transport, the {@code fail} checksum policy and transitive resolution (Paper 1.21.1 {@code
 * org.bukkit.plugin.java.LibraryLoader}), and adds what the operator decides in {@code
 * config/eris/libraries.toml}: the local repository under {@code .eris/plugin-libraries}, a mirror
 * for Maven Central, the timeouts, the offline switch and the plain-HTTP switch.
 *
 * <p>Nothing here runs unless a plugin declares libraries; this class is not even loaded then.
 * Resolution only fetches and verifies files: no library code runs, and no jar is added to any
 * class loader here.
 */
public final class MavenResolver {

    /** Central's other well-known URL; both are replaced by the mirror (ADR-026 decision 4). */
    private static final String CENTRAL_ALIAS = "https://repo1.maven.org/maven2";

    private final LibraryConfig config;
    private final System.Logger logger;
    private final RepositorySystem system;

    // The service locator is deprecated in Maven Resolver 1.9, but it is what Paper's LibraryLoader
    // and
    // MavenLibraryResolver use, and the chain Paper's libraries.list ships has no Guice or Sisu
    // wiring.
    @SuppressWarnings("deprecation")
    public MavenResolver(LibraryConfig config, System.Logger logger) {
        this.config = config;
        this.logger = logger;
        DefaultServiceLocator locator = MavenRepositorySystemUtils.newServiceLocator();
        locator.addService(RepositoryConnectorFactory.class, BasicRepositoryConnectorFactory.class);
        locator.addService(TransporterFactory.class, HttpTransporterFactory.class);
        this.system = locator.getService(RepositorySystem.class);
    }

    /**
     * Resolves {@code dependencies} and everything they need, from {@code repositories}.
     *
     * @param source the name that prefixes the {@code Downloading} lines ({@code
     *     SpigotLibraryLoader} for {@code libraries:}, {@code MavenLibraryResolver} for loaders)
     * @return the jars in resolution order
     */
    public List<Path> resolve(
            List<Dependency> dependencies, List<RemoteRepository> repositories, String source)
            throws LibraryResolutionException {
        for (Dependency dependency : dependencies) {
            try {
                var artifact = dependency.getArtifact();
                LibraryCoordinates.requireSafe(
                        artifact.getGroupId(),
                        artifact.getArtifactId(),
                        artifact.getVersion(),
                        artifact.getClassifier(),
                        artifact.getExtension());
            } catch (IllegalArgumentException e) {
                throw new LibraryResolutionException("Error resolving libraries", e);
            }
        }
        List<RemoteRepository> repos = applyPolicy(repositories);
        DefaultRepositorySystemSession session = session(source);
        List<RemoteRepository> resolutionRepositories =
                system.newResolutionRepositories(session, repos);
        DependencyResult result;
        try {
            result =
                    system.resolveDependencies(
                            session,
                            new DependencyRequest(
                                    new CollectRequest(
                                            (Dependency) null,
                                            dependencies,
                                            resolutionRepositories),
                                    null));
        } catch (DependencyResolutionException e) {
            Throwable cause = e;
            if (config.offline()) {
                cause =
                        new java.io.IOException(
                                "The server is offline (config/eris/libraries.toml) and a library is"
                                        + " not in "
                                        + config.directory()
                                        + ": "
                                        + e.getMessage(),
                                e);
            }
            throw new LibraryResolutionException("Error resolving libraries", cause);
        } catch (IllegalArgumentException e) {
            // CheckedLocalRepositoryManager refused a coordinate (for instance from a POM).
            throw new LibraryResolutionException("Error resolving libraries", e);
        }
        List<Path> jars = new ArrayList<>();
        Path root = result.getArtifactResults().isEmpty() ? null : realRoot();
        for (ArtifactResult artifact : result.getArtifactResults()) {
            Path file = artifact.getArtifact().getFile().toPath();
            // Second line of defence: whatever the resolver composed, the file must be in the
            // cache.
            try {
                if (!file.toRealPath().startsWith(root)) {
                    throw new LibraryResolutionException(
                            "Error resolving libraries",
                            new java.io.IOException(
                                    "The resolved file "
                                            + file
                                            + " is outside "
                                            + config.directory()));
                }
            } catch (java.io.IOException e) {
                throw new LibraryResolutionException("Error resolving libraries", e);
            }
            jars.add(file);
        }
        return jars;
    }

    private Path realRoot() throws LibraryResolutionException {
        try {
            return config.directory().toRealPath();
        } catch (java.io.IOException e) {
            throw new LibraryResolutionException("Error resolving libraries", e);
        }
    }

    /**
     * A String-only copy: the bootstrap publishes a non-String value (a supplier) in the system
     * properties, which the resolver would reject.
     */
    static java.util.Map<String, String> stringProperties(java.util.Properties source) {
        java.util.Map<String, String> copy = new java.util.HashMap<>();
        for (java.util.Map.Entry<Object, Object> e : source.entrySet()) {
            if (e.getKey() instanceof String k && e.getValue() instanceof String v) {
                copy.put(k, v);
            }
        }
        return copy;
    }

    private DefaultRepositorySystemSession session(String source) {
        DefaultRepositorySystemSession session = MavenRepositorySystemUtils.newSession();
        session.setSystemProperties(stringProperties(System.getProperties()));
        session.setChecksumPolicy("fail");
        session.setLocalRepositoryManager(
                new CheckedLocalRepositoryManager(
                        system.newLocalRepositoryManager(
                                session, new LocalRepository(config.directory().toFile()))));
        // The transport reads these two; the resolver's own defaults are 10 s and 30 minutes.
        session.setConfigProperty(
                "aether.connector.connectTimeout", config.connectTimeoutSeconds() * 1000);
        session.setConfigProperty(
                "aether.connector.requestTimeout", config.requestTimeoutSeconds() * 1000);
        session.setOffline(config.offline());
        session.setTransferListener(
                new AbstractTransferListener() {
                    @Override
                    public void transferStarted(TransferEvent event) {
                        logger.log(
                                System.Logger.Level.INFO,
                                "["
                                        + source
                                        + "] Downloading "
                                        + event.getResource().getRepositoryUrl()
                                        + event.getResource().getResourceName());
                    }
                });
        session.setReadOnly();
        return session;
    }

    /**
     * The operator's policy on repositories: the mirror replaces Central (the id stays {@code
     * central}, which the local repository's markers record), and plain HTTP to a non-local host is
     * refused when {@code allow-insecure} is off.
     */
    List<RemoteRepository> applyPolicy(List<RemoteRepository> repositories)
            throws LibraryResolutionException {
        List<RemoteRepository> out = new ArrayList<>();
        for (RemoteRepository repository : repositories) {
            RemoteRepository effective = repository;
            if (!config.mirror().isEmpty() && isCentral(repository.getUrl())) {
                effective =
                        new RemoteRepository.Builder(repository).setUrl(config.mirror()).build();
            }
            if (!config.allowInsecure() && isInsecureRemote(effective.getUrl())) {
                throw new LibraryResolutionException(
                        "Error resolving libraries",
                        new java.io.IOException(
                                "The repository "
                                        + effective.getId()
                                        + " ("
                                        + effective.getUrl()
                                        + ") uses plain http://, which allow-insecure = false in"
                                        + " config/eris/libraries.toml refuses"));
            }
            out.add(effective);
        }
        return out;
    }

    private static boolean isCentral(String url) {
        String trimmed = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        return trimmed.equals(dev.brms.eris.plugin.loader.LibraryRepository.CENTRAL_URL)
                || trimmed.equals(CENTRAL_ALIAS);
    }

    /** Plain HTTP to a host that is not this machine. */
    static boolean isInsecureRemote(String url) {
        String lower = url.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://")) {
            return false;
        }
        String host;
        try {
            host = URI.create(url).getHost();
        } catch (IllegalArgumentException e) {
            return true;
        }
        if (host == null) {
            return true;
        }
        return !(host.equals("localhost")
                || host.equals("::1")
                || host.equals("[::1]")
                || host.startsWith("127."));
    }
}

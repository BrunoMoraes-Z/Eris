// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.library;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.plugin.loader.LibraryConfig;
import dev.brms.eris.plugin.loader.LibraryRepository;
import dev.brms.eris.plugin.loader.LibraryResolutionException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.graph.Dependency;
import org.eclipse.aether.repository.RemoteRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-026 track B: the Maven Resolver wiring against a repository on 127.0.0.1 serving the fixture
 * libraries (no network). Covers transitive resolution, the {@code fail} checksum policy, the plain
 * HTTP rule, the mirror, the timeouts and the offline mode.
 */
class MavenResolverTest {

    private static final Path REPO = Path.of(System.getProperty("eris.fixtureRepo"));

    @TempDir Path tmp;

    private TestRepository repository;
    private final List<String> log = Collections.synchronizedList(new ArrayList<>());
    private final System.Logger logger =
            new System.Logger() {
                @Override
                public String getName() {
                    return "test";
                }

                @Override
                public boolean isLoggable(Level level) {
                    return true;
                }

                @Override
                public void log(Level level, java.util.ResourceBundle b, String m, Throwable t) {
                    log.add(m);
                }

                @Override
                public void log(Level level, java.util.ResourceBundle b, String f, Object... p) {
                    log.add(f);
                }
            };

    @BeforeEach
    void start() throws IOException {
        repository = new TestRepository(REPO);
    }

    @AfterEach
    void stop() {
        repository.close();
    }

    private Path cache() {
        return tmp.resolve(".eris").resolve("plugin-libraries");
    }

    private MavenResolver resolver(LibraryConfig config) {
        return new MavenResolver(config, logger);
    }

    private LibraryConfig config() {
        return LibraryConfig.defaults(cache());
    }

    private List<Dependency> libs(String... coordinates) {
        List<Dependency> out = new ArrayList<>();
        for (String c : coordinates) {
            out.add(new Dependency(new DefaultArtifact(c), null));
        }
        return out;
    }

    private List<RemoteRepository> fixtureRepo() {
        return List.of(
                new RemoteRepository.Builder("fixture", "default", repository.url()).build());
    }

    private static List<String> names(List<Path> jars) {
        return jars.stream().map(p -> p.getFileName().toString()).toList();
    }

    @Test
    void resolvesTransitivelyIntoTheEnginesOwnDirectoryAndLogsEveryDownload() throws Exception {
        List<Path> jars =
                resolver(config())
                        .resolve(
                                libs("dev.brms.eris.test:fixture-lib:1.0"),
                                fixtureRepo(),
                                "MavenLibraryResolver");

        assertThat(names(jars)).containsExactly("fixture-lib-1.0.jar", "fixture-lib-dep-1.0.jar");
        assertThat(jars).allSatisfy(jar -> assertThat(jar).startsWith(cache()).exists());
        assertThat(log)
                .anyMatch(line ->
                        line.equals(
                                "[MavenLibraryResolver] Downloading "
                                        + repository.url()
                                        + "/dev/brms/eris/test/fixture-lib/1.0/fixture-lib-1.0.jar"));
        assertThat(log).filteredOn(l -> l.contains("Downloading")).hasSizeGreaterThanOrEqualTo(4);
    }

    @Test
    void aNonStringSystemPropertyDoesNotBreakResolution() throws Exception {
        // The bootstrap publishes a Supplier under a system property key.
        String key = "eris.test.nonString";
        System.getProperties().put(key, (java.util.function.Supplier<String>) () -> "x");
        try {
            assertThat(MavenResolver.stringProperties(System.getProperties()))
                    .doesNotContainKey(key);
            List<Path> jars =
                    resolver(config())
                            .resolve(
                                    libs("dev.brms.eris.test:fixture-lib-dep:1.0"),
                                    fixtureRepo(),
                                    "x");
            assertThat(names(jars)).contains("fixture-lib-dep-1.0.jar");
        } finally {
            System.getProperties().remove(key);
        }
    }

    @Test
    void nothingIsCreatedUntilALibraryIsResolved() throws Exception {
        MavenResolver resolver = resolver(config());

        assertThat(cache()).doesNotExist();
        assertThat(tmp.resolve(".eris")).doesNotExist();
        resolver.resolve(libs("dev.brms.eris.test:fixture-lib-dep:1.0"), fixtureRepo(), "x");
        assertThat(cache()).isDirectory();
    }

    @Test
    void aSecondResolveIsServedFromTheCacheWithoutANetworkCall() throws Exception {
        MavenResolver resolver = resolver(config());
        resolver.resolve(libs("dev.brms.eris.test:fixture-lib:1.0"), fixtureRepo(), "x");
        int before = repository.requests().size();

        List<Path> again =
                resolver.resolve(libs("dev.brms.eris.test:fixture-lib:1.0"), fixtureRepo(), "x");

        assertThat(names(again)).containsExactly("fixture-lib-1.0.jar", "fixture-lib-dep-1.0.jar");
        assertThat(repository.requests()).hasSize(before);
    }

    @Test
    void offlineServesWhatTheCacheHasAndFailsNamingTheDirectoryForTheRest() throws Exception {
        resolver(config()).resolve(libs("dev.brms.eris.test:fixture-lib:1.0"), fixtureRepo(), "x");
        repository.close();
        LibraryConfig offline = new LibraryConfig(cache(), "", 10, 180, true, true);

        List<Path> hit =
                resolver(offline)
                        .resolve(libs("dev.brms.eris.test:fixture-lib:1.0"), fixtureRepo(), "x");
        assertThat(names(hit)).containsExactly("fixture-lib-1.0.jar", "fixture-lib-dep-1.0.jar");

        assertThatThrownBy(() ->
                        resolver(offline)
                                .resolve(
                                        libs("dev.brms.eris.test:fixture-bad:1.0"),
                                        fixtureRepo(),
                                        "x"))
                .isInstanceOf(LibraryResolutionException.class)
                .hasMessage("Error resolving libraries")
                .satisfies(e -> {
                    assertThat(e.getCause().getMessage())
                            .contains("offline")
                            .contains(cache().toString());
                });
    }

    @Test
    void aWrongChecksumFailsTheResolution() {
        assertThatThrownBy(() ->
                        resolver(config())
                                .resolve(
                                        libs("dev.brms.eris.test:fixture-bad:1.0"),
                                        fixtureRepo(),
                                        "x"))
                .isInstanceOf(LibraryResolutionException.class)
                .hasMessage("Error resolving libraries")
                .satisfies(e -> assertThat(chain(e)).contains("Checksum validation failed"));
    }

    @Test
    void aMissingChecksumFileFailsTheResolution() {
        repository.hide(path -> path.endsWith(".sha1") || path.endsWith(".md5"));

        assertThatThrownBy(() ->
                        resolver(config())
                                .resolve(
                                        libs("dev.brms.eris.test:fixture-lib-dep:1.0"),
                                        fixtureRepo(),
                                        "x"))
                .isInstanceOf(LibraryResolutionException.class)
                .satisfies(e -> assertThat(chain(e)).contains("no checksums available"));
    }

    @Test
    void anArtifactTheRepositoryDoesNotHaveFailsOnlyThatResolution() {
        assertThatThrownBy(() ->
                        resolver(config())
                                .resolve(
                                        libs("dev.brms.eris.test:nothing-here:1.0"),
                                        fixtureRepo(),
                                        "x"))
                .isInstanceOf(LibraryResolutionException.class);
    }

    @Test
    void aStalledServerFailsWithinTheRequestTimeoutAndNotMuchLater() {
        repository.stall(30_000);
        LibraryConfig quick = new LibraryConfig(cache(), "", 2, 2, false, true);

        long started = System.nanoTime();
        assertThatThrownBy(() ->
                        resolver(quick)
                                .resolve(
                                        libs("dev.brms.eris.test:fixture-lib-dep:1.0"),
                                        fixtureRepo(),
                                        "x"))
                .isInstanceOf(LibraryResolutionException.class);
        long seconds = (System.nanoTime() - started) / 1_000_000_000L;

        assertThat(seconds).as("seconds until the failure").isBetween(2L, 20L);
    }

    @Test
    void anUnreachablePortFailsFast() throws Exception {
        String dead = repository.url();
        repository.close();

        assertThatThrownBy(() ->
                        resolver(config())
                                .resolve(
                                        libs("dev.brms.eris.test:fixture-lib-dep:1.0"),
                                        List.of(
                                                new RemoteRepository.Builder(
                                                                "dead", "default", dead)
                                                        .build()),
                                        "x"))
                .isInstanceOf(LibraryResolutionException.class);
    }

    // ---- policy ---------------------------------------------------------------------------------

    private static RemoteRepository remote(String id, String url) {
        return new RemoteRepository.Builder(id, "default", url).build();
    }

    @Test
    void plainHttpToAnotherMachineIsAllowedByDefaultAndRefusedWhenSwitchedOff() throws Exception {
        RemoteRepository outside = remote("outside", "http://repo.example.com/maven");
        LibraryConfig strict = new LibraryConfig(cache(), "", 10, 180, false, false);

        assertThat(resolver(config()).applyPolicy(List.of(outside))).containsExactly(outside);
        assertThatThrownBy(() -> resolver(strict).applyPolicy(List.of(outside)))
                .isInstanceOf(LibraryResolutionException.class)
                .satisfies(e ->
                        assertThat(chain(e))
                                .contains("allow-insecure = false")
                                .contains("http://repo.example.com/maven"));
    }

    @Test
    void localPlainHttpAndHttpsAreAlwaysAllowed() throws Exception {
        LibraryConfig strict = new LibraryConfig(cache(), "", 10, 180, false, false);
        List<RemoteRepository> allowed =
                List.of(
                        remote("a", "http://127.0.0.1:8080/maven"),
                        remote("b", "http://localhost/maven"),
                        remote("c", "http://[::1]:8080/maven"),
                        remote("d", "https://repo.example.com/maven"));

        assertThat(resolver(strict).applyPolicy(allowed)).hasSize(4);
    }

    @Test
    void theMirrorReplacesCentralOnlyAndKeepsTheId() throws Exception {
        LibraryConfig mirrored =
                new LibraryConfig(cache(), "http://127.0.0.1:9/maven", 10, 180, false, true);
        RemoteRepository central = remote("central", LibraryRepository.CENTRAL_URL + "/");
        RemoteRepository alias = remote("central", "https://repo1.maven.org/maven2");
        RemoteRepository other = remote("jitpack", "https://jitpack.io");

        List<RemoteRepository> out = resolver(mirrored).applyPolicy(List.of(central, alias, other));

        assertThat(out.get(0).getUrl()).isEqualTo("http://127.0.0.1:9/maven");
        assertThat(out.get(0).getId()).isEqualTo("central");
        assertThat(out.get(1).getUrl()).isEqualTo("http://127.0.0.1:9/maven");
        assertThat(out.get(2)).isEqualTo(other);
    }

    @Test
    void theCoordinatesOfPluginYmlResolveThroughTheMirrorAsCentral() throws Exception {
        LibrarySupport.install(
                new LibraryConfig(cache(), repository.url(), 10, 180, false, true), logger);
        try {
            List<Path> jars =
                    new MavenResolverLibraries()
                            .resolve("P", List.of("dev.brms.eris.test:fixture-lib:1.0"), List.of());

            assertThat(names(jars))
                    .containsExactly("fixture-lib-1.0.jar", "fixture-lib-dep-1.0.jar");
            assertThat(log).anyMatch(l -> l.startsWith("[SpigotLibraryLoader] Downloading "));
            // The id stays "central": the markers say so, which is what an offline server needs.
            assertThat(
                            Files.readString(
                                    cache().resolve(
                                                    "dev/brms/eris/test/fixture-lib/1.0/_remote.repositories")))
                    .contains("fixture-lib-1.0.jar>central=");
        } finally {
            LibrarySupport.uninstall();
        }
    }

    // ---- path traversal (ADR-026, hardening beyond Paper) --------------------------------------

    @Test
    void aDeclaredCoordinateThatLeavesTheCacheIsRefusedBeforeAnyRequest() {
        for (String bad :
                List.of(
                        "..:evil:1.0",
                        "a:..:1.0",
                        "a:b:../../1.0",
                        "a:b:jar:../x:1.0",
                        "a/b:evil:1.0",
                        "a:b\\c:1.0",
                        "a:b:1.0\u0000")) {
            assertThatThrownBy(() -> resolver(config()).resolve(libs(bad), fixtureRepo(), "x"))
                    .as(bad)
                    .isInstanceOf(LibraryResolutionException.class)
                    .satisfies(e -> assertThat(chain(e)).contains("Unsafe"));
        }
        assertThat(repository.requests()).isEmpty();
    }

    @Test
    void aGroupIdThatIsJustADotStaysLegal() throws Exception {
        // Not an artifact the repository has: the point is that it is not refused as unsafe.
        assertThatThrownBy(
                        () -> resolver(config()).resolve(libs(".:nothing:1.0"), fixtureRepo(), "x"))
                .isInstanceOf(LibraryResolutionException.class)
                .satisfies(e -> assertThat(chain(e)).doesNotContain("Unsafe"));
    }

    /**
     * A POM names the dependency; whichever part is hostile, the artifact must not be written
     * outside the cache. Maven's model validation already drops a dependency whose groupId or
     * artifactId has an illegal character (variant 0: the dependency is dropped, nothing is written
     * outside); version, classifier and type are not validated by it, and those reach {@link
     * CheckedLocalRepositoryManager}.
     */
    @Test
    void aTransitiveDependencyFromAPomThatLeavesTheCacheIsRefused() throws Exception {
        List<String> hostile =
                List.of(
                        "<groupId>x</groupId><artifactId>../../../../../escape</artifactId><version>1.0</version>",
                        "<groupId>..</groupId><artifactId>escape</artifactId><version>1.0</version>",
                        "<groupId>x</groupId><artifactId>y</artifactId><version>1.0/../../../../../../escape</version>",
                        "<groupId>x</groupId><artifactId>y</artifactId><version>1.0</version><classifier>../../../../escape</classifier>",
                        "<groupId>x</groupId><artifactId>y</artifactId><version>1.0</version><type>../../../../escape</type>");
        for (int i = 0; i < hostile.size(); i++) {
            Path served = tmp.resolve("served" + i);
            Path dir = Files.createDirectories(served.resolve("dev/brms/eris/test/evil/1.0"));
            Files.write(dir.resolve("evil-1.0.jar"), new byte[] {1, 2, 3});
            Files.writeString(
                    dir.resolve("evil-1.0.pom"),
                    "<project><modelVersion>4.0.0</modelVersion>"
                            + "<groupId>dev.brms.eris.test</groupId><artifactId>evil</artifactId><version>1.0</version>"
                            + "<dependencies><dependency>"
                            + hostile.get(i)
                            + "</dependency></dependencies></project>");
            for (String name : List.of("evil-1.0.jar", "evil-1.0.pom")) {
                byte[] digest =
                        java.security.MessageDigest.getInstance("SHA-1")
                                .digest(Files.readAllBytes(dir.resolve(name)));
                Files.writeString(
                        dir.resolve(name + ".sha1"), java.util.HexFormat.of().formatHex(digest));
            }
            Path cache = tmp.resolve("cache" + i);
            try (TestRepository evil = new TestRepository(served)) {
                String outcome;
                try {
                    List<Path> jars =
                            resolver(new LibraryConfig(cache, "", 10, 30, false, true))
                                    .resolve(
                                            libs("dev.brms.eris.test:evil:1.0"),
                                            List.of(
                                                    new RemoteRepository.Builder(
                                                                    "evil", "default", evil.url())
                                                            .build()),
                                            "x");
                    outcome = "resolved " + names(jars);
                } catch (LibraryResolutionException e) {
                    outcome = "refused: " + chain(e);
                }
                if (i > 0) {
                    assertThat(outcome).as("variant " + i).startsWith("refused").contains("Unsafe");
                }
            }
            try (var files = Files.walk(tmp)) {
                assertThat(files.filter(p -> p.toString().contains("escape")))
                        .as("variant " + i)
                        .isEmpty();
            }
        }
    }

    private static String chain(Throwable t) {
        StringBuilder text = new StringBuilder();
        for (Throwable c = t; c != null; c = c.getCause()) {
            text.append(c.getMessage()).append(" | ");
        }
        return text.toString();
    }
}

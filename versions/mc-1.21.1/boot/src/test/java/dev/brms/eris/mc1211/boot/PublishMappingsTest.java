// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.boot;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bootstrap.core.LaunchChannels;
import dev.brms.eris.bootstrap.core.LaunchRequest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PublishMappingsTest {

    @BeforeEach
    @AfterEach
    void clean() {
        System.getProperties().remove(LaunchChannels.MAPPINGS_KEY);
    }

    @TempDir Path dir;

    private LaunchRequest request(Supplier<Optional<Path>> mappings) {
        return new LaunchRequest(dir, "1.21.1", "21.1.268", List.of(), List.of(), mappings);
    }

    private void withJar() throws IOException {
        Files.createDirectories(dir.resolve("plugins"));
        Files.writeString(dir.resolve("plugins/a.jar"), "x");
    }

    @Test
    void nothingIsPublishedForTheDefault() {
        NeoForgeServerLauncher.publish(
                new LaunchRequest(Path.of("."), "1.21.1", "21.1.268", List.of(), List.of()));

        assertThat(System.getProperties()).doesNotContainKey(LaunchChannels.MAPPINGS_KEY);
    }

    private static final Supplier<Optional<Path>> SUPPLIER = () -> Optional.of(Path.of("x.tiny"));

    @Test
    void nothingIsPublishedWithoutAPluginsDirectory() {
        NeoForgeServerLauncher.publish(request(SUPPLIER));

        assertThat(System.getProperties()).doesNotContainKey(LaunchChannels.MAPPINGS_KEY);
    }

    @Test
    void nothingIsPublishedForAnEmptyPluginsDirectory() throws IOException {
        Files.createDirectory(dir.resolve("plugins"));

        NeoForgeServerLauncher.publish(request(SUPPLIER));

        assertThat(System.getProperties()).doesNotContainKey(LaunchChannels.MAPPINGS_KEY);
    }

    @Test
    void nothingIsPublishedWhenPluginsHoldsOnlyANonJar() throws IOException {
        Files.createDirectory(dir.resolve("plugins"));
        Files.writeString(dir.resolve("plugins/readme.txt"), "x");

        NeoForgeServerLauncher.publish(request(SUPPLIER));

        assertThat(System.getProperties()).doesNotContainKey(LaunchChannels.MAPPINGS_KEY);
    }

    @Test
    void thePublishedSupplierIsTheInstancePassedIn() throws IOException {
        withJar();
        Supplier<Optional<Path>> supplier = () -> Optional.of(Path.of("reobf.tiny"));

        NeoForgeServerLauncher.publish(request(supplier));

        assertThat(System.getProperties().get(LaunchChannels.MAPPINGS_KEY)).isSameAs(supplier);
    }

    @Test
    void publishingDoesNotCallTheSupplier() throws IOException {
        withJar();
        boolean[] called = {false};

        NeoForgeServerLauncher.publish(
                request(() -> {
                    called[0] = true;
                    return Optional.empty();
                }));

        assertThat(called[0]).isFalse();
    }

    @Test
    void theKeyMatchesThePlatformConstant() {
        // The boot module may not depend on the platform, so the literal is mirrored; the
        // platform's
        // BootstrapMappingsTest.keyMatchesTheAmendment asserts the same literal against
        // BootstrapMappings.KEY.
        assertThat(LaunchChannels.MAPPINGS_KEY).isEqualTo("eris.bridge.reobfTiny");
    }
}

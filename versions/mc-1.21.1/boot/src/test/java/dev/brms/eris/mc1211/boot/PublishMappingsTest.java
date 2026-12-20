// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.boot;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bootstrap.core.LaunchChannels;
import dev.brms.eris.bootstrap.core.LaunchRequest;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PublishMappingsTest {

    @BeforeEach
    @AfterEach
    void clean() {
        System.getProperties().remove(LaunchChannels.MAPPINGS_KEY);
    }

    private static LaunchRequest request(Supplier<Optional<Path>> mappings) {
        return new LaunchRequest(
                Path.of("."), "1.21.1", "21.1.268", List.of(), List.of(), mappings);
    }

    @Test
    void nothingIsPublishedForTheDefault() {
        NeoForgeServerLauncher.publish(
                new LaunchRequest(Path.of("."), "1.21.1", "21.1.268", List.of(), List.of()));

        assertThat(System.getProperties()).doesNotContainKey(LaunchChannels.MAPPINGS_KEY);
    }

    @Test
    void thePublishedSupplierIsTheInstancePassedIn() {
        Supplier<Optional<Path>> supplier = () -> Optional.of(Path.of("reobf.tiny"));

        NeoForgeServerLauncher.publish(request(supplier));

        assertThat(System.getProperties().get(LaunchChannels.MAPPINGS_KEY)).isSameAs(supplier);
    }

    @Test
    void publishingDoesNotCallTheSupplier() {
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
        // TODO(L1-a3): assert against BootstrapMappings.KEY once it exists in
        // versions/mc-1.21.1/platform.
        assertThat(LaunchChannels.MAPPINGS_KEY).isEqualTo("eris.bridge.reobfTiny");
    }
}

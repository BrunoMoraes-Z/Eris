// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class LaunchRequestTest {

    @Test
    void theFiveArgumentConstructorDelegatesWithNoMappings() {
        LaunchRequest request =
                new LaunchRequest(Path.of("."), "1.21.1", "21.1.268", List.of(), List.of());

        assertThat(request.reobfTiny()).isSameAs(LaunchRequest.NO_MAPPINGS);
        assertThat(request.reobfTiny().get()).isEmpty();
    }

    @Test
    void theSupplierIsNeverNull() {
        assertThatThrownBy(() ->
                        new LaunchRequest(
                                Path.of("."), "1.21.1", "21.1.268", List.of(), List.of(), null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void theChannelKeyIsStable() {
        assertThat(LaunchChannels.MAPPINGS_KEY).isEqualTo("eris.bridge.reobfTiny");
    }
}

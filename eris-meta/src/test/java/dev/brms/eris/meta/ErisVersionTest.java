// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.meta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class ErisVersionTest {

    @Test
    void currentVersionComesFromTheGeneratedResource() {
        String expected = System.getProperty("eris.expected.version");

        assertThat(expected).as("system property set by the build").isNotBlank();
        assertThat(ErisVersion.current().value()).isEqualTo(expected);
    }

    @Test
    void missingResourceFailsClearly() {
        assertThatThrownBy(() -> ErisVersion.load(emptyLoader(), ErisVersion.RESOURCE))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(ErisVersion.RESOURCE)
                .hasMessageContaining("Missing resource");
    }

    @Test
    void resourceWithoutVersionEntryFailsClearly() {
        ClassLoader loader = loaderServing("other=1\n");

        assertThatThrownBy(() -> ErisVersion.load(loader, ErisVersion.RESOURCE))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no 'version' entry");
    }

    @Test
    void blankVersionIsRejected() {
        org.assertj.core.api.Assertions.assertThatIllegalArgumentException()
                .isThrownBy(() -> new ErisVersion(" "));
    }

    private static ClassLoader emptyLoader() {
        return new URLClassLoader(new URL[0], null);
    }

    private static ClassLoader loaderServing(String content) {
        return new ClassLoader(null) {
            @Override
            public java.io.InputStream getResourceAsStream(String name) {
                return ErisVersion.RESOURCE.equals(name)
                        ? new ByteArrayInputStream(content.getBytes(StandardCharsets.ISO_8859_1))
                        : null;
            }
        };
    }
}

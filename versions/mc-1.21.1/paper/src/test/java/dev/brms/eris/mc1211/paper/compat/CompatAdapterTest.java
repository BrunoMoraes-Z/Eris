// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.compat;

import static dev.brms.eris.mc1211.paper.compat.CompatJars.MINECRAFT;
import static dev.brms.eris.mc1211.paper.compat.CompatJars.clazz;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Which classes and names the scan counts (ADR-036 Amendment D). */
class CompatAdapterTest {

    @TempDir Path dir;

    private static boolean grants(String className, String owner) {
        return CompatScanner.scanClassBytes(clazz(className, owner)).grant();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "p/nms/v1_21/Adapter",
                "p/nms/v1_21_0/Adapter",
                "p/nms/v1_21_1/Adapter",
                "p/nms/v1_21_R1/Adapter",
                "p/nms/paper_v1_21_R1/Adapter",
                "p/Adapter_v1_21_R1$1",
                "p/v121/Helper",
                "p/api/v2_0/Hook",
                "p/api/v1_0/Hook",
            })
    void liveAndUnversionedClassesAreScanned(String className) {
        assertThat(grants(className, MINECRAFT)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "p/nms/v1_21_2/Adapter",
                "p/nms/v1_21_4/Adapter",
                "p/nms/v1_21_R2/Adapter",
                "p/nms/v1_20_6/Adapter",
                "p/nms/v26_1/Adapter",
                "p/v121_3/Helper",
                "p/Adapter_v1_20_R3",
                "p/Adapter_v1_20_R3$1",
                "p/Wrapper1_19_R1",
                "p/Wrapper1_19_R1$Inner",
            })
    void adaptersOfOtherVersionsAreIgnored(String className) {
        assertThat(grants(className, MINECRAFT)).isFalse();
    }

    @Test
    void fabricIntermediaryNamesAreNoSignal() {
        assertThat(grants("p/A", "net/minecraft/class_3222")).isFalse();
        assertThat(grants("p/A", "net/minecraft/class_3222$class_3223")).isFalse();
        assertThat(grants("p/A", "net/minecraft/world/level/Level")).isTrue();
    }

    @Test
    void classesForLaterJavaReleasesAreNotScanned() throws IOException {
        Path later =
                CompatJars.jar(
                        dir.resolve("a.jar"),
                        "A",
                        "p.A",
                        "1",
                        Map.of("META-INF/versions/25/p/A.class", clazz("p/A", MINECRAFT)));
        Path current =
                CompatJars.jar(
                        dir.resolve("b.jar"),
                        "B",
                        "p.A",
                        "1",
                        Map.of("META-INF/versions/21/p/A.class", clazz("p/A", MINECRAFT)));

        assertThat(CompatScanner.scanJar(later).grant()).isFalse();
        assertThat(CompatScanner.scanJar(current).grant()).isTrue();
    }
}

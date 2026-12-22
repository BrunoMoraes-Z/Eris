// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.compat;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.compat.CompatPolicy;
import dev.brms.eris.plugin.compat.CompatPolicy.ScanResult;
import dev.brms.eris.plugin.compat.CompatSettings;
import dev.brms.eris.plugin.compat.PluginCompat;
import dev.brms.eris.plugin.loader.NmsGrants;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * ADR-036 Amendment D against the shipped database: an {@code off} plugin outside its tested range
 * is not granted by the scan. No jar of those versions is pinned, so the identities are synthetic.
 */
class CompatOutOfRangeTest {

    private static final String WORLDEDIT = "com.sk89q.worldedit.bukkit.WorldEditPlugin";

    private static PluginCompat decide(String name, String main, String version)
            throws IOException {
        CompatSettings auto =
                new CompatSettings(
                        true,
                        NmsGrants.none(),
                        NmsGrants.none(),
                        true,
                        NmsGrants.none(),
                        NmsGrants.none());
        CompatPolicy.Scanner grantsAll = (jar, sha) -> new ScanResult(true, List.of("signal"));
        return CompatPolicy.decide(
                auto,
                name,
                Path.of("unused.jar"),
                new CompatPolicy.PluginIdentity(name, main, version, "0".repeat(64)),
                CompatDatabase.load(),
                grantsAll);
    }

    @ParameterizedTest
    @CsvSource({
        "WorldEdit, 7.3.6+6892-3d660b8",
        "WorldEdit, 8.0.0",
        "WorldEdit, unknown",
        "FastAsyncWorldEdit, 2.12.2",
        "FastAsyncWorldEdit, 3.0",
    })
    void anOffPluginOutsideItsRangeIsNotGrantedByTheScan(String name, String version)
            throws IOException {
        PluginCompat decision = decide(name, WORLDEDIT, version);

        assertThat(decision.nms()).isFalse();
        assertThat(decision.nmsSource()).isEqualTo(PluginCompat.Source.DATABASE);
        assertThat(decision.describe()).contains("no scan");
    }

    /** A facade entry outside its range: neither the tier nor anything the scan would add. */
    @ParameterizedTest
    @CsvSource({"5.5.95", "6.0", "unknown"})
    void aFacadePluginOutsideItsRangeGetsNoGrantAtAll(String version) throws IOException {
        PluginCompat decision =
                decide("LuckPerms", "me.lucko.luckperms.bukkit.loader.BukkitLoaderPlugin", version);

        assertThat(decision.nms()).isFalse();
        assertThat(decision.facadeOnly()).isFalse();
        assertThat(decision.nmsSource()).isEqualTo(PluginCompat.Source.DATABASE);
        assertThat(decision.describe()).contains("no scan");
    }

    @Test
    void anotherMainClassIsStillScanned() throws IOException {
        assertThat(decide("WorldEdit", "fork.Main", "7.3.6").nms()).isTrue();
    }

    @Test
    void anOnPluginOutsideItsRangeIsStillScanned() throws IOException {
        assertThat(decide("ProtocolLib", "com.comphenix.protocol.ProtocolLib", "4.0.0").nmsSource())
                .isEqualTo(PluginCompat.Source.SCAN);
    }

    @Test
    void laterVersionsInsideTheRangeKeepTheVerdict() throws IOException {
        PluginCompat decision = decide("WorldEdit", WORLDEDIT, "7.4.0");

        assertThat(decision.nms()).isFalse();
        assertThat(decision.match().assumed()).isTrue();
    }
}

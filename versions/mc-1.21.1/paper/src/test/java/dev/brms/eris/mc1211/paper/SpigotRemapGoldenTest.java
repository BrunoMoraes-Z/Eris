// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.remap.SpigotRemapStage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Guards {@link SpigotRemapStage#REMAPPER_VERSION}: the remap cache is keyed by it, so an engine
 * change that alters the output without a bump would serve stale remapped jars. The test remaps a
 * fixed set of classes with the fixture mapping and compares a hash of the result with the one
 * recorded for the current version.
 *
 * <p>If this fails with the version unchanged, the engine's output changed: bump {@code
 * REMAPPER_VERSION} and add a new entry here (keep the old ones out; a hash is only valid for its
 * version). If it fails because the version is not listed, you bumped it: record the new hash.
 */
class SpigotRemapGoldenTest {

    /** Remapper version to the hash of the fixture output made by that version. */
    private static final Map<String, String> GOLDEN =
            Map.of("2", "666be8a306433724311dc20cb4831e5d90b176bc631046052506958fc621ab6d");

    @Test
    void outputForTheFixtureMatchesTheRecordedHashOfTheCurrentVersion() throws Exception {
        String version = SpigotRemapStage.REMAPPER_VERSION;
        assertThat(GOLDEN)
                .as(
                        "REMAPPER_VERSION is %s: record the hash of the fixture output for it"
                                + " (actual: %s)",
                        version, hash())
                .containsKey(version);
        assertThat(hash())
                .as(
                        "The remap output changed while REMAPPER_VERSION is still %s: bump it in"
                                + " SpigotRemapStage and record the new hash here",
                        version)
                .isEqualTo(GOLDEN.get(version));
    }

    private static String hash() throws IOException {
        Map<String, byte[]> in = new LinkedHashMap<>();
        in.put("com/x/Plugin.class", SpigotRemapperTest.plugin());
        in.put("com/x/MyWorld.class", SpigotRemapperTest.subclass());
        Map<String, byte[]> out =
                new SpigotRemapper()
                        .remap(SpigotRemapperTest.mappings(), SpigotRemapperTest.GAME, in);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (Map.Entry<String, byte[]> e : out.entrySet()) {
                digest.update(e.getKey().getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
                digest.update(e.getValue());
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

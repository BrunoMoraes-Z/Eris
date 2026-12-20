// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.brms.eris.bridge.WorldEnvironment;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorldNamesTest {

    @Test
    void vanillaNamesFollowTheBase(@TempDir Path dir) {
        WorldNames names = new WorldNames("survival", null);
        assertEquals("survival", names.nameFor("minecraft:overworld"));
        assertEquals("survival_nether", names.nameFor("minecraft:the_nether"));
        assertEquals("survival_the_end", names.nameFor("minecraft:the_end"));
    }

    @Test
    void modDimensionsFlattenKeyAndKeepAssignmentsAcrossRestarts(@TempDir Path dir) {
        Path table = dir.resolve("names.tsv");
        WorldNames first = new WorldNames("world", table);
        assertEquals(
                "twilightforest_twilight_forest", first.nameFor("twilightforest:twilight_forest"));
        assertEquals("a_b_c", first.nameFor("a_b:c"));
        // The second flattens to the same text: hash suffix, never a silent clash.
        String second = first.nameFor("a:b_c");
        assertNotEquals("a_b_c", second);
        assertTrue(second.startsWith("a_b_c_"));
        WorldNames restarted = new WorldNames("world", table);
        assertEquals(second, restarted.nameFor("a:b_c"));
        assertEquals("a_b_c", restarted.nameFor("a_b:c"));
        // A later mod cannot take over an assigned name.
        assertNotEquals("a_b_c", restarted.nameFor("a_b_c:"));
    }

    @Test
    void collisionWithVanillaNameIsResolved() {
        WorldNames names = new WorldNames("world", null);
        // base "world" + dimension "world:..." cannot collide; force one with the nether name
        WorldNames odd = new WorldNames("minecraft_overworld", null);
        assertEquals("minecraft_overworld", odd.nameFor("minecraft:overworld"));
        String clash = odd.nameFor("minecraft_overworld");
        assertTrue(!clash.equalsIgnoreCase("minecraft_overworld"));
        assertEquals("world", names.nameFor("minecraft:overworld"));
    }

    @Test
    void environmentFromEffectsKey() {
        assertEquals(WorldEnvironment.NORMAL, WorldNames.environment("minecraft:overworld"));
        assertEquals(WorldEnvironment.NETHER, WorldNames.environment("minecraft:the_nether"));
        assertEquals(WorldEnvironment.THE_END, WorldNames.environment("minecraft:the_end"));
        assertEquals(WorldEnvironment.CUSTOM, WorldNames.environment("mod:sky"));
    }

    @Test
    void uidIsCreatedOnceAndReadBackInPaperFormat(@TempDir Path dir) throws Exception {
        UUID created = WorldNames.readOrCreateUid(dir, true);
        assertEquals(16, Files.size(dir.resolve("uid.dat")));
        assertEquals(created, WorldNames.readOrCreateUid(dir, true));
        Path other = dir.resolve("other");
        Files.createDirectories(other);
        UUID fixed = new UUID(0x0102030405060708L, 0x1112131415161718L);
        try (DataOutputStream out =
                new DataOutputStream(Files.newOutputStream(other.resolve("uid.dat")))) {
            out.writeLong(fixed.getMostSignificantBits());
            out.writeLong(fixed.getLeastSignificantBits());
        }
        assertEquals(fixed, WorldNames.readOrCreateUid(other, true));
    }

    @Test
    void uidIsNotWrittenWhenWritingIsOff(@TempDir Path dir) {
        WorldNames.readOrCreateUid(dir, false);
        assertTrue(!Files.exists(dir.resolve("uid.dat")));
    }

    @org.junit.jupiter.api.Test
    void vanillaWorldsAreRankedOverworldNetherEndThenTheRest() {
        java.util.List<String> keys =
                new java.util.ArrayList<>(
                        java.util.List.of(
                                "twilightforest:twilight_forest",
                                "minecraft:the_end",
                                "minecraft:the_nether",
                                "minecraft:overworld",
                                "mekanism:other"));
        keys.sort(java.util.Comparator.comparingInt(WorldNames::rank));

        org.assertj.core.api.Assertions.assertThat(keys)
                .containsExactly(
                        "minecraft:overworld",
                        "minecraft:the_nether",
                        "minecraft:the_end",
                        "twilightforest:twilight_forest",
                        "mekanism:other");
    }
}

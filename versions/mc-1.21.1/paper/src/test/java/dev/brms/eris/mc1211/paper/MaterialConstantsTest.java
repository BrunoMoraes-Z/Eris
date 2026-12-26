// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.ItemTypeInfo;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** ADR-029 Amendment A, A2: the added constants themselves. */
@SuppressWarnings("deprecation")
class MaterialConstantsTest {

    @Test
    void modEntriesBecomeConstantsAfterPapers(@TempDir Path server) throws Exception {
        List<String> items =
                List.of("minecraft:stone", "mod:drill", "a_b:c", "a:b_c", "mod:broken", "BAD KEY");
        List<String> blocks = List.of("minecraft:stone", "mod:drill", "mod:ore", "legacy:thing");
        EnumFixtures.RecordingLogger log = new EnumFixtures.RecordingLogger();
        ModdedMaterials.publish(
                id -> id.equals("minecraft:item") ? items : blocks,
                key -> {
                    if (key.equals("mod:broken")) {
                        throw new IllegalStateException("mod code");
                    }
                    return key.equals("mod:drill")
                            ? Optional.of(new ItemTypeInfo(key, 1, 1_000_000, null, "item.mod"))
                            : Optional.empty();
                },
                server,
                log);

        List<String> vanilla;
        try (URLClassLoader originals = EnumFixtures.originals()) {
            vanilla = rows(originals.loadClass(Material.class.getName()));
        }
        List<String> all = rows(Material.class);
        assertThat(all).startsWith(vanilla.toArray(String[]::new));
        assertThat(all.subList(vanilla.size(), all.size()))
                .extracting(row -> row.split(" ")[0] + " " + row.split(" ")[2])
                .containsExactly(
                        "A_B_C a:b_c",
                        "A_B_C_"
                                + ModdedEnums.hash(org.bukkit.NamespacedKey.fromString("a_b:c"))
                                + " a_b:c",
                        "MOD_LEGACY_THING legacy:thing",
                        "MOD_BROKEN mod:broken",
                        "MOD_DRILL mod:drill",
                        "MOD_ORE mod:ore");

        Material drill = Material.valueOf("MOD_DRILL");
        assertThat(Material.getMaterial("MOD_DRILL")).isSameAs(drill);
        assertThat(Material.matchMaterial("mod_drill")).isSameAs(drill);
        assertThat(drill.isLegacy()).isFalse();
        assertThat(drill.getMaxStackSize()).isEqualTo(1);
        assertThat(drill.getMaxDurability()).isEqualTo(Short.MAX_VALUE);
        assertThat(Material.valueOf("MOD_BROKEN").getMaxStackSize()).isEqualTo(64);
        assertThat(EnumSet.allOf(Material.class)).contains(drill).hasSize(all.size());
        EnumMap<Material, Integer> map = new EnumMap<>(Material.class);
        map.put(drill, 1);
        assertThat(map).containsEntry(drill, 1);
        assertThat(ModdedMaterials.vanillaValues()).hasSize(vanilla.size()).doesNotContain(drill);
        assertThat(log.at(System.Logger.Level.ERROR)).isEmpty();
        assertThat(Files.readAllLines(server.resolve(".eris/material-names.tsv")))
                .contains("mod:drill\tMOD_DRILL", "legacy:thing\tMOD_LEGACY_THING");
    }

    private static List<String> rows(Class<?> type) throws ReflectiveOperationException {
        List<String> rows = new ArrayList<>();
        for (Object constant : type.getEnumConstants()) {
            Enum<?> value = (Enum<?>) constant;
            boolean legacy = (boolean) type.getMethod("isLegacy").invoke(constant);
            rows.add(
                    value.name()
                            + " "
                            + value.ordinal()
                            + " "
                            + (legacy ? "legacy" : type.getMethod("getKey").invoke(constant)));
        }
        return rows;
    }
}

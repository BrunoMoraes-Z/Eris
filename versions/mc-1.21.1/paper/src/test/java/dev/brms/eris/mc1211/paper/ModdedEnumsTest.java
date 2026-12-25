// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLClassLoader;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.block.Biome;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * ADR-057 decision 1 on the rewritten classes. Each test class runs in its own JVM, so publishing
 * first is what {@code PaperPluginBinding.start} does.
 */
@SuppressWarnings("deprecation") // the legacy names are what plugins call
class ModdedEnumsTest {

    private static final EnumFixtures.RecordingLogger LOG = new EnumFixtures.RecordingLogger();

    static final Map<String, List<String>> KEYS =
            Map.of(
                    "minecraft:entity_type",
                    List.of(
                            "minecraft:zombie",
                            "somemod:boar",
                            "somemod:zombie",
                            "a_b:c",
                            "a:b_c",
                            "cave:spider",
                            "legacy:thing",
                            "1mod:x",
                            "minecraft:added_by_a_mod"),
                    "minecraft:worldgen/biome",
                    List.of(
                            "minecraft:plains",
                            "minecraft:custom",
                            "somemod:deep/forest",
                            "a_b:c",
                            "a:b_c",
                            "deep:dark"));

    @BeforeAll
    static void publish() {
        ModdedEnums.publish(KEYS::get, id -> java.util.Optional.empty(), LOG);
    }

    @Test
    void theVanillaConstantsKeepTheirNamesOrdinalsAndKeys() throws Exception {
        try (URLClassLoader originals = EnumFixtures.originals()) {
            for (Class<?> type : List.of(EntityType.class, Biome.class)) {
                List<String> vanilla = EnumFixtures.constants(originals.loadClass(type.getName()));
                assertThat(vanilla).hasSizeGreaterThan(60);
                assertThat(EnumFixtures.constants(type)).startsWith(vanilla.toArray(String[]::new));
            }
        }
    }

    @Test
    void addedConstantsAreNamedByKeyInKeyOrder() {
        assertThat(added(EntityType.values()))
                .containsExactly(
                        "MOD_1MOD_X",
                        "A_B_C",
                        "A_B_C_" + hash("a_b:c"),
                        "CAVE_SPIDER_" + hash("cave:spider"),
                        "MOD_LEGACY_THING",
                        "MINECRAFT_ADDED_BY_A_MOD",
                        "SOMEMOD_BOAR",
                        "SOMEMOD_ZOMBIE");
        assertThat(added(Biome.values()))
                .containsExactly(
                        "A_B_C",
                        "A_B_C_" + hash("a_b:c"),
                        "DEEP_DARK_" + hash("deep:dark"),
                        "SOMEMOD_DEEP_FOREST");
        assertThat(LOG.at(System.Logger.Level.ERROR)).isEmpty();
        // One WARN per enum for the two mod keys that give one name.
        assertThat(LOG.at(System.Logger.Level.WARNING)).hasSize(2);
    }

    private static List<String> added(Enum<?>[] values) {
        int vanilla = values instanceof EntityType[] ? 131 : 65;
        return Arrays.stream(values, vanilla, values.length).map(Enum::name).toList();
    }

    private static String hash(String key) {
        try {
            byte[] digest =
                    java.security.MessageDigest.getInstance("SHA-256")
                            .digest(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return String.format("%02X%02X", digest[0] & 0xff, digest[1] & 0xff);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void aModdedEntityTypeAnswersForItsKey() {
        EntityType boar = EntityType.valueOf("SOMEMOD_BOAR");
        assertThat(boar.getKey()).hasToString("somemod:boar");
        assertThat(boar.key().asString()).isEqualTo("somemod:boar");
        assertThat(boar.getName()).isEqualTo("somemod:boar");
        assertThat(boar.getTypeId()).isEqualTo((short) -1);
        assertThat(boar.getEntityClass()).isEqualTo(Entity.class);
        assertThat(boar.isAlive()).isFalse();
        assertThat(boar.isSpawnable()).isTrue();
        assertThat(EntityType.fromName("somemod:boar")).isSameAs(boar);
        assertThat(EntityType.fromName("zombie")).isSameAs(EntityType.ZOMBIE);
        assertThat(EntityType.fromName("somemod:zombie")).isNotSameAs(EntityType.ZOMBIE);
        assertThat(EntityType.fromId(-1)).isNull();
        assertThat(Registry.ENTITY_TYPE.get(NamespacedKey.fromString("somemod:boar")))
                .isSameAs(boar);
        assertThat(Registry.ENTITY_TYPE.get(NamespacedKey.minecraft("zombie")))
                .isSameAs(EntityType.ZOMBIE);
        assertThat(EnumSet.allOf(EntityType.class))
                .contains(boar)
                .hasSize(EntityType.values().length);
        EnumMap<EntityType, String> map = new EnumMap<>(EntityType.class);
        map.put(boar, "boar");
        assertThat(map).containsEntry(boar, "boar");
        assertThat(ErisEntity.typeOf("somemod:boar")).isSameAs(boar);
        assertThat(ErisEntity.typeOf("unknown:thing")).isSameAs(EntityType.UNKNOWN);
    }

    @Test
    void aModdedBiomeAnswersForItsKey() {
        Biome forest = Biome.valueOf("SOMEMOD_DEEP_FOREST");
        assertThat(forest.getKey()).hasToString("somemod:deep/forest");
        assertThat(forest.translationKey()).isEqualTo("biome.somemod.deep.forest");
        assertThat(Biome.PLAINS.translationKey()).isEqualTo("biome.minecraft.plains");
        assertThat(Registry.BIOME.get(NamespacedKey.fromString("somemod:deep/forest")))
                .isSameAs(forest);
        assertThat(Registry.BIOME.get(NamespacedKey.minecraft("custom"))).isSameAs(Biome.CUSTOM);
        assertThat(EnumSet.allOf(Biome.class)).contains(forest);
        assertThat(Blocks.biomeOf("somemod:deep/forest")).isSameAs(forest);
        assertThat(Blocks.biomeOf("unknown:thing")).isSameAs(Biome.CUSTOM);
    }
}

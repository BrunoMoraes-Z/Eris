// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.EntityCategory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.entity.EntityType;
import org.junit.jupiter.api.Test;

/**
 * ADR-025 decision 3: a vanilla key keeps the interface chain Paper's {@code EntityType} gives it,
 * a mod's key gets it from the bridge's category and tameable flag, and the two derivations must
 * agree for every vanilla type. The platform's GameTest writes and checks the table of category,
 * tameable flag and living-ness of each vanilla type from the game's own classes ({@code
 * entity-traits.tsv}); this test feeds every row through the category derivation and compares the
 * shape with the one the API class gives.
 */
class EntityShapeTest {

    private record Row(String key, EntityCategory category, boolean tameable, boolean living) {}

    private static List<Row> table() throws IOException {
        Path file = Path.of(System.getProperty("eris.entityTraits"));
        List<Row> rows = new ArrayList<>();
        for (String line : Files.readAllLines(file)) {
            if (line.isBlank()) {
                continue;
            }
            String[] cells = line.split("\t");
            assertThat(cells).as(line).hasSize(4);
            rows.add(
                    new Row(
                            cells[0],
                            EntityCategory.valueOf(cells[1]),
                            Boolean.parseBoolean(cells[2]),
                            Boolean.parseBoolean(cells[3])));
        }
        return rows;
    }

    @Test
    void categoryAndKeyMappingAgreeForEveryVanillaType() throws IOException {
        List<Row> rows = table();
        assertThat(rows).hasSizeGreaterThan(100);
        List<String> disagreements = new ArrayList<>();
        for (Row row : rows) {
            EntityType type = ErisEntity.typeOf(row.key());
            if (type == EntityType.UNKNOWN || type.getEntityClass() == null) {
                disagreements.add(row.key() + ": the API does not know this vanilla type");
                continue;
            }
            EntityShape byApi = ErisObjects.fromApi(type.getEntityClass(), row.living());
            EntityShape byCategory =
                    ErisObjects.fromCategory(row.category(), row.tameable(), row.living());
            if (withoutAge(byApi) != byCategory) {
                disagreements.add(row.key() + ": API " + byApi + ", category " + byCategory);
            }
        }
        assertThat(disagreements).isEmpty();
    }

    /** The category cannot tell Ageable apart; only a vanilla key gets those shapes. */
    private static EntityShape withoutAge(EntityShape shape) {
        if (shape == EntityShape.AGEABLE_CREATURE) {
            return EntityShape.CREATURE;
        }
        return shape == EntityShape.AGEABLE_MONSTER ? EntityShape.MONSTER : shape;
    }

    @Test
    void theAgeableNonAnimalsAreThoseOfTheApi() throws IOException {
        List<String> creatures = new ArrayList<>();
        List<String> monsters = new ArrayList<>();
        for (Row row : table()) {
            EntityShape shape =
                    ErisObjects.shapeOf(row.key(), row.category(), row.tameable(), row.living());
            if (shape == EntityShape.AGEABLE_CREATURE) {
                creatures.add(row.key().replace("minecraft:", ""));
            }
            if (shape == EntityShape.AGEABLE_MONSTER) {
                monsters.add(row.key().replace("minecraft:", ""));
            }
        }
        assertThat(creatures).containsExactlyInAnyOrder("villager", "wandering_trader");
        assertThat(monsters)
                .containsExactlyInAnyOrder(
                        "zombie",
                        "husk",
                        "drowned",
                        "zombie_villager",
                        "zombified_piglin",
                        "piglin",
                        "piglin_brute",
                        "zoglin");
        for (Class<?> type : new Class<?>[] {ErisAgeableCreature.class, ErisAgeableMonster.class}) {
            assertThat(org.bukkit.entity.Ageable.class).isAssignableFrom(type);
        }
        assertThat(ErisObjects.shapeOf("somemod:zombie", EntityCategory.MONSTER, false, true))
                .isEqualTo(EntityShape.MONSTER);
    }

    @Test
    void everyApiEntityTypeIsInTheTableOrIsOneThePlatformCannotCreate() throws IOException {
        List<String> inTable = table().stream().map(Row::key).toList();
        List<String> missing = new ArrayList<>();
        for (EntityType type : EntityType.values()) {
            if (type == EntityType.UNKNOWN
                    || type == EntityType.PLAYER
                    || type.getEntityClass() == null
                    || type.getKey() == null) {
                continue;
            }
            String key = type.getKey().toString();
            if (!inTable.contains(key)) {
                missing.add(key);
            }
        }
        assertThat(missing).isEmpty();
    }
}

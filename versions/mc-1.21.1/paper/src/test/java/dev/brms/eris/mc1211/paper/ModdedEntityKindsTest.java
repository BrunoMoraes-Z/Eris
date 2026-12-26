// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.EntityCategory;
import dev.brms.eris.bridge.EntityKind;
import dev.brms.eris.bridge.EntityTypeInfo;
import dev.brms.eris.bridge.LocationRecord;
import io.papermc.paper.tag.EntitySetTag;
import io.papermc.paper.tag.EntityTags;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Minecart;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-057 track 2 and section 7 over the fake bridge: the facts of a mod's entity type, and what
 * the first wrapped entity of a type teaches. What was learned stays for the life of the class, so
 * the methods run in order.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ModdedEntityKindsTest {

    private final FakeBridge bridge = new FakeBridge();
    private final EnumFixtures.RecordingLogger published = new EnumFixtures.RecordingLogger();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        List<String> keys =
                new ArrayList<>(
                        List.of(
                                "somemod:steed",
                                "somemod:wagon",
                                "somemod:llama",
                                "somemod:horse_fly",
                                "somemod:broken",
                                "somemod:other/broken"));
        bridge.items.registries.put("minecraft:entity_type", () -> keys);
        facts("somemod:steed", true, true);
        facts("somemod:wagon", false, false);
        facts("somemod:llama", true, true);
        facts("somemod:horse_fly", true, true);
        Path plugins = Files.createDirectories(tmp.resolve("plugins"));
        ModdedEnums.publish(
                bridge.items()::keys,
                key -> {
                    if (key.endsWith("broken")) {
                        throw new IllegalStateException("no facts");
                    }
                    return bridge.items().entityType(key);
                },
                published);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private void facts(String key, boolean living, boolean summonable) {
        bridge.items.entityTypes.put(key, new EntityTypeInfo(key, living, summonable));
    }

    private static EntityType type(String name) {
        return EntityType.valueOf("SOMEMOD_" + name);
    }

    private Entity living(String key, EntityCategory category, boolean tame, EntityKind kind) {
        var at = new LocationRecord("minecraft:overworld", 6, 70, 6, 0, 0);
        var entity = new FakeWorlds.FakeLiving(bridge, key, at);
        entity.categoryOverride = category;
        entity.tameableOverride = tame;
        entity.kind = kind;
        return Bukkit.getWorld("world").getEntity(entity.uuid());
    }

    private Entity object(String key, EntityKind kind) {
        var at = new LocationRecord("minecraft:overworld", 6, 70, 6, 0, 0);
        var entity = new FakeWorlds.FakeEntity(bridge, key, at);
        entity.categoryOverride = EntityCategory.OTHER;
        entity.kind = kind;
        return Bukkit.getWorld("world").getEntity(entity.uuid());
    }

    @Test
    @Order(1)
    void beforeAnyEntityTheTypesAnswerFromTheirFacts() {
        assertThat(type("STEED").isAlive()).isTrue();
        assertThat(type("STEED").isSpawnable()).isTrue();
        assertThat(type("STEED").getEntityClass()).isEqualTo(LivingEntity.class);
        assertThat(type("WAGON").isAlive()).isFalse();
        assertThat(type("WAGON").isSpawnable()).isFalse();
        assertThat(type("WAGON").getEntityClass()).isEqualTo(Entity.class);
        // A type whose facts cannot be read keeps the general answers; one line for all.
        assertThat(type("BROKEN").isAlive()).isFalse();
        assertThat(type("BROKEN").isSpawnable()).isTrue();
        assertThat(published.at(System.Logger.Level.WARNING)).hasSize(1);
        assertThat(published.at(System.Logger.Level.ERROR)).isEmpty();
        assertThat(EntityType.ZOMBIE.getEntityClass()).isEqualTo(Zombie.class);
        assertThat(EntityType.UNKNOWN.getEntityClass()).isNull();

        assertThat(EntityTags.HORSES.getValues())
                .containsExactlyInAnyOrder(
                        EntityType.HORSE, EntityType.SKELETON_HORSE, EntityType.ZOMBIE_HORSE);
        assertThat(EntityTags.MINECARTS.getValues()).hasSize(7);
        assertThat(EntityTags.HORSES.isTagged(type("STEED"))).isFalse();
    }

    @Test
    @Order(2)
    void theFirstEntityOfATypeTeachesItsKindAndClass() {
        Entity steed = living("somemod:steed", EntityCategory.ANIMAL, true, EntityKind.HORSE);
        Entity wagon = object("somemod:wagon", EntityKind.MINECART);
        Entity llama =
                living("somemod:llama", EntityCategory.ANIMAL, true, EntityKind.HORSE_RELATIVE);
        Entity fly = living("somemod:horse_fly", EntityCategory.MOB, false, EntityKind.OTHER);

        assertThat(EntityTags.HORSES.isTagged(type("STEED"))).isTrue();
        assertThat(EntityTags.HORSES.getValues())
                .hasSize(4)
                .contains(type("STEED"))
                .doesNotContain(type("LLAMA"), type("HORSE_FLY"), type("WAGON"));
        assertThat(EntityTags.HORSES.isTagged(type("LLAMA"))).isFalse();
        assertThat(EntityTags.HORSES.isTagged(type("HORSE_FLY"))).isFalse();
        assertThat(EntityTags.HORSES.isTagged(EntityType.HORSE)).isTrue();
        assertThat(EntityTags.MINECARTS.isTagged(type("WAGON"))).isTrue();
        assertThat(EntityTags.MINECARTS.getValues()).hasSize(8).contains(type("WAGON"));
        for (EntitySetTag tag : List.of(EntityTags.HORSES, EntityTags.MINECARTS)) {
            assertThat(tag.isLocked()).isTrue();
            assertThatThrownBy(() -> tag.add(EntityType.PIG))
                    .isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> tag.getValues().add(EntityType.PIG))
                    .isInstanceOf(UnsupportedOperationException.class);
        }

        assertThat(steed.getType().getEntityClass()).isEqualTo(Tameable.class);
        // ADR-057 track 5: a mod cart is a Minecart; a mod horse is no AbstractHorse yet.
        assertThat(wagon).isInstanceOf(Minecart.class);
        assertThat(wagon.getType().getEntityClass()).isEqualTo(Minecart.class);
        assertThat(steed).isNotInstanceOf(org.bukkit.entity.AbstractHorse.class);
        for (Entity entity : List.of(steed, wagon, llama, fly)) {
            assertThat(entity.getType().getEntityClass().isInstance(entity))
                    .as(entity.getType().name())
                    .isTrue();
        }
    }

    @Test
    @Order(3)
    void aLaterEntityChangesNothing() {
        living("somemod:steed", EntityCategory.MONSTER, false, EntityKind.OTHER);
        object("somemod:wagon", EntityKind.OTHER);

        assertThat(type("STEED").getEntityClass()).isEqualTo(Tameable.class);
        assertThat(EntityTags.HORSES.isTagged(type("STEED"))).isTrue();
        assertThat(EntityTags.MINECARTS.isTagged(type("WAGON"))).isTrue();
    }

    @Test
    void theTranslationKeyOfATypeFollowsItsKey() {
        assertThat(EntityType.ZOMBIE.translationKey()).isEqualTo("entity.minecraft.zombie");
        assertThat(type("OTHER_BROKEN").translationKey()).isEqualTo("entity.somemod.other.broken");
        assertThatThrownBy(EntityType.UNKNOWN::translationKey)
                .isInstanceOf(IllegalArgumentException.class);
    }
}

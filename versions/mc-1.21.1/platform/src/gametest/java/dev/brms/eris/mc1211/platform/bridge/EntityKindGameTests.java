// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityKind;
import dev.brms.eris.bridge.EntityTypeInfo;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModEntities;
import java.util.Optional;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-057 track 2 and section 7: the facts of an entity type, and the kind of an entity from its
 * game class. The kinds of the vanilla types are checked by the table of {@code
 * EntityOwnershipGameTests}.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class EntityKindGameTests {

    private static final String BATCH = "entity_kind";

    private EntityKindGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void modSubclassesHaveTheKindOfTheirGameClass(GameTestHelper helper) {
        kind(helper, TestModEntities.STEED, EntityKind.HORSE);
        kind(helper, TestModEntities.COURSER, EntityKind.HORSE);
        kind(helper, TestModEntities.PACK_LLAMA, EntityKind.HORSE_RELATIVE);
        kind(helper, TestModEntities.WAGON, EntityKind.MINECART);
        kind(helper, TestModEntities.FREIGHT_WAGON, EntityKind.MINECART);
        kind(helper, TestModEntities.GRUMBLER, EntityKind.OTHER);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theFactsOfATypeNeedNoEntity(GameTestHelper helper) {
        facts(helper, "erismod:steed", true, true);
        facts(helper, "erismod:grumbler", true, true);
        facts(helper, "erismod:wagon", false, true);
        facts(helper, "erismod:freight_wagon", false, false);
        facts(helper, "minecraft:zombie", true, true);
        facts(helper, "minecraft:minecart", false, true);
        facts(helper, "minecraft:player", true, false);
        // The entity registry answers the pig for a key it does not have.
        require(helper, info(helper, "erismod:nothing").isEmpty(), "an unknown key has facts");
        require(helper, info(helper, "not a key").isEmpty(), "a bad key has facts");
        helper.succeed();
    }

    /** The binding derives the translation key of a type from its registry key. */
    @GameTest(template = "empty", batch = BATCH)
    public static void theTranslationKeyOfATypeFollowsItsKey(GameTestHelper helper) {
        for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
            ResourceLocation key = BuiltInRegistries.ENTITY_TYPE.getKey(type);
            String derived = Util.makeDescriptionId("entity", key);
            String expected =
                    "entity." + key.getNamespace() + "." + key.getPath().replace('/', '.');
            require(
                    helper,
                    derived.equals(expected) && type.getDescriptionId().equals(expected),
                    key + " is translated by " + type.getDescriptionId());
        }
        helper.succeed();
    }

    private static void kind(GameTestHelper helper, EntityType<?> type, EntityKind expected) {
        Entity entity = type.create(helper.getLevel());
        entity.moveTo(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 2, 1))));
        if (entity instanceof Mob mob) {
            mob.setNoAi(true);
        }
        helper.getLevel().addFreshEntity(entity);
        WorldBridge world =
                bridge(helper).worlds().byKey(Level.OVERWORLD.location().toString()).orElseThrow();
        EntityBridge wrapped = world.entity(entity.getUUID()).orElseThrow();
        EntityKind actual = wrapped.entityKind();
        entity.discard();
        require(helper, actual == expected, wrapped.typeKey() + " is " + actual);
        // Immutable per game class: still answered once the entity is gone.
        require(helper, wrapped.entityKind() == expected, "the kind of a removed entity changed");
    }

    private static Optional<EntityTypeInfo> info(GameTestHelper helper, String key) {
        return bridge(helper).items().entityType(key);
    }

    private static void facts(
            GameTestHelper helper, String key, boolean living, boolean summonable) {
        Optional<EntityTypeInfo> expected =
                Optional.of(new EntityTypeInfo(key, living, summonable));
        Optional<EntityTypeInfo> actual = info(helper, key);
        require(helper, expected.equals(actual), "facts of " + key + ": " + actual);
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}

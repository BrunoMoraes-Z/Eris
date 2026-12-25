// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityCategory;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModEntities;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.projectile.Arrow;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of ADR-025: owner, tamed state, shooter and the category of vanilla and modded
 * entities, read and written through the bridge, plus the table that the Paper binding's own test
 * compares its key mapping against.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class EntityOwnershipGameTests {

    private EntityOwnershipGameTests() {}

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

    private static ServerPlayer mockPlayer(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-o-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    @GameTest(template = "empty")
    public static void aWolfCatAndHorseCarryOwnerAndTamedState(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        UUID owner = UUID.randomUUID();
        for (EntityType<? extends net.minecraft.world.entity.animal.Animal> type :
                List.of(EntityType.WOLF, EntityType.CAT, EntityType.HORSE, EntityType.PARROT)) {
            var animal = helper.spawn(type, 2, 2, 2);
            EntityBridge view = bridge.entity(animal);
            String name = type.toShortString();
            require(helper, view.category() == EntityCategory.ANIMAL, name + " is an animal");
            require(helper, view.tameable(), name + " is tameable");
            require(helper, !view.tamed() && view.ownerUuid().isEmpty(), name + " starts wild");

            view.setOwner(owner);
            require(helper, view.tamed(), name + " is tamed by an owner");
            require(helper, view.ownerUuid().equals(java.util.Optional.of(owner)), name + " owner");
            // The game's own state agrees.
            if (animal instanceof TamableAnimal tamable) {
                require(helper, tamable.isTame(), name + " vanilla tame flag");
                require(helper, owner.equals(tamable.getOwnerUUID()), name + " vanilla owner");
            } else if (animal instanceof net.minecraft.world.entity.animal.horse.AbstractHorse h) {
                require(helper, h.isTamed(), name + " vanilla tamed flag");
                require(helper, owner.equals(h.getOwnerUUID()), name + " vanilla owner");
            }

            view.setTamed(false);
            require(helper, !view.tamed(), name + " untamed");
            if (animal instanceof TamableAnimal) {
                // Paper clears the owner of a TamableAnimal when untaming; a horse keeps it.
                require(helper, view.ownerUuid().isEmpty(), name + " owner cleared on untame");
            }

            view.setTamed(true);
            require(helper, view.tamed(), name + " tamed again");
            view.setOwner(null);
            require(
                    helper,
                    !view.tamed() && view.ownerUuid().isEmpty(),
                    name + " a null owner untames and clears");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void ownerAndTamedAreNoOpsOnAnEntityThatCannotHaveOne(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var cow = helper.spawn(EntityType.COW, 2, 2, 2);
        EntityBridge view = bridge.entity(cow);
        require(helper, !view.tameable() && view.category() == EntityCategory.ANIMAL, "cow");
        view.setOwner(UUID.randomUUID());
        view.setTamed(true);
        require(helper, !view.tamed() && view.ownerUuid().isEmpty(), "a cow stays wild");
        view.setShooter(UUID.randomUUID());
        require(helper, view.shooterUuid().isEmpty(), "a cow has no shooter");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aProjectileKeepsItsShooter(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        try {
            Arrow arrow = EntityType.ARROW.create(helper.getLevel());
            arrow.setPos(helper.absoluteVec(new net.minecraft.world.phys.Vec3(2, 3, 2)));
            helper.getLevel().addFreshEntity(arrow);
            EntityBridge view = bridge.entity(arrow);
            require(helper, view.category() == EntityCategory.PROJECTILE, "arrow category");
            require(helper, !view.tameable(), "an arrow is not tameable");
            require(helper, view.shooterUuid().isEmpty(), "no shooter yet");

            view.setShooter(player.getUUID());
            require(helper, arrow.getOwner() == player, "the game sees the shooter");
            require(
                    helper,
                    view.shooterUuid().equals(java.util.Optional.of(player.getUUID())),
                    "shooter uuid");

            // A shooter that is unloaded keeps no stale value: an unknown UUID clears.
            view.setShooter(UUID.randomUUID());
            require(helper, view.shooterUuid().isEmpty(), "an unknown shooter clears");

            // The UUID is readable without resolving the shooter (a game-set owner).
            arrow.setOwner(player);
            require(helper, view.shooterUuid().isPresent(), "game-set owner is read");
            view.setShooter(null);
            require(helper, view.shooterUuid().isEmpty(), "cleared");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * Paper decides {@code hasPlayedBefore} once at join: a brand-new player is "not played before"
     * for the whole first session although the game writes the data file while they are online
     * (GriefPrevention's fresh-spawn PvP protection depends on it, found by the protection
     * scenario). Once they leave, the file exists and the answer is true.
     */
    @GameTest(template = "empty")
    public static void aNewPlayerHasNotPlayedBeforeUntilTheyLeave(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        var offline = bridge.offlinePlayers().byUuid(player.getUUID());
        require(helper, offline.isOnline(), "online");
        require(helper, !offline.hasPlayedBefore(), "a new player has not played before");
        // The quit hook is still part of the first session: it runs before this directory's own
        // quit listener forgets it (same priority, registered first).
        List<Boolean> inQuitHook = new ArrayList<>();
        var subscription =
                bridge.hooks()
                        .quit()
                        .subscribe(quit -> {
                            if (quit.player().uuid().equals(player.getUUID())) {
                                inQuitHook.add(offline.hasPlayedBefore());
                            }
                        });
        try {
            helper.getLevel().getServer().getPlayerList().remove(player);
        } finally {
            subscription.close();
        }
        require(helper, inQuitHook.equals(List.of(false)), "quit hook saw " + inQuitHook);
        require(helper, !offline.isOnline(), "gone");
        require(helper, offline.hasPlayedBefore(), "after leaving the data file exists");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aModdedCreatureReportsItsCategoryAndOwner(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var grumbler = helper.spawn(TestModEntities.GRUMBLER, 2, 2, 2);
        EntityBridge monster = bridge.entity(grumbler);
        require(helper, monster.typeKey().equals("erismod:grumbler"), monster.typeKey());
        require(helper, monster.category() == EntityCategory.MONSTER, "" + monster.category());
        require(helper, !monster.tameable(), "a grumbler is not tameable");

        var hound = helper.spawn(TestModEntities.HOUND, 4, 2, 2);
        EntityBridge pet = bridge.entity(hound);
        require(helper, pet.category() == EntityCategory.ANIMAL, "" + pet.category());
        require(helper, pet.tameable(), "a hound is tameable");
        UUID owner = UUID.randomUUID();
        pet.setOwner(owner);
        require(
                helper,
                pet.tamed() && pet.ownerUuid().equals(java.util.Optional.of(owner)),
                "owner");
        helper.succeed();
    }

    /**
     * Category and tameable flag of every vanilla entity type, against the table the Paper
     * binding's {@code EntityShapeTest} reads. The binding picks interfaces for a vanilla key from
     * the API class and for a mod's key from this derivation; one code path means they must agree,
     * and this table is the bridge between the two modules (neither can see the other's types). On
     * a mismatch the actual table is written next to the game directory for review.
     */
    @GameTest(template = "empty")
    public static void everyVanillaEntityTypeMatchesTheCategoryTable(GameTestHelper helper)
            throws IOException {
        List<String> actual = new ArrayList<>();
        for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
            String key = BuiltInRegistries.ENTITY_TYPE.getKey(type).toString();
            if (!key.startsWith("minecraft:") || type == EntityType.PLAYER) {
                continue;
            }
            Entity entity;
            try {
                entity = type.create(helper.getLevel());
            } catch (RuntimeException e) {
                entity = null;
            }
            if (entity == null) {
                actual.add(key + "\tUNCREATABLE");
                continue;
            }
            EntityTraits.Traits traits = EntityTraits.of(entity.getClass());
            actual.add(
                    key
                            + "\t"
                            + traits.category()
                            + "\t"
                            + traits.tameable()
                            + "\t"
                            + (entity instanceof LivingEntity)
                            + "\t"
                            + traits.kind());
            entity.discard();
        }
        java.util.Collections.sort(actual);
        String actualText = String.join("\n", actual) + "\n";
        Path out = Path.of("entity-traits.actual.tsv");
        Files.writeString(out, actualText, StandardCharsets.UTF_8);
        String expected;
        try (InputStream in =
                EntityOwnershipGameTests.class.getResourceAsStream("/eris/entity-traits.tsv")) {
            expected = in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        require(
                helper,
                expected.replace("\r\n", "\n").equals(actualText),
                "the vanilla entity traits changed; review " + out.toAbsolutePath());
        // Sanity of the table's shape: a wolf and a zombie.
        require(
                helper,
                actual.contains("minecraft:wolf\tANIMAL\ttrue\ttrue\tOTHER")
                        && actual.contains("minecraft:zombie\tMONSTER\tfalse\ttrue\tOTHER"),
                "known rows");
        helper.succeed();
    }
}

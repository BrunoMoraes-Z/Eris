// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.LocationRecord;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Cod;
import org.bukkit.entity.Creature;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Fish;
import org.bukkit.entity.NPC;
import org.bukkit.entity.PufferFish;
import org.bukkit.entity.Salmon;
import org.bukkit.entity.Tadpole;
import org.bukkit.entity.TropicalFish;
import org.bukkit.entity.Villager;
import org.bukkit.entity.WanderingTrader;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.Merchant;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The typed entity wrappers of ADR-071 track W1. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TypedWrappersTest {

    private static final LocationRecord AT =
            new LocationRecord("minecraft:overworld", 0, 64, 0, 0, 0);

    private final FakeBridge game = new FakeBridge();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        binding =
                new PaperBinding(
                        game,
                        getClass().getClassLoader(),
                        Files.createDirectories(tmp.resolve("plugins")),
                        System.getLogger("eris-test"));
        binding.start();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private Entity wrap(String key) {
        ErisServer server = (ErisServer) Bukkit.getServer();
        return server.objects()
                .entity(
                        key.equals("experience_orb")
                                ? new FakeWorlds.FakeEntity(game, "minecraft:" + key, AT)
                                : new FakeWorlds.FakeLiving(game, "minecraft:" + key, AT));
    }

    @Test
    void eachTypeHasItsInterfaceAndKeepsItsEntityType() {
        record Row(String key, Class<?> type, EntityType expected) {}
        for (Row row :
                List.of(
                        new Row("experience_orb", ExperienceOrb.class, EntityType.EXPERIENCE_ORB),
                        new Row("cod", Cod.class, EntityType.COD),
                        new Row("salmon", Salmon.class, EntityType.SALMON),
                        new Row("tropical_fish", TropicalFish.class, EntityType.TROPICAL_FISH),
                        new Row("pufferfish", PufferFish.class, EntityType.PUFFERFISH),
                        new Row("tadpole", Tadpole.class, EntityType.TADPOLE),
                        new Row("villager", Villager.class, EntityType.VILLAGER),
                        new Row(
                                "wandering_trader",
                                WanderingTrader.class,
                                EntityType.WANDERING_TRADER))) {
            Entity wrapped = wrap(row.key());
            assertThat(wrapped).as(row.key()).isInstanceOf(row.type());
            assertThat(wrapped.getType()).isEqualTo(row.expected());
        }
        assertThat(wrap("cod")).isInstanceOf(Fish.class).isInstanceOf(Creature.class);
        assertThat(wrap("villager"))
                .isInstanceOf(AbstractVillager.class)
                .isInstanceOf(Merchant.class)
                .isInstanceOf(InventoryHolder.class)
                .isInstanceOf(NPC.class)
                .isInstanceOf(Ageable.class);
        assertThat(wrap("squid")).isNotInstanceOf(Fish.class);
    }

    /**
     * With no view, a read answers a neutral value, except where a plugin would act on an invented
     * one (ADR-071, Mob data).
     */
    @Test
    void whatTheBridgeDoesNotCarryAnswersNeutrally() {
        ExperienceOrb orb = (ExperienceOrb) wrap("experience_orb");
        assertThat(orb.getExperience()).isZero();
        Villager villager = (Villager) wrap("villager");
        assertThatThrownBy(villager::getProfession)
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(villager.getInventory().getSize()).isZero();
        assertThat(villager.isTrading()).isFalse();
    }

    /** A plugin that decorates a mob it found must not fail (EssentialsX's mob data). */
    @Test
    void writesOfAVillagerAndATropicalFishAreIgnored() {
        Villager villager = (Villager) wrap("villager");
        villager.setProfession(Villager.Profession.FARMER);
        villager.setVillagerType(Villager.Type.DESERT);
        TropicalFish fish = (TropicalFish) wrap("tropical_fish");
        fish.setPattern(TropicalFish.Pattern.KOB);
        fish.setBodyColor(org.bukkit.DyeColor.RED);
        fish.setPatternColor(org.bukkit.DyeColor.BLUE);
        for (org.assertj.core.api.ThrowableAssert.ThrowingCallable read :
                List.<org.assertj.core.api.ThrowableAssert.ThrowingCallable>of(
                        villager::getVillagerType,
                        villager::getVillagerLevel,
                        villager::getVillagerExperience,
                        fish::getPattern,
                        fish::getBodyColor,
                        fish::getPatternColor)) {
            assertThatThrownBy(read).isInstanceOf(UnsupportedOperationException.class);
        }
    }

    /** A spawn by class is for calling members that are missing: nothing may be left behind. */
    @Test
    void aSpawnByClassOfTheseTypesIsStillRefused() {
        World world = Bukkit.getWorld("world");
        Location at = new Location(world, 0, 64, 0);
        for (Class<? extends Entity> type :
                List.<Class<? extends Entity>>of(
                        Villager.class,
                        WanderingTrader.class,
                        Cod.class,
                        Salmon.class,
                        TropicalFish.class,
                        PufferFish.class,
                        Tadpole.class)) {
            int before = world.getEntities().size();
            assertThatThrownBy(() -> world.spawn(at, type))
                    .as(type.getSimpleName())
                    .isInstanceOf(UnsupportedOperationException.class);
            assertThat(world.getEntities()).hasSize(before);
        }
    }
}

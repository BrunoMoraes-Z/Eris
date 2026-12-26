// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.EntityKind;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.Vec3d;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Minecart;
import org.bukkit.entity.Vehicle;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.entity.minecart.HopperMinecart;
import org.bukkit.entity.minecart.PoweredMinecart;
import org.bukkit.entity.minecart.RideableMinecart;
import org.bukkit.entity.minecart.StorageMinecart;
import org.bukkit.material.MaterialData;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** ADR-057 track 5: the minecart members over the fake bridge, without the CraftBukkit facade. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings({"deprecation", "removal"}) // the legacy calls plugins make
class MinecartTest {

    /** The seven vanilla carts and a mod's. */
    private static final List<String> CARTS =
            List.of(
                    "minecraft:minecart",
                    "minecraft:chest_minecart",
                    "minecraft:furnace_minecart",
                    "minecraft:tnt_minecart",
                    "minecraft:hopper_minecart",
                    "minecraft:spawner_minecart",
                    "minecraft:command_block_minecart",
                    "somemod:wagon_of_tests");

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = Files.createDirectories(tmp.resolve("plugins"));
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

    private FakeWorlds.FakeEntity fake(String type) {
        FakeWorlds.FakeEntity entity =
                new FakeWorlds.FakeEntity(
                        bridge, type, new LocationRecord("minecraft:overworld", 2, 65, 2, 0, 0));
        entity.kind = EntityKind.MINECART;
        return entity;
    }

    private Entity wrap(FakeWorlds.FakeEntity entity) {
        return ((ErisServer) Bukkit.getServer()).objects().entity(entity);
    }

    @Test
    void everyCartIsAMinecartAndOnlyContainerAndTntCartsHaveASubtype() {
        for (String type : CARTS) {
            Entity cart = wrap(fake(type));
            assertThat(cart).as(type).isInstanceOf(Minecart.class).isInstanceOf(Vehicle.class);
            assertThat(cart).as(type).isNotInstanceOf(RideableMinecart.class);
            assertThat(cart instanceof StorageMinecart)
                    .as(type)
                    .isEqualTo(type.equals("minecraft:chest_minecart"));
            assertThat(cart instanceof HopperMinecart)
                    .as(type)
                    .isEqualTo(type.equals("minecraft:hopper_minecart"));
            assertThat(cart instanceof ExplosiveMinecart)
                    .as(type)
                    .isEqualTo(type.equals("minecraft:tnt_minecart"));
        }
    }

    @Test
    void everyMemberAnswersAndWritesReachTheCart() {
        for (String type : CARTS) {
            FakeWorlds.FakeEntity entity = fake(type);
            Minecart cart = (Minecart) wrap(entity);

            assertThat(cart.getDamage()).isZero();
            assertThat(cart.getMaxSpeed()).isEqualTo(0.4);
            assertThat(cart.isSlowWhenEmpty()).isTrue();
            assertThat(cart.getFlyingVelocityMod()).isEqualTo(new Vector(0.95, 0.95, 0.95));
            assertThat(cart.getDerailedVelocityMod()).isEqualTo(new Vector(0.5, 0.5, 0.5));
            assertThat(cart.getDisplayBlockData().getMaterial()).isEqualTo(Material.AIR);
            assertThat(cart.getDisplayBlock().getItemType()).isEqualTo(Material.AIR);
            assertThat(cart.getDisplayBlockOffset()).isEqualTo(6);
            assertThat(cart.getVelocity()).isEqualTo(new Vector());

            cart.setDamage(3);
            cart.setMaxSpeed(0.8);
            cart.setMaxSpeed(-1);
            cart.setMaxSpeed(Double.NaN);
            cart.setSlowWhenEmpty(false);
            cart.setFlyingVelocityMod(new Vector(1, 2, 3));
            cart.setDerailedVelocityMod(new Vector(4, 5, 6));
            cart.setFlyingVelocityMod(new Vector(Double.NaN, 0, 0));
            cart.setDerailedVelocityMod(new Vector(0, Double.POSITIVE_INFINITY, 0));
            cart.setDisplayBlockData(Bukkit.createBlockData(Material.STONE));
            cart.setDisplayBlockOffset(9);
            cart.setVelocity(new Vector(1, 0, 0));

            assertThat(cart.getDamage()).isEqualTo(3);
            assertThat(cart.getMaxSpeed()).isEqualTo(0.8);
            assertThat(cart.isSlowWhenEmpty()).isFalse();
            assertThat(cart.getFlyingVelocityMod()).isEqualTo(new Vector(1, 2, 3));
            assertThat(cart.getDerailedVelocityMod()).isEqualTo(new Vector(4, 5, 6));
            assertThat(cart.getDisplayBlockData().getAsString()).isEqualTo("minecraft:stone");
            assertThat(cart.getDisplayBlock().getItemType()).isEqualTo(Material.STONE);
            assertThat(cart.getDisplayBlockOffset()).isEqualTo(9);
            assertThat(entity.velocity).isEqualTo(new Vec3d(1, 0, 0));

            cart.setDisplayBlockData(null);
            assertThat(entity.cart.display).isEqualTo("minecraft:air");
            assertThat(entity.cart.customDisplay).isFalse();
            cart.setDisplayBlock(new MaterialData(Material.DIRT));
            assertThat(entity.cart.display).isEqualTo("minecraft:dirt");
            cart.setDisplayBlock(new MaterialData(Material.STICK));
            assertThat(entity.cart.display).isEqualTo("minecraft:air");
            assertThat(entity.cart.customDisplay).isTrue();
            cart.setDisplayBlock(null);
            assertThat(entity.cart.customDisplay).isFalse();

            assertThatThrownBy(() -> cart.setFlyingVelocityMod(null))
                    .isInstanceOf(NullPointerException.class);
        }
    }

    @Test
    void theItemOfAPlainCartIsTheOneTheGameDeclares() {
        FakeWorlds.FakeEntity tnt = fake("minecraft:tnt_minecart");
        tnt.cart.itemKey = "minecraft:tnt_minecart";
        assertThat(((Minecart) wrap(tnt)).getMinecartMaterial()).isEqualTo(Material.TNT_MINECART);
        assertThat(((Minecart) wrap(fake("somemod:wagon_of_tests"))).getMinecartMaterial())
                .isEqualTo(Material.MINECART);
    }

    @Test
    void aTntCartSpawnsByItsClassAndKeepsItsTypeAndItem() {
        var world = Bukkit.getWorlds().get(0);

        ExplosiveMinecart spawned =
                world.spawn(new Location(world, 1, 65, 1), ExplosiveMinecart.class);

        assertThat(spawned.getType()).isEqualTo(org.bukkit.entity.EntityType.TNT_MINECART);
        assertThat(spawned.getMinecartMaterial()).isEqualTo(Material.TNT_MINECART);
        assertThatThrownBy(spawned::ignite).isInstanceOf(UnsupportedOperationException.class);
    }

    /** As Paper's: the class means the plain cart; the exact subtypes stay refused. */
    @Test
    void aSpawnByTheMinecartClassSpawnsThePlainCart() {
        var world = Bukkit.getWorlds().get(0);
        Location at = new Location(world, 1, 65, 1);
        var entities = bridge.worlds.world("minecraft:overworld").entities;

        Minecart spawned = world.spawn(at, Minecart.class);

        assertThat(spawned.getType()).isEqualTo(org.bukkit.entity.EntityType.MINECART);
        int count = entities.size();
        for (Class<? extends Minecart> exact :
                List.of(RideableMinecart.class, PoweredMinecart.class)) {
            assertThatThrownBy(() -> world.spawn(at, exact))
                    .isInstanceOf(UnsupportedOperationException.class);
        }
        assertThat(entities).hasSize(count);
    }
}

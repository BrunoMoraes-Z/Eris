// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.bridge.ChunkBridge;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.plugin.NmsAccess;
import dev.brms.eris.plugin.loader.FacadeLoader;
import dev.brms.eris.plugin.loader.NmsGrants;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** What the passenger writes and the mob loot getters ask of the CraftBukkit facade. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings("deprecation") // the legacy calls plugins make
class EntityCallsFacadeTest {

    private static final List<String> CALLS = new ArrayList<>();

    /** Found through {@code ServiceLoader}. */
    public static final class RecordingFacade implements CraftFacade {
        @SuppressWarnings({"unchecked", "deprecation", "removal"})
        @Override
        public ErisServer newServer(GameBridge bridge, Object serverHandle) {
            return new ErisServer(bridge, this) {};
        }

        @Override
        public Player newPlayer(ErisServer server, PlayerBridge player) {
            return new ErisPlayer(server, player);
        }

        @Override
        public ErisWorld newWorld(ErisServer server, WorldBridge world) {
            return new ErisWorld(server, world);
        }

        @Override
        public ErisChunk newChunk(ErisServer server, ChunkBridge chunk) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Entity newEntity(ErisServer server, EntityBridge entity, EntityShape shape) {
            throw new UnsupportedOperationException();
        }

        @Override
        public LivingEntity newLivingEntity(
                ErisServer server, LivingEntityBridge entity, EntityShape shape) {
            return new ErisMob(server, entity);
        }

        @Override
        public boolean startRiding(EntityBridge vehicle, EntityBridge passenger, boolean force) {
            CALLS.add("ride " + passenger.typeKey() + " on " + vehicle.typeKey() + " " + force);
            return true;
        }

        @Override
        public void stopRiding(EntityBridge passenger) {
            CALLS.add("stop " + passenger.typeKey());
        }

        @Override
        public BlockLoot mobLoot(LivingEntityBridge mob) {
            return new BlockLoot("minecraft:entities/slime", 7);
        }
    }

    private final FakeBridge bridge = new FakeBridge();
    private FacadeLoader facade;
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path services = Files.createDirectories(tmp.resolve("facade/META-INF/services"));
        Files.writeString(
                services.resolve(CraftFacade.class.getName()),
                RecordingFacade.class.getName() + "\n",
                StandardCharsets.UTF_8);
        ClassLoader layer = getClass().getClassLoader();
        facade = new FacadeLoader(List.of(tmp.resolve("facade")), layer, layer);
        binding =
                new PaperBinding(
                        bridge,
                        layer,
                        Files.createDirectories(tmp.resolve("plugins")),
                        System.getLogger("eris-test"),
                        new NmsAccess(facade, new Object(), NmsGrants.parse(List.of())));
        binding.start();
    }

    @AfterAll
    void stop() throws IOException {
        binding.close();
        facade.close();
    }

    @BeforeEach
    void clear() {
        CALLS.clear();
    }

    private FakeWorlds.FakeLiving fake(String type) {
        return new FakeWorlds.FakeLiving(
                bridge, type, new LocationRecord("minecraft:overworld", 1, 65, 1, 0, 0));
    }

    private Entity wrap(FakeWorlds.FakeEntity entity) {
        return ((ErisServer) Bukkit.getServer()).objects().entity(entity);
    }

    @Test
    void setPassengerEjectsThenRidesWithoutForceAndAddPassengerForces() {
        FakeWorlds.FakeLiving vehicle = fake("minecraft:slime");
        FakeWorlds.FakeLiving old = fake("minecraft:zombie");
        vehicle.passengers.add(old);

        assertThat(wrap(vehicle).setPassenger(wrap(fake("minecraft:pig")))).isTrue();
        assertThat(vehicle.passengers).isEmpty();
        assertThat(wrap(vehicle).addPassenger(wrap(fake("minecraft:cow")))).isTrue();
        assertThat(wrap(vehicle).removePassenger(wrap(old))).isTrue();

        assertThat(CALLS)
                .containsExactly(
                        "ride minecraft:pig on minecraft:slime false",
                        "ride minecraft:cow on minecraft:slime true",
                        "stop minecraft:zombie");
    }

    @Test
    void aMobAnswersItsLootTableAndSeed() {
        Mob slime = (Mob) wrap(fake("minecraft:slime"));

        assertThat(slime.getLootTable().getKey().toString()).isEqualTo("minecraft:entities/slime");
        assertThat(slime.getSeed()).isEqualTo(7);
        assertThat(slime.hasLootTable()).isTrue();
    }
}

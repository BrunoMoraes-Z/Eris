// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class LocationRecordTest {

    private static final String OVERWORLD = "minecraft:overworld";

    @Test
    void rejectsNonFiniteCoordinatesAndRotation() {
        assertThatThrownBy(() -> new LocationRecord(OVERWORLD, Double.NaN, 0, 0, 0, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("x not finite");
        assertThatThrownBy(
                        () -> new LocationRecord(OVERWORLD, 0, Double.POSITIVE_INFINITY, 0, 0, 0))
                .hasMessageContaining("y not finite");
        assertThatThrownBy(() -> new LocationRecord(OVERWORLD, 0, 0, 0, Float.NaN, 0))
                .hasMessageContaining("yaw not finite");
        assertThatThrownBy(() -> new LocationRecord(OVERWORLD, 0, 0, 0, 0, Float.NaN))
                .hasMessageContaining("pitch not finite");
        assertThatThrownBy(() -> new Vec3d(0, 0, Double.NEGATIVE_INFINITY))
                .hasMessageContaining("z not finite");
    }

    @Test
    void requiresAWorldKey() {
        assertThatThrownBy(() -> new LocationRecord(null, 0, 0, 0, 0, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LocationRecord("", 0, 0, 0, 0, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void chunkIsFloorDivisionSoNegativeCoordinatesRoundDown() {
        assertThat(new LocationRecord(OVERWORLD, 0, 64, 0, 0, 0).chunk())
                .isEqualTo(new ChunkCoord(0, 0));
        assertThat(new LocationRecord(OVERWORLD, 15.99, 64, 16.0, 0, 0).chunk())
                .isEqualTo(new ChunkCoord(0, 1));
        assertThat(new LocationRecord(OVERWORLD, -0.01, 64, -16.0, 0, 0).chunk())
                .isEqualTo(new ChunkCoord(-1, -1));
        assertThat(new LocationRecord(OVERWORLD, -16.5, 64, -17.0, 0, 0).chunk())
                .isEqualTo(new ChunkCoord(-2, -2));
    }

    @Test
    void valueSemantics() {
        LocationRecord a = new LocationRecord("twilightforest:twilight_forest", 1, 2, 3, 90, -10);
        assertThat(a)
                .isEqualTo(new LocationRecord("twilightforest:twilight_forest", 1, 2, 3, 90, -10));
        assertThat(a.position()).isEqualTo(new Vec3d(1, 2, 3));
        assertThat(a.withRotation(0, 0)).isEqualTo(new LocationRecord(a.worldKey(), 1, 2, 3, 0, 0));
    }

    @Test
    void teleportRequestNeedsADestinationAndReason() {
        LocationRecord to = new LocationRecord(OVERWORLD, 0, 64, 0, 0, 0);
        TeleportRequest plain = TeleportRequest.of(to, TeleportReason.PLUGIN);
        assertThat(plain.retainVehicle()).isFalse();
        assertThat(plain.retainPassengers()).isFalse();
        assertThatThrownBy(() -> TeleportRequest.of(null, TeleportReason.PLUGIN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TeleportRequest.of(to, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void mirroredEnumsKeepTheNamesOfThePaperApi() {
        // Verified against the Paper 1.21.1 API jar with javap (docs/adr/009).
        assertThat(TeleportReason.values())
                .extracting(Enum::name)
                .containsExactlyInAnyOrder(
                        "ENDER_PEARL",
                        "COMMAND",
                        "PLUGIN",
                        "NETHER_PORTAL",
                        "END_PORTAL",
                        "SPECTATE",
                        "END_GATEWAY",
                        "CHORUS_FRUIT",
                        "DISMOUNT",
                        "EXIT_BED",
                        "UNKNOWN");
        assertThat(RespawnCause.values())
                .extracting(Enum::name)
                .containsExactlyInAnyOrder("DEATH", "END_PORTAL", "PLUGIN");
        assertThat(WorldEnvironment.values())
                .extracting(Enum::name)
                .containsExactlyInAnyOrder("NORMAL", "NETHER", "THE_END", "CUSTOM");
        assertThat(GameModeKind.values())
                .extracting(Enum::name)
                .containsExactlyInAnyOrder("SURVIVAL", "CREATIVE", "ADVENTURE", "SPECTATOR");
    }

    @Test
    void mutableHooksCarryTheirOutcomeAndIdleHooksAreFree() {
        LocationRecord from = new LocationRecord(OVERWORLD, 0, 64, 0, 0, 0);
        LocationRecord to = new LocationRecord("minecraft:the_nether", 1, 70, 1, 0, 0);
        EntityTeleport teleport = new EntityTeleport(null, from, to, TeleportReason.COMMAND);
        teleport.to(from);
        teleport.cancelled(true);
        assertThat(teleport.to()).isEqualTo(from);
        assertThat(teleport.cancelled()).isTrue();

        PlayerRespawn respawn = new PlayerRespawn(null, to, RespawnCause.DEATH, true, false);
        respawn.location(from);
        assertThat(respawn.location()).isEqualTo(from);

        assertThatThrownBy(() -> teleport.to(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("to must not be null");
        assertThatThrownBy(() -> respawn.location(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("location must not be null");

        EntitySpawn spawn = new EntitySpawn(null, true);
        assertThat(spawn.loadedFromDisk()).isTrue();
        assertThat(spawn.cancelled()).isFalse();

        SimpleHookPoint<EntityTeleport> hook =
                new SimpleHookPoint<>("entity.teleport", System.getLogger("test"));
        assertThat(hook.hasSubscribers()).isFalse();
        hook.subscribe(e -> e.cancelled(true));
        EntityTeleport fired = new EntityTeleport(null, from, to, TeleportReason.ENDER_PEARL);
        hook.fire(fired);
        assertThat(fired.cancelled()).isTrue();

        assertThat(new EntityDeath(null, "minecraft:fall", Optional.empty()).killer()).isEmpty();
        assertThat(new PlayerChangedWorld(null, OVERWORLD).fromWorldKey()).isEqualTo(OVERWORLD);
    }
}

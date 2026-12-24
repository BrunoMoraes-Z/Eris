// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.BanEntry;
import dev.brms.eris.bridge.LocationRecord;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.ban.IpBanList;
import org.bukkit.entity.Entity;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The read members of {@code Server}, {@code World} and the IP ban list, on a fake bridge. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings({"deprecation", "unchecked", "rawtypes", "removal"})
class ApiReadsTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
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

    private static World overworld() {
        return Bukkit.getWorld("world");
    }

    @Test
    void worldBlockReadsMatchTheBlock() {
        Location at = new Location(overworld(), 5.9, 62.2, 5.1);
        assertThat(overworld().getType(5, 62, 5)).isEqualTo(Material.STONE);
        assertThat(overworld().getType(at)).isEqualTo(Material.STONE);
        assertThat(overworld().getBlockData(at).getMaterial()).isEqualTo(Material.STONE);
        assertThat(overworld().getBlockData(5, 62, 5).getAsString())
                .isEqualTo(overworld().getBlockAt(5, 62, 5).getBlockData().getAsString());
        assertThat(overworld().getBlockState(at).getType()).isEqualTo(Material.STONE);
        assertThat(overworld().getBlockState(5, 62, 5).getY()).isEqualTo(62);
    }

    @Test
    void entityAndWorldLookups() {
        FakeWorlds.FakeEntity bolt =
                new FakeWorlds.FakeEntity(
                        bridge,
                        "minecraft:lightning_bolt",
                        new LocationRecord("minecraft:the_nether", 1, 2, 3, 0, 0));
        bridge.worlds.world("minecraft:the_nether").entities.add(bolt);
        try {
            Entity found = Bukkit.getServer().getEntity(bolt.uuid());
            assertThat(found.getUniqueId()).isEqualTo(bolt.uuid());
            assertThat(Bukkit.getServer().getEntity(java.util.UUID.randomUUID())).isNull();
            World nether = Bukkit.getWorld("world_nether");
            assertThat(nether.getEntitiesByClass(new Class[] {Entity.class})).contains(found);
            assertThat(nether.getPlayerCount()).isZero();
        } finally {
            bridge.worlds.world("minecraft:the_nether").entities.remove(bolt);
        }
        assertThat(Bukkit.getServer().getWorld(net.kyori.adventure.key.Key.key("overworld")))
                .isEqualTo(overworld());
        assertThat(Bukkit.getServer().getWorld(net.kyori.adventure.key.Key.key("no:where")))
                .isNull();
        assertThat(overworld().getChunkAt(overworld().getBlockAt(33, 0, -1)).getX()).isEqualTo(2);
    }

    @Test
    void moonPhaseFollowsTheDayTime() {
        var world = bridge.worlds.world("minecraft:overworld");
        long before = world.dayTimeTotal();
        world.dayTimeTotal(24000L * 11 + 5);
        try {
            assertThat(overworld().getMoonPhase())
                    .isEqualTo(io.papermc.paper.world.MoonPhase.getPhase(11));
        } finally {
            world.dayTimeTotal(before);
        }
    }

    @Test
    void registryAndRegionOwnership() {
        assertThat(Bukkit.getServer().getRegistry(org.bukkit.enchantments.Enchantment.class))
                .isSameAs(
                        io.papermc.paper.registry.RegistryAccess.registryAccess()
                                .getRegistry(org.bukkit.enchantments.Enchantment.class));
        assertThat(Bukkit.getServer().getRegistry(Material.class))
                .isSameAs(org.bukkit.Registry.MATERIAL);
        assertThat(Bukkit.getServer().getRegistry(org.bukkit.Sound.class))
                .isSameAs(org.bukkit.Registry.SOUNDS);
        assertThatThrownBy(() ->
                        Bukkit.getServer()
                                .getRegistry(org.bukkit.generator.structure.Structure.class))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(Bukkit.isOwnedByCurrentRegion(overworld(), 0, 0)).isTrue();
        assertThat(
                        CompletableFuture.supplyAsync(
                                        () -> Bukkit.isOwnedByCurrentRegion(overworld(), 0, 0))
                                .join())
                .isFalse();
    }

    @Test
    void expiredIpBanIsNotBanned() {
        bridge.serverInfo.ipBans.add(
                new BanEntry(
                        "10.0.0.3", "old", "Console", Instant.EPOCH, Optional.of(Instant.EPOCH)));
        try {
            assertThat(bridge.serverInfo.isIpBanned("10.0.0.3")).isTrue();
            IpBanList list = Bukkit.getBanList(BanList.Type.IP);
            assertThat(list.isBanned("10.0.0.3")).isFalse();
            assertThat(list.getEntries()).isEmpty();
        } finally {
            bridge.serverInfo.ipBans.clear();
        }
    }

    @Test
    void banReadsOffThreadWaitForTheTick() {
        bridge.serverInfo.ipBans.add(
                new BanEntry("10.0.0.4", "", "Console", Instant.EPOCH, Optional.empty()));
        try {
            IpBanList list = Bukkit.getBanList(BanList.Type.IP);
            var banned =
                    CompletableFuture.supplyAsync(() ->
                            list.isBanned("10.0.0.4") && Bukkit.getIPBans().contains("10.0.0.4"));
            long deadline = System.nanoTime() + java.time.Duration.ofSeconds(20).toNanos();
            while (!banned.isDone() && System.nanoTime() < deadline) {
                bridge.tick(1);
                Thread.onSpinWait();
            }
            assertThat(banned.getNow(false)).isTrue();
        } finally {
            bridge.serverInfo.ipBans.clear();
        }
    }

    @Test
    void ipBanListReads() throws Exception {
        Instant created = Instant.ofEpochSecond(1_000);
        bridge.serverInfo.ipBans.add(
                new BanEntry("10.0.0.1", "spam", "Console", created, Optional.empty()));
        try {
            IpBanList list = Bukkit.getBanList(BanList.Type.IP);
            assertThat(list.isBanned("10.0.0.1")).isTrue();
            assertThat(list.isBanned(InetAddress.getByName("10.0.0.2"))).isFalse();
            var entry = list.getBanEntry(InetAddress.getByName("10.0.0.1"));
            assertThat(entry.getTarget()).isEqualTo("10.0.0.1");
            assertThat(entry.getReason()).isEqualTo("spam");
            assertThat(entry.getSource()).isEqualTo("Console");
            assertThat(entry.getCreated()).isEqualTo(java.util.Date.from(created));
            assertThat(entry.getExpiration()).isNull();
            assertThat((Object) list.getBanEntry("10.0.0.2")).isNull();
            assertThat(list.getEntries()).hasSize(1);
            assertThat(list.getBanEntries()).hasSize(1);
            assertThat(
                            Bukkit.getServer()
                                    .getBanList(io.papermc.paper.ban.BanListType.IP)
                                    .getEntries())
                    .hasSize(1);
            assertThatThrownBy(entry::save).isInstanceOf(UnsupportedOperationException.class);
            assertThatThrownBy(() -> list.pardon("10.0.0.1"))
                    .isInstanceOf(UnsupportedOperationException.class);
        } finally {
            bridge.serverInfo.ipBans.clear();
        }
        assertThatThrownBy(() -> Bukkit.getBanList(BanList.Type.NAME))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() ->
                        Bukkit.getServer().getBanList(io.papermc.paper.ban.BanListType.PROFILE))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}

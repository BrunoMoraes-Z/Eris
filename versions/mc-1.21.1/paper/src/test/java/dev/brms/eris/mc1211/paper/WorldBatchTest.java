// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockHit;
import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.ParticleBurst;
import dev.brms.eris.bridge.ParticleData;
import dev.brms.eris.bridge.Vec3d;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.TreeType;
import org.bukkit.Vibration;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.SpawnCategory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.material.MaterialData;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The binding of the world methods and the particle overloads of ADR-066. */
@SuppressWarnings({"deprecation", "removal"}) // the old calls plugins still make
class WorldBatchTest {

    private static final String WORLD = "minecraft:overworld";

    private FakeBridge bridge;
    private FakeWorlds.FakeWorld fake;

    /** One test: a JVM publishes one server, so the class boots one binding. */
    @Test
    void theCallsReachTheBridge(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        bridge = new FakeBridge();
        try (PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();
            fake = bridge.worlds.world(WORLD);
            World world = Bukkit.getWorld("world");
            FakeBridge.FakePlayer viewer = bridge.connect("Viewer");
            worldParticles(world);
            playerParticles(world, Bukkit.getPlayer("Viewer"), viewer);
            particleData(world);
            offThreadParticles(world, Bukkit.getPlayer("Viewer"));
            rays(world);
            blocksAndTrees(world);
            chunksAndSettings(world);
        }
    }

    private void worldParticles(World world) {
        Particle flame = Particle.FLAME;
        Location at = new Location(world, 1, 2, 3);
        world.spawnParticle(flame, at, 5);
        world.spawnParticle(flame, 1, 2, 3, 5);
        world.spawnParticle(flame, at, 5, 4, 5, 6);
        world.spawnParticle(flame, 1, 2, 3, 5, 4, 5, 6);
        world.spawnParticle(flame, at, 5, 4, 5, 6, 7);
        world.spawnParticle(flame, 1, 2, 3, 5, 4, 5, 6, 7);
        world.spawnParticle(flame, at, 5, (Object) null);
        world.spawnParticle(flame, 1, 2, 3, 5, (Object) null);
        world.spawnParticle(flame, at, 5, 4, 5, 6, (Object) null);
        world.spawnParticle(flame, 1, 2, 3, 5, 4, 5, 6, (Object) null);
        world.spawnParticle(flame, at, 5, 4, 5, 6, 7, (Object) null);
        world.spawnParticle(flame, at, 5, 4, 5, 6, 7, (Object) null, true);
        world.spawnParticle(flame, 1, 2, 3, 5, 4, 5, 6, 7, (Object) null, true);
        world.spawnParticle(flame, null, null, 1, 2, 3, 5, 4, 5, 6, 7, null, true);
        // The default of the API forces; Paper does not.
        world.spawnParticle(flame, 1, 2, 3, 5, 4, 5, 6, 7, (Object) null);

        Vec3d position = new Vec3d(1, 2, 3);
        Vec3d offset = new Vec3d(4, 5, 6);
        ParticleBurst plain = burst(position, Vec3d.ZERO, 1, false);
        ParticleBurst spread = burst(position, offset, 1, false);
        ParticleBurst fast = burst(position, offset, 7, false);
        ParticleBurst forced = burst(position, offset, 7, true);
        assertThat(fake.particles.stream().map(FakeWorlds.FakeWorld.SentParticles::burst))
                .containsExactly(
                        plain, plain, spread, spread, fast, fast, plain, plain, spread, spread,
                        fast, forced, forced, forced, fast);
        assertThat(fake.particles).allMatch(sent -> sent.receivers() == null);
        assertThat(fake.particles).allMatch(sent -> sent.source() == null);

        fake.particles.clear();
        Player player = Bukkit.getPlayer("Viewer");
        world.spawnParticle(flame, List.of(player), player, 1, 2, 3, 5, 0, 0, 0, 1, null, false);
        assertThat(fake.particles).hasSize(1);
        assertThat(fake.particles.get(0).receivers()).hasSize(1);
        assertThat(fake.particles.get(0).source()).isNotNull();
        fake.particles.clear();
    }

    private static ParticleBurst burst(Vec3d at, Vec3d offset, double extra, boolean force) {
        return new ParticleBurst("minecraft:flame", ParticleData.NONE, at, 5, offset, extra, force);
    }

    private void playerParticles(World world, Player player, FakeBridge.FakePlayer viewer) {
        Particle flame = Particle.FLAME;
        Location at = new Location(world, 1, 2, 3);
        player.spawnParticle(flame, at, 5);
        player.spawnParticle(flame, 1, 2, 3, 5);
        player.spawnParticle(flame, at, 5, 4, 5, 6);
        player.spawnParticle(flame, 1, 2, 3, 5, 4, 5, 6);
        player.spawnParticle(flame, at, 5, 4, 5, 6, 7);
        player.spawnParticle(flame, 1, 2, 3, 5, 4, 5, 6, 7);
        player.spawnParticle(flame, at, 5, (Object) null);
        player.spawnParticle(flame, 1, 2, 3, 5, (Object) null);
        player.spawnParticle(flame, at, 5, 4, 5, 6, (Object) null);
        player.spawnParticle(flame, 1, 2, 3, 5, 4, 5, 6, (Object) null);
        player.spawnParticle(flame, at, 5, 4, 5, 6, 7, (Object) null);
        player.spawnParticle(flame, 1, 2, 3, 5, 4, 5, 6, 7, (Object) null);
        player.spawnParticle(flame, at, 5, 4, 5, 6, 7, (Object) null, true);
        player.spawnParticle(flame, 1, 2, 3, 5, 4, 5, 6, 7, (Object) null, true);

        Vec3d position = new Vec3d(1, 2, 3);
        Vec3d offset = new Vec3d(4, 5, 6);
        ParticleBurst plain = burst(position, Vec3d.ZERO, 1, false);
        ParticleBurst spread = burst(position, offset, 1, false);
        ParticleBurst fast = burst(position, offset, 7, false);
        ParticleBurst forced = burst(position, offset, 7, true);
        assertThat(viewer.particles)
                .containsExactly(
                        plain, plain, spread, spread, fast, fast, plain, plain, spread, spread,
                        fast, fast, forced, forced);
        viewer.particles.clear();
    }

    private ParticleData sent(World world, Particle particle, Object data) {
        fake.particles.clear();
        world.spawnParticle(particle, 0, 0, 0, 1, data);
        return fake.particles.get(0).burst().data();
    }

    private void particleData(World world) {
        assertThat(sent(world, Particle.DUST, new Particle.DustOptions(Color.RED, 2)))
                .isEqualTo(new ParticleData.Dust(0xFF0000, 2));
        assertThat(
                        sent(
                                world,
                                Particle.DUST,
                                new Particle.DustTransition(Color.RED, Color.BLUE, 1)))
                .isEqualTo(new ParticleData.Dust(0xFF0000, 1));
        assertThat(
                        sent(
                                world,
                                Particle.DUST_COLOR_TRANSITION,
                                new Particle.DustTransition(Color.RED, Color.BLUE, 1)))
                .isEqualTo(new ParticleData.DustTransition(0xFF0000, 0x0000FF, 1));
        assertThat(sent(world, Particle.BLOCK, Material.STONE.createBlockData()))
                .isEqualTo(new ParticleData.Block("minecraft:stone"));
        assertThat(sent(world, Particle.BLOCK, new MaterialData(Material.STONE)))
                .isEqualTo(new ParticleData.Block("minecraft:stone"));
        assertThat(sent(world, Particle.ITEM, new ItemStack(Material.DIAMOND, 3)))
                .isInstanceOf(ParticleData.Item.class);
        assertThat(sent(world, Particle.ENTITY_EFFECT, Color.fromARGB(1, 2, 3, 4)))
                .isEqualTo(new ParticleData.Tint(0x01020304));
        assertThat(sent(world, Particle.SCULK_CHARGE, 1.5f)).isEqualTo(new ParticleData.Roll(1.5f));
        assertThat(sent(world, Particle.SHRIEK, 20)).isEqualTo(new ParticleData.Delay(20));
        assertThat(
                        sent(
                                world,
                                Particle.VIBRATION,
                                new Vibration(
                                        new Vibration.Destination.BlockDestination(
                                                new Location(world, 1.5, -2.5, 3.5)),
                                        9)))
                .isEqualTo(new ParticleData.VibrationToBlock(new BlockCoord(1, -3, 3), 9));
        assertThat(
                        sent(
                                world,
                                Particle.VIBRATION,
                                new Vibration(
                                        new Vibration.Destination.EntityDestination(
                                                Bukkit.getPlayer("Viewer")),
                                        9)))
                .isInstanceOf(ParticleData.VibrationToEntity.class);
        fake.particles.clear();

        assertThatThrownBy(() -> world.spawnParticle(Particle.DUST, 0, 0, 0, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("missing required data class org.bukkit.Particle$DustOptions");
        assertThatThrownBy(() -> world.spawnParticle(Particle.FLAME, 0, 0, 0, 1, "x"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("data (class java.lang.String) should be class java.lang.Void");
        assertThatThrownBy(() -> world.spawnParticle(Particle.DUST, 0, 0, 0, 1, 3))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> world.spawnParticle(null, 0, 0, 0, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("particle cannot be null");
        assertThat(fake.particles).isEmpty();
    }

    /** Queued for the next tick, with everything the plugin can change already copied. */
    private void offThreadParticles(World world, Player player) throws InterruptedException {
        fake.particles.clear();
        ItemStack stack = new ItemStack(Material.DIAMOND, 3);
        Location at = new Location(world, 1, 2, 3);
        List<Player> receivers = new ArrayList<>(List.of(player));
        List<Throwable> failures = new ArrayList<>();
        Thread other =
                new Thread(() -> {
                    world.spawnParticle(
                            Particle.ITEM, receivers, null, 1, 2, 3, 1, 0, 0, 0, 0, stack, false);
                    world.spawnParticle(Particle.FLAME, at, 1);
                    try {
                        world.spawnParticle(Particle.DUST, at, 1);
                    } catch (IllegalArgumentException expected) {
                        failures.add(expected);
                    }
                });
        other.start();
        other.join();
        assertThat(fake.particles).isEmpty();
        assertThat(failures).as("wrong data fails on the calling thread").hasSize(1);
        stack.setAmount(40);
        at.setX(99);
        receivers.clear();
        bridge.tick(1);
        assertThat(fake.particles).hasSize(2);
        assertThat(((ParticleData.Item) fake.particles.get(0).burst().data()).stack().count())
                .isEqualTo(3);
        assertThat(fake.particles.get(0).receivers()).hasSize(1);
        assertThat(fake.particles.get(1).burst().position()).isEqualTo(new Vec3d(1, 2, 3));
        fake.particles.clear();
    }

    private void rays(World world) {
        Location from = new Location(world, 0.5, 70, 0.5);
        fake.rayHit = new BlockHit(new BlockCoord(4, 70, 0), BlockSide.WEST, new Vec3d(4, 70, 0.5));
        RayTraceResult hit = world.rayTraceBlocks(from, new Vector(2, 0, 0), 10);
        assertThat(hit.getHitBlock()).isEqualTo(world.getBlockAt(4, 70, 0));
        assertThat(hit.getHitBlockFace()).isEqualTo(BlockFace.WEST);
        assertThat(hit.getHitPosition()).isEqualTo(new Vector(4, 70, 0.5));
        assertThat(fake.rays)
                .containsExactly(
                        new Vec3d(0.5, 70, 0.5) + " " + new Vec3d(10.5, 70, 0.5) + " NEVER false");
        assertThat(
                        world.rayTraceBlocks(
                                from, new Vector(1, 0, 0), 10, FluidCollisionMode.ALWAYS, true))
                .isNotNull();
        assertThat(fake.rays.get(1)).endsWith("ALWAYS true");
        assertThat(world.rayTraceBlocks(from, new Vector(1, 0, 0), -1)).isNull();
        assertThatThrownBy(() -> world.rayTraceBlocks(from, new Vector(0, 0, 0), 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Direction's magnitude (0.0) need to be greater than 0");
        World nether = Bukkit.getWorld("world_nether");
        assertThatThrownBy(() ->
                        world.rayTraceBlocks(new Location(nether, 0, 0, 0), new Vector(1, 0, 0), 1))
                .hasMessage("Location start cannot be in a different world");

        fake.rays.clear();
        assertThat(world.lineOfSightExists(from, from.clone().add(5, 0, 0))).isFalse();
        assertThat(fake.rays.get(0)).endsWith("NEVER true");
        fake.rayHit = null;
        assertThat(world.lineOfSightExists(from, from.clone().add(5, 0, 0))).isTrue();
        fake.rays.clear();
        assertThat(world.lineOfSightExists(from, from.clone().add(129, 0, 0))).isFalse();
        assertThat(world.lineOfSightExists(from, new Location(nether, 0, 70, 0))).isFalse();
        assertThat(fake.rays).as("no ray for those").isEmpty();

        assertThat(world.hasCollisionsIn(new BoundingBox(0, 0, 0, 1, 2, 3))).isTrue();
        assertThat(fake.collisionChecks).containsExactly(Vec3d.ZERO + " " + new Vec3d(1, 2, 3));

        nearestEntity();
    }

    /** The entity half of the rays; real boxes come with track E's getBoundingBox. */
    private void nearestEntity() {
        Entity far = boxed(new BoundingBox(8, 0, -1, 9, 1, 1));
        Entity near = boxed(new BoundingBox(4, 0, -1, 5, 1, 1));
        Entity aside = boxed(new BoundingBox(2, 0, 3, 3, 1, 4));
        Vector start = new Vector(0, 0.5, 0);
        Vector east = new Vector(1, 0, 0);
        RayTraceResult hit = Rays.nearest(List.of(far, near, aside), start, east, 20, 0);
        assertThat(hit.getHitEntity()).isSameAs(near);
        assertThat(hit.getHitBlockFace()).isEqualTo(BlockFace.WEST);
        assertThat(hit.getHitPosition()).isEqualTo(new Vector(4, 0.5, 0));
        assertThat(Rays.nearest(List.of(far, near), start, east, 3, 0)).isNull();
        assertThat(Rays.nearest(List.of(aside), start, east, 20, 3).getHitEntity()).isSameAs(aside);
        assertThat(Rays.nearest(List.of(), start, east, 20, 0)).isNull();
    }

    private static Entity boxed(BoundingBox box) {
        return (Entity)
                Proxy.newProxyInstance(
                        Entity.class.getClassLoader(),
                        new Class<?>[] {Entity.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "getBoundingBox" -> box.clone();
                                    case "equals" -> proxy == args[0];
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "toString" -> box.toString();
                                    default ->
                                            throw new UnsupportedOperationException(
                                                    method.getName());
                                });
    }

    private void blocksAndTrees(World world) {
        fake.blockWrites.clear();
        world.setType(1, 70, 2, Material.DIRT);
        world.setType(new Location(world, 1, 71, 2), Material.DIRT);
        world.setBlockData(1, 72, 2, Material.DIRT.createBlockData());
        world.setBlockData(new Location(world, 1, 73, 2), Material.DIRT.createBlockData());
        assertThat(fake.blockWrites).hasSize(4).allMatch(write -> write.contains("minecraft:dirt"));

        Map<TreeType, String> expected =
                Map.ofEntries(
                        Map.entry(TreeType.TREE, "oak"),
                        Map.entry(TreeType.BIG_TREE, "fancy_oak"),
                        Map.entry(TreeType.REDWOOD, "spruce"),
                        Map.entry(TreeType.TALL_REDWOOD, "pine"),
                        Map.entry(TreeType.BIRCH, "birch"),
                        Map.entry(TreeType.JUNGLE, "mega_jungle_tree"),
                        Map.entry(TreeType.SMALL_JUNGLE, "jungle_tree_no_vine"),
                        Map.entry(TreeType.COCOA_TREE, "jungle_tree"),
                        Map.entry(TreeType.JUNGLE_BUSH, "jungle_bush"),
                        Map.entry(TreeType.RED_MUSHROOM, "huge_red_mushroom"),
                        Map.entry(TreeType.BROWN_MUSHROOM, "huge_brown_mushroom"),
                        Map.entry(TreeType.SWAMP, "swamp_oak"),
                        Map.entry(TreeType.ACACIA, "acacia"),
                        Map.entry(TreeType.DARK_OAK, "dark_oak"),
                        Map.entry(TreeType.MEGA_REDWOOD, "mega_spruce"),
                        Map.entry(TreeType.MEGA_PINE, "mega_pine"),
                        Map.entry(TreeType.TALL_BIRCH, "super_birch_bees_0002"),
                        Map.entry(TreeType.CHORUS_PLANT, "chorus_plant"),
                        Map.entry(TreeType.CRIMSON_FUNGUS, "crimson_fungus_planted"),
                        Map.entry(TreeType.WARPED_FUNGUS, "warped_fungus_planted"),
                        Map.entry(TreeType.AZALEA, "azalea_tree"),
                        Map.entry(TreeType.MANGROVE, "mangrove"),
                        Map.entry(TreeType.TALL_MANGROVE, "tall_mangrove"),
                        Map.entry(TreeType.CHERRY, "cherry"));
        assertThat(expected).containsOnlyKeys(TreeType.values());
        expected.forEach((type, path) ->
                assertThat(Trees.featureKey(type)).as(type.name()).isEqualTo("minecraft:" + path));
        assertThat(world.generateTree(new Location(world, 1.5, 70, -2.5), TreeType.BIRCH)).isTrue();
        assertThat(fake.features).containsExactly("1,70,-3=minecraft:birch");
        offThreadTree(world);
    }

    /** Asked from another thread the tree is placed on the server thread, which answers. */
    private void offThreadTree(World world) {
        fake.features.clear();
        boolean[] placed = new boolean[1];
        Thread other =
                new Thread(() ->
                        placed[0] =
                                world.generateTree(new Location(world, 1, 70, 2), TreeType.TREE));
        other.start();
        try {
            while (other.isAlive()) {
                bridge.tick(1);
                other.join(10);
            }
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
        assertThat(placed[0]).isTrue();
        assertThat(fake.features).containsExactly("1,70,2=minecraft:oak");
        fake.features.clear();
    }

    private void chunksAndSettings(World world) {
        world.setChunkForceLoaded(0, 0, true);
        assertThat(world.isChunkForceLoaded(0, 0)).isTrue();
        assertThat(world.getForceLoadedChunks()).hasSize(1);
        world.setChunkForceLoaded(0, 0, false);
        assertThat(world.isChunkForceLoaded(0, 0)).isFalse();

        assertThat(world.isNatural()).isTrue();
        assertThat(world.isBedWorks()).isTrue();
        assertThat(world.isRespawnAnchorWorks()).isFalse();
        assertThat(world.isPiglinSafe()).isFalse();
        assertThat(world.isUltraWarm()).isFalse();
        assertThat(world.hasCeiling()).isFalse();
        assertThat(world.hasRaids()).isTrue();
        assertThat(world.isFixedTime()).isFalse();
        assertThat(world.isDayTime()).isTrue();
        assertThat(world.isHardcore()).isFalse();
        assertThat(world.getAllowAnimals()).isTrue();
        assertThat(world.getAllowMonsters()).isFalse();
        world.setSpawnFlags(true, false);
        assertThat(fake.spawnFlagWrites).containsExactly("true,false");

        for (SpawnCategory category : SpawnCategory.values()) {
            if (category == SpawnCategory.MISC) {
                continue;
            }
            assertThat(world.getSpawnLimit(category)).isEqualTo(Bukkit.getSpawnLimit(category));
            assertThat(world.getTicksPerSpawns(category))
                    .isEqualTo(Bukkit.getTicksPerSpawns(category));
        }
        assertThat(world.getMonsterSpawnLimit()).isEqualTo(Bukkit.getMonsterSpawnLimit());
        assertThat(world.getAnimalSpawnLimit()).isEqualTo(Bukkit.getAnimalSpawnLimit());
        assertThat(world.getWaterAnimalSpawnLimit()).isEqualTo(Bukkit.getWaterAnimalSpawnLimit());
        // Not Bukkit.getWaterAmbientSpawnLimit(): the API jar asks the server for the ambient one.
        assertThat(world.getWaterAmbientSpawnLimit())
                .isEqualTo(Bukkit.getSpawnLimit(SpawnCategory.WATER_AMBIENT));
        assertThat(world.getWaterUndergroundCreatureSpawnLimit())
                .isEqualTo(Bukkit.getWaterUndergroundCreatureSpawnLimit());
        assertThat(world.getAmbientSpawnLimit()).isEqualTo(Bukkit.getAmbientSpawnLimit());
        assertThat(world.getTicksPerAnimalSpawns()).isEqualTo(Bukkit.getTicksPerAnimalSpawns());
        assertThat(world.getTicksPerMonsterSpawns()).isEqualTo(Bukkit.getTicksPerMonsterSpawns());
        assertThat(world.getTicksPerWaterSpawns()).isEqualTo(Bukkit.getTicksPerWaterSpawns());
        assertThat(world.getTicksPerWaterAmbientSpawns())
                .isEqualTo(Bukkit.getTicksPerWaterAmbientSpawns());
        assertThat(world.getTicksPerWaterUndergroundCreatureSpawns())
                .isEqualTo(Bukkit.getTicksPerWaterUndergroundCreatureSpawns());
        assertThat(world.getTicksPerAmbientSpawns()).isEqualTo(Bukkit.getTicksPerAmbientSpawns());
        assertThatThrownBy(() -> world.getSpawnLimit(SpawnCategory.MISC))
                .hasMessage("SpawnCategory.MISC are not supported");
    }
}

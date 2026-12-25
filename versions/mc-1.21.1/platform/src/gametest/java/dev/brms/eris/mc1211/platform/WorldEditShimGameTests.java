// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonHeadBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The bodies of the facade shims of ADR-059, track A, in a running game: the members CraftBukkit
 * adds that WorldEdit's {@code v1_21} adapter calls. The rewrite of the call sites is a unit test
 * of the binding; here the shim class is called through the facade loader.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WorldEditShimGameTests {

    private WorldEditShimGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static Object bukkitServer() throws ReflectiveOperationException {
        return Class.forName("org.bukkit.Bukkit", true, PluginService.layerLoader())
                .getMethod("getServer")
                .invoke(null);
    }

    private static Object shim(String name, Class<?>[] types, Object... arguments)
            throws ReflectiveOperationException {
        ClassLoader facade = bukkitServer().getClass().getClassLoader();
        Method method =
                Class.forName("org.bukkit.craftbukkit.util.NmsShims", true, facade)
                        .getMethod(name, types);
        try {
            return method.invoke(null, arguments);
        } catch (InvocationTargetException e) {
            throw new AssertionError(name + " threw " + e.getCause(), e.getCause());
        }
    }

    private static Object setBlockState(
            LevelChunk chunk, BlockPos pos, BlockState state, boolean doPlace)
            throws ReflectiveOperationException {
        return shim(
                "setBlockState",
                new Class<?>[] {
                    LevelChunk.class, BlockPos.class, BlockState.class, boolean.class, boolean.class
                },
                chunk,
                pos,
                state,
                false,
                doPlace);
    }

    /** A sponge beside water soaks it in {@code onPlace}: only with {@code doPlace}. */
    @GameTest(template = "empty")
    public static void setBlockStateSkipsOnlyOnPlace(GameTestHelper helper)
            throws ReflectiveOperationException {
        ServerLevel level = helper.getLevel();
        BlockPos sponge = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos water = sponge.east();
        for (boolean doPlace : new boolean[] {false, true}) {
            level.setBlock(sponge, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(water, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
            Object old =
                    setBlockState(
                            level.getChunkAt(sponge),
                            sponge,
                            Blocks.SPONGE.defaultBlockState(),
                            doPlace);
            require(helper, old == Blocks.AIR.defaultBlockState(), "returned " + old);
            require(
                    helper,
                    level.getBlockState(sponge).is(doPlace ? Blocks.WET_SPONGE : Blocks.SPONGE),
                    "doPlace " + doPlace + ": " + level.getBlockState(sponge));
            require(
                    helper,
                    level.getFluidState(water).isEmpty() == doPlace,
                    "doPlace " + doPlace + ": water " + level.getBlockState(water));
            require(helper, !level.captureBlockSnapshots, "capture left on");
        }
        level.setBlock(sponge, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(water, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        helper.succeed();
    }

    /**
     * Replacing a piston head removes its base in {@code onRemove}. With {@code doPlace} false that
     * nested change must still reach its neighbours: the torch on the base drops. Inside a capture
     * of someone else, the change stays in that capture.
     */
    @GameTest(template = "empty")
    public static void setBlockStateAnnouncesNestedChanges(GameTestHelper helper)
            throws ReflectiveOperationException {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos head = base.east();
        BlockPos torch = base.above();
        for (boolean outerCapture : new boolean[] {false, true}) {
            int quiet = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
            level.setBlock(
                    base,
                    Blocks.PISTON
                            .defaultBlockState()
                            .setValue(PistonBaseBlock.FACING, Direction.EAST)
                            .setValue(PistonBaseBlock.EXTENDED, true),
                    quiet);
            level.setBlock(
                    head,
                    Blocks.PISTON_HEAD
                            .defaultBlockState()
                            .setValue(PistonHeadBlock.FACING, Direction.EAST),
                    quiet);
            level.setBlock(torch, Blocks.TORCH.defaultBlockState(), quiet);
            require(helper, level.getBlockState(torch).is(Blocks.TORCH), "no torch");
            ArrayList<BlockSnapshot> list = level.capturedBlockSnapshots;
            level.captureBlockSnapshots = outerCapture;
            try {
                setBlockState(
                        level.getChunkAt(head), head, Blocks.STONE.defaultBlockState(), false);
                require(
                        helper,
                        level.captureBlockSnapshots == outerCapture,
                        "capture flag changed");
                require(helper, level.capturedBlockSnapshots == list, "capture list changed");
                require(helper, level.getBlockState(head).is(Blocks.STONE), "head not replaced");
                require(helper, level.getBlockState(base).isAir(), "base not removed");
                require(
                        helper,
                        list.stream().anyMatch(s -> s.getPos().equals(base)) == outerCapture,
                        "captured " + list.size() + " with outer capture " + outerCapture);
                require(
                        helper,
                        level.getBlockState(torch).is(Blocks.TORCH) == outerCapture,
                        "torch " + level.getBlockState(torch) + " outer " + outerCapture);
            } finally {
                level.captureBlockSnapshots = false;
                list.clear();
            }
            level.setBlock(head, Blocks.AIR.defaultBlockState(), quiet);
            level.setBlock(torch, Blocks.AIR.defaultBlockState(), quiet);
        }
        helper.succeed();
    }

    /** One cell of this chunk, quart coordinates, Y clamped to the build height. */
    @GameTest(template = "empty")
    public static void setBiomeWritesOneCell(GameTestHelper helper)
            throws ReflectiveOperationException {
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        LevelChunk chunk = level.getChunkAt(at);
        Holder<Biome> desert =
                level.registryAccess()
                        .registryOrThrow(Registries.BIOME)
                        .getHolderOrThrow(Biomes.DESERT);
        int x = QuartPos.fromBlock(chunk.getPos().getMinBlockX()) + 1;
        int z = QuartPos.fromBlock(chunk.getPos().getMinBlockZ()) + 1;
        int y = QuartPos.fromBlock(at.getY());
        int top = QuartPos.fromBlock(chunk.getMaxBuildHeight() - 1);
        Holder<Biome> before = chunk.getNoiseBiome(x, y, z);
        Holder<Biome> neighbour = chunk.getNoiseBiome(x + 1, y, z);
        Holder<Biome> highest = chunk.getNoiseBiome(x, top, z);
        require(helper, !before.equals(desert), "already a desert");
        Class<?>[] types = {LevelChunk.class, int.class, int.class, int.class, Holder.class};
        chunk.setUnsaved(false);
        try {
            shim("setBiome", types, chunk, x, y, z, desert);
            require(helper, chunk.getNoiseBiome(x, y, z).equals(desert), "cell not written");
            require(helper, chunk.getNoiseBiome(x + 1, y, z).equals(neighbour), "neighbour");
            require(helper, chunk.isUnsaved(), "chunk not marked unsaved");
            shim("setBiome", types, chunk, x, 100_000, z, desert);
            require(helper, chunk.getNoiseBiome(x, top, z).equals(desert), "Y not clamped");
        } finally {
            shim("setBiome", types, chunk, x, y, z, before);
            shim("setBiome", types, chunk, x, top, z, highest);
        }
        helper.succeed();
    }

    /** {@code getWorld} and {@code getCraftServer} of the level. */
    @GameTest(template = "empty")
    public static void levelAnswersItsWorldAndServer(GameTestHelper helper)
            throws ReflectiveOperationException {
        ServerLevel level = helper.getLevel();
        Class<?>[] types = {ServerLevel.class};
        Object world = shim("getWorld", types, level);
        require(helper, world != null, "no world");
        require(
                helper,
                world.getClass().getMethod("getHandle").invoke(world) == level,
                "the world of another level");
        require(helper, shim("getCraftServer", types, level) == bukkitServer(), "server");
        helper.succeed();
    }

    /**
     * A pasted entity with a rider: both join, {@code CreatureSpawnEvent} reports the reason, and
     * {@code getBukkitEntity} answers the wrapper of the world. A cancelled spawn adds neither and
     * answers null.
     */
    @GameTest(template = "empty")
    public static void addsAnEntityWithItsPassengers(GameTestHelper helper)
            throws ReflectiveOperationException {
        ClassLoader layer = PluginService.layerLoader();
        ServerLevel level = helper.getLevel();
        Object server = bukkitServer();
        Class<?> bukkit = Class.forName("org.bukkit.Bukkit", true, layer);
        Object manager = bukkit.getMethod("getPluginManager").invoke(null);
        Class<?> managerType = Class.forName("org.bukkit.plugin.PluginManager", true, layer);
        Object plugin =
                managerType.getMethod("getPlugin", String.class).invoke(manager, "DriverUser");
        Class<?> listenerType = Class.forName("org.bukkit.event.Listener", true, layer);
        Class<?> executorType = Class.forName("org.bukkit.plugin.EventExecutor", true, layer);
        Class<?> priorityType = Class.forName("org.bukkit.event.EventPriority", true, layer);
        Class<?> pluginType = Class.forName("org.bukkit.plugin.Plugin", true, layer);
        Class<?> eventType =
                Class.forName("org.bukkit.event.entity.CreatureSpawnEvent", true, layer);
        Class<?> reasonType =
                Class.forName(
                        "org.bukkit.event.entity.CreatureSpawnEvent$SpawnReason", true, layer);
        Object custom = reasonType.getField("CUSTOM").get(null);
        List<Object> reasons = new ArrayList<>();
        boolean[] veto = {false};
        Object listener = NmsGameTests.proxy(layer, listenerType, (name, args) -> null);
        Object executor =
                NmsGameTests.proxy(
                        layer,
                        executorType,
                        (name, args) -> {
                            Object event = args[1];
                            reasons.add(event.getClass().getMethod("getSpawnReason").invoke(event));
                            event.getClass()
                                    .getMethod("setCancelled", boolean.class)
                                    .invoke(event, veto[0]);
                            return null;
                        });
        Class<?>[] add = {ServerLevel.class, Entity.class, reasonType};
        Class<?>[] wrap = {Entity.class};
        List<Entity> made = new ArrayList<>();
        try {
            managerType
                    .getMethod(
                            "registerEvent",
                            Class.class,
                            listenerType,
                            priorityType,
                            executorType,
                            pluginType)
                    .invoke(
                            manager,
                            eventType,
                            listener,
                            priorityType.getField("NORMAL").get(null),
                            executor,
                            plugin);
            Pig vehicle = ridden(helper, made);
            Entity rider = vehicle.getFirstPassenger();
            require(helper, shim("getBukkitEntity", wrap, vehicle) == null, "not added yet");
            shim("addFreshEntityWithPassengers", add, level, vehicle, custom);
            require(helper, vehicle.isAddedToLevel() && rider.isAddedToLevel(), "not added");
            require(helper, reasons.equals(List.of(custom, custom)), "reasons " + reasons);
            Object wrapper = shim("getBukkitEntity", wrap, vehicle);
            require(helper, wrapper != null, "no wrapper");
            require(
                    helper,
                    wrapper.getClass().getMethod("getHandle").invoke(wrapper) == vehicle,
                    "the wrapper of another entity");
            Object world = shim("getWorld", new Class<?>[] {ServerLevel.class}, level);
            require(
                    helper,
                    world.getClass()
                                    .getMethod("getEntity", java.util.UUID.class)
                                    .invoke(world, vehicle.getUUID())
                            == wrapper,
                    "a second wrapper");

            veto[0] = true;
            reasons.clear();
            Pig refused = ridden(helper, made);
            Entity refusedRider = refused.getFirstPassenger();
            shim("addFreshEntityWithPassengers", add, level, refused, custom);
            require(helper, reasons.equals(List.of(custom)), "events of a veto " + reasons);
            require(
                    helper,
                    !refused.isAddedToLevel() && !refusedRider.isAddedToLevel(),
                    "a refused entity or its rider joined");
            require(helper, shim("getBukkitEntity", wrap, refused) == null, "wrapper of refused");
        } finally {
            made.forEach(Entity::discard);
            NmsGameTests.removeHandlers(server, plugin);
        }
        helper.succeed();
    }

    /** A pig with a pig on it, neither in the level. */
    private static Pig ridden(GameTestHelper helper, List<Entity> made) {
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        Pig vehicle = EntityType.PIG.create(helper.getLevel());
        Pig rider = EntityType.PIG.create(helper.getLevel());
        vehicle.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        rider.moveTo(vehicle.position());
        require(helper, rider.startRiding(vehicle, true), "could not mount");
        made.add(rider);
        made.add(vehicle);
        return vehicle;
    }
}

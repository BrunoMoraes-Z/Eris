// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.Tri;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of the CraftBukkit facade and the per-plugin NMS grant (ADR-012, ADR-013, track
 * N1). The server runs with {@code [plugins] nms-plugins} of {@code eris.toml} listing only {@code
 * NmsGranted}; {@code NmsUngranted} runs the same code without the grant.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class NmsGameTests {

    private NmsGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    /** The "nms[...]" report lines the fixture plugins sent to the joining player. */
    @SuppressWarnings("removal") // the only mock server player the game offers
    private static List<String> reports(GameTestHelper helper, ServerPlayer player) {
        List<String> lines = new ArrayList<>();
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.getConnection().channel();
        Object packet;
        while ((packet = channel.readOutbound()) != null) {
            if (packet instanceof ClientboundSystemChatPacket chat) {
                String text = chat.content().getString();
                if (text.startsWith("nms[")) {
                    lines.add(text);
                }
            }
        }
        return lines;
    }

    private static String line(GameTestHelper helper, List<String> lines, String plugin) {
        return lines.stream()
                .filter(l -> l.startsWith("nms[" + plugin + "] "))
                .findFirst()
                .orElseGet(() -> {
                    helper.fail("No report from " + plugin + " in " + lines);
                    return null;
                });
    }

    /**
     * A granted plugin casts to {@code CraftPlayer}, reads the {@code ServerPlayer}, gets the same
     * Guava and Brigadier classes as Minecraft and replaces {@code perm} like LuckPerms; the
     * ungranted twin gets a clear error naming the allow-list and nothing crashes.
     */
    @GameTest(template = "empty")
    @SuppressWarnings("removal")
    public static void craftPlayerGrantedAndUngranted(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        try {
            List<String> lines = reports(helper, player);
            String granted = line(helper, lines, "NmsGranted");
            String ungranted = line(helper, lines, "NmsUngranted");

            require(helper, granted.contains("cast=ok"), "cast: " + granted);
            require(
                    helper,
                    granted.contains("field=" + player.getGameProfile().getName() + "/true/0"),
                    "field: " + granted);
            require(helper, granted.contains("guava=size0"), "guava: " + granted);
            require(helper, granted.contains("brigadier=ok"), "brigadier: " + granted);
            // M2: CraftWorld#getHandle is the player's level, the chain reaches CraftEntity.
            require(
                    helper,
                    granted.contains("world=minecraft:overworld/true/true")
                            || granted.contains("world=minecraft:overworld/true/false"),
                    "world: " + granted);
            require(helper, granted.contains("entity=true/true/20.0/true"), "entity: " + granted);
            // M3 (N2): CraftItemStack, mirror, CraftInventoryPlayer and CraftMagicNumbers.
            require(
                    helper,
                    granted.contains("items=true/true/true/true/true/true/true"),
                    "items: " + granted);
            // M3 blocks half (N2): CraftBlock, CraftBlockData, CraftBlockState, CraftMagicNumbers.
            require(
                    helper,
                    granted.contains("blocks=true/true/true/true/true/true/true/true"),
                    "blocks: " + granted);
            // The test server is not a dedicated server: getServer() is a ClassCastException, as
            // casting a non-dedicated server must be. The dedicated case is a system test.
            require(
                    helper,
                    granted.contains("server=ERR(ClassCastException"),
                    "server: " + granted);
            // before: Eris's own PermissibleBase, answers false; after the injection: the
            // replacement answers, only for its node, and reports the node as set.
            require(
                    helper,
                    granted.contains("perm=PermissibleBase/false/true/false/true"),
                    "perm: " + granted);
            // ADR-059: the watchdog class as WorldEdit reads it.
            require(helper, granted.contains("watchdog=true/true"), "watchdog: " + granted);

            require(helper, ungranted.contains("ERR(NoClassDefFoundError"), ungranted);
            require(helper, !ungranted.contains("=ok"), ungranted);
            require(helper, ungranted.contains("nms-plugins"), ungranted);
            require(helper, ungranted.contains("NmsUngranted"), ungranted);

            // The plugin replaced the permissible: a check from the mod side (the bridge) sees it.
            Tri bridge =
                    PluginService.bridge().permissions().check(player.getUUID(), "nms.probe.yes");
            require(helper, bridge == Tri.TRUE, "bridge answer after injection: " + bridge);
            Tri other =
                    PluginService.bridge().permissions().check(player.getUUID(), "nms.probe.no");
            require(helper, other != Tri.TRUE, "unrelated node granted: " + other);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * M2: a mob has a {@code CraftLivingEntity} whose {@code getHandle()} is the live Minecraft
     * entity, a non-living entity a {@code CraftEntity}, and the world a {@code CraftWorld} whose
     * handle is the level; the same wrapper comes back for the same entity.
     */
    @GameTest(template = "empty")
    public static void craftEntitiesOfMobsAndWorlds(GameTestHelper helper)
            throws ReflectiveOperationException {
        ClassLoader layer = PluginService.layerLoader();
        Class<?> bukkit = Class.forName("org.bukkit.Bukkit", true, layer);
        net.minecraft.world.entity.animal.Pig pig =
                helper.spawn(
                        net.minecraft.world.entity.EntityType.PIG,
                        new net.minecraft.core.BlockPos(1, 2, 1));
        net.minecraft.world.entity.item.ItemEntity item =
                new net.minecraft.world.entity.item.ItemEntity(
                        helper.getLevel(),
                        pig.getX(),
                        pig.getY(),
                        pig.getZ(),
                        new net.minecraft.world.item.ItemStack(
                                net.minecraft.world.item.Items.STONE));
        helper.getLevel().addFreshEntity(item);
        try {
            Object world =
                    bukkit.getMethod("getWorld", java.util.UUID.class)
                            .invoke(null, pigWorldUuid(helper, layer));
            require(helper, world != null, "world by uuid");
            require(
                    helper,
                    world.getClass().getName().equals("org.bukkit.craftbukkit.CraftWorld"),
                    "world class " + world.getClass().getName());
            require(
                    helper,
                    world.getClass().getMethod("getHandle").invoke(world) == helper.getLevel(),
                    "CraftWorld#getHandle is the level");
            Object wrapper =
                    world.getClass()
                            .getMethod("getEntity", java.util.UUID.class)
                            .invoke(world, pig.getUUID());
            require(helper, wrapper != null, "pig wrapper");
            require(
                    helper,
                    wrapper.getClass().getName().equals("org.bukkit.craftbukkit.entity.CraftPig"),
                    "pig class " + wrapper.getClass().getName());
            require(
                    helper,
                    wrapper.getClass().getMethod("getHandle").invoke(wrapper) == pig,
                    "CraftPig#getHandle is the pig");
            // The shape keeps its chain (ADR-036 Amendment B): an Animals, a CraftLivingEntity.
            require(
                    helper,
                    Class.forName("org.bukkit.entity.Animals", false, layer).isInstance(wrapper)
                            && Class.forName(
                                            "org.bukkit.craftbukkit.entity.CraftLivingEntity",
                                            false,
                                            wrapper.getClass().getClassLoader())
                                    .isInstance(wrapper),
                    "pig is Animals and CraftLivingEntity");
            require(
                    helper,
                    wrapper
                            == world.getClass()
                                    .getMethod("getEntity", java.util.UUID.class)
                                    .invoke(world, pig.getUUID()),
                    "one wrapper per entity");
            Object health = wrapper.getClass().getMethod("getHealth").invoke(wrapper);
            require(helper, ((Double) health) == pig.getHealth(), "health forwarded: " + health);
            Object plain =
                    world.getClass()
                            .getMethod("getEntity", java.util.UUID.class)
                            .invoke(world, item.getUUID());
            require(
                    helper,
                    plain != null
                            && plain.getClass()
                                    .getName()
                                    .equals("org.bukkit.craftbukkit.entity.CraftItem"),
                    "item class " + (plain == null ? null : plain.getClass().getName()));
            require(
                    helper,
                    plain.getClass().getMethod("getHandle").invoke(plain) == item,
                    "CraftEntity#getHandle is the item");
        } finally {
            pig.discard();
            item.discard();
        }
        helper.succeed();
    }

    /**
     * ADR-012: the classes of an exact type have Paper's typed {@code getHandle()}, resolved as a
     * compiled call resolves it. A mod's entity keeps the untyped handle, also when its wrapper's
     * shape says something its class is not (the bridge derives the category from the class, so the
     * mismatch is made by asking the factory for a monster over a hound).
     */
    @GameTest(template = "empty")
    public static void typedHandlesOfExactTypesOnly(GameTestHelper helper) throws Throwable {
        ClassLoader layer = PluginService.layerLoader();
        Class<?> bukkit = Class.forName("org.bukkit.Bukkit", true, layer);
        var at = new net.minecraft.core.BlockPos(1, 2, 1);
        var pig = helper.spawn(net.minecraft.world.entity.EntityType.PIG, at);
        var hound = helper.spawn(TestModEntities.HOUND, at);
        var grumbler = helper.spawn(TestModEntities.GRUMBLER, at);
        var wagon = helper.spawn(TestModEntities.FREIGHT_WAGON, at);
        try {
            Object server = bukkit.getMethod("getServer").invoke(null);
            Object world =
                    bukkit.getMethod("getWorld", java.util.UUID.class)
                            .invoke(null, pigWorldUuid(helper, layer));
            var byUuid = world.getClass().getMethod("getEntity", java.util.UUID.class);
            Object wrappedPig = byUuid.invoke(world, pig.getUUID());
            var typed =
                    java.lang.invoke.MethodHandles.publicLookup()
                            .findVirtual(
                                    wrappedPig.getClass(),
                                    "getHandle",
                                    java.lang.invoke.MethodType.methodType(
                                            net.minecraft.world.entity.animal.Pig.class));
            require(helper, typed.invoke(wrappedPig) == pig, "CraftPig#getHandle():Pig");
            Object wrappedHound = byUuid.invoke(world, hound.getUUID());
            untypedHandle(
                    helper, wrappedHound, hound, net.minecraft.world.entity.LivingEntity.class);
            untypedHandle(
                    helper,
                    byUuid.invoke(world, grumbler.getUUID()),
                    grumbler,
                    net.minecraft.world.entity.LivingEntity.class);
            untypedHandle(
                    helper,
                    byUuid.invoke(world, wagon.getUUID()),
                    wagon,
                    net.minecraft.world.entity.Entity.class);

            ClassLoader facade = server.getClass().getClassLoader();
            Class<?> factory =
                    Class.forName("dev.brms.eris.craftbukkit.CraftFacadeImpl", true, facade);
            Object monster =
                    java.util.Arrays.stream(
                                    Class.forName(
                                                    "dev.brms.eris.mc1211.paper.EntityShape",
                                                    true,
                                                    facade)
                                            .getEnumConstants())
                            .filter(c -> c.toString().equals("MONSTER"))
                            .findFirst()
                            .orElseThrow();
            var build =
                    java.util.Arrays.stream(factory.getMethods())
                            .filter(m -> m.getName().equals("newLivingEntity"))
                            .findFirst()
                            .orElseThrow();
            Object mismatched =
                    build.invoke(
                            factory.getConstructor().newInstance(),
                            server,
                            bridgeOf(wrappedHound),
                            monster);
            require(
                    helper,
                    mismatched.getClass().getSimpleName().equals("CraftMonster"),
                    "shape " + mismatched.getClass().getName());
            untypedHandle(helper, mismatched, hound, net.minecraft.world.entity.LivingEntity.class);
        } finally {
            pig.discard();
            hound.discard();
            grumbler.discard();
            wagon.discard();
        }
        helper.succeed();
    }

    /**
     * ADR-012: a held wrapper keeps to its own entity, as on Paper. Neither another type that took
     * the UUID nor an entity of another type the wrapper was copied to becomes its handle.
     */
    @GameTest(template = "empty")
    public static void aHeldWrapperNeverAnswersAnotherType(GameTestHelper helper) throws Throwable {
        ClassLoader layer = PluginService.layerLoader();
        Class<?> bukkit = Class.forName("org.bukkit.Bukkit", true, layer);
        var at = new net.minecraft.core.BlockPos(1, 2, 1);
        var pig = helper.spawn(net.minecraft.world.entity.EntityType.PIG, at);
        var copied = helper.spawn(net.minecraft.world.entity.EntityType.PIG, at);
        var chicken = net.minecraft.world.entity.EntityType.CHICKEN.create(helper.getLevel());
        try {
            Object world =
                    bukkit.getMethod("getWorld", java.util.UUID.class)
                            .invoke(null, pigWorldUuid(helper, layer));
            var byUuid = world.getClass().getMethod("getEntity", java.util.UUID.class);
            Object held = byUuid.invoke(world, pig.getUUID());
            Object heldCopy = byUuid.invoke(world, copied.getUUID());
            var handle = held.getClass().getMethod("getHandle");

            pig.discard();
            chicken.setUUID(pig.getUUID());
            chicken.setPos(pig.position());
            require(helper, helper.getLevel().addFreshEntity(chicken), "chicken added");
            require(helper, handle.invoke(held) == pig, "another type under the UUID");

            var cow = net.minecraft.world.entity.EntityType.COW.create(helper.getLevel());
            cow.restoreFrom(copied);
            Object offThread =
                    java.util.concurrent.CompletableFuture.supplyAsync(
                                    () -> {
                                        try {
                                            return handle.invoke(heldCopy);
                                        } catch (ReflectiveOperationException e) {
                                            return e.getCause();
                                        }
                                    })
                            .join();
            require(helper, offThread == copied, "copied to a cow, answered " + offThread);
        } finally {
            pig.discard();
            copied.discard();
            chicken.discard();
        }
        helper.succeed();
    }

    /**
     * ADR-012: a mod's mob built with a vanilla type is not that type's class, so it must not get
     * the wrapper that types {@code getHandle()} with it.
     */
    @GameTest(template = "empty")
    public static void aModsMobOfAVanillaTypeKeepsAnUntypedHandle(GameTestHelper helper)
            throws ReflectiveOperationException {
        ClassLoader layer = PluginService.layerLoader();
        Class<?> bukkit = Class.forName("org.bukkit.Bukkit", true, layer);
        var mob =
                new net.minecraft.world.entity.PathfinderMob(
                        net.minecraft.world.entity.EntityType.PIG, helper.getLevel()) {};
        var at = helper.absolutePos(new net.minecraft.core.BlockPos(1, 2, 1));
        mob.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        mob.setNoAi(true);
        require(helper, helper.getLevel().addFreshEntity(mob), "mob added");
        try {
            Object world =
                    bukkit.getMethod("getWorld", java.util.UUID.class)
                            .invoke(null, pigWorldUuid(helper, layer));
            Object wrapper =
                    world.getClass()
                            .getMethod("getEntity", java.util.UUID.class)
                            .invoke(world, mob.getUUID());
            untypedHandle(helper, wrapper, mob, net.minecraft.world.entity.LivingEntity.class);
        } finally {
            mob.discard();
        }
        helper.succeed();
    }

    /**
     * ADR-012: the fields the facade's server declares under Paper's names hold the very objects
     * the server answers with.
     */
    @GameTest(template = "empty")
    public static void craftServerFieldsHoldTheServersOwnObjects(GameTestHelper helper)
            throws ReflectiveOperationException {
        ClassLoader layer = PluginService.layerLoader();
        Object server =
                Class.forName("org.bukkit.Bukkit", true, layer).getMethod("getServer").invoke(null);
        Class<?> api = Class.forName("org.bukkit.Server", true, layer);
        var accessors =
                java.util.Map.of(
                        "commandMap", "getCommandMap",
                        "bukkitVersion", "getBukkitVersion",
                        "logger", "getLogger",
                        "helpMap", "getHelpMap",
                        "messenger", "getMessenger",
                        "pluginManager", "getPluginManager",
                        "scheduler", "getScheduler");
        for (var entry : accessors.entrySet()) {
            var field = server.getClass().getDeclaredField(entry.getKey());
            field.setAccessible(true);
            Object answered = api.getMethod(entry.getValue()).invoke(server);
            require(
                    helper,
                    answered != null && field.get(server) == answered,
                    entry.getKey() + " is " + field.get(server) + ", not " + answered);
        }
        helper.succeed();
    }

    /**
     * ADR-009 Amendment J: off the server thread {@code CraftPlayer#getHandle()} answers the new
     * player object right after a respawn, with no call on the server thread in between
     * (ProtocolLib reads players in packet listeners). A change of dimension keeps the object; a
     * player who left keeps the last one.
     */
    @GameTest(template = "empty")
    @SuppressWarnings("removal") // the only mock player in the level
    public static void aPlayersHandleFollowsTheRespawnOffTheServerThread(GameTestHelper helper)
            throws ReflectiveOperationException {
        ClassLoader layer = PluginService.layerLoader();
        Class<?> bukkit = Class.forName("org.bukkit.Bukkit", true, layer);
        var byUuid = bukkit.getMethod("getPlayer", java.util.UUID.class);
        var list = helper.getLevel().getServer().getPlayerList();
        ServerPlayer first = helper.makeMockServerPlayerInLevel();
        ServerPlayer current = first;
        try {
            Object held = byUuid.invoke(null, first.getUUID());
            var handle = held.getClass().getMethod("getHandle");
            require(helper, offThread(handle, held) == first, "before any respawn");

            first.setHealth(0);
            ServerPlayer reborn = list.respawn(first, false, Entity.RemovalReason.KILLED);
            current = reborn;
            require(helper, reborn != first, "a new object");
            require(helper, offThread(handle, held) == reborn, "after a death");

            ServerPlayer returned =
                    list.respawn(reborn, true, Entity.RemovalReason.CHANGED_DIMENSION);
            current = returned;
            require(helper, offThread(handle, held) == returned, "after the End return");

            var nether =
                    helper.getLevel().getServer().getLevel(net.minecraft.world.level.Level.NETHER);
            returned.teleportTo(nether, 0.5, 80, 0.5, 0, 0);
            require(helper, offThread(handle, held) == returned, "in the nether");
            returned.teleportTo(helper.getLevel(), 0.5, 80, 0.5, 0, 0);

            list.remove(returned);
            ServerPlayer again = helper.makeMockServerPlayerInLevel();
            current = again;
            Object rejoined = byUuid.invoke(null, again.getUUID());
            require(helper, rejoined != held, "a new wrapper after a rejoin");
            require(helper, offThread(handle, rejoined) == again, "after a rejoin");
            require(helper, offThread(handle, held) == returned, "the one who left");
        } finally {
            if (list.getPlayer(current.getUUID()) == current) {
                list.remove(current);
            }
        }
        helper.succeed();
    }

    /**
     * A real rejoin, with the same profile: the new wrapper follows the respawn, and the wrapper of
     * the session that ended is let go of, so that nothing it is asked moves it to the new object.
     */
    @GameTest(template = "empty")
    public static void aRejoinedProfileFollowsOnlyItsOwnSession(GameTestHelper helper)
            throws ReflectiveOperationException {
        ClassLoader layer = PluginService.layerLoader();
        var byUuid =
                Class.forName("org.bukkit.Bukkit", true, layer)
                        .getMethod("getPlayer", java.util.UUID.class);
        var list = helper.getLevel().getServer().getPlayerList();
        var profile = new GameProfile(java.util.UUID.randomUUID(), "eris-rejoin");
        ServerPlayer current = join(helper, profile);
        try {
            Object before = byUuid.invoke(null, profile.getId());
            var handle = before.getClass().getMethod("getHandle");
            ServerPlayer first = current;
            list.remove(first);

            current = join(helper, profile);
            Object after = byUuid.invoke(null, profile.getId());
            // Reaches the old wrapper's bridge, which finds the profile's new player.
            before.getClass().getMethod("getHealth").invoke(before);
            require(helper, offThread(handle, before) == first, "the session that ended");

            current.setHealth(0);
            current = list.respawn(current, false, Entity.RemovalReason.KILLED);
            require(helper, offThread(handle, after) == current, "after the respawn");
            require(helper, offThread(handle, before) == first, "still the one that ended");
        } finally {
            list.remove(current);
        }
        helper.succeed();
    }

    /** A listener above Eris's that throws must not keep the new object from the wrapper. */
    @SuppressWarnings("removal") // the only mock player in the level
    @GameTest(template = "empty")
    public static void aThrowingRespawnListenerDoesNotKeepTheHandleBack(GameTestHelper helper)
            throws ReflectiveOperationException {
        ClassLoader layer = PluginService.layerLoader();
        var list = helper.getLevel().getServer().getPlayerList();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Object held =
                Class.forName("org.bukkit.Bukkit", true, layer)
                        .getMethod("getPlayer", java.util.UUID.class)
                        .invoke(null, player.getUUID());
        var handle = held.getClass().getMethod("getHandle");
        java.util.function.Consumer<PlayerEvent.PlayerRespawnEvent> throwing =
                event -> {
                    if (event.getEntity().getUUID().equals(player.getUUID())) {
                        throw new IllegalStateException("a mod's listener, on purpose");
                    }
                };
        NeoForge.EVENT_BUS.addListener(
                EventPriority.HIGHEST, false, PlayerEvent.PlayerRespawnEvent.class, throwing);
        try {
            player.setHealth(0);
            boolean thrown = false;
            try {
                list.respawn(player, false, Entity.RemovalReason.KILLED);
            } catch (IllegalStateException expected) {
                thrown = true;
            }
            require(helper, thrown, "the listener did not run");
            require(
                    helper,
                    offThread(handle, held) == list.getPlayer(player.getUUID()),
                    "the removed player after a listener threw");
        } finally {
            NeoForge.EVENT_BUS.unregister(throwing);
            ServerPlayer last = list.getPlayer(player.getUUID());
            if (last != null) {
                list.remove(last);
            }
        }
        helper.succeed();
    }

    /** A respawn inside a respawn's handler: the outer one's player is gone when it goes on. */
    @SuppressWarnings("removal") // the only mock player in the level
    @GameTest(template = "empty")
    public static void aRespawnInsideARespawnLeavesTheLivePlayer(GameTestHelper helper)
            throws ReflectiveOperationException {
        ClassLoader layer = PluginService.layerLoader();
        var list = helper.getLevel().getServer().getPlayerList();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Object held =
                Class.forName("org.bukkit.Bukkit", true, layer)
                        .getMethod("getPlayer", java.util.UUID.class)
                        .invoke(null, player.getUUID());
        var handle = held.getClass().getMethod("getHandle");
        var nested = new java.util.concurrent.atomic.AtomicReference<ServerPlayer>();
        var entered = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.function.Consumer<PlayerEvent.PlayerRespawnEvent> again =
                event -> {
                    if (event.getEntity().getUUID().equals(player.getUUID())
                            && entered.compareAndSet(false, true)) {
                        nested.set(
                                list.respawn(
                                        (ServerPlayer) event.getEntity(),
                                        false,
                                        Entity.RemovalReason.KILLED));
                    }
                };
        NeoForge.EVENT_BUS.addListener(
                EventPriority.HIGHEST, false, PlayerEvent.PlayerRespawnEvent.class, again);
        try {
            player.setHealth(0);
            list.respawn(player, false, Entity.RemovalReason.KILLED);
            require(helper, nested.get() != null, "no respawn inside");
            require(helper, offThread(handle, held) == nested.get(), "the outer, removed player");
        } finally {
            NeoForge.EVENT_BUS.unregister(again);
            ServerPlayer last = list.getPlayer(player.getUUID());
            if (last != null) {
                list.remove(last);
            }
        }
        helper.succeed();
    }

    private static ServerPlayer join(GameTestHelper helper, GameProfile profile) {
        var server = helper.getLevel().getServer();
        var cookie = CommonListenerCookie.createInitial(profile, false);
        ServerPlayer player =
                new ServerPlayer(server, helper.getLevel(), profile, cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    private static Object offThread(java.lang.reflect.Method handle, Object wrapper) {
        return java.util.concurrent.CompletableFuture.supplyAsync(
                        () -> {
                            try {
                                return handle.invoke(wrapper);
                            } catch (ReflectiveOperationException e) {
                                return e.getCause();
                            }
                        })
                .join();
    }

    private static void untypedHandle(
            GameTestHelper helper, Object wrapper, Object entity, Class<?> declared)
            throws ReflectiveOperationException {
        var handle = wrapper.getClass().getMethod("getHandle");
        String name = wrapper.getClass().getSimpleName();
        require(
                helper,
                handle.getReturnType() == declared,
                name + " narrows getHandle to " + handle.getReturnType());
        require(helper, handle.invoke(wrapper) == entity, name + "#getHandle");
    }

    private static Object bridgeOf(Object wrapper) throws ReflectiveOperationException {
        for (Class<?> type = wrapper.getClass(); type != null; type = type.getSuperclass()) {
            for (var method : type.getDeclaredMethods()) {
                if (method.getName().equals("entityBridge") && method.getParameterCount() == 0) {
                    method.setAccessible(true);
                    return method.invoke(wrapper);
                }
            }
        }
        throw new NoSuchMethodException("entityBridge");
    }

    private static java.util.UUID pigWorldUuid(GameTestHelper helper, ClassLoader layer)
            throws ReflectiveOperationException {
        // The game test level is the overworld: the Bukkit world with this dimension key.
        Class<?> bukkit = Class.forName("org.bukkit.Bukkit", true, layer);
        for (Object world : (List<?>) bukkit.getMethod("getWorlds").invoke(null)) {
            Object key = world.getClass().getMethod("getKey").invoke(world);
            if (key.toString().equals(helper.getLevel().dimension().location().toString())) {
                return (java.util.UUID) world.getClass().getMethod("getUID").invoke(world);
            }
        }
        throw new IllegalStateException("no Bukkit world for " + helper.getLevel().dimension());
    }

    /**
     * A refused placement under the facade: plugins see a {@code Craft} object, and it must say the
     * entity never entered the world.
     */
    @GameTest(template = "empty")
    @SuppressWarnings("removal")
    public static void aRefusedHangingIsInvalidOnTheFacade(GameTestHelper helper)
            throws ReflectiveOperationException {
        ClassLoader layer = PluginService.layerLoader();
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
                Class.forName("org.bukkit.event.hanging.HangingPlaceEvent", true, layer);
        List<Object> entities = new ArrayList<>();
        Object listener = proxy(layer, listenerType, (name, args) -> null);
        Object executor =
                proxy(
                        layer,
                        executorType,
                        (name, args) -> {
                            Object event = args[1];
                            entities.add(event.getClass().getMethod("getEntity").invoke(event));
                            event.getClass()
                                    .getMethod("setCancelled", boolean.class)
                                    .invoke(event, true);
                            return null;
                        });
        var register =
                managerType.getMethod(
                        "registerEvent",
                        Class.class,
                        listenerType,
                        priorityType,
                        executorType,
                        pluginType);
        Object normal = priorityType.getField("NORMAL").get(null);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        BlockPos support = helper.absolutePos(new BlockPos(2, 2, 1));
        try {
            register.invoke(manager, eventType, listener, normal, executor, plugin);
            helper.getLevel().setBlock(support, Blocks.STONE.defaultBlockState(), 3);
            helper.getLevel().setBlock(support.south(), Blocks.AIR.defaultBlockState(), 3);
            ItemStack painting = new ItemStack(Items.PAINTING);
            player.setItemInHand(InteractionHand.MAIN_HAND, painting);
            painting.useOn(
                    new UseOnContext(
                            player,
                            InteractionHand.MAIN_HAND,
                            new BlockHitResult(
                                    Vec3.atCenterOf(support), Direction.SOUTH, support, false)));
            require(helper, entities.size() == 1, "events: " + entities);
            Object entity = entities.get(0);
            require(
                    helper,
                    entity.getClass()
                            .getName()
                            .equals("org.bukkit.craftbukkit.entity.CraftPainting"),
                    "not the facade's wrapper: " + entity.getClass());
            Class<?> entityType = Class.forName("org.bukkit.entity.Entity", true, layer);
            require(
                    helper,
                    Boolean.FALSE.equals(entityType.getMethod("isValid").invoke(entity)),
                    "a refused painting says it is valid");
        } finally {
            removeHandlers(bukkit.getMethod("getServer").invoke(null), plugin);
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * Removes what this test registered, so that the hanging hook is off again for the tests that
     * follow. The disable callback switches the hook off now instead of within a second. The plugin
     * registers nothing itself.
     */
    static void removeHandlers(Object server, Object plugin) throws ReflectiveOperationException {
        Class<?> type = pluginClass(plugin);
        Class.forName("org.bukkit.event.HandlerList", true, type.getClassLoader())
                .getMethod("unregisterAll", type)
                .invoke(null, plugin);
        // The binding's own manager: the facade's server has a field of that name too, Paper's.
        Class<?> binding = server.getClass();
        while (!binding.getSimpleName().equals("ErisServer")) {
            binding = binding.getSuperclass();
        }
        var manager = binding.getDeclaredField("pluginManager");
        manager.setAccessible(true);
        ((Runnable) field(manager.get(server), "disableListener")).run();
    }

    private static Class<?> pluginClass(Object plugin) throws ClassNotFoundException {
        return Class.forName("org.bukkit.plugin.Plugin", true, plugin.getClass().getClassLoader());
    }

    private static Object field(Object target, String name) throws ReflectiveOperationException {
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            for (var field : type.getDeclaredFields()) {
                if (field.getName().equals(name)) {
                    field.setAccessible(true);
                    return field.get(target);
                }
            }
        }
        throw new NoSuchFieldException(name);
    }

    interface Calls {
        Object call(String name, Object[] args) throws ReflectiveOperationException;
    }

    static Object proxy(ClassLoader layer, Class<?> type, Calls calls) {
        return java.lang.reflect.Proxy.newProxyInstance(
                layer,
                new Class<?>[] {type},
                (self, method, args) ->
                        switch (method.getName()) {
                            case "hashCode" -> System.identityHashCode(self);
                            case "equals" -> self == args[0];
                            case "toString" -> type.getSimpleName() + " of a GameTest";
                            default -> calls.call(method.getName(), args);
                        });
    }

    /**
     * The facade is defined by its own loader: not by the plugin layer, not by the game layer. The
     * server singleton is its {@code CraftServer}, and the libraries that cross the Paper
     * API/Minecraft border are one copy.
     */
    @GameTest(template = "empty")
    public static void facadeIsIsolated(GameTestHelper helper) throws ReflectiveOperationException {
        ClassLoader layer = PluginService.layerLoader();
        ClassLoader game = ErisPlatform.class.getClassLoader();
        Class<?> bukkit = Class.forName("org.bukkit.Bukkit", true, layer);
        Object server = bukkit.getMethod("getServer").invoke(null);
        require(
                helper,
                server.getClass().getName().equals("org.bukkit.craftbukkit.CraftServer"),
                "server is " + server.getClass().getName());
        ClassLoader facade = server.getClass().getClassLoader();
        require(
                helper,
                "eris-craftbukkit-facade".equals(facade.getName()),
                "facade loader " + facade);
        for (ClassLoader other : List.of(layer, game)) {
            try {
                Class.forName("org.bukkit.craftbukkit.CraftServer", false, other);
                helper.fail("CraftServer is visible from " + other);
            } catch (ClassNotFoundException expected) {
                // Only granted plugins reach the facade, through their overlay.
            }
        }
        for (String name :
                List.of(
                        "com.google.common.collect.Multimap",
                        "com.google.gson.Gson",
                        "it.unimi.dsi.fastutil.objects.Object2IntMap",
                        "com.mojang.brigadier.CommandDispatcher",
                        "org.joml.Vector3f")) {
            Class<?> fromLayer = Class.forName(name, false, layer);
            Class<?> fromGame = Class.forName(name, false, game);
            require(helper, fromLayer == fromGame, name + " exists twice (layer and game)");
        }
        helper.succeed();
    }

    /**
     * ADR-012, amendment on reflective members: the plugin rewrite that serves {@code Level#world}
     * to ProtocolLib leaves the game class alone, so a mod that enumerates {@code Level} sees it
     * load and finds no member of the Bukkit API.
     */
    @GameTest(template = "empty")
    public static void levelReflectsWithoutBukkitTypes(GameTestHelper helper) {
        for (java.lang.reflect.Field field : Level.class.getDeclaredFields()) {
            require(helper, !field.getType().getName().startsWith("org.bukkit."), "field " + field);
        }
        for (java.lang.reflect.Method method : Level.class.getDeclaredMethods()) {
            require(
                    helper,
                    !method.getReturnType().getName().startsWith("org.bukkit."),
                    "method " + method);
            for (Class<?> parameter : method.getParameterTypes()) {
                require(helper, !parameter.getName().startsWith("org.bukkit."), "method " + method);
            }
        }
        helper.succeed();
    }
}

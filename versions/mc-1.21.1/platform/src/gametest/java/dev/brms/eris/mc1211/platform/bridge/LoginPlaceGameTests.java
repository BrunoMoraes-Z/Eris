// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.PlayerRespawn;
import dev.brms.eris.bridge.RespawnCause;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.TeleportReason;
import dev.brms.eris.bridge.TeleportRequest;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.ChestBoat;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The login place, the latency and a plugin's respawn (ADR-067). Item tests count named stacks
 * everywhere they can be.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings({"try", "removal"}) // a subscription is held open, not called
public final class LoginPlaceGameTests {

    private static final String BATCH = "eris_login_place";
    // The keep inventory rule is the server's: these run apart from the death tests.
    private static final String RULE_BATCH = "eris_respawn_rule";

    private LoginPlaceGameTests() {}

    // --- fixture -----------------------------------------------------------------------------

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ErisGameBridge bridge() {
        return PluginService.bridge();
    }

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static Vec3 spot(GameTestHelper helper) {
        return Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2, 3, 2)));
    }

    private static GameProfile profile() {
        UUID id = UUID.randomUUID();
        return new GameProfile(id, "eris-r-" + id.toString().substring(0, 8));
    }

    /** A real {@code placeNewPlayer} with a saved-data load, over an embedded channel. */
    private static ServerPlayer join(GameTestHelper helper, GameProfile profile, int latency) {
        CommonListenerCookie cookie =
                new CommonListenerCookie(
                        profile,
                        latency,
                        ClientInformation.createDefault(),
                        false,
                        net.neoforged.neoforge.network.connection.ConnectionType.OTHER);
        ServerPlayer player =
                new ServerPlayer(
                        server(helper),
                        server(helper).overworld(),
                        profile,
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server(helper).getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    private static ServerPlayer survivor(GameTestHelper helper) {
        ServerPlayer player = join(helper, profile(), 0);
        player.setGameMode(GameType.SURVIVAL);
        Vec3 at = spot(helper);
        player.teleportTo(helper.getLevel(), at.x, at.y, at.z, 0, 0);
        return player;
    }

    private static void leave(ServerPlayer player) {
        var list = player.server.getPlayerList();
        ServerPlayer listed = list.getPlayer(player.getUUID());
        if (listed != null) {
            list.remove(listed);
        }
    }

    private static List<Object> packets(ServerPlayer player) {
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.getConnection().channel();
        List<Object> all = new ArrayList<>();
        Object packet;
        while ((packet = channel.readOutbound()) != null) {
            all.add(packet);
        }
        return all;
    }

    private static ItemStack named(String name, Item item, int count) {
        ItemStack stack = new ItemStack(item, count);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return stack;
    }

    private static String describe(ItemStack stack) {
        return stack.getHoverName().getString() + " x" + stack.getCount();
    }

    private static Subscription moveLogin(
            UUID id, LocationRecord to, AtomicReference<LocationRecord> seen) {
        return bridge().hooks()
                .spawnLocation()
                .subscribe(event -> {
                    if (event.player().uuid().equals(id)) {
                        seen.set(event.location());
                        event.location(to);
                    }
                });
    }

    private static LocationRecord in(ServerLevel level, double x, double y, double z) {
        return new LocationRecord(level.dimension().location().toString(), x, y, z, 90, 10);
    }

    // --- mixins ------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void loginAndLifeMixinsAreApplied(GameTestHelper helper) {
        require(helper, MixinAudit.isApplied("PlayerListLoginMixin"), "PlayerListLoginMixin");
        require(helper, MixinAudit.isApplied("ServerPlayerLifeMixin"), "ServerPlayerLifeMixin");
        helper.succeed();
    }

    // --- login place -------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void loginInAnotherWorldIsToldToTheClient(GameTestHelper helper) {
        GameProfile profile = profile();
        ServerLevel nether = server(helper).getLevel(Level.NETHER);
        AtomicReference<LocationRecord> seen = new AtomicReference<>();
        List<UUID> changed = new ArrayList<>();
        ServerPlayer player = null;
        try (var move = moveLogin(profile.getId(), in(nether, 8.5, 70, 8.5), seen);
                var worlds =
                        bridge().hooks()
                                .changedWorld()
                                .subscribe(e -> changed.add(e.player().uuid()))) {
            player = join(helper, profile, 0);
            ClientboundLoginPacket login =
                    packets(player).stream()
                            .filter(ClientboundLoginPacket.class::isInstance)
                            .map(ClientboundLoginPacket.class::cast)
                            .findFirst()
                            .orElseThrow();
            require(
                    helper,
                    login.commonPlayerSpawnInfo().dimension() == Level.NETHER,
                    "the login packet names " + login.commonPlayerSpawnInfo().dimension());
            require(helper, player.serverLevel() == nether, "level " + player.serverLevel());
            require(helper, nether.players().contains(player), "not a player of the nether");
            require(
                    helper,
                    player.position().equals(new Vec3(8.5, 70, 8.5)) && player.getYRot() == 90,
                    "placed at " + player.position() + " " + player.getYRot());
            require(
                    helper,
                    "minecraft:overworld".equals(seen.get().worldKey()),
                    "the event saw " + seen.get());
            require(helper, !changed.contains(profile.getId()), "a world change was reported");
        } finally {
            if (player != null) {
                leave(player);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anUnknownWorldKeepsTheGamesPlace(GameTestHelper helper) {
        GameProfile profile = profile();
        AtomicReference<LocationRecord> seen = new AtomicReference<>();
        ServerPlayer player = null;
        try (var move =
                moveLogin(
                        profile.getId(), new LocationRecord("eris:nowhere", 0, 0, 0, 0, 0), seen)) {
            player = join(helper, profile, 0);
            require(
                    helper,
                    player.serverLevel() == server(helper).overworld()
                            && player.getX() == seen.get().x(),
                    "moved to " + player.serverLevel() + " " + player.position());
        } finally {
            if (player != null) {
                leave(player);
            }
        }
        helper.succeed();
    }

    /** The chest boat a player left in, with its cargo, must come along and not be copied. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    public static void savedVehicleKeepsItsCargoInAnotherWorld(GameTestHelper helper) {
        GameProfile profile = profile();
        String tag = profile.getName();
        ServerLevel home = helper.getLevel();
        ServerLevel nether = server(helper).getLevel(Level.NETHER);
        ServerPlayer player = join(helper, profile, 0);
        Vec3 at = spot(helper);
        player.teleportTo(home, at.x, at.y, at.z, 0, 0);
        ChestBoat boat = new ChestBoat(home, at.x, at.y, at.z);
        boat.setItem(0, named(tag + "a", Items.DIAMOND, 3));
        boat.setItem(26, named(tag + "b", Items.STONE, 64));
        require(helper, home.addFreshEntity(boat), "the boat was not added");
        require(helper, player.startRiding(boat, true), "could not mount");
        UUID boatId = boat.getUUID();
        leave(player);
        require(helper, boat.isRemoved(), "the logout left the boat behind");

        ServerPlayer back;
        AtomicReference<LocationRecord> seen = new AtomicReference<>();
        try (var move = moveLogin(profile.getId(), in(nether, at.x, at.y, at.z), seen)) {
            back = join(helper, profile, 0);
        }
        require(helper, back.serverLevel() == nether, "joined " + back.serverLevel());
        requireRide(helper, back, nether, boatId, tag);
        require(helper, home.getEntity(boatId) == null, "a copy of the boat stayed at home");
        leave(back);

        // And once more with nobody listening: the game's place, the same boat.
        ServerPlayer again = join(helper, profile, 0);
        require(helper, again.serverLevel() == nether, "joined " + again.serverLevel());
        requireRide(helper, again, nether, boatId, tag);
        Entity ride = again.getVehicle();
        leave(again);
        require(helper, ride.isRemoved(), "the boat stayed after the second logout");
        helper.succeed();
    }

    /**
     * A plugin sends the player far from where it logged out. As on Paper the saved boat is loaded
     * at its saved position in the chosen world and mounting it takes the player there; nothing of
     * it may be lost over the following ticks or a second logout.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 300)
    public static void savedVehicleSurvivesAFarLoginPlace(GameTestHelper helper) {
        GameProfile profile = profile();
        String tag = profile.getName();
        ServerLevel home = helper.getLevel();
        ServerLevel nether = server(helper).getLevel(Level.NETHER);
        ServerPlayer player = join(helper, profile, 0);
        Vec3 spot = spot(helper);
        Vec3 at = new Vec3(spot.x, 100, spot.z);
        player.teleportTo(home, at.x, at.y, at.z, 0, 0);
        ChestBoat boat = new ChestBoat(home, at.x, at.y, at.z);
        boat.setNoGravity(true); // saved with the boat: it must not fall while the test waits
        boat.setItem(0, named(tag + "a", Items.DIAMOND, 3));
        boat.setItem(26, named(tag + "b", Items.STONE, 64));
        require(helper, home.addFreshEntity(boat), "the boat was not added");
        require(helper, player.startRiding(boat, true), "could not mount");
        UUID boatId = boat.getUUID();
        leave(player);

        ServerPlayer back;
        AtomicReference<LocationRecord> seen = new AtomicReference<>();
        try (var move =
                moveLogin(profile.getId(), in(nether, at.x + 4000, at.y, at.z + 4000), seen)) {
            back = join(helper, profile, 0);
        }
        requireRide(helper, back, nether, boatId, tag);
        helper.runAfterDelay(
                40,
                () -> {
                    requireRide(helper, back, nether, boatId, tag);
                    require(
                            helper,
                            Math.abs(back.getX() - at.x) < 2 && Math.abs(back.getZ() - at.z) < 2,
                            "the rider is at " + back.position());
                    require(helper, home.getEntity(boatId) == null, "a copy stayed at home");
                    leave(back);
                    ServerPlayer again = join(helper, profile, 0);
                    requireRide(helper, again, nether, boatId, tag);
                    leave(again);
                    helper.succeed();
                });
    }

    private static void requireRide(
            GameTestHelper helper, ServerPlayer player, ServerLevel level, UUID id, String tag) {
        Entity vehicle = player.getVehicle();
        require(helper, vehicle instanceof ChestBoat, "rides " + vehicle);
        require(
                helper,
                vehicle.getUUID().equals(id) && vehicle.level() == level && !vehicle.isRemoved(),
                "wrong boat " + vehicle);
        ChestBoat boat = (ChestBoat) vehicle;
        List<String> cargo = new ArrayList<>();
        for (int slot = 0; slot < boat.getContainerSize(); slot++) {
            if (!boat.getItem(slot).isEmpty()) {
                cargo.add(slot + " " + describe(boat.getItem(slot)));
            }
        }
        require(
                helper,
                cargo.equals(List.of("0 " + tag + "a x3", "26 " + tag + "b x64")),
                "cargo " + cargo);
    }

    // --- respawn -----------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void respawnThenTeleport(GameTestHelper helper) {
        ServerPlayer player = survivor(helper);
        UUID id = player.getUUID();
        PlayerBridge wrapper = bridge().wrap(player);
        List<RespawnCause> causes = new ArrayList<>();
        ServerPlayer next = null;
        try (var respawns =
                bridge().hooks()
                        .respawn()
                        .subscribe((PlayerRespawn e) -> {
                            if (e.player().uuid().equals(id)) {
                                causes.add(e.cause());
                                // A call from inside the event does nothing.
                                e.player().respawn();
                            }
                        })) {
            wrapper.respawn(); // alive: nothing
            require(helper, causes.isEmpty(), "a living player respawned");
            player.kill();
            wrapper.respawn();
            next = server(helper).getPlayerList().getPlayer(id);
            require(helper, next != player && next.getHealth() > 0, "not respawned");
            require(helper, player.connection.player == next, "the session kept the old player");
            require(helper, causes.equals(List.of(RespawnCause.PLUGIN)), "causes " + causes);
            LocationRecord to =
                    in(helper.getLevel(), spot(helper).x, spot(helper).y, spot(helper).z);
            require(
                    helper,
                    wrapper.teleport(new TeleportRequest(to, TeleportReason.PLUGIN, false, false)),
                    "teleport refused");
            require(helper, next.position().equals(spot(helper)), "at " + next.position());
        } finally {
            leave(next == null ? player : next);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = RULE_BATCH + "_drop", timeoutTicks = 100)
    public static void respawnFromTheDeathEventLosesAndCopiesNothing(GameTestHelper helper) {
        respawnInDeath(helper, false);
    }

    @GameTest(template = "empty", batch = RULE_BATCH + "_keep", timeoutTicks = 100)
    public static void respawnFromTheDeathEventWithKeptInventory(GameTestHelper helper) {
        respawnInDeath(helper, true);
    }

    private static void respawnInDeath(GameTestHelper helper, boolean keep) {
        GameRules.BooleanValue rule =
                helper.getLevel().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY);
        boolean before = rule.get();
        rule.set(keep, server(helper));
        ServerPlayer player = survivor(helper);
        UUID id = player.getUUID();
        String tag = player.getGameProfile().getName();
        player.getInventory().setItem(0, named(tag + "a", Items.STONE, 7));
        player.getInventory().setItem(20, named(tag + "b", Items.DIRT, 5));
        player.getInventory().setItem(40, named(tag + "c", Items.SHIELD, 1));
        List<RespawnCause> causes = new ArrayList<>();
        Subscription respawns =
                bridge().hooks()
                        .respawn()
                        .subscribe((PlayerRespawn e) -> {
                            if (e.player().uuid().equals(id)) {
                                causes.add(e.cause());
                            }
                        });
        Subscription deaths =
                bridge().entityHooks()
                        .playerDeath()
                        .subscribe(death -> {
                            if (death.player().uuid().equals(id)) {
                                death.player().respawn();
                                death.player().respawn();
                            }
                        });
        try {
            player.kill();
            require(
                    helper,
                    server(helper).getPlayerList().getPlayer(id) == player && causes.isEmpty(),
                    "respawned while dying");
        } finally {
            deaths.close();
        }
        helper.runAfterDelay(
                5,
                () -> {
                    ServerPlayer next = server(helper).getPlayerList().getPlayer(id);
                    try {
                        require(helper, next != player && next.getHealth() > 0, "not respawned");
                        require(helper, player.connection.player == next, "old session player");
                        require(
                                helper,
                                causes.equals(List.of(RespawnCause.PLUGIN)),
                                "causes " + causes);
                        List<ItemEntity> lying =
                                helper
                                        .getLevel()
                                        .getEntitiesOfClass(
                                                ItemEntity.class,
                                                new AABB(spot(helper), spot(helper)).inflate(6))
                                        .stream()
                                        .filter(e ->
                                                e.getItem()
                                                        .getHoverName()
                                                        .getString()
                                                        .startsWith(tag))
                                        .toList();
                        List<String> all = new ArrayList<>();
                        lying.forEach(e -> all.add("ground " + describe(e.getItem())));
                        for (int slot = 0; slot < next.getInventory().getContainerSize(); slot++) {
                            ItemStack stack = next.getInventory().getItem(slot);
                            if (!stack.isEmpty()) {
                                all.add("inventory " + describe(stack));
                            }
                        }
                        all.sort(null);
                        String where = keep ? "inventory " : "ground ";
                        require(
                                helper,
                                all.equals(
                                        List.of(
                                                where + tag + "a x7",
                                                where + tag + "b x5",
                                                where + tag + "c x1")),
                                "items " + all);
                        lying.forEach(Entity::discard);
                    } finally {
                        respawns.close();
                        rule.set(before, server(helper));
                        leave(next);
                    }
                    helper.succeed();
                });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void respawnWhileLeavingDoesNothing(GameTestHelper helper) {
        ServerPlayer player = survivor(helper);
        UUID id = player.getUUID();
        player.kill();
        try (var quits =
                bridge().hooks()
                        .quit()
                        .subscribe(e -> {
                            if (e.player().uuid().equals(id)) {
                                e.player().respawn();
                            }
                        })) {
            leave(player);
        }
        require(helper, server(helper).getPlayerList().getPlayer(id) == null, "a ghost is listed");
        require(
                helper,
                server(helper).getPlayerList().getPlayers().stream()
                        .noneMatch(p -> p.getUUID().equals(id)),
                "a ghost is in the list");
        require(helper, helper.getLevel().getPlayerByUUID(id) == null, "a ghost is in the world");
        helper.succeed();
    }

    // --- latency -----------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    public static void latencyIsReadOffTheMainThreadAndStays(GameTestHelper helper) {
        ServerPlayer player = join(helper, profile(), 57);
        PlayerBridge wrapper = bridge().wrap(player);
        require(helper, wrapper.latency() == 57, "latency " + wrapper.latency());
        player.setGameMode(GameType.SURVIVAL);
        player.kill();
        // A dead player is removed from the world after a second but stays connected.
        player.remove(Entity.RemovalReason.KILLED); // what tickDeath does
        require(helper, offThread(wrapper) == 57, "off thread " + offThread(wrapper));
        leave(player);
        require(helper, offThread(wrapper) == 57, "after leaving " + offThread(wrapper));
        helper.succeed();
    }

    private static int offThread(PlayerBridge wrapper) {
        return java.util.concurrent.CompletableFuture.supplyAsync(wrapper::latency).join();
    }
}

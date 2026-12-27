// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.EntityTeleport;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PortalCreate;
import dev.brms.eris.bridge.PortalTravel;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.TeleportReason;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.OrderProbe;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.PortalMixinSupport;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.BlockUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EndPortalBlock;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.Portal;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

/**
 * The portal hooks of ADR-064, each asked for alone. Every test runs within one tick. Each one
 * travels from its own distance so that no test finds the portal of another.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings({"try", "removal"}) // a subscription is held open; the mock server player
public final class PortalGameTests {

    private static final String BATCH = "eris_portals";

    private static final BlockPos FLOOR = new BlockPos(2, 1, 2);

    private PortalGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static Subscription travels(GameTestHelper helper, Consumer<PortalTravel> handler) {
        return bridge(helper).worldHooks().portals().travel().subscribe(handler, () -> false);
    }

    private static Subscription creations(GameTestHelper helper, Consumer<PortalCreate> handler) {
        return bridge(helper).worldHooks().portals().create().subscribe(handler, () -> false);
    }

    private static ServerLevel nether(GameTestHelper helper) {
        return helper.getLevel().getServer().getLevel(Level.NETHER);
    }

    /** A pig far from every other test's, so that its exit in the Nether is its own. */
    private static Pig traveller(GameTestHelper helper, int slot) {
        Pig pig = EntityType.PIG.create(helper.getLevel());
        BlockPos at = helper.absolutePos(FLOOR).offset(slot * 4096, 4, 0);
        pig.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0F, 0.0F);
        return pig;
    }

    private static DimensionTransition through(GameTestHelper helper, Pig pig) {
        return ((NetherPortalBlock) Blocks.NETHER_PORTAL)
                .getPortalDestination(helper.getLevel(), pig, pig.blockPosition());
    }

    private static boolean portalNear(GameTestHelper helper, Pig pig) {
        BlockPos exit = BlockPos.containing(pig.getX() / 8, pig.getY(), pig.getZ() / 8);
        return nether(helper)
                .getPortalForcer()
                .findClosestPortalPosition(exit, true, nether(helper).getWorldBorder())
                .isPresent();
    }

    /** The ERROR lines of the portal block while the action runs. */
    private static List<String> errors(Runnable action) {
        List<String> seen = new ArrayList<>();
        AbstractAppender appender =
                new AbstractAppender("eris-portal-test", null, null, true, Property.EMPTY_ARRAY) {
                    @Override
                    public void append(LogEvent event) {
                        if (event.getLevel() == org.apache.logging.log4j.Level.ERROR
                                && event.getLoggerName().contains("NetherPortalBlock")) {
                            seen.add(event.getMessage().getFormattedMessage());
                        }
                    }
                };
        appender.start();
        Logger root = (Logger) LogManager.getRootLogger();
        root.addAppender(appender);
        try {
            action.run();
        } finally {
            root.removeAppender(appender);
            appender.stop();
        }
        return seen;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void thePortalMixinsAreApplied(GameTestHelper helper) {
        // Loads the class that is not loaded with the blocks.
        helper.getLevel().getPortalForcer();
        for (String mixin :
                new String[] {
                    "NetherPortalBlockMixin",
                    "PortalForcerMixin",
                    "EndPortalBlockMixin",
                    "PortalFireEventMixin",
                    "EntityPortalMixin"
                }) {
            require(helper, MixinAudit.isApplied(mixin), mixin);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedTravelSearchesAndBuildsNothing(GameTestHelper helper) {
        Pig pig = traveller(helper, 1);
        List<PortalTravel> seen = new ArrayList<>();
        DimensionTransition[] result = {null};
        try (Subscription plugin =
                travels(
                        helper,
                        event -> {
                            seen.add(event);
                            event.cancelled(true);
                        })) {
            List<String> errors = errors(() -> result[0] = through(helper, pig));
            require(helper, errors.isEmpty(), "errors " + errors);
        }
        require(helper, result[0] == null, "travelled");
        require(helper, !portalNear(helper, pig), "a portal was built");
        PortalTravel event = seen.get(0);
        require(helper, event.reason() == TeleportReason.NETHER_PORTAL, "reason");
        require(helper, event.searchRadius() == 16 && event.creationRadius() == 16, "radii");
        require(helper, event.to().worldKey().equals("minecraft:the_nether"), "to");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedPairIsNotBuiltAndNamesItsTraveller(GameTestHelper helper) {
        Pig pig = traveller(helper, 2);
        List<PortalCreate> seen = new ArrayList<>();
        DimensionTransition[] result = {null};
        try (Subscription plugin =
                creations(
                        helper,
                        event -> {
                            seen.add(event);
                            event.cancelled(true);
                        })) {
            List<String> errors = errors(() -> result[0] = through(helper, pig));
            require(helper, errors.isEmpty(), "errors " + errors);
        }
        require(helper, result[0] == null, "travelled");
        require(helper, !portalNear(helper, pig), "a portal was built");
        require(helper, seen.size() == 1, "events " + seen.size());
        PortalCreate event = seen.get(0);
        require(helper, event.reason() == PortalCreate.Reason.NETHER_PAIR, "reason");
        require(helper, event.entity().orElseThrow().uuid().equals(pig.getUUID()), "traveller");
        boolean portal = false;
        for (int i = 0; i < event.blocks().size(); i++) {
            portal |= event.blocks().state(i).startsWith("minecraft:nether_portal");
        }
        require(helper, portal, "no portal block in the list");

        // Allowed: built once, and nothing stood there while the plugin was asked.
        boolean[] early = {false};
        int[] radii = {0, 0};
        try (Subscription plugin =
                creations(
                        helper,
                        event2 -> {
                            early[0] = portalNear(helper, pig);
                            // Nobody asked for other radii: a mod's own must reach the game.
                            PortalMixinSupport.Scope scope =
                                    PortalMixinSupport.scope(nether(helper));
                            radii[0] = scope.searchRadius();
                            radii[1] = scope.creationRadius();
                        })) {
            result[0] = through(helper, pig);
        }
        require(helper, result[0] != null && !early[0], "allowed: early " + early[0]);
        require(helper, portalNear(helper, pig), "allowed: no portal");
        require(
                helper,
                radii[0] == PortalMixinSupport.Scope.UNSET
                        && radii[1] == PortalMixinSupport.Scope.UNSET,
                "radii " + radii[0] + " " + radii[1]);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void thePluginMayForbidANewPortalAlsoAgainstAModsAnswer(GameTestHelper helper) {
        Pig pig = traveller(helper, 3);
        DimensionTransition[] result = {null};
        OrderProbe.PORTAL_ANSWER =
                Optional.of(
                        new BlockUtil.FoundRectangle(
                                BlockPos.containing(pig.getX() / 8, 70, pig.getZ() / 8), 2, 3));
        try (Subscription plugin = travels(helper, event -> event.canCreatePortal(false))) {
            List<String> errors = errors(() -> result[0] = through(helper, pig));
            require(helper, errors.isEmpty(), "errors " + errors);
        } finally {
            OrderProbe.PORTAL_ANSWER = null;
        }
        require(helper, result[0] == null, "travelled through the mod's answer");
        require(helper, !portalNear(helper, pig), "a portal was built");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theDestinationWorldAndSearchRadiusAreThePlugins(GameTestHelper helper) {
        Pig pig = traveller(helper, 4);
        require(helper, through(helper, pig) != null, "control");
        // Where the portal really is: the game may place it away from the exit.
        BlockPos exit =
                nether(helper)
                        .getPortalForcer()
                        .findClosestPortalPosition(
                                BlockPos.containing(pig.getX() / 8, pig.getY(), pig.getZ() / 8),
                                false,
                                nether(helper).getWorldBorder())
                        .orElseThrow();
        // Beside the portal just built: found within the game's radius, not within 0.
        for (int radius : new int[] {16, 0}) {
            DimensionTransition result;
            try (Subscription plugin =
                    travels(
                            helper,
                            event -> {
                                event.to(
                                        new LocationRecord(
                                                "minecraft:the_nether",
                                                exit.getX() + 12,
                                                exit.getY(),
                                                exit.getZ() + 12,
                                                0.0F,
                                                0.0F));
                                event.searchRadius(radius);
                                event.canCreatePortal(false);
                            })) {
                result = through(helper, pig);
            }
            require(helper, (result != null) == (radius == 16), "radius " + radius);
        }
        DimensionTransition moved;
        try (Subscription plugin =
                travels(
                        helper,
                        event ->
                                event.to(
                                        new LocationRecord(
                                                "minecraft:overworld",
                                                pig.getX() + 40,
                                                pig.getY(),
                                                pig.getZ(),
                                                0.0F,
                                                0.0F)))) {
            moved = through(helper, pig);
        }
        require(helper, moved != null && moved.newLevel() == helper.getLevel(), "world");
        require(helper, Math.abs(moved.pos().x - pig.getX() - 40) < 20, "place " + moved.pos());
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFakePlayerFiresNoTravel(GameTestHelper helper) {
        ServerPlayer fake = FakePlayerFactory.getMinecraft(helper.getLevel());
        BlockPos at = helper.absolutePos(FLOOR).offset(5 * 4096, 4, 0);
        fake.moveTo(at.getX(), at.getY(), at.getZ(), 0.0F, 0.0F);
        List<PortalTravel> seen = new ArrayList<>();
        try (Subscription plugin = travels(helper, seen::add)) {
            ((NetherPortalBlock) Blocks.NETHER_PORTAL)
                    .getPortalDestination(helper.getLevel(), fake, at);
        }
        require(helper, seen.isEmpty(), "events " + seen.size());
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anItemEntityAsksToo(GameTestHelper helper) {
        BlockPos at = helper.absolutePos(FLOOR).offset(8 * 4096, 4, 0);
        ItemEntity item =
                new ItemEntity(
                        helper.getLevel(),
                        at.getX(),
                        at.getY(),
                        at.getZ(),
                        new ItemStack(Items.DIAMOND));
        List<PortalTravel> seen = new ArrayList<>();
        DimensionTransition result;
        try (Subscription plugin =
                travels(
                        helper,
                        event -> {
                            seen.add(event);
                            event.cancelled(true);
                        })) {
            result =
                    ((NetherPortalBlock) Blocks.NETHER_PORTAL)
                            .getPortalDestination(helper.getLevel(), item, at);
        }
        require(helper, result == null, "travelled");
        require(helper, seen.get(0).entity().uuid().equals(item.getUUID()), "entity");
        helper.succeed();
    }

    /** A mod's portal block: it answers one place and counts what runs after the move. */
    private static final class ModPortal implements Portal {
        private final ServerLevel destination;
        private final Vec3 place;
        int after;

        ModPortal(ServerLevel destination, Vec3 place) {
            this.destination = destination;
            this.place = place;
        }

        @Override
        public DimensionTransition getPortalDestination(
                ServerLevel level, Entity entity, BlockPos pos) {
            return new DimensionTransition(
                    destination, place, Vec3.ZERO, 0.0F, 0.0F, false, moved -> after++);
        }
    }

    /** A portal that leads high into the Nether, above the test's own position. */
    private static ModPortal toNether(GameTestHelper helper, int slot) {
        BlockPos at = helper.absolutePos(FLOOR).offset(slot * 4096, 0, 0);
        return new ModPortal(nether(helper), new Vec3(at.getX() / 8, 100, at.getZ() / 8));
    }

    private static void step(Entity entity, Portal portal) {
        entity.setAsInsidePortal(portal, entity.blockPosition());
        entity.baseTick();
    }

    private static Entity arrived(ServerLevel level, Entity entity) {
        return level.getEntity(entity.getUUID());
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aModPortalCanBeRefusedOrLeftAlone(GameTestHelper helper) {
        ModPortal portal = toNether(helper, 9);
        Pig refused = traveller(helper, 9);
        List<PortalTravel> seen = new ArrayList<>();
        try (Subscription plugin =
                travels(
                        helper,
                        event -> {
                            seen.add(event);
                            event.cancelled(true);
                        })) {
            step(refused, portal);
        }
        require(helper, seen.size() == 1, "events " + seen.size());
        PortalTravel event = seen.get(0);
        require(helper, event.reason() == TeleportReason.UNKNOWN, "reason");
        require(helper, event.to().worldKey().equals("minecraft:the_nether"), "to");
        require(helper, event.searchRadius() == 0 && !event.canCreatePortal(), "radii");
        require(helper, !refused.isRemoved() && portal.after == 0, "refused: it travelled");
        require(helper, refused.isOnPortalCooldown(), "no cooldown");

        Pig allowed = traveller(helper, 9);
        try (Subscription plugin = travels(helper, seen::add)) {
            step(allowed, portal);
        }
        require(helper, allowed.isRemoved() && portal.after == 1, "unedited: the callback");
        Entity copy = arrived(nether(helper), allowed);
        if (copy != null) {
            copy.discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aModPortalCanBeRedirected(GameTestHelper helper) {
        ModPortal portal = toNether(helper, 10);
        Pig pig = traveller(helper, 10);
        double x = pig.getX() + 32;
        ServerLevel end = helper.getLevel().getServer().getLevel(Level.END);
        // Taken at its join: the chunk it arrives in is not loaded yet for a lookup.
        List<Entity> joined = new ArrayList<>();
        Consumer<EntityJoinLevelEvent> arrival =
                event -> {
                    if (event.getEntity().getUUID().equals(pig.getUUID())) {
                        joined.add(event.getEntity());
                    }
                };
        NeoForge.EVENT_BUS.addListener(arrival);
        try (Subscription plugin =
                travels(
                        helper,
                        event ->
                                event.to(
                                        new LocationRecord(
                                                "minecraft:the_end",
                                                x,
                                                90,
                                                pig.getZ(),
                                                30.0F,
                                                0.0F)))) {
            step(pig, portal);
        } finally {
            NeoForge.EVENT_BUS.unregister(arrival);
        }
        require(helper, pig.isRemoved(), "it did not travel");
        require(helper, portal.after == 0, "the mod's callback ran for another place");
        require(helper, joined.size() == 1 && joined.get(0).level() == end, "joined " + joined);
        Entity copy = joined.get(0);
        require(helper, Math.abs(copy.getX() - x) < 0.01, "at " + copy.position());
        require(helper, copy.getYRot() == 30.0F, "rotation " + copy.getYRot());
        copy.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void onlyAModPortalToAnotherDimensionIsAsked(GameTestHelper helper) {
        List<PortalTravel> seen = new ArrayList<>();
        Pig pig = traveller(helper, 11);
        ModPortal near = new ModPortal(helper.getLevel(), pig.position().add(3.0, 0.0, 0.0));
        try (Subscription plugin = travels(helper, seen::add)) {
            step(pig, near);
        }
        require(helper, seen.isEmpty() && near.after == 1, "same dimension " + seen.size());

        // A vanilla nether portal asks in its own hook, once.
        Pig through = traveller(helper, 12);
        try (Subscription plugin = travels(helper, seen::add)) {
            step(through, (NetherPortalBlock) Blocks.NETHER_PORTAL);
        }
        require(helper, seen.size() == 1, "nether portal asked " + seen.size());
        require(helper, seen.get(0).reason() == TeleportReason.NETHER_PORTAL, "reason");
        Entity copy = arrived(nether(helper), through);
        if (copy != null) {
            copy.discard();
        }

        // An item entity asks like any other.
        BlockPos at = helper.absolutePos(FLOOR).offset(13 * 4096, 4, 0);
        ItemEntity item =
                new ItemEntity(
                        helper.getLevel(),
                        at.getX(),
                        at.getY(),
                        at.getZ(),
                        new ItemStack(Items.DIAMOND));
        try (Subscription plugin =
                travels(
                        helper,
                        event -> {
                            seen.add(event);
                            event.cancelled(true);
                        })) {
            step(item, toNether(helper, 13));
        }
        require(helper, seen.size() == 2 && !item.isRemoved(), "item " + seen.size());
        require(helper, seen.get(1).entity().uuid().equals(item.getUUID()), "entity");

        // A mod may still refuse, later than the plugins.
        Pig vetoed = traveller(helper, 14);
        ModPortal portal = toNether(helper, 14);
        Consumer<EntityTravelToDimensionEvent> veto =
                event -> {
                    if (event.getEntity() == vetoed) {
                        event.setCanceled(true);
                    }
                };
        NeoForge.EVENT_BUS.addListener(veto);
        try (Subscription plugin = travels(helper, seen::add)) {
            step(vetoed, portal);
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
        }
        require(helper, seen.size() == 3, "asked before the mod " + seen.size());
        require(helper, !vetoed.isRemoved() && portal.after == 0, "the mod's veto");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPlayerThroughAModPortalAndOutOfTheEnd(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-q-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        ServerLevel end = helper.getLevel().getServer().getLevel(Level.END);
        List<String> order = new ArrayList<>();
        try {
            player.setGameMode(GameType.CREATIVE);
            Consumer<EntityTeleport> teleported = event -> order.add("teleport " + event.reason());
            try (Subscription travel =
                            travels(helper, event -> order.add("travel " + event.reason()));
                    Subscription teleport =
                            bridge(helper)
                                    .entityHooks()
                                    .teleport()
                                    .subscribe(teleported, () -> false)) {
                step(player, toNether(helper, 15));
            }
            require(helper, player.serverLevel() == nether(helper), "not in the Nether");
            require(
                    helper,
                    order.equals(List.of("travel UNKNOWN", "teleport UNKNOWN")),
                    "order " + order);

            player.teleportTo(end, 100.0, 60.0, 0.0, 0.0F, 0.0F);
            player.setPortalCooldown(0);
            order.clear();
            try (Subscription travel = travels(helper, event -> order.add("travel"))) {
                step(player, (EndPortalBlock) Blocks.END_PORTAL);
            }
            require(helper, player.serverLevel() != end, "still in the End");
            require(helper, order.isEmpty(), "leaving the End " + order);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    private static void frame(GameTestHelper helper) {
        for (int x = 0; x < 4; x++) {
            for (int y = 0; y < 5; y++) {
                boolean edge = x == 0 || x == 3 || y == 0 || y == 4;
                helper.setBlock(FLOOR.offset(x, y, 0), edge ? Blocks.OBSIDIAN : Blocks.AIR);
            }
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedFrameStaysUnlit(GameTestHelper helper) {
        BlockPos inside = FLOOR.offset(1, 1, 0);
        List<PortalCreate> seen = new ArrayList<>();
        frame(helper);
        try (Subscription plugin =
                creations(
                        helper,
                        event -> {
                            seen.add(event);
                            event.cancelled(true);
                        })) {
            helper.setBlock(inside, Blocks.FIRE);
        }
        helper.assertBlockPresent(Blocks.FIRE, inside);
        require(helper, seen.size() == 1, "events " + seen.size());
        require(helper, seen.get(0).reason() == PortalCreate.Reason.FIRE, "reason");
        require(helper, seen.get(0).entity().isEmpty(), "entity");
        require(helper, seen.get(0).blocks().size() == 16, "blocks " + seen.get(0).blocks().size());

        frame(helper);
        try (Subscription plugin = creations(helper, seen::add)) {
            helper.setBlock(inside, Blocks.FIRE);
        }
        helper.assertBlockPresent(Blocks.NETHER_PORTAL, inside);
        for (int x = 0; x < 4; x++) {
            for (int y = 0; y < 5; y++) {
                helper.setBlock(FLOOR.offset(x, y, 0), Blocks.AIR);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theEndPlatformAndItsTravelCanBeRefused(GameTestHelper helper) {
        ServerLevel end = helper.getLevel().getServer().getLevel(Level.END);
        BlockPos floor = ServerLevel.END_SPAWN_POINT.below();
        end.getChunk(floor);
        for (BlockPos pos :
                BlockPos.betweenClosed(floor.offset(-2, -1, -2), floor.offset(2, 2, 2))) {
            end.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
        }
        Pig pig = traveller(helper, 6);
        EndPortalBlock portal = (EndPortalBlock) Blocks.END_PORTAL;
        List<PortalCreate> built = new ArrayList<>();
        DimensionTransition result;
        try (Subscription plugin =
                creations(
                        helper,
                        event -> {
                            built.add(event);
                            event.cancelled(true);
                        })) {
            result = portal.getPortalDestination(helper.getLevel(), pig, pig.blockPosition());
        }
        require(helper, end.getBlockState(floor.below()).isAir(), "the platform was built");
        require(helper, result != null, "refusing the platform stops no travel");
        require(helper, built.get(0).reason() == PortalCreate.Reason.END_PLATFORM, "reason");
        require(
                helper,
                built.get(0).blocks().size() == 25,
                "blocks " + built.get(0).blocks().size());

        List<PortalTravel> travelled = new ArrayList<>();
        try (Subscription plugin =
                travels(
                        helper,
                        event -> {
                            travelled.add(event);
                            event.cancelled(true);
                        })) {
            result = portal.getPortalDestination(helper.getLevel(), pig, pig.blockPosition());
        }
        require(helper, result == null, "travelled");
        require(helper, travelled.get(0).reason() == TeleportReason.END_PORTAL, "reason");
        require(helper, travelled.get(0).searchRadius() == 0, "radius");

        try (Subscription plugin =
                travels(
                        helper,
                        event ->
                                event.to(
                                        new LocationRecord(
                                                "minecraft:the_end", 3, 70, 4, 45.0F, 0.0F)))) {
            result = portal.getPortalDestination(helper.getLevel(), pig, pig.blockPosition());
        }
        require(helper, result.pos().x == 3 && result.yRot() == 45.0F, "edited " + result.pos());
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPlayersEventsComeInPapersOrderWithThePortalCause(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-p-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        List<String> order = new ArrayList<>();
        try {
            player.setGameMode(GameType.CREATIVE);
            BlockPos at = helper.absolutePos(FLOOR).offset(7 * 4096, 4, 0);
            player.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
            Consumer<EntityTeleport> teleported = event -> order.add("teleport " + event.reason());
            try (Subscription travel = travels(helper, event -> order.add("travel"));
                    Subscription create = creations(helper, event -> order.add("create"));
                    Subscription teleport =
                            bridge(helper)
                                    .entityHooks()
                                    .teleport()
                                    .subscribe(teleported, () -> false)) {
                for (int i = 0; i < 4 && player.serverLevel() == helper.getLevel(); i++) {
                    player.setAsInsidePortal((NetherPortalBlock) Blocks.NETHER_PORTAL, at);
                    player.baseTick();
                }
            }
            require(
                    helper,
                    order.equals(List.of("travel", "create", "teleport NETHER_PORTAL")),
                    "order " + order);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.EntityDismount;
import dev.brms.eris.bridge.EntityMount;
import dev.brms.eris.bridge.LightningStrike;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.TeleportReason;
import dev.brms.eris.bridge.TeleportRequest;
import dev.brms.eris.bridge.VehicleHooks;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.LightningMixinSupport;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.RidingMixinSupport;
import dev.brms.eris.mc1211.platform.TestModEntities;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-062 track V3a: mounting and dismounting. After every case a rider is on at most one passenger
 * list, the one of what it rides.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class RidingEventGameTests {

    private static final String BATCH = "eris_riding_events";

    private RidingEventGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void ridingMixinsApplyAndSwitchOnOnlyForSubscribers(GameTestHelper helper) {
        for (String mixin :
                List.of(
                        "EntityRidingMixin",
                        "PlayerRidingMixin",
                        "ServerPlayerRidingMixin",
                        "PlayerListRidingMixin",
                        "ServerGamePacketListenerImplRidingMixin",
                        "PersistentEntitySectionManagerRidingMixin")) {
            Entity boat = add(helper, EntityType.BOAT);
            boat.discard();
            require(helper, mixin.startsWith("PlayerList") || MixinAudit.isApplied(mixin), mixin);
        }
        require(helper, RidingMixinSupport.mount() == null, "mount on without a listener");
        require(helper, RidingMixinSupport.dismount() == null, "dismount on without a listener");
        try (Subscription one = hooks(helper).mount().subscribe(e -> {})) {
            require(helper, RidingMixinSupport.mount() != null, "mount off with a listener");
            require(helper, RidingMixinSupport.dismount() == null, "dismount on for mount");
        }
        try (Subscription one = hooks(helper).dismount().subscribe(e -> {})) {
            require(helper, RidingMixinSupport.dismount() != null, "dismount off");
            require(helper, RidingMixinSupport.mount() == null, "mount on for dismount");
        }
        require(helper, RidingMixinSupport.mount() == null, "mount stayed on");
        require(helper, RidingMixinSupport.dismount() == null, "dismount stayed on");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void mountsAreAskedOnlyWhenTheRideWouldStart(GameTestHelper helper) {
        Entity boat = add(helper, EntityType.BOAT);
        Entity cart = add(helper, EntityType.MINECART);
        Entity pig = add(helper, EntityType.PIG);
        Entity second = add(helper, EntityType.PIG);
        Entity third = add(helper, EntityType.PIG);
        try (Seen seen = new Seen(hooks(helper))) {
            require(helper, pig.startRiding(boat), "pig");
            require(helper, second.startRiding(boat), "second");
            require(helper, seen.mounts.size() == 2, "" + seen.mounts.size());
            require(helper, !third.startRiding(boat), "a full boat");
            third.setShiftKeyDown(true);
            require(helper, !third.startRiding(cart), "sneaking");
            require(helper, seen.mounts.size() == 2, "asked about a ride that cannot start");
            third.setShiftKeyDown(false);
            Consumer<EntityMountEvent> mod =
                    e -> {
                        if (e.getEntityMounting() == third && e.isMounting()) {
                            e.setCanceled(true);
                        }
                    };
            NeoForge.EVENT_BUS.addListener(EntityMountEvent.class, mod);
            try {
                require(helper, !third.startRiding(cart, true), "a mod refused");
                require(helper, seen.mounts.size() == 2, "asked after a mod refused");
            } finally {
                NeoForge.EVENT_BUS.unregister(mod);
            }
            // Never for a rider that is not in the world yet.
            Entity unadded = EntityType.PIG.create(helper.getLevel());
            require(helper, unadded.startRiding(cart, true), "unadded");
            require(helper, seen.mounts.size() == 2, "asked for a rider in no world");
            unadded.stopRiding();
            require(helper, seen.dismounts.isEmpty(), "dismount for a rider in no world");
            // NeoForge's FakePlayer refuses to ride by itself; either way nobody is asked.
            var fake = FakePlayerFactory.getMinecraft(helper.getLevel());
            fake.startRiding(cart, true);
            fake.stopRiding();
            require(helper, seen.mounts.size() == 2 && seen.dismounts.isEmpty(), "fake asked");
        }
        discard(boat, cart, pig, second, third);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedMountLeavesTheRiderWhereItIs(GameTestHelper helper) {
        Entity boat = add(helper, EntityType.BOAT);
        Entity cart = add(helper, EntityType.MINECART);
        Entity carpet = add(helper, TestModEntities.CARPET);
        Entity pig = add(helper, EntityType.PIG);
        require(helper, pig.startRiding(cart, true), "setup");
        try (Seen seen = new Seen(hooks(helper))) {
            seen.onMount = e -> e.cancelled(true);
            for (Entity target : List.of(boat, carpet)) {
                require(helper, !pig.startRiding(target, true), "started on " + target);
                require(helper, pig.getVehicle() == cart, "left " + pig.getVehicle());
                require(helper, target.getPassengers().isEmpty(), "listed on " + target);
            }
            require(helper, seen.dismounts.isEmpty(), "left the old ride for a refused one");
        }
        require(helper, cart.getPassengers().equals(List.of(pig)), "" + cart.getPassengers());
        discard(boat, cart, carpet, pig);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedExitKeepsTheRideOnOnePassengerList(GameTestHelper helper) {
        Entity boat = add(helper, EntityType.BOAT);
        Entity cart = add(helper, EntityType.MINECART);
        Entity pig = add(helper, EntityType.PIG);
        require(helper, pig.startRiding(boat, true), "setup");
        List<Boolean> states = new ArrayList<>();
        // Only the dismount is subscribed: the guard against remounting needs no mount listener.
        try (Subscription one =
                hooks(helper)
                        .dismount()
                        .subscribe(e -> {
                            states.add(e.cancellable());
                            states.add(e.rider().vehicle().isEmpty());
                            states.add(!pig.startRiding(cart, true));
                            states.add(!pig.startRiding(boat, true));
                            pig.stopRiding();
                            e.cancelled(true);
                        })) {
            pig.stopRiding();
            require(helper, states.equals(List.of(true, true, true, true)), "" + states);
            require(helper, pig.getVehicle() == boat, "left " + pig.getVehicle());
            require(helper, boat.getPassengers().equals(List.of(pig)), "" + boat.getPassengers());
            require(helper, cart.getPassengers().isEmpty(), "" + cart.getPassengers());
            ((Boat) boat).ejectPassengers();
            require(helper, pig.getVehicle() == boat, "ejected although refused");
        }
        pig.stopRiding();
        require(helper, pig.getVehicle() == null && boat.getPassengers().isEmpty(), "stayed");
        discard(boat, cart, pig);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void exitsThatMustHappenCannotBeRefused(GameTestHelper helper) {
        try (Seen seen = new Seen(hooks(helper))) {
            seen.onDismount = e -> e.cancelled(true);

            // The rider changes mounts.
            Entity boat = add(helper, EntityType.BOAT);
            Entity cart = add(helper, EntityType.MINECART);
            Entity pig = add(helper, EntityType.PIG);
            pig.startRiding(boat, true);
            require(helper, pig.startRiding(cart, true), "switch");
            forced(helper, seen, pig, "switch");
            require(helper, pig.getVehicle() == cart, "switch: " + pig.getVehicle());
            require(helper, boat.getPassengers().isEmpty(), "still on the boat");

            // unRide, from either side.
            pig.unRide();
            forced(helper, seen, pig, "unRide of the rider");
            require(helper, pig.getVehicle() == null, "unRide of the rider kept it");
            pig.startRiding(cart, true);
            cart.unRide();
            forced(helper, seen, pig, "unRide of the mount");
            require(helper, pig.getVehicle() == null, "unRide of the mount kept it");

            // The mount is removed.
            pig.startRiding(cart, true);
            cart.discard();
            forced(helper, seen, pig, "mount removed");
            require(helper, pig.getVehicle() == null, "rides a removed cart");

            // The rider is removed, or dead.
            pig.startRiding(boat, true);
            pig.discard();
            forced(helper, seen, pig, "rider removed");
            require(helper, boat.getPassengers().isEmpty(), "a ghost rider");
            Entity dying = add(helper, EntityType.PIG);
            dying.startRiding(boat, true);
            ((LivingEntity) dying).setHealth(0);
            dying.stopRiding();
            forced(helper, seen, dying, "rider dead");
            require(helper, dying.getVehicle() == null, "a dead rider stayed");
            discard(boat, dying);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerThatRemovesTheMountLeavesNoGhost(GameTestHelper helper) {
        Entity boat = add(helper, EntityType.BOAT);
        Entity pig = add(helper, EntityType.PIG);
        pig.startRiding(boat, true);
        try (Seen seen = new Seen(hooks(helper))) {
            seen.onDismount =
                    e -> {
                        boat.discard();
                        e.cancelled(true);
                    };
            pig.stopRiding();
        }
        require(helper, pig.getVehicle() == null, "rides a removed boat");
        require(helper, boat.getPassengers().isEmpty(), "" + boat.getPassengers());
        discard(pig);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aSneakingPlayerKeptOnIsAskedAgain(GameTestHelper helper) {
        Entity boat = add(helper, EntityType.BOAT);
        ServerPlayer player = join(helper, UUID.randomUUID(), boat.position());
        require(helper, player.startRiding(boat, true), "setup");
        try (Seen seen = new Seen(hooks(helper))) {
            seen.onDismount = e -> e.cancelled(true);
            player.setShiftKeyDown(true);
            player.invulnerableTime = 20;
            for (int tick = 1; tick <= 3; tick++) {
                boat.setPos(boat.getX() + 1, boat.getY(), boat.getZ());
                player.rideTick();
                require(helper, player.isShiftKeyDown(), "the key was released");
                require(helper, seen.dismounts.size() == tick, "asked " + seen.dismounts.size());
                require(helper, player.getVehicle() == boat, "got off");
                require(
                        helper,
                        Math.abs(player.getX() - boat.getX()) < 0.5,
                        "left behind at " + player.getX() + ", boat " + boat.getX());
            }
            require(
                    helper,
                    player.invulnerableTime == 17,
                    "not ticked: " + player.invulnerableTime);
            seen.onDismount = e -> {};
            player.rideTick();
            require(helper, player.getVehicle() == null && !player.isShiftKeyDown(), "stayed");
        }
        leave(helper, player);
        discard(boat);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPlayerSentToAnotherWorldAlwaysGetsOff(GameTestHelper helper) {
        Entity boat = add(helper, EntityType.BOAT);
        ServerPlayer player = join(helper, UUID.randomUUID(), boat.position());
        require(helper, player.startRiding(boat, true), "setup");
        try (Seen seen = new Seen(hooks(helper))) {
            seen.onDismount = e -> e.cancelled(true);
            Vec3 at = player.position();
            player.teleportTo(helper.getLevel(), at.x, at.y, at.z, 0, 0);
            require(helper, player.getVehicle() == boat, "the refusal did not hold");
            player.teleportTo(nether(helper), at.x, 80, at.z, 0, 0);
            require(helper, player.getVehicle() == null, "rides across worlds");
            require(helper, player.serverLevel() == nether(helper), "did not travel");
        }
        require(helper, boat.getPassengers().isEmpty(), "" + boat.getPassengers());
        leave(helper, player);
        discard(boat);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void refusalsOfOneRiderInATickAreLimited(GameTestHelper helper) {
        Entity boat = add(helper, EntityType.BOAT);
        Entity pig = add(helper, EntityType.PIG);
        pig.startRiding(boat, true);
        try (Seen seen = new Seen(hooks(helper))) {
            seen.onDismount = e -> e.cancelled(true);
            for (int ask = 1; ask <= RidingMixinSupport.REFUSALS_PER_TICK; ask++) {
                pig.stopRiding();
                require(helper, pig.getVehicle() == boat, "off at ask " + ask);
            }
            pig.stopRiding();
            require(helper, pig.getVehicle() == null, "no limit");
            require(
                    helper,
                    !seen.dismounts.get(seen.dismounts.size() - 1).cancellable(),
                    "announced as cancellable");
        }
        discard(boat, pig);
        helper.succeed();
    }

    /** A lead on a mob in a boat asks it off; clicking again must not get round the refusal. */
    @GameTest(template = "empty", batch = BATCH)
    public static void leadClicksDoNotTakeAProtectedMobOutOfItsBoat(GameTestHelper helper) {
        Entity boat = add(helper, EntityType.BOAT);
        Entity pig = add(helper, EntityType.PIG);
        pig.startRiding(boat, true);
        ServerPlayer player = join(helper, UUID.randomUUID(), boat.position());
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LEAD, 5));
        try (Seen seen = new Seen(hooks(helper))) {
            seen.onDismount = e -> e.cancelled(true);
            for (int click = 1; click <= 3; click++) {
                player.interactOn(pig, InteractionHand.MAIN_HAND);
                require(helper, pig.getVehicle() == boat, "taken at click " + click);
            }
            require(helper, seen.dismounts.size() >= 2, "asked " + seen.dismounts.size());
        }
        leave(helper, player);
        discard(boat, pig);
        helper.succeed();
    }

    /** Every click is a packet with a refusal budget of its own, however many come in a tick. */
    @GameTest(template = "empty", batch = BATCH)
    public static void manyClickPacketsInATickDoNotOutlastTheRefusal(GameTestHelper helper) {
        Entity boat = add(helper, EntityType.BOAT);
        Entity pig = add(helper, EntityType.PIG);
        pig.startRiding(boat, true);
        ServerPlayer player = join(helper, UUID.randomUUID(), boat.position());
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LEAD, 5));
        try (Seen seen = new Seen(hooks(helper))) {
            seen.onDismount = e -> e.cancelled(true);
            int clicks = 3 * RidingMixinSupport.REFUSALS_PER_TICK;
            for (int click = 1; click <= clicks; click++) {
                player.connection.handleInteract(
                        ServerboundInteractPacket.createInteractionPacket(
                                pig, false, InteractionHand.MAIN_HAND));
                require(helper, pig.getVehicle() == boat, "taken at click " + click);
            }
            // A lead click attaches or releases; every attach asks the mob off, more often than
            // one budget allows.
            require(
                    helper,
                    seen.dismounts.size() > RidingMixinSupport.REFUSALS_PER_TICK,
                    "asked " + seen.dismounts.size());
        }
        leave(helper, player);
        discard(boat, pig);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerThatSendsTheRiderAwayDuringASwitchStopsIt(GameTestHelper helper) {
        Entity boat = add(helper, EntityType.BOAT);
        Entity cart = add(helper, EntityType.MINECART);
        ServerPlayer player = join(helper, UUID.randomUUID(), boat.position());
        require(helper, player.startRiding(boat, true), "setup");
        LocationRecord there =
                new LocationRecord(
                        nether(helper).dimension().location().toString(),
                        boat.getX(),
                        80,
                        boat.getZ(),
                        0,
                        0);
        try (Seen seen = new Seen(hooks(helper))) {
            seen.onDismount =
                    e ->
                            e.rider()
                                    .teleport(
                                            new TeleportRequest(
                                                    there, TeleportReason.PLUGIN, false, false));
            require(helper, !player.startRiding(cart, true), "mounted across worlds");
        }
        require(helper, player.serverLevel() == nether(helper), "not sent away");
        require(helper, player.getVehicle() == null, "rides " + player.getVehicle());
        require(helper, boat.getPassengers().isEmpty(), "" + boat.getPassengers());
        require(helper, cart.getPassengers().isEmpty(), "" + cart.getPassengers());
        leave(helper, player);
        discard(boat, cart);
        helper.succeed();
    }

    /** The dismount handlers of a switch change what the game had tested before. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerCannotMakeASwitchEndInALoopOrAFullVehicle(GameTestHelper helper) {
        Entity cart = add(helper, EntityType.MINECART);
        Entity pig = add(helper, EntityType.PIG);
        Entity target = add(helper, EntityType.PIG);
        require(helper, pig.startRiding(cart, true), "setup");
        try (Seen seen = new Seen(hooks(helper))) {
            seen.onDismount = e -> target.startRiding(pig, true);
            require(helper, !pig.startRiding(target, true), "mounted its own passenger");
        }
        require(helper, target.getVehicle() == pig, "the handler's ride");
        require(helper, pig.getVehicle() == null, "a loop: " + pig.getVehicle());
        require(helper, pig.getPassengers().equals(List.of(target)), "" + pig.getPassengers());
        discard(target);

        Entity boat = add(helper, EntityType.BOAT);
        Entity first = add(helper, EntityType.PIG);
        Entity late = add(helper, EntityType.PIG);
        require(helper, first.startRiding(boat, true), "first");
        // Not the first pig: it may not board anything by itself for a while after leaving.
        Entity rider = add(helper, EntityType.PIG);
        require(helper, rider.startRiding(cart, true), "back on the cart");
        try (Seen seen = new Seen(hooks(helper))) {
            seen.onDismount = e -> late.startRiding(boat);
            require(helper, !rider.startRiding(boat), "a third passenger");
            require(helper, seen.dismounts.size() == 1, "asked " + seen.dismounts.size());
        }
        require(
                helper,
                boat.getPassengers().equals(List.of(first, late)),
                "" + boat.getPassengers());
        require(helper, rider.getVehicle() == null, "rides " + rider.getVehicle());
        discard(first, late, rider, pig, boat, cart);
        helper.succeed();
    }

    /** A handler that refuses the exit and puts the mount on its own rider. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerThatPutsTheMountOnItsRiderMakesNoLoop(GameTestHelper helper) {
        Entity boat = add(helper, EntityType.BOAT);
        Entity pig = add(helper, EntityType.PIG);
        require(helper, pig.startRiding(boat, true), "setup");
        boolean[] asked = new boolean[1];
        Object[] boarded = new Object[1];
        try (Seen seen = new Seen(hooks(helper))) {
            seen.onDismount =
                    e -> {
                        if (asked[0]) {
                            return;
                        }
                        asked[0] = true;
                        e.cancelled(true);
                        try {
                            boarded[0] = boat.startRiding(pig, true);
                        } catch (Throwable t) {
                            boarded[0] = t.getClass().getSimpleName();
                        }
                    };
            pig.stopRiding();
        }
        Entity ridden = pig.getVehicle();
        Entity carrier = boat.getVehicle();
        List<Entity> onPig = List.copyOf(pig.getPassengers());
        List<Entity> onBoat = List.copyOf(boat.getPassengers());
        // Taken apart before it is judged: a loop left behind would hang the server's tick.
        boat.stopRiding();
        pig.stopRiding();
        discard(pig, boat);
        require(helper, asked[0], "not asked");
        require(helper, ridden == null || carrier == null, "each rides the other");
        require(helper, Boolean.FALSE.equals(boarded[0]), "the mount boarded: " + boarded[0]);
        require(helper, ridden == boat && carrier == null, "refusal lost: " + ridden);
        require(helper, onPig.isEmpty(), "on the pig " + onPig);
        require(helper, onBoat.equals(List.of(pig)), "on the boat " + onBoat);
        helper.succeed();
    }

    /**
     * A ride that comes with a chunk is put together while the chunk loads. A plugin that loads
     * another chunk there (a teleport does) hangs the server, so it is not asked. The handler only
     * records: a test that hung the server could not fail.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aRideLoadedWithItsChunkIsNotAskedAbout(GameTestHelper helper) {
        List<Entity> loaded = new ArrayList<>();
        try (Seen seen = new Seen(hooks(helper))) {
            helper.getLevel().addWorldGenChunkEntities(chunkRide(helper).peek(loaded::add));
            require(helper, seen.mounts.isEmpty(), "asked while a new chunk loads");
            helper.getLevel().addLegacyChunkEntities(chunkRide(helper).peek(loaded::add));
            require(helper, seen.mounts.isEmpty(), "asked while a saved chunk loads");
            require(helper, loaded.size() == 4, "loaded " + loaded);
            for (int i = 0; i < 4; i += 2) {
                require(
                        helper,
                        loaded.get(i + 1).getVehicle() == loaded.get(i),
                        "no ride " + loaded);
            }
            // Afterwards the same entities are asked about as usual.
            Entity rider = loaded.get(1);
            rider.stopRiding();
            require(helper, rider.startRiding(loaded.get(2), true), "boarding");
            require(helper, seen.mounts.size() == 1, "asked " + seen.mounts.size());
        }
        discard(loaded.toArray(Entity[]::new));
        helper.succeed();
    }

    /** A join listener runs inside the chunk load too: what it mounts there is not asked about. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aSpawnHandlersMountDuringAChunkLoadIsNotAskedAbout(GameTestHelper helper) {
        Entity boat = add(helper, EntityType.BOAT);
        Entity pig = add(helper, EntityType.PIG);
        List<Entity> loaded = new ArrayList<>();
        Boolean[] mounted = new Boolean[1];
        // A plugin spawn handler is not run there, a mod's join listener is.
        Consumer<EntityJoinLevelEvent> mod =
                e -> {
                    if (mounted[0] == null && loaded.contains(e.getEntity())) {
                        mounted[0] = pig.startRiding(boat, true);
                    }
                };
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, mod);
        try (Seen seen = new Seen(hooks(helper))) {
            helper.getLevel().addWorldGenChunkEntities(chunkRide(helper).peek(loaded::add));
            require(helper, Boolean.TRUE.equals(mounted[0]), "mounted: " + mounted[0]);
            require(helper, pig.getVehicle() == boat, "the listener's mount did not hold");
            require(helper, seen.mounts.isEmpty(), "asked inside the chunk load");
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
        }
        discard(pig, boat);
        discard(loaded.toArray(Entity[]::new));
        helper.succeed();
    }

    /**
     * The entities of a newly generated chunk join while the chunk loads, where a handler that
     * loads a chunk waits for itself: no spawn event, as on Paper. No mount or dismount listener,
     * so only the spawn hook is on. The handler only records: a test that hung the server could not
     * fail.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void entitiesOfANewChunkFireNoSpawnEvent(GameTestHelper helper) {
        Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 4, 1)));
        CompoundTag stack = new CompoundTag();
        stack.putString("id", "minecraft:stone");
        stack.putInt("count", 1);
        CompoundTag item = saved("minecraft:item", at);
        item.put("Item", stack);
        List<Entity> loaded = new ArrayList<>();
        List<UUID> spawned = new ArrayList<>();
        Entity later;
        try (Subscription one =
                bridge(helper)
                        .entityHooks()
                        .spawn()
                        .subscribe(e -> spawned.add(e.entity().uuid()))) {
            Stream<Entity> chunk =
                    Stream.concat(
                            chunkRide(helper),
                            EntityType.loadEntitiesRecursive(
                                    List.of(saved("minecraft:cow", at), item), helper.getLevel()));
            helper.getLevel().addWorldGenChunkEntities(chunk.peek(loaded::add));
            require(helper, loaded.size() == 4, "loaded " + loaded);
            for (Entity entity : loaded) {
                require(helper, entity.isAddedToLevel(), "not in the world: " + entity);
                require(helper, !spawned.contains(entity.getUUID()), "asked about " + entity);
            }
            // Afterwards spawns are asked about as usual.
            later = add(helper, EntityType.COW);
            require(helper, spawned.contains(later.getUUID()), "the hook stayed off");
        }
        discard(later);
        discard(loaded.toArray(Entity[]::new));
        helper.succeed();
    }

    /** A bolt a new chunk brings is no strike either, and what was noted for it is dropped. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aBoltOfANewChunkFiresNoStrike(GameTestHelper helper) {
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(helper.getLevel());
        bolt.moveTo(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 4, 1))));
        bolt.setVisualOnly(true);
        List<UUID> struck = new ArrayList<>();
        try (Subscription one =
                bridge(helper)
                        .worldHooks()
                        .lightning()
                        .subscribe(e -> struck.add(e.bolt().uuid()))) {
            LightningMixinSupport.note(bolt, LightningStrike.Cause.COMMAND);
            helper.getLevel().addWorldGenChunkEntities(Stream.of(bolt));
            require(helper, bolt.isAddedToLevel(), "the bolt is not in the world");
            require(helper, !struck.contains(bolt.getUUID()), "asked about the bolt");
            require(
                    helper,
                    LightningMixinSupport.take(bolt).cause() == LightningStrike.Cause.UNKNOWN,
                    "the note outlived the join");
        }
        bolt.discard();
        helper.succeed();
    }

    /** A boat with a pig in it, as a chunk holds them. */
    private static Stream<Entity> chunkRide(GameTestHelper helper) {
        Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 4, 1)));
        CompoundTag boat = saved("minecraft:boat", at);
        ListTag passengers = new ListTag();
        passengers.add(saved("minecraft:pig", at));
        boat.put("Passengers", passengers);
        return EntityType.loadEntitiesRecursive(List.of(boat), helper.getLevel());
    }

    private static CompoundTag saved(String type, Vec3 at) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", type);
        ListTag pos = new ListTag();
        pos.add(DoubleTag.valueOf(at.x));
        pos.add(DoubleTag.valueOf(at.y));
        pos.add(DoubleTag.valueOf(at.z));
        tag.put("Pos", pos);
        tag.putBoolean("NoGravity", true);
        return tag;
    }

    /** What a spawn handler mounts during a login is not part of the saved ride. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aMountBySpawnHandlerAtLoginCanStillBeRefused(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        UUID id = UUID.randomUUID();
        Entity boat = add(helper, EntityType.CHEST_BOAT);
        ServerPlayer player = join(helper, id, boat.position());
        require(helper, player.startRiding(boat, true), "setup");
        leave(helper, player);
        Entity cart = add(helper, EntityType.MINECART);
        Entity pig = add(helper, EntityType.PIG);
        Boolean[] mounted = new Boolean[1];
        ServerPlayer again;
        try (Subscription one =
                        hooks(helper)
                                .mount()
                                .subscribe(e -> e.cancelled(!(e.rider() instanceof PlayerBridge)));
                Subscription two =
                        bridge.entityHooks()
                                .spawn()
                                .subscribe(e -> {
                                    if (mounted[0] == null) {
                                        mounted[0] = pig.startRiding(cart, true);
                                    }
                                })) {
            again = join(helper, id, boat.position());
        }
        require(helper, Boolean.FALSE.equals(mounted[0]), "mounted: " + mounted[0]);
        require(helper, pig.getVehicle() == null, "rides " + pig.getVehicle());
        require(helper, again.getVehicle() != null, "the saved ride was lost");
        again.getVehicle().discard();
        discard(cart, pig);
        leave(helper, again);
        helper.succeed();
    }

    /**
     * A plugin that refuses spawns at login: the saved ride is loaded anyway, and what the handler
     * spawns itself is still refused. No mount listener, so only the load marker covers it.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedSpawnAtLoginDoesNotCostTheSavedRide(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        UUID id = UUID.randomUUID();
        Entity boat = add(helper, EntityType.CHEST_BOAT);
        ((ContainerEntity) boat).setItem(0, new ItemStack(Items.DIAMOND, 5));
        Entity pig = add(helper, EntityType.PIG);
        require(helper, pig.startRiding(boat, true), "pig");
        ServerPlayer player = join(helper, id, boat.position());
        require(helper, player.startRiding(pig, true), "setup");
        leave(helper, player);
        require(helper, boat.isRemoved(), "the boat did not leave with its player");
        List<String> refused = new ArrayList<>();
        Entity[] own = new Entity[1];
        boolean[] spawning = new boolean[1];
        ServerPlayer again;
        try (Subscription one =
                bridge.entityHooks()
                        .spawn()
                        .subscribe(e -> {
                            refused.add(e.entity().typeKey());
                            // Set before the spawn: the cow is asked about from inside add().
                            if (!spawning[0]) {
                                spawning[0] = true;
                                own[0] = add(helper, EntityType.COW);
                            }
                            e.cancelled(true);
                        })) {
            again = join(helper, id, boat.position());
        }
        require(helper, refused.contains("minecraft:chest_boat"), "asked " + refused);
        require(helper, own[0] != null && !own[0].isAddedToLevel(), "the handler's spawn went in");
        Entity restored = helper.getLevel().getEntity(boat.getUUID());
        require(helper, restored != null, "the vehicle and its contents are gone");
        require(helper, ((Container) restored).countItem(Items.DIAMOND) == 5, "contents");
        require(helper, again.getRootVehicle() == restored, "rides " + again.getVehicle());
        ((Container) restored).clearContent();
        leave(helper, again);
        helper.succeed();
    }

    /** A listener that unregisters itself while it takes a restored ride apart. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aOneShotListenerAtLoginDoesNotCostTheVehicle(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        Entity boat = add(helper, EntityType.CHEST_BOAT);
        ((ContainerEntity) boat).setItem(0, new ItemStack(Items.DIAMOND, 5));
        ServerPlayer player = join(helper, id, boat.position());
        require(helper, player.startRiding(boat, true), "setup");
        leave(helper, player);
        LocationRecord there =
                new LocationRecord(
                        nether(helper).dimension().location().toString(),
                        boat.getX(),
                        80,
                        boat.getZ(),
                        0,
                        0);
        Subscription[] once = new Subscription[1];
        once[0] =
                hooks(helper)
                        .mount()
                        .subscribe(e -> {
                            once[0].close();
                            e.rider()
                                    .teleport(
                                            new TeleportRequest(
                                                    there, TeleportReason.PLUGIN, false, false));
                        });
        ServerPlayer again = join(helper, id, boat.position());
        require(helper, RidingMixinSupport.mount() == null, "still listening");
        require(helper, again.getVehicle() == null, "rides " + again.getVehicle());
        Entity left = helper.getLevel().getEntity(boat.getUUID());
        require(helper, left != null, "the vehicle was discarded");
        require(helper, ((Container) left).countItem(Items.DIAMOND) == 5, "contents");
        ((Container) left).clearContent();
        left.discard();
        leave(helper, again);
        helper.succeed();
    }

    /** As AE2's, with two passengers: each takes its refusals, and the recursion still ends. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aModThatAsksUntilTwoRidersAreOffEnds(GameTestHelper helper) {
        Entity boat = add(helper, EntityType.BOAT);
        Entity first = add(helper, EntityType.PIG);
        Entity second = add(helper, EntityType.PIG);
        require(helper, first.startRiding(boat, true), "first");
        require(helper, second.startRiding(boat, true), "second");
        int[] depth = new int[3];
        List<Entity> arrived = new ArrayList<>();
        try (Seen seen = new Seen(hooks(helper))) {
            seen.onDismount = e -> e.cancelled(true);
            spatialTeleport(boat, nether(helper), depth, arrived);
        }
        // Two calls for each refusal of each rider, and a few around them.
        int bound = 4 * RidingMixinSupport.REFUSALS_PER_TICK + 8;
        require(helper, depth[1] <= bound, "depth " + depth[1]);
        require(helper, depth[2] <= 2 * bound, "calls " + depth[2]);
        for (Entity entity : List.of(boat, first, second)) {
            require(
                    helper,
                    arrived.stream().anyMatch(e -> e.getUUID().equals(entity.getUUID())),
                    "did not arrive: " + entity + " of " + arrived);
        }
        arrived.forEach(Entity::discard);
        helper.succeed();
    }

    /**
     * AE2's {@code SpatialStorageHelper#teleportEntity} (19.2.20), as its bytecode runs: it asks a
     * passenger off and recurses to the vehicle for as long as the passenger still rides.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aModThatAsksUntilTheRiderIsOffEnds(GameTestHelper helper) {
        Entity boat = add(helper, EntityType.CHEST_BOAT);
        ((ContainerEntity) boat).setItem(0, new ItemStack(Items.DIAMOND, 5));
        Entity pig = add(helper, EntityType.PIG);
        pig.startRiding(boat, true);
        int[] depth = new int[3];
        List<Entity> arrived = new ArrayList<>();
        try (Seen seen = new Seen(hooks(helper))) {
            seen.onDismount = e -> e.cancelled(true);
            spatialTeleport(boat, nether(helper), depth, arrived);
        }
        require(
                helper,
                depth[1] <= 2 * RidingMixinSupport.REFUSALS_PER_TICK + 8,
                "depth " + depth[1]);
        // The outer call answers null, as AE2's does: the inner one already moved the boat.
        Entity there =
                arrived.stream()
                        .filter(e -> e.getType() == EntityType.CHEST_BOAT)
                        .findFirst()
                        .orElse(null);
        require(
                helper,
                there != null && there.level() == nether(helper),
                "the boat did not arrive: depth " + depth[1] + ", " + arrived + ", boat " + boat);
        require(helper, ((Container) there).countItem(Items.DIAMOND) == 5, "contents");
        ((Container) there).clearContent();
        arrived.forEach(Entity::discard);
        helper.succeed();
    }

    /** As AE2 recurses; {@code depth} holds the calls open now, the deepest and all of them. */
    private static Entity spatialTeleport(
            Entity entity,
            net.minecraft.server.level.ServerLevel to,
            int[] depth,
            List<Entity> arrivals) {
        depth[1] = Math.max(depth[1], ++depth[0]);
        if (++depth[2] > 500) {
            throw new IllegalStateException("recursion");
        }
        try {
            return spatialStep(entity, to, depth, arrivals);
        } finally {
            depth[0]--;
        }
    }

    private static Entity spatialStep(
            Entity entity,
            net.minecraft.server.level.ServerLevel to,
            int[] depth,
            List<Entity> arrivals) {
        if (entity.level() == to) {
            return entity;
        }
        if (entity.isPassenger()) {
            return spatialTeleport(entity.getVehicle(), to, depth, arrivals);
        }
        List<Entity> other = new ArrayList<>();
        for (Entity passenger : entity.getPassengers()) {
            passenger.stopRiding();
            other.add(spatialTeleport(passenger, to, depth, arrivals));
        }
        Entity moved =
                entity.changeDimension(
                        new net.minecraft.world.level.portal.DimensionTransition(
                                to,
                                entity.position(),
                                Vec3.ZERO,
                                0,
                                0,
                                done ->
                                        other.stream()
                                                .filter(o -> o != null && !o.isRemoved())
                                                .forEach(o -> o.startRiding(done, true))));
        if (moved != null) {
            arrivals.add(moved);
        }
        return moved;
    }

    /** A saved ride of two levels: the player on a pig in a chest boat. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusalWhileAStackedRideIsRestoredLosesNothing(GameTestHelper helper) {
        for (boolean alsoThePlayer : new boolean[] {false, true}) {
            UUID id = UUID.randomUUID();
            Entity boat = add(helper, EntityType.CHEST_BOAT);
            ((ContainerEntity) boat).setItem(0, new ItemStack(Items.DIAMOND, 5));
            Entity pig = add(helper, EntityType.PIG);
            require(helper, pig.startRiding(boat, true), "pig");
            ServerPlayer player = join(helper, id, boat.position());
            require(helper, player.startRiding(pig, true), "setup");
            leave(helper, player);
            require(helper, boat.isRemoved(), "the boat did not leave with its player");
            try (Subscription one =
                    hooks(helper)
                            .mount()
                            .subscribe(e -> {
                                if (alsoThePlayer || !(e.rider() instanceof PlayerBridge)) {
                                    e.cancelled(true);
                                }
                            })) {
                ServerPlayer again = join(helper, id, boat.position());
                Entity restored = helper.getLevel().getEntity(boat.getUUID());
                Entity middle = helper.getLevel().getEntity(pig.getUUID());
                require(helper, restored != null && middle != null, "a part is gone");
                require(helper, middle.getVehicle() == restored, "the pig is off");
                require(helper, again.getVehicle() == middle, "the player is off");
                require(helper, ((Container) restored).countItem(Items.DIAMOND) == 5, "contents");
                ((Container) restored).clearContent();
                leave(helper, again);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerThatSendsAJoiningPlayerAwayLeavesTheVehicle(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        UUID id = UUID.randomUUID();
        Entity boat = add(helper, EntityType.CHEST_BOAT);
        ((ContainerEntity) boat).setItem(0, new ItemStack(Items.DIAMOND, 5));
        ServerPlayer player = join(helper, id, boat.position());
        require(helper, player.startRiding(boat, true), "setup");
        leave(helper, player);
        LocationRecord there =
                new LocationRecord(
                        nether(helper).dimension().location().toString(),
                        boat.getX(),
                        80,
                        boat.getZ(),
                        0,
                        0);
        ServerPlayer again;
        try (Subscription one =
                hooks(helper)
                        .mount()
                        .subscribe(e -> {
                            // Only the joining player: a chunk loaded meanwhile has riders too.
                            if (e.rider().uuid().equals(id)) {
                                e.rider()
                                        .teleport(
                                                new TeleportRequest(
                                                        there,
                                                        TeleportReason.PLUGIN,
                                                        false,
                                                        false));
                            }
                        })) {
            again = join(helper, id, boat.position());
        }
        require(helper, again.serverLevel() == nether(helper), "not sent away");
        require(helper, again.getVehicle() == null, "rides across worlds");
        Entity left = helper.getLevel().getEntity(boat.getUUID());
        require(helper, left != null, "the vehicle was discarded");
        require(helper, ((Container) left).countItem(Items.DIAMOND) == 5, "contents");
        ((Container) left).clearContent();
        left.discard();
        leave(helper, again);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerThatRemovesTheSavedVehicleLeavesNoGhost(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        Entity boat = add(helper, EntityType.BOAT);
        ServerPlayer player = join(helper, id, boat.position());
        require(helper, player.startRiding(boat, true), "setup");
        leave(helper, player);
        ServerPlayer again;
        try (Subscription one = hooks(helper).mount().subscribe(e -> e.mount().remove())) {
            again = join(helper, id, boat.position());
        }
        require(helper, again.getVehicle() == null, "rides " + again.getVehicle());
        leave(helper, again);
        helper.succeed();
    }

    /** A mod's refusal is the game's own behaviour, with no plugin and with a passive one. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aSneakRefusedByAModIsAskedOnceAsInTheGame(GameTestHelper helper) {
        for (boolean plugin : new boolean[] {false, true}) {
            Entity boat = add(helper, EntityType.BOAT);
            ServerPlayer player = join(helper, UUID.randomUUID(), boat.position());
            require(helper, player.startRiding(boat, true), "setup");
            int[] asked = {0};
            Consumer<EntityMountEvent> mod =
                    e -> {
                        if (e.getEntityMounting() == player && e.isDismounting()) {
                            asked[0]++;
                            e.setCanceled(true);
                        }
                    };
            NeoForge.EVENT_BUS.addListener(EntityMountEvent.class, mod);
            Seen seen = plugin ? new Seen(hooks(helper)) : null;
            try {
                player.setShiftKeyDown(true);
                for (int tick = 0; tick < 3; tick++) {
                    player.rideTick();
                }
                require(helper, asked[0] == 1, "asked " + asked[0]);
                require(helper, !player.isShiftKeyDown(), "the key stayed down");
                require(helper, player.getVehicle() == boat, "got off");
                require(helper, seen == null || seen.dismounts.isEmpty(), "plugins were asked");
            } finally {
                NeoForge.EVENT_BUS.unregister(mod);
                if (seen != null) {
                    seen.close();
                }
            }
            leave(helper, player);
            boat.discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aLeavingPlayerAlwaysGetsOff(GameTestHelper helper) {
        Entity boat = add(helper, EntityType.BOAT);
        Entity pig = add(helper, EntityType.PIG);
        ServerPlayer player = join(helper, UUID.randomUUID(), boat.position());
        require(helper, player.startRiding(boat, true), "setup");
        pig.startRiding(boat, true);
        try (Seen seen = new Seen(hooks(helper))) {
            seen.onDismount = e -> e.cancelled(true);
            player.stopRiding();
            require(helper, player.getVehicle() == boat, "the refusal did not hold");
            require(helper, seen.dismounts.get(0).cancellable(), "not cancellable");
            leave(helper, player);
            require(
                    helper,
                    seen.dismounts.stream().skip(1).noneMatch(EntityDismount::cancellable),
                    "cancellable at logout");
        }
        require(helper, player.getVehicle() == null, "a ghost player");
        discard(boat, pig);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theSavedRideOfAJoiningPlayerIsRestored(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        Entity boat = add(helper, EntityType.CHEST_BOAT);
        ((ContainerEntity) boat).setItem(0, new ItemStack(Items.DIAMOND, 5));
        ServerPlayer player = join(helper, id, boat.position());
        require(helper, player.startRiding(boat, true), "setup");
        leave(helper, player);
        require(helper, boat.isRemoved(), "the boat did not leave with its player");
        List<Boolean> asked = new ArrayList<>();
        try (Subscription one =
                hooks(helper)
                        .mount()
                        .subscribe(e -> {
                            asked.add(true);
                            e.cancelled(true);
                        })) {
            ServerPlayer again = join(helper, id, boat.position());
            require(helper, asked.size() == 1, "asked " + asked.size());
            Entity restored = again.getVehicle();
            require(helper, restored != null && !restored.isRemoved(), "the vehicle is gone");
            require(
                    helper,
                    ((Container) restored).countItem(Items.DIAMOND) == 5,
                    "the contents are gone");
            ((Container) restored).clearContent();
            leave(helper, again);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPluginTeleportAnswersFalseWhenTheExitIsRefused(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Entity boat = add(helper, EntityType.BOAT);
        Entity pig = add(helper, EntityType.PIG);
        pig.startRiding(boat, true);
        Vec3 before = pig.position();
        LocationRecord here =
                new LocationRecord(
                        bridge.entity(pig).location().worldKey(),
                        before.x + 2,
                        before.y,
                        before.z,
                        0,
                        0);
        TeleportRequest request = new TeleportRequest(here, TeleportReason.PLUGIN, false, false);
        try (Seen seen = new Seen(hooks(helper))) {
            seen.onDismount = e -> e.cancelled(true);
            require(helper, !bridge.entity(pig).teleport(request), "said yes");
            require(helper, pig.getVehicle() == boat && pig.position().equals(before), "moved");
            // Another world: nobody can refuse.
            var nether = helper.getLevel().getServer().getLevel(Level.NETHER);
            LocationRecord there =
                    new LocationRecord(
                            nether.dimension().location().toString(), before.x, 80, before.z, 0, 0);
            seen.dismounts.clear();
            require(
                    helper,
                    bridge.entity(pig)
                            .teleport(
                                    new TeleportRequest(
                                            there, TeleportReason.PLUGIN, false, false)),
                    "did not travel");
            require(helper, !seen.dismounts.get(0).cancellable(), "cancellable across worlds");
        }
        require(helper, boat.getPassengers().isEmpty(), "" + boat.getPassengers());
        nether(helper)
                .getAllEntities()
                .forEach(e -> {
                    if (e.getUUID().equals(pig.getUUID())) {
                        e.discard();
                    }
                });
        discard(boat);
        helper.succeed();
    }

    private static net.minecraft.server.level.ServerLevel nether(GameTestHelper helper) {
        return helper.getLevel().getServer().getLevel(Level.NETHER);
    }

    private static void forced(GameTestHelper helper, Seen seen, Entity rider, String what) {
        require(helper, !seen.dismounts.isEmpty(), what + ": no event");
        EntityDismount last = seen.dismounts.get(seen.dismounts.size() - 1);
        require(helper, !last.cancellable() && !last.cancelled(), what + ": cancellable");
        seen.dismounts.clear();
    }

    private static final class Seen implements AutoCloseable {
        final List<EntityMount> mounts = new ArrayList<>();
        final List<EntityDismount> dismounts = new ArrayList<>();
        Consumer<EntityMount> onMount = e -> {};
        Consumer<EntityDismount> onDismount = e -> {};
        private final Subscription mounting;
        private final Subscription dismounting;

        Seen(VehicleHooks hooks) {
            mounting =
                    hooks.mount()
                            .subscribe(e -> {
                                mounts.add(e);
                                onMount.accept(e);
                            });
            dismounting =
                    hooks.dismount()
                            .subscribe(e -> {
                                dismounts.add(e);
                                onDismount.accept(e);
                            });
        }

        @Override
        public void close() {
            mounting.close();
            dismounting.close();
        }
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static VehicleHooks hooks(GameTestHelper helper) {
        return bridge(helper).entityHooks().vehicles();
    }

    private static ServerPlayer join(GameTestHelper helper, UUID id, Vec3 at) {
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-ri-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.getInventory().clearContent();
        if (player.getVehicle() == null) {
            player.moveTo(at);
        }
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    private static Entity add(GameTestHelper helper, EntityType<?> type) {
        Entity entity = type.create(helper.getLevel());
        entity.moveTo(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 4, 1))));
        entity.setNoGravity(true);
        helper.getLevel().addFreshEntity(entity);
        return entity;
    }

    private static void discard(Entity... entities) {
        for (Entity entity : entities) {
            entity.stopRiding();
            entity.discard();
        }
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}

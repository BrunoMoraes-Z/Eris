// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.EntityHooks;
import dev.brms.eris.bridge.HangingBreak;
import dev.brms.eris.bridge.HangingPlace;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.ObjectDamage;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.HangingMixinSupport;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.GlowItemFrame;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.entity.decoration.Painting;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.EntityInvulnerabilityCheckEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The hanging and object damage hooks of ADR-039 (section 5). A click is the client's own attack
 * packet, so that the game's whole attack path runs. Each test subscribes and closes its listeners
 * in the same tick.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class HangingGameTests {

    private static final String BATCH = "eris_hanging";

    private HangingGameTests() {}

    // --- fixture -----------------------------------------------------------------------------

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static EntityHooks hooks(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.entityHooks();
    }

    /** What the listeners saw; {@code cancel} is what they answer. */
    private static final class Seen implements AutoCloseable {
        final List<HangingPlace> places = new ArrayList<>();
        final List<HangingBreak> breaks = new ArrayList<>();
        final List<ObjectDamage> damage = new ArrayList<>();
        boolean cancel;
        Runnable during = () -> {};
        private final List<Subscription> subscriptions = new ArrayList<>();

        Seen(EntityHooks hooks, boolean cancel) {
            this.cancel = cancel;
            subscriptions.add(
                    hooks.hangingPlace()
                            .subscribe(e -> {
                                places.add(e);
                                during.run();
                                e.cancelled(this.cancel);
                            }));
            subscriptions.add(
                    hooks.hangingBreak()
                            .subscribe(e -> {
                                breaks.add(e);
                                during.run();
                                e.cancelled(this.cancel);
                            }));
            subscriptions.add(
                    hooks.objectDamage()
                            .subscribe(e -> {
                                damage.add(e);
                                during.run();
                                e.cancelled(this.cancel);
                            }));
        }

        void forget() {
            places.clear();
            breaks.clear();
            damage.clear();
            during = () -> {};
        }

        String counts() {
            return places.size()
                    + " place, "
                    + breaks.size()
                    + " break, "
                    + damage.size()
                    + " damage";
        }

        @Override
        public void close() {
            subscriptions.forEach(Subscription::close);
        }
    }

    private record Mock(ServerPlayer player, EmbeddedChannel channel) {}

    private static Mock mock(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-h-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        return new Mock(player, channel);
    }

    private static void remove(GameTestHelper helper, Mock mock) {
        helper.getLevel().getServer().getPlayerList().remove(mock.player());
    }

    /**
     * A floor and one support block; {@code front} is the air block south of it, where hangings go.
     */
    private record Room(BlockPos support, BlockPos front) {}

    private static Room room(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos support = helper.absolutePos(new BlockPos(3, 3, 2));
        clear(helper, new Room(support, support.south()));
        for (BlockPos pos :
                BlockPos.betweenClosed(support.offset(-2, -2, -1), support.offset(2, -2, 3))) {
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), 2 | 16);
        }
        level.setBlock(support, Blocks.STONE.defaultBlockState(), 2 | 16);
        return new Room(support, support.south());
    }

    private static void clear(GameTestHelper helper, Room room) {
        ServerLevel level = helper.getLevel();
        for (BlockPos pos :
                BlockPos.betweenClosed(
                        room.support().offset(-3, -3, -2), room.support().offset(3, 3, 4))) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        level.getEntitiesOfClass(
                        Entity.class,
                        new AABB(room.support()).inflate(4),
                        e -> !(e instanceof ServerPlayer))
                .forEach(Entity::discard);
    }

    private static void stand(ServerPlayer player, Room room) {
        BlockPos front = room.front();
        player.moveTo(front.getX() + 0.5, front.getY() - 1, front.getZ() + 2.0, 180f, 0f);
    }

    private static <T extends Entity> T add(GameTestHelper helper, T entity) {
        require(helper, helper.getLevel().addFreshEntity(entity), "not added: " + entity);
        return entity;
    }

    private static Painting painting(GameTestHelper helper, Room room) {
        Painting painting =
                Painting.create(helper.getLevel(), room.front(), Direction.SOUTH).orElseThrow();
        return add(helper, painting);
    }

    private static ItemFrame frame(GameTestHelper helper, Room room, ItemStack item) {
        ItemFrame frame = new ItemFrame(helper.getLevel(), room.front(), Direction.SOUTH);
        frame.setItem(item);
        return add(helper, frame);
    }

    private static EndCrystal crystal(GameTestHelper helper, Room room) {
        BlockPos front = room.front();
        return add(
                helper,
                new EndCrystal(
                        helper.getLevel(),
                        front.getX() + 0.5,
                        front.getY() - 1,
                        front.getZ() + 0.5));
    }

    private static ArmorStand armorStand(GameTestHelper helper, Room room) {
        BlockPos front = room.front();
        ArmorStand stand =
                new ArmorStand(
                        helper.getLevel(),
                        front.getX() + 0.5,
                        front.getY() - 1,
                        front.getZ() + 0.5);
        stand.setNoGravity(true);
        return add(helper, stand);
    }

    private static List<ItemEntity> drops(GameTestHelper helper, Room room) {
        return helper.getLevel()
                .getEntitiesOfClass(ItemEntity.class, new AABB(room.support()).inflate(4));
    }

    /** The client's attack packet. */
    private static void click(ServerPlayer player, Entity target) {
        player.connection.handleInteract(
                ServerboundInteractPacket.createAttackPacket(target, false));
    }

    private static BlockCoord coord(BlockPos pos) {
        return new BlockCoord(pos.getX(), pos.getY(), pos.getZ());
    }

    // --- the Mixins were applied, the switches -------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void hangingMixinsApplied(GameTestHelper helper) {
        for (String mixin :
                List.of(
                        "HangingEntityItemMixin",
                        "BlockAttachedEntityMixin",
                        "ItemFrameMixin",
                        "EndCrystalMixin",
                        "ArmorStandMixin")) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        helper.succeed();
    }

    private static void requireSwitches(
            GameTestHelper helper, boolean place, boolean breaking, boolean damage, String when) {
        require(
                helper,
                (HangingMixinSupport.place() != null) == place
                        && (HangingMixinSupport.breaking() != null) == breaking
                        && (HangingMixinSupport.damage() != null) == damage,
                "wrong switches with " + when);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void eachHangingSiteIsSwitchedOnOnlyByItsOwnListeners(GameTestHelper helper) {
        EntityHooks hooks = hooks(helper);
        requireSwitches(helper, false, false, false, "no listener");
        try (Subscription place = hooks.hangingPlace().subscribe(e -> {})) {
            requireSwitches(helper, true, false, false, "place only");
        }
        try (Subscription breaking = hooks.hangingBreak().subscribe(e -> {})) {
            requireSwitches(helper, false, true, false, "break only");
        }
        try (Subscription damage = hooks.objectDamage().subscribe(e -> {})) {
            requireSwitches(helper, false, false, true, "damage only");
        }
        requireSwitches(helper, false, false, false, "after the listeners left");
        helper.succeed();
    }

    // --- one refused click, one event ---------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedClickGivesExactlyOneEvent(GameTestHelper helper) {
        Room room = room(helper);
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        stand(player, room);
        try (Seen seen = new Seen(hooks(helper), true)) {
            Painting painting = painting(helper, room);
            click(player, painting);
            expectBreak(helper, seen, player, "painting");
            require(helper, painting.isAlive(), "the painting broke");

            painting.discard();
            seen.forget();
            ItemFrame empty = frame(helper, room, ItemStack.EMPTY);
            click(player, empty);
            expectBreak(helper, seen, player, "empty frame");
            require(helper, empty.isAlive(), "the empty frame broke");

            empty.discard();
            seen.forget();
            ItemFrame full = frame(helper, room, new ItemStack(Items.DIAMOND));
            click(player, full);
            expectDamage(helper, seen, player, "filled frame");
            require(
                    helper,
                    full.isAlive() && full.getItem().is(Items.DIAMOND),
                    "the frame lost its item");
            require(helper, drops(helper, room).isEmpty(), "something dropped");

            full.discard();
            seen.forget();
            EndCrystal crystal = crystal(helper, room);
            click(player, crystal);
            expectDamage(helper, seen, player, "crystal");
            require(helper, crystal.isAlive(), "the crystal broke");

            crystal.discard();
            seen.forget();
            ArmorStand stand = armorStand(helper, room);
            click(player, stand);
            expectDamage(helper, seen, player, "armor stand");
            require(helper, stand.isAlive() && stand.lastHit == 0, "the stand reacted");
        } finally {
            remove(helper, mock);
            clear(helper, room);
        }
        helper.succeed();
    }

    private static void expectBreak(
            GameTestHelper helper, Seen seen, ServerPlayer player, String what) {
        require(
                helper,
                seen.breaks.size() == 1 && seen.damage.isEmpty(),
                what + ": " + seen.counts());
        HangingBreak event = seen.breaks.get(0);
        require(
                helper,
                event.cause() == HangingBreak.Cause.ENTITY
                        && event.remover().orElseThrow().uuid().equals(player.getUUID()),
                what + ": cause " + event.cause());
    }

    private static void expectDamage(
            GameTestHelper helper, Seen seen, ServerPlayer player, String what) {
        require(
                helper,
                seen.damage.size() == 1 && seen.breaks.isEmpty(),
                what + ": " + seen.counts());
        ObjectDamage event = seen.damage.get(0);
        require(
                helper,
                event.damageTypeKey().equals("minecraft:player_attack")
                        && event.damager().orElseThrow().uuid().equals(player.getUUID())
                        && event.causing().orElseThrow().uuid().equals(player.getUUID()),
                what + ": " + event.damageTypeKey());
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anAllowedClickDoesWhatTheGameDoes(GameTestHelper helper) {
        Room room = room(helper);
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        stand(player, room);
        try (Seen seen = new Seen(hooks(helper), false)) {
            Painting painting = painting(helper, room);
            click(player, painting);
            require(
                    helper,
                    painting.isRemoved()
                            && drops(helper, room).stream()
                                    .anyMatch(d -> d.getItem().is(Items.PAINTING)),
                    "the painting did not break and drop");
            drops(helper, room).forEach(Entity::discard);

            ItemFrame full = frame(helper, room, new ItemStack(Items.DIAMOND));
            click(player, full);
            require(
                    helper,
                    full.isAlive() && full.getItem().isEmpty() && drops(helper, room).size() == 1,
                    "the frame did not drop its item");
            full.discard();

            ArmorStand stand = armorStand(helper, room);
            click(player, stand);
            require(helper, stand.isAlive() && stand.lastHit != 0, "the stand did not shake");
            require(
                    helper,
                    seen.breaks.size() == 1 && seen.damage.size() == 2,
                    "saw " + seen.counts());
        } finally {
            remove(helper, mock);
            clear(helper, room);
        }
        helper.succeed();
    }

    // --- sources and causes -------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void theRemoverAndTheCauseFollowTheSource(GameTestHelper helper) {
        Room room = room(helper);
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        stand(player, room);
        ServerLevel level = helper.getLevel();
        Arrow arrow = new Arrow(level, player, new ItemStack(Items.ARROW), null);
        DamageSource shot = level.damageSources().arrow(arrow, player);
        DamageSource blast = level.damageSources().explosion(null, null);
        try (Seen seen = new Seen(hooks(helper), true)) {
            Painting painting = painting(helper, room);
            require(helper, painting.hurt(shot, 2f), "a refused break answers true");
            HangingBreak byArrow = seen.breaks.get(0);
            require(
                    helper,
                    byArrow.cause() == HangingBreak.Cause.ENTITY
                            && byArrow.remover().orElseThrow().uuid().equals(player.getUUID()),
                    "arrow: the remover is the shooter");
            painting.hurt(level.damageSources().generic(), 2f);
            require(
                    helper,
                    seen.breaks.get(1).cause() == HangingBreak.Cause.DEFAULT
                            && seen.breaks.get(1).remover().isEmpty(),
                    "no entity: " + seen.breaks.get(1).cause());
            painting.hurt(blast, 2f);
            require(
                    helper,
                    seen.breaks.get(2).cause() == HangingBreak.Cause.EXPLOSION
                            && seen.breaks.get(2).remover().isEmpty(),
                    "explosion: " + seen.breaks.get(2).cause());
            require(helper, painting.isAlive(), "the painting broke");
            painting.discard();

            seen.forget();
            ItemFrame full = frame(helper, room, new ItemStack(Items.DIAMOND));
            full.hurt(blast, 2f);
            require(
                    helper,
                    seen.breaks.size() == 1
                            && seen.damage.isEmpty()
                            && seen.breaks.get(0).cause() == HangingBreak.Cause.EXPLOSION,
                    "explosion on a filled frame: " + seen.counts());
            seen.forget();
            full.hurt(shot, 2f);
            ObjectDamage hit = seen.damage.get(0);
            require(
                    helper,
                    hit.damager().orElseThrow().uuid().equals(arrow.getUUID())
                            && hit.causing().orElseThrow().uuid().equals(player.getUUID())
                            && hit.amount() == 2.0
                            && hit.damageTypeKey().equals("minecraft:arrow"),
                    "arrow on a filled frame");
            require(helper, full.getItem().is(Items.DIAMOND), "the frame lost its item");
            full.discard();

            // A crystal and a stand: an explosion is damage to them, and a refusal keeps both.
            seen.forget();
            EndCrystal crystal = crystal(helper, room);
            require(helper, !crystal.hurt(blast, 2f), "a refused crystal answers false");
            require(helper, crystal.isAlive() && seen.damage.size() == 1, seen.counts());
            crystal.discard();
            seen.forget();
            ArmorStand stand = armorStand(helper, room);
            stand.hurt(blast, 2f);
            stand.hurt(level.damageSources().inFire(), 1f);
            require(
                    helper,
                    stand.isAlive() && !stand.isOnFire() && seen.damage.size() == 2,
                    "stand: " + seen.counts());
        } finally {
            remove(helper, mock);
            clear(helper, room);
        }
        helper.succeed();
    }

    /** The periodic support test runs on the 101st tick of the entity. */
    private static void check(Entity entity) {
        for (int i = 0; i < 101 && !entity.isRemoved(); i++) {
            entity.tick();
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aLostSupportAsksWithPhysicsOrObstruction(GameTestHelper helper) {
        Room room = room(helper);
        ServerLevel level = helper.getLevel();
        try (Seen seen = new Seen(hooks(helper), true)) {
            Painting painting = painting(helper, room);
            check(painting);
            require(helper, seen.breaks.isEmpty(), "a supported painting was asked about");
            level.setBlock(room.support(), Blocks.AIR.defaultBlockState(), 2 | 16);
            check(painting);
            require(
                    helper,
                    painting.isAlive()
                            && seen.breaks.size() == 1
                            && seen.breaks.get(0).cause() == HangingBreak.Cause.PHYSICS
                            && seen.breaks.get(0).remover().isEmpty(),
                    "no support: " + seen.counts());
            seen.forget();
            level.setBlock(room.support(), Blocks.STONE.defaultBlockState(), 2 | 16);
            level.setBlock(painting.blockPosition(), Blocks.STONE.defaultBlockState(), 2 | 16);
            check(painting);
            require(
                    helper,
                    painting.isAlive()
                            && seen.breaks.size() == 1
                            && seen.breaks.get(0).cause() == HangingBreak.Cause.OBSTRUCTION,
                    "obstructed: " + seen.counts());
            seen.cancel = false;
            check(painting);
            require(helper, painting.isRemoved(), "an allowed break did not happen");
        } finally {
            clear(helper, room);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aMoveAsksWithPhysics(GameTestHelper helper) {
        Room room = room(helper);
        Vec3 step = new Vec3(0.1, 0, 0);
        try (Seen seen = new Seen(hooks(helper), true)) {
            Painting painting = painting(helper, room);
            painting.move(MoverType.PISTON, step);
            require(
                    helper,
                    painting.isAlive()
                            && seen.breaks.size() == 1
                            && seen.breaks.get(0).cause() == HangingBreak.Cause.PHYSICS,
                    "move: " + seen.counts());
            painting.move(MoverType.PISTON, Vec3.ZERO);
            require(helper, seen.breaks.size() == 1, "a move of nothing was asked about");
            seen.cancel = false;
            painting.move(MoverType.PISTON, step);
            require(helper, painting.isRemoved(), "an allowed break did not happen");
        } finally {
            clear(helper, room);
        }
        helper.succeed();
    }

    /**
     * Paper removed the breaking on {@code push}; Eris leaves the game's. Nothing of the game calls
     * it on a hanging entity, so only a mod reaches this, without an event.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aModsPushStillBreaksWithoutAnEvent(GameTestHelper helper) {
        Room room = room(helper);
        try (Seen seen = new Seen(hooks(helper), true)) {
            Painting painting = painting(helper, room);
            painting.push(0.1, 0, 0);
            require(helper, painting.isRemoved() && seen.breaks.isEmpty(), seen.counts());
        } finally {
            clear(helper, room);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aLeashKnotIsAskedAboutToo(GameTestHelper helper) {
        Room room = room(helper);
        ServerLevel level = helper.getLevel();
        level.setBlock(room.front(), Blocks.OAK_FENCE.defaultBlockState(), 2 | 16);
        try (Seen seen = new Seen(hooks(helper), true)) {
            LeashFenceKnotEntity knot = LeashFenceKnotEntity.getOrCreateKnot(level, room.front());
            knot.hurt(level.damageSources().generic(), 1f);
            require(helper, knot.isAlive() && seen.breaks.size() == 1, seen.counts());
        } finally {
            clear(helper, room);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aListenerThatRemovesTheEntityLeavesNothingToDrop(GameTestHelper helper) {
        Room room = room(helper);
        ServerLevel level = helper.getLevel();
        DamageSource generic = level.damageSources().generic();
        try (Seen seen = new Seen(hooks(helper), false)) {
            Painting hurt = painting(helper, room);
            seen.during = hurt::discard;
            hurt.hurt(generic, 1f);

            Painting moved = painting(helper, room);
            seen.during = moved::discard;
            moved.move(MoverType.PISTON, new Vec3(0.1, 0, 0));

            Painting unsupported = painting(helper, room);
            level.setBlock(room.support(), Blocks.AIR.defaultBlockState(), 2 | 16);
            seen.during = unsupported::discard;
            check(unsupported);
            level.setBlock(room.support(), Blocks.STONE.defaultBlockState(), 2 | 16);

            ItemFrame full = frame(helper, room, new ItemStack(Items.DIAMOND));
            seen.during = full::discard;
            full.hurt(generic, 1f);

            require(helper, seen.breaks.size() == 3 && seen.damage.size() == 1, seen.counts());
            require(helper, drops(helper, room).isEmpty(), "something dropped");
        } finally {
            clear(helper, room);
        }
        helper.succeed();
    }

    // --- what is not asked ----------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void nothingIsAskedWhenTheGameWouldDoNothing(GameTestHelper helper) {
        Room room = room(helper);
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        stand(player, room);
        ServerLevel level = helper.getLevel();
        DamageSource attack = level.damageSources().playerAttack(player);
        try (Seen seen = new Seen(hooks(helper), true)) {
            ArmorStand stand = armorStand(helper, room);
            stand.setInvisible(true);
            var tag = new net.minecraft.nbt.CompoundTag();
            stand.saveWithoutId(tag);
            stand.load(tag);
            stand.hurt(attack, 1f);
            tag.putBoolean("Invisible", false);
            tag.putBoolean("Marker", true);
            stand.load(tag);
            stand.hurt(attack, 1f);
            tag.putBoolean("Marker", false);
            stand.load(tag);
            // A damage the stand ignores, and a player who may not build.
            stand.hurt(level.damageSources().cactus(), 1f);
            player.setGameMode(GameType.ADVENTURE);
            stand.hurt(level.damageSources().playerAttack(player), 1f);
            player.setGameMode(GameType.SURVIVAL);
            require(helper, seen.damage.isEmpty(), "stand: " + seen.counts());
            stand.hurt(level.damageSources().playerAttack(player), 1f);
            require(helper, seen.damage.size() == 1, "the control stand: " + seen.counts());
            stand.discard();
            seen.forget();

            EndCrystal crystal = crystal(helper, room);
            EnderDragon dragon = new EnderDragon(EntityType.ENDER_DRAGON, level);
            crystal.hurt(level.damageSources().mobAttack(dragon), 1f);
            require(helper, crystal.isAlive(), "the dragon broke the crystal");
            crystal.discard();
            crystal.hurt(attack, 1f);
            require(helper, seen.damage.isEmpty(), "crystal: " + seen.counts());
        } finally {
            remove(helper, mock);
            clear(helper, room);
        }
        helper.succeed();
    }

    /** A mod's invulnerability comes first: nothing is asked and nothing happens. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aModsVetoComesBeforeTheQuestion(GameTestHelper helper) {
        Room room = room(helper);
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        stand(player, room);
        Consumer<EntityInvulnerabilityCheckEvent> mod =
                event -> {
                    if (!(event.getEntity() instanceof ServerPlayer)) {
                        event.setInvulnerable(true);
                    }
                };
        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOWEST, EntityInvulnerabilityCheckEvent.class, mod);
        try (Seen seen = new Seen(hooks(helper), false)) {
            Painting painting = painting(helper, room);
            click(player, painting);
            require(helper, painting.isAlive(), "the painting broke");
            painting.discard();
            ItemFrame full = frame(helper, room, new ItemStack(Items.DIAMOND));
            click(player, full);
            require(helper, full.getItem().is(Items.DIAMOND), "the frame lost its item");
            full.discard();
            EndCrystal crystal = crystal(helper, room);
            click(player, crystal);
            require(helper, crystal.isAlive(), "the crystal broke");
            crystal.discard();
            ArmorStand stand = armorStand(helper, room);
            click(player, stand);
            require(helper, stand.lastHit == 0, "the stand reacted");
            require(helper, seen.breaks.isEmpty() && seen.damage.isEmpty(), seen.counts());
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
            remove(helper, mock);
            clear(helper, room);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFakePlayerThatBreaksIsAskedAbout(GameTestHelper helper) {
        Room room = room(helper);
        ServerLevel level = helper.getLevel();
        var fake =
                FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "eris-h-machine"));
        fake.moveTo(room.front().getX() + 0.5, room.front().getY() - 1, room.front().getZ() + 2.0);
        try (Seen seen = new Seen(hooks(helper), true)) {
            Painting painting = painting(helper, room);
            fake.attack(painting);
            require(helper, painting.isAlive() && seen.breaks.size() == 1, seen.counts());
            require(
                    helper,
                    seen.breaks.get(0).remover().orElseThrow().uuid().equals(fake.getUUID()),
                    "the remover is not the fake player");
        } finally {
            PluginService.bridge().forget(fake.getUUID());
            clear(helper, room);
        }
        helper.succeed();
    }

    /**
     * The cost of an event with an empty listener, recorded as the baseline of ADR-039 section 9
     * (human and farm rate hooks: 10 us, no allocation limit). Printed, not gated.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void eventCostWithAnEmptyListener(GameTestHelper helper) {
        Room room = room(helper);
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        try (Seen seen = new Seen(hooks(helper), false);
                Subscription place = hooks(helper).hangingPlace().subscribe(e -> {})) {
            Painting painting = painting(helper, room);
            ItemFrame frame = frame(helper, room, ItemStack.EMPTY);
            DamageSource source = helper.getLevel().damageSources().playerAttack(player);
            // The handlers as the Mixins call them; Seen keeps the payloads, so empty it.
            cost(
                    "place",
                    () -> {
                        HangingMixinSupport.place()
                                .placeRefused(
                                        player,
                                        painting,
                                        room.support(),
                                        Direction.SOUTH,
                                        InteractionHand.MAIN_HAND);
                        seen.forget();
                    });
            cost(
                    "break",
                    () -> {
                        HangingMixinSupport.breaking()
                                .breakRefused(painting, HangingBreak.Cause.ENTITY, player);
                        seen.forget();
                    });
            cost(
                    "damage",
                    () -> {
                        HangingMixinSupport.damage().damageRefused(frame, source, 1f);
                        seen.forget();
                    });
        } finally {
            remove(helper, mock);
            clear(helper, room);
        }
        helper.succeed();
    }

    private static void cost(String name, Runnable call) {
        com.sun.management.ThreadMXBean bean =
                (com.sun.management.ThreadMXBean)
                        java.lang.management.ManagementFactory.getThreadMXBean();
        int calls = 100_000;
        for (int i = 0; i < 3 * calls; i++) {
            call.run();
        }
        long before = bean.getCurrentThreadAllocatedBytes();
        long started = System.nanoTime();
        for (int i = 0; i < calls; i++) {
            call.run();
        }
        System.out.println(
                "ERIS-COST hanging "
                        + name
                        + " bytes/event="
                        + (bean.getCurrentThreadAllocatedBytes() - before) / calls
                        + " ns/event="
                        + (System.nanoTime() - started) / calls);
    }

    // --- placing -----------------------------------------------------------------------------

    private static InteractionResult useOn(
            ServerPlayer player, InteractionHand hand, BlockPos on, Direction face) {
        return player.gameMode.useItemOn(
                player,
                player.serverLevel(),
                player.getItemInHand(hand),
                hand,
                new BlockHitResult(Vec3.atCenterOf(on).relative(face, 0.5), face, on, false));
    }

    private static List<HangingEntity> hangings(GameTestHelper helper, Room room) {
        return helper.getLevel()
                .getEntitiesOfClass(HangingEntity.class, new AABB(room.support()).inflate(3));
    }

    private static boolean resent(Mock mock) {
        mock.channel().runPendingTasks();
        boolean found = false;
        Object sent;
        while ((sent = mock.channel().readOutbound()) != null) {
            found |= sent instanceof ClientboundContainerSetContentPacket;
        }
        return found;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedPlacementPlacesNothingAndKeepsTheItem(GameTestHelper helper) {
        Room room = room(helper);
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        stand(player, room);
        try (Seen seen = new Seen(hooks(helper), true)) {
            for (var item : List.of(Items.PAINTING, Items.ITEM_FRAME, Items.GLOW_ITEM_FRAME)) {
                InteractionHand hand =
                        item == Items.ITEM_FRAME
                                ? InteractionHand.OFF_HAND
                                : InteractionHand.MAIN_HAND;
                player.getInventory().clearContent();
                player.setItemInHand(hand, new ItemStack(item, 2));
                seen.forget();
                resent(mock);
                // The entity is not in the world yet; its wrapper must answer all the same.
                List<String> entity = new ArrayList<>();
                seen.during =
                        () -> {
                            var pending = seen.places.get(0).entity();
                            var at = pending.location();
                            entity.add(
                                    pending.typeKey()
                                            + " "
                                            + pending.isAlive()
                                            + " "
                                            + pending.world().isPresent()
                                            + " "
                                            + pending.worldKey().equals(at.worldKey())
                                            + " "
                                            + room.front()
                                                    .equals(
                                                            BlockPos.containing(
                                                                    at.x(), at.y(), at.z())));
                        };
                int used = player.getStats().getValue(Stats.ITEM_USED.get(item));
                InteractionResult result = useOn(player, hand, room.support(), Direction.SOUTH);
                require(helper, seen.places.size() == 1, item + ": " + seen.counts());
                HangingPlace event = seen.places.get(0);
                require(
                        helper,
                        event.support().equals(coord(room.support()))
                                && event.face() == BlockSide.SOUTH
                                && event.offHand() == (hand == InteractionHand.OFF_HAND)
                                && event.player().uuid().equals(player.getUUID()),
                        item + ": wrong payload");
                require(
                        helper,
                        entity.equals(
                                List.of(
                                        BuiltInRegistries.ITEM.getKey(item)
                                                + " true true true true")),
                        item + ": the pending entity answered " + entity);
                require(helper, hangings(helper, room).isEmpty(), item + " was placed");
                require(helper, player.getItemInHand(hand).getCount() == 2, item + " was used up");
                require(helper, resent(mock), item + ": no inventory resend");
                // "Consume" where Paper answers "fail" (ADR-039): no swing either way, but the
                // game counts the item as used.
                require(
                        helper,
                        result == InteractionResult.CONSUME && !result.shouldSwing(),
                        item + " answered " + result);
                require(
                        helper,
                        player.getStats().getValue(Stats.ITEM_USED.get(item)) == used + 1,
                        item + ": the statistic did not move");
            }
            seen.cancel = false;
            seen.forget();
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.PAINTING, 2));
            useOn(player, InteractionHand.MAIN_HAND, room.support(), Direction.SOUTH);
            require(
                    helper,
                    seen.places.size() == 1
                            && hangings(helper, room).size() == 1
                            && player.getMainHandItem().getCount() == 1,
                    "an allowed placement did not happen");
            // Where the game finds no room nothing is asked.
            seen.forget();
            useOn(player, InteractionHand.MAIN_HAND, room.support(), Direction.SOUTH);
            require(helper, seen.places.isEmpty(), "asked about an occupied place");
        } finally {
            remove(helper, mock);
            clear(helper, room);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFakePlayerPlacesWithoutAQuestion(GameTestHelper helper) {
        Room room = room(helper);
        ServerLevel level = helper.getLevel();
        var fake =
                FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "eris-h-placer"));
        fake.moveTo(room.front().getX() + 0.5, room.front().getY() - 1, room.front().getZ() + 2.0);
        try (Seen seen = new Seen(hooks(helper), true)) {
            fake.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.ITEM_FRAME));
            useOn(fake, InteractionHand.MAIN_HAND, room.support(), Direction.SOUTH);
            require(
                    helper,
                    seen.places.isEmpty() && hangings(helper, room).size() == 1,
                    seen.counts());
        } finally {
            fake.getInventory().clearContent();
            clear(helper, room);
        }
        helper.succeed();
    }

    /** What a plugin writes during the event is not part of the recorded placement. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aPluginsWriteDuringThePlacementStays(GameTestHelper helper) {
        Room room = room(helper);
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        stand(player, room);
        ServerLevel level = helper.getLevel();
        BlockPos other = room.support().east();
        try (Seen seen = new Seen(hooks(helper), true)) {
            seen.during = () -> level.setBlock(other, Blocks.GLASS.defaultBlockState(), 3);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.PAINTING));
            useOn(player, InteractionHand.MAIN_HAND, room.support(), Direction.SOUTH);
            require(helper, level.getBlockState(other).is(Blocks.GLASS), "the write was undone");
            require(helper, level.capturedBlockSnapshots.isEmpty(), "a snapshot stayed");
        } finally {
            remove(helper, mock);
            clear(helper, room);
        }
        helper.succeed();
    }

    // --- the stack a frame holds (ADR-020) ------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void theItemOfAFrameIsReadAsACopyAndNeverWritten(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        require(helper, bridge != null, "The plugin service has no live bridge");
        Room room = room(helper);
        try {
            ItemFrame filled = frame(helper, room, new ItemStack(Items.DIAMOND));
            var entity = bridge.entity(filled);
            var read = bridge.items().entityItem(entity).orElseThrow();
            require(helper, read.typeKey().equals("minecraft:diamond"), "filled: " + read);
            var changed = read.withCount(5);
            require(helper, filled.getItem().getCount() == 1, "a changed copy " + changed);
            bridge.items().setEntityItem(entity, ItemSnapshot.of("minecraft:stone", 1));
            require(helper, filled.getItem().is(Items.DIAMOND), "the frame was written");
            filled.discard();
            require(
                    helper,
                    bridge.items().entityItem(entity).isEmpty(),
                    "a removed frame still answers");

            ItemFrame empty = frame(helper, room, ItemStack.EMPTY);
            var none = bridge.items().entityItem(bridge.entity(empty));
            require(helper, none.isPresent() && none.get().isEmpty(), "empty: " + none);
            empty.discard();

            ItemFrame glow = new GlowItemFrame(helper.getLevel(), room.front(), Direction.SOUTH);
            glow.setItem(new ItemStack(Items.EMERALD));
            add(helper, glow);
            var lit = bridge.items().entityItem(bridge.entity(glow)).orElseThrow();
            require(helper, lit.typeKey().equals("minecraft:emerald"), "glow: " + lit);
        } finally {
            clear(helper, room);
        }
        helper.succeed();
    }

    // --- a hanging entity a plugin spawns ----------------------------------------------------

    private static Entity spawn(GameTestHelper helper, BlockPos pos, String type) {
        ErisGameBridge bridge = PluginService.bridge();
        require(helper, bridge != null, "The plugin service has no live bridge");
        var at =
                new LocationRecord(
                        "minecraft:overworld",
                        pos.getX() + 0.5,
                        pos.getY() + 0.5,
                        pos.getZ() + 0.5,
                        0,
                        0);
        var spawned =
                bridge.worlds().byKey("minecraft:overworld").orElseThrow().spawnEntity(at, type);
        require(helper, spawned.isPresent(), "not spawned: " + type);
        return (Entity) spawned.orElseThrow().nativeHandle();
    }

    private static void requireHanging(
            GameTestHelper helper,
            Entity entity,
            BlockPos pos,
            Direction facing,
            boolean survives) {
        require(helper, entity instanceof HangingEntity, "not hanging: " + entity);
        HangingEntity hanging = (HangingEntity) entity;
        require(
                helper,
                hanging.getPos().equals(pos)
                        && hanging.getDirection() == facing
                        && hanging.survives() == survives,
                "wanted "
                        + facing
                        + " at "
                        + pos
                        + ", survives "
                        + survives
                        + ": "
                        + hanging
                        + " facing "
                        + hanging.getDirection()
                        + ", survives "
                        + hanging.survives());
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aSpawnedFrameFacesAwayFromItsSupport(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Room room = room(helper);
        BlockPos front = room.front();
        try {
            for (String type : List.of("minecraft:item_frame", "minecraft:glow_item_frame")) {
                // The support is north of the block, the second side Paper tries.
                Entity north = spawn(helper, front, type);
                requireHanging(helper, north, front, Direction.SOUTH, true);
                require(
                        helper,
                        BuiltInRegistries.ENTITY_TYPE
                                .getKey(north.getType())
                                .toString()
                                .equals(type),
                        "wrong type: " + north);
                north.discard();
            }
            // East comes first; a side already taken is passed over.
            level.setBlock(front.east(), Blocks.STONE.defaultBlockState(), 2 | 16);
            Entity first = spawn(helper, front, "minecraft:item_frame");
            requireHanging(helper, first, front, Direction.WEST, true);
            Entity second = spawn(helper, front, "minecraft:item_frame");
            requireHanging(helper, second, front, Direction.SOUTH, true);
            first.discard();
            second.discard();

            level.setBlock(front.east(), Blocks.AIR.defaultBlockState(), 2 | 16);
            level.setBlock(room.support(), Blocks.AIR.defaultBlockState(), 2 | 16);
            level.setBlock(front.below(), Blocks.STONE.defaultBlockState(), 2 | 16);
            Entity floor = spawn(helper, front, "minecraft:item_frame");
            requireHanging(helper, floor, front, Direction.UP, true);
            floor.discard();

            // No support at all: Paper's fallback.
            level.setBlock(front.below(), Blocks.AIR.defaultBlockState(), 2 | 16);
            Entity loose = spawn(helper, front, "minecraft:item_frame");
            requireHanging(helper, loose, front, Direction.NORTH, false);
        } finally {
            clear(helper, room);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aSpawnedPaintingSurvivesWhereverItFindsAWall(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Room room = room(helper);
        BlockPos front = room.front();
        try {
            // One block of wall, above a floor that Paper's 16 by 16 box would run into.
            Entity single = spawn(helper, front, "minecraft:painting");
            requireHanging(helper, single, front, Direction.SOUTH, true);
            single.discard();

            // A wall standing on the floor, spawned against from the row next to the floor.
            for (BlockPos pos :
                    BlockPos.betweenClosed(
                            room.support().offset(-2, -1, 0), room.support().offset(2, 2, 0))) {
                level.setBlock(pos, Blocks.STONE.defaultBlockState(), 2 | 16);
            }
            // The variant is random among the largest that fit.
            for (int i = 0; i < 20; i++) {
                Entity painting = spawn(helper, front.below(), "minecraft:painting");
                requireHanging(helper, painting, front.below(), Direction.SOUTH, true);
                var variant = ((Painting) painting).getVariant().value();
                require(helper, variant.width() * variant.height() > 1, "smallest: " + variant);
                painting.discard();
            }

            // No wall at all: the fallback faces north.
            clear(helper, room);
            Entity loose = spawn(helper, front, "minecraft:painting");
            requireHanging(helper, loose, front, Direction.NORTH, false);
        } finally {
            clear(helper, room);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aSpawnedLeashKnotSitsOnItsFence(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Room room = room(helper);
        try {
            level.setBlock(room.front(), Blocks.OAK_FENCE.defaultBlockState(), 2 | 16);
            Entity knot = spawn(helper, room.front(), "minecraft:leash_knot");
            require(
                    helper,
                    knot instanceof LeashFenceKnotEntity leash
                            && leash.getPos().equals(room.front())
                            && leash.survives(),
                    "knot: " + knot);
        } finally {
            clear(helper, room);
        }
        helper.succeed();
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.EndermanEscape;
import dev.brms.eris.bridge.MobHooks;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MobMovementMixinSupport;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModGlider;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-071 track E2: the movement state hooks of mobs and players. Every handler filters for the
 * entities of its own test, since the tests of a batch share the level and the hooks.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // held subscriptions
public final class MobMovementGameTests {

    private static final BlockPosHolder AT = new BlockPosHolder(2, 2, 2);

    private record BlockPosHolder(int x, int y, int z) {
        net.minecraft.core.BlockPos pos() {
            return new net.minecraft.core.BlockPos(x, y, z);
        }
    }

    private MobMovementGameTests() {}

    private static MobHooks hooks() {
        return PluginService.bridge().entityHooks().mobs();
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static boolean is(Object bridged, Entity entity) {
        return ((McEntity) bridged).handle() == entity;
    }

    private static <E extends Entity> E spawn(GameTestHelper helper, EntityType<E> type) {
        E entity = type.create(helper.getLevel());
        Vec3 at = helper.absoluteVec(new Vec3(AT.x + 0.5, AT.y, AT.z + 0.5));
        entity.moveTo(at.x, at.y, at.z, 0, 0);
        helper.getLevel().addFreshEntity(entity);
        return entity;
    }

    private static ServerPlayer join(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-m-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        Vec3 at = helper.absoluteVec(new Vec3(0.5, 2, 0.5));
        player.teleportTo(at.x, at.y, at.z);
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    @GameTest(template = "empty")
    public static void aRefusedGlideStartIsCorrectedAndAnAcceptedOneStays(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        List<Boolean> asked = new ArrayList<>();
        boolean[] refuse = {true};
        try (Subscription glide =
                hooks().glide()
                        .subscribe(event -> {
                            if (is(event.entity(), player)) {
                                asked.add(event.on());
                                event.cancelled(refuse[0]);
                            }
                        })) {
            player.getEntityData().packDirty();
            player.startFallFlying();
            require(helper, !player.isFallFlying(), "a refused glide started");
            require(helper, player.getEntityData().isDirty(), "the client is not corrected");
            // A client that could not start, and does not glide: corrected, not asked.
            player.stopFallFlying();
            require(helper, asked.equals(List.of(true)), "asked " + asked);
            refuse[0] = false;
            player.startFallFlying();
            require(helper, player.isFallFlying(), "an accepted glide did not start");
            player.startFallFlying();
            require(helper, asked.equals(List.of(true, true)), "asked without a change " + asked);
            refuse[0] = true;
            player.stopFallFlying();
            require(helper, player.isFallFlying(), "a refused stop stopped the glide");
            refuse[0] = false;
            player.stopFallFlying();
            require(helper, !player.isFallFlying(), "an accepted stop went on");
            require(helper, asked.equals(List.of(true, true, false, false)), "asked " + asked);
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aRefusedGlideStopSendsNothingEachTick(GameTestHelper helper) {
        var zombie = spawn(helper, EntityType.ZOMBIE);
        var living = PluginService.bridge().living(zombie);
        List<Boolean> asked = new ArrayList<>();
        try (Subscription glide =
                hooks().glide()
                        .subscribe(event -> {
                            if (is(event.entity(), zombie)) {
                                asked.add(event.on());
                                event.cancelled(true);
                            }
                        })) {
            // No elytra: the game wants to stop the glide a plugin set.
            living.setGliding(true);
            zombie.getEntityData().packDirty();
            zombie.setOnGround(false);
            for (int i = 0; i < 3; i++) {
                zombie.setOnGround(false);
                zombie.aiStep();
            }
            require(helper, zombie.isFallFlying(), "a refused stop stopped the glide");
            require(helper, !asked.isEmpty() && !asked.contains(true), "asked " + asked);
            var dirty = zombie.getEntityData().packDirty();
            require(
                    helper,
                    dirty == null || dirty.stream().noneMatch(value -> value.id() == 0),
                    "a refused stop marked the shared flags: " + dirty);
        } finally {
            zombie.discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theElytraOfAGliderIsRespected(GameTestHelper helper) {
        var zombie = spawn(helper, EntityType.ZOMBIE);
        zombie.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.ELYTRA));
        var living = PluginService.bridge().living(zombie);
        List<Boolean> asked = new ArrayList<>();
        try (Subscription glide =
                hooks().glide()
                        .subscribe(event -> {
                            if (is(event.entity(), zombie)) {
                                asked.add(event.on());
                            }
                        })) {
            living.setGliding(true);
            zombie.setOnGround(false);
            zombie.aiStep();
            require(helper, zombie.isFallFlying() && asked.isEmpty(), "asked " + asked);
            zombie.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
            zombie.setOnGround(false);
            zombie.aiStep();
            require(helper, !zombie.isFallFlying(), "the glide went on without an elytra");
            require(helper, asked.equals(List.of(false)), "asked " + asked);
        } finally {
            zombie.discard();
        }
        helper.succeed();
    }

    /** A mod's elytra decides first, through NeoForge's item methods (TestModGlider). */
    @GameTest(template = "empty")
    public static void theElytraOfAModIsRespected(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ItemStack glider = new ItemStack(TestModGlider.GLIDER);
        player.setItemSlot(EquipmentSlot.CHEST, glider);
        List<Boolean> asked = new ArrayList<>();
        boolean[] refuse = {true};
        try (Subscription glide =
                hooks().glide()
                        .subscribe(event -> {
                            if (is(event.entity(), player)) {
                                asked.add(event.on());
                                event.cancelled(refuse[0]);
                            }
                        })) {
            player.setOnGround(false);
            require(helper, player.tryToStartFallFlying(), "the mod's elytra cannot start");
            require(helper, !player.isFallFlying(), "a refused glide started");
            refuse[0] = false;
            player.setOnGround(false);
            player.tryToStartFallFlying();
            require(helper, player.isFallFlying(), "an accepted glide did not start");
            player.setOnGround(false);
            player.aiStep();
            require(helper, player.isFallFlying(), "the mod's elytra did not keep gliding");
            require(helper, asked.equals(List.of(true, true)), "asked while gliding " + asked);
            glider.setDamageValue(1);
            player.setOnGround(false);
            player.aiStep();
            require(helper, !player.isFallFlying(), "the mod's stop was not respected");
            require(helper, asked.equals(List.of(true, true, false)), "asked " + asked);
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void landingAndFlyingEndAGlideOnlyIfAllowed(GameTestHelper helper) {
        var zombie = spawn(helper, EntityType.ZOMBIE);
        ServerPlayer player = join(helper);
        var living = PluginService.bridge().living(zombie);
        int[] asked = new int[2];
        boolean[] refuse = {true};
        try (Subscription glide =
                hooks().glide()
                        .subscribe(event -> {
                            if (is(event.entity(), zombie) || is(event.entity(), player)) {
                                asked[is(event.entity(), zombie) ? 0 : 1]++;
                                event.cancelled(refuse[0]);
                            }
                        })) {
            // A floor under the zombie: travel moves it and sees whether it landed.
            helper.setBlock(AT.pos().below(), Blocks.STONE);
            living.setGliding(true);
            zombie.setDeltaMovement(0, -0.5, 0);
            zombie.travel(Vec3.ZERO);
            require(helper, asked[0] > 0 && zombie.isFallFlying(), "landing: " + asked[0]);
            PluginService.bridge().living(player).setGliding(true);
            player.getAbilities().flying = true;
            player.travel(Vec3.ZERO);
            require(helper, asked[1] > 0 && player.isFallFlying(), "flying: " + asked[1]);
            refuse[0] = false;
            player.travel(Vec3.ZERO);
            require(helper, !player.isFallFlying(), "flight did not end the glide");
            zombie.setDeltaMovement(0, -0.5, 0);
            zombie.travel(Vec3.ZERO);
            require(helper, !zombie.isFallFlying(), "landing did not end the glide");
        } finally {
            zombie.discard();
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void swimmingIsAskedOnAChangeAndMayBeRefused(GameTestHelper helper) {
        var zombie = spawn(helper, EntityType.ZOMBIE);
        List<Boolean> asked = new ArrayList<>();
        boolean[] refuse = {true};
        try (Subscription swim =
                hooks().swim()
                        .subscribe(event -> {
                            if (is(event.entity(), zombie)) {
                                asked.add(event.on());
                                event.cancelled(refuse[0]);
                            }
                        })) {
            zombie.setSwimming(false);
            require(helper, asked.isEmpty(), "asked without a change");
            zombie.setSwimming(true);
            require(helper, !zombie.isSwimming(), "a refused swim started");
            refuse[0] = false;
            zombie.setSwimming(true);
            zombie.setSwimming(true);
            require(helper, zombie.isSwimming(), "an accepted swim did not start");
            refuse[0] = true;
            zombie.setSwimming(false);
            require(helper, zombie.isSwimming(), "a refused stop stopped");
            require(helper, asked.equals(List.of(true, true, false)), "asked " + asked);
        } finally {
            zombie.discard();
        }
        zombie.setSwimming(false);
        require(helper, !zombie.isSwimming(), "asked after the listener left");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aPoseIsReportedOncePerChange(GameTestHelper helper) {
        var zombie = spawn(helper, EntityType.ZOMBIE);
        var unadded = EntityType.ZOMBIE.create(helper.getLevel());
        List<String> seen = new ArrayList<>();
        try (Subscription pose =
                hooks().pose()
                        .subscribe(event -> {
                            if (is(event.entity(), zombie) || is(event.entity(), unadded)) {
                                seen.add(event.pose());
                            }
                        })) {
            zombie.setPose(Pose.CROUCHING);
            zombie.setPose(Pose.CROUCHING);
            zombie.setPose(Pose.STANDING);
            unadded.setPose(Pose.CROUCHING);
            require(helper, seen.equals(List.of("CROUCHING", "STANDING")), "reported " + seen);
            require(helper, unadded.getPose() == Pose.CROUCHING, "the pose was not set");
        } finally {
            zombie.discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aRefusedHorseJumpDoesNotRear(GameTestHelper helper) {
        var horse = spawn(helper, EntityType.HORSE);
        List<Float> seen = new ArrayList<>();
        boolean[] refuse = {true};
        try (Subscription jump =
                hooks().horseJump()
                        .subscribe(event -> {
                            if (is(event.horse(), horse)) {
                                seen.add(event.power());
                                event.cancelled(refuse[0]);
                            }
                        })) {
            horse.handleStartJump(45);
            require(helper, !horse.isStanding(), "a refused jump reared");
            refuse[0] = false;
            horse.handleStartJump(100);
            require(helper, horse.isStanding(), "an accepted jump did not rear");
            require(helper, seen.equals(List.of(0.4F + 0.4F * 45 / 90.0F, 1.0F)), "" + seen);
        } finally {
            horse.discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aRefusedIgnitionWearsAndConsumesNothing(GameTestHelper helper) {
        var creeper = spawn(helper, EntityType.CREEPER);
        ServerPlayer player = join(helper);
        int[] asked = {0};
        boolean[] refuse = {true};
        try (Subscription ignite =
                hooks().ignite()
                        .subscribe(event -> {
                            if (is(event.creeper(), creeper)) {
                                asked[0]++;
                                event.cancelled(refuse[0]);
                            }
                        })) {
            ItemStack flint = new ItemStack(Items.FLINT_AND_STEEL);
            player.setItemInHand(InteractionHand.MAIN_HAND, flint);
            player.interactOn(creeper, InteractionHand.MAIN_HAND);
            require(helper, !creeper.isIgnited(), "a refused creeper was lit");
            require(helper, flint.getDamageValue() == 0, "a refused flint wore");
            ItemStack charges = new ItemStack(Items.FIRE_CHARGE, 3);
            player.setItemInHand(InteractionHand.MAIN_HAND, charges);
            player.interactOn(creeper, InteractionHand.MAIN_HAND);
            require(helper, charges.getCount() == 3, "a refused charge was used up");
            refuse[0] = false;
            player.interactOn(creeper, InteractionHand.MAIN_HAND);
            require(helper, creeper.isIgnited() && charges.getCount() == 2, "not lit by a charge");
            // Already lit: not asked again, and the tool wears as in the game.
            refuse[0] = true;
            player.setItemInHand(InteractionHand.MAIN_HAND, flint);
            player.interactOn(creeper, InteractionHand.MAIN_HAND);
            require(helper, flint.getDamageValue() == 1, "no wear: " + flint.getDamageValue());
            require(helper, asked[0] == 3, "asked " + asked[0]);
            CompoundTag saved = creeper.saveWithoutId(new CompoundTag());
            var loaded = EntityType.CREEPER.create(helper.getLevel());
            loaded.load(saved);
            require(helper, loaded.isIgnited(), "a saved lit creeper loaded unlit");
        } finally {
            creeper.discard();
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void angerCanBeEditedOrRefused(GameTestHelper helper) {
        var piglin = spawn(helper, EntityType.ZOMBIFIED_PIGLIN);
        ServerPlayer player = join(helper);
        int[] asked = {0};
        boolean[] refuse = {true};
        try (Subscription anger =
                hooks().anger()
                        .subscribe(event -> {
                            if (is(event.entity(), piglin)) {
                                asked[0]++;
                                require(helper, event.target().isPresent(), "no target");
                                event.newAnger(55);
                                event.cancelled(refuse[0]);
                            }
                        })) {
            piglin.setTarget(player);
            piglin.updatePersistentAnger(helper.getLevel(), true);
            require(helper, piglin.getPersistentAngerTarget() == null, "still angry at someone");
            require(helper, piglin.getTarget() == null || asked[0] == 1, "kept the target");
            for (int i = 0; i < 200; i++) {
                piglin.updatePersistentAnger(helper.getLevel(), true);
            }
            require(helper, asked[0] == 1, "a refusal was asked again: " + asked[0]);
            refuse[0] = false;
            piglin.setTarget(player);
            piglin.updatePersistentAnger(helper.getLevel(), false);
            require(helper, asked[0] == 2, "asked " + asked[0]);
            require(
                    helper,
                    player.getUUID().equals(piglin.getPersistentAngerTarget())
                            && piglin.getRemainingPersistentAngerTime() >= 54,
                    "the edit was lost: " + piglin.getRemainingPersistentAngerTime());
        } finally {
            piglin.discard();
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 200, batch = "eris_mob_anger")
    public static void aRefusedGroupStaysBounded(GameTestHelper helper) {
        var first = spawn(helper, EntityType.ZOMBIFIED_PIGLIN);
        var second = spawn(helper, EntityType.ZOMBIFIED_PIGLIN);
        var third = spawn(helper, EntityType.ZOMBIFIED_PIGLIN);
        ServerPlayer player = join(helper);
        int[] asked = {0};
        int[] early = {0};
        Subscription anger =
                hooks().anger()
                        .subscribe(event -> {
                            if (is(event.entity(), first)
                                    || is(event.entity(), second)
                                    || is(event.entity(), third)) {
                                asked[0]++;
                                event.cancelled(true);
                            }
                        });
        helper.runAfterDelay(
                2, () -> first.hurt(helper.getLevel().damageSources().playerAttack(player), 1));
        helper.runAfterDelay(60, () -> early[0] = asked[0]);
        helper.runAfterDelay(
                160,
                () -> {
                    anger.close();
                    first.discard();
                    second.discard();
                    third.discard();
                    leave(helper, player);
                    require(helper, early[0] >= 1, "never asked");
                    require(helper, asked[0] == early[0], early[0] + " then " + asked[0]);
                    require(helper, asked[0] <= 6, "asked " + asked[0] + " times");
                    helper.succeed();
                });
    }

    private static boolean looks(EnderMan enderman, ServerPlayer player) {
        try {
            Method method =
                    EnderMan.class.getDeclaredMethod(
                            "isLookingAtMe", net.minecraft.world.entity.player.Player.class);
            method.setAccessible(true);
            return (boolean) method.invoke(enderman, player);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void lookAt(ServerPlayer player, LivingEntity entity) {
        player.lookAt(EntityAnchorArgument.Anchor.EYES, entity.getEyePosition());
        player.setYHeadRot(player.getYRot());
    }

    @GameTest(template = "empty")
    public static void aStareMayBeRefusedOrMade(GameTestHelper helper) {
        var enderman = spawn(helper, EntityType.ENDERMAN);
        ServerPlayer player = join(helper);
        List<Boolean> started = new ArrayList<>();
        boolean[] flip = {false};
        try (Subscription stare =
                hooks().stare()
                        .subscribe(event -> {
                            if (is(event.enderman(), enderman)) {
                                started.add(event.cancelled());
                                if (flip[0]) {
                                    event.cancelled(!event.cancelled());
                                }
                            }
                        })) {
            lookAt(player, enderman);
            require(helper, looks(enderman, player), "an untouched stare was lost");
            flip[0] = true;
            require(helper, !looks(enderman, player), "a refused stare held");
            player.setYRot(player.getYRot() + 180);
            player.setYHeadRot(player.getYRot());
            require(helper, looks(enderman, player), "a made stare was lost");
            require(helper, started.equals(List.of(false, false, true)), "" + started);
            player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.CARVED_PUMPKIN));
            require(helper, !looks(enderman, player), "the mask did not hold");
            require(helper, started.size() == 3, "asked behind a mask");
        } finally {
            enderman.discard();
            leave(helper, player);
        }
        helper.succeed();
    }

    /**
     * The goal asks during its search of the players of the level, and the handler takes the only
     * one out of it. Ticked as the level ticks an entity, which stops the server on an exception.
     */
    @GameTest(template = "empty", batch = "eris_mob_stare_world")
    public static void aStareHandlerMayTakeThePlayerOutOfTheLevel(GameTestHelper helper) {
        var level = helper.getLevel();
        var nether = level.getServer().getLevel(net.minecraft.world.level.Level.NETHER);
        var enderman = spawn(helper, EntityType.ENDERMAN);
        ServerPlayer player = join(helper);
        int[] asked = {0};
        try (Subscription stare =
                hooks().stare()
                        .subscribe(event -> {
                            if (is(event.enderman(), enderman)) {
                                asked[0]++;
                                player.teleportTo(nether, 0.5, 100, 0.5, 0, 0);
                            }
                        })) {
            lookAt(player, enderman);
            for (int i = 0; i < 10 && asked[0] == 0; i++) {
                enderman.tickCount++;
                level.guardEntityTick(Entity::tick, enderman);
            }
            require(helper, asked[0] == 1, "asked " + asked[0]);
            require(helper, player.level() == nether, "the player stayed");
            require(helper, !enderman.isRemoved(), "the enderman was discarded");
            require(helper, enderman.getTarget() == null, "targets a player who left");
        } finally {
            enderman.discard();
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void anEndermanThatMayNotEscapeStays(GameTestHelper helper) {
        var enderman = spawn(helper, EntityType.ENDERMAN);
        enderman.setNoAi(true);
        List<EndermanEscape.Reason> asked = new ArrayList<>();
        int[] teleports = {0};
        java.util.function.Consumer<EntityTeleportEvent.EnderEntity> counting =
                event -> {
                    if (event.getEntity() == enderman) {
                        teleports[0]++;
                        // Counted, not made: the test keeps the enderman in its place.
                        event.setCanceled(true);
                    }
                };
        NeoForge.EVENT_BUS.addListener(EntityTeleportEvent.EnderEntity.class, counting);
        boolean[] refuse = {true};
        var arrow = spawn(helper, EntityType.ARROW);
        try (Subscription escape =
                hooks().escape()
                        .subscribe(event -> {
                            if (is(event.enderman(), enderman)) {
                                asked.add(event.reason());
                                event.cancelled(refuse[0]);
                            }
                        })) {
            var source = helper.getLevel().damageSources().arrow(arrow, null);
            enderman.hurt(source, 1);
            require(helper, asked.equals(List.of(EndermanEscape.Reason.INDIRECT)), "" + asked);
            require(helper, teleports[0] == 0, "teleported after a refusal: " + teleports[0]);
            refuse[0] = false;
            enderman.invulnerableTime = 0;
            enderman.hurt(source, 1);
            require(helper, asked.size() == 2, "asked once a try: " + asked.size());
            require(helper, teleports[0] > 1, "did not try: " + teleports[0]);
        } finally {
            NeoForge.EVENT_BUS.unregister(counting);
            arrow.discard();
            enderman.discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_mob_daylight")
    @SuppressWarnings("deprecation") // the light test of the game
    public static void aStaredAtOrSunlitEndermanAsksFirst(GameTestHelper helper) throws Exception {
        var enderman = spawn(helper, EntityType.ENDERMAN);
        enderman.setNoAi(true);
        ServerPlayer player = join(helper);
        List<EndermanEscape.Reason> asked = new ArrayList<>();
        try (Subscription escape =
                hooks().escape()
                        .subscribe(event -> {
                            if (is(event.enderman(), enderman)) {
                                asked.add(event.reason());
                                event.cancelled(true);
                            }
                        })) {
            Vec3 before = enderman.position();
            var goal =
                    enderman.targetSelector.getAvailableGoals().stream()
                            .map(WrappedGoal::getGoal)
                            .filter(found ->
                                    found.getClass().getName().endsWith("LookForPlayerGoal"))
                            .findFirst()
                            .orElseThrow();
            Field target =
                    net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal.class
                            .getDeclaredField("target");
            target.setAccessible(true);
            target.set(goal, player);
            enderman.setTarget(player);
            player.teleportTo(enderman.getX() + 2, enderman.getY(), enderman.getZ());
            lookAt(player, enderman);
            goal.tick();
            require(helper, asked.equals(List.of(EndermanEscape.Reason.STARE)), "" + asked);
            require(helper, enderman.position().equals(before), "teleported from a stare");

            asked.clear();
            enderman.setTarget(player);
            var level = helper.getLevel();
            long time = level.getDayTime();
            level.setDayTime(6000);
            level.setWeatherParameters(6000, 0, false, false);
            level.setRainLevel(0);
            level.setThunderLevel(0);
            level.updateSkyBrightness();
            try {
                require(helper, level.isDay(), "not day");
                require(helper, level.canSeeSky(enderman.blockPosition()), "no sky");
                require(
                        helper,
                        enderman.getLightLevelDependentMagicValue() > 0.5F,
                        "too dark: " + enderman.getLightLevelDependentMagicValue());
                Method step = EnderMan.class.getDeclaredMethod("customServerAiStep");
                step.setAccessible(true);
                enderman.tickCount = 1000;
                for (int i = 0; i < 2000 && asked.isEmpty(); i++) {
                    step.invoke(enderman);
                }
                require(
                        helper,
                        asked.contains(EndermanEscape.Reason.RUNAWAY),
                        "not asked in daylight: " + asked);
                require(helper, enderman.getTarget() == player, "forgot its target");
                require(helper, enderman.position().equals(before), "ran away");
            } finally {
                level.setDayTime(time);
                level.updateSkyBrightness();
            }
        } finally {
            enderman.discard();
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theSwitchesFollowTheListeners(GameTestHelper helper) {
        try (Subscription glide = hooks().glide().subscribe(event -> {})) {
            require(helper, MobMovementMixinSupport.glide() != null, "glide off");
        }
        try (Subscription escape = hooks().escape().subscribe(event -> {})) {
            require(helper, MobMovementMixinSupport.escape() != null, "escape off");
        }
        helper.succeed();
    }
}

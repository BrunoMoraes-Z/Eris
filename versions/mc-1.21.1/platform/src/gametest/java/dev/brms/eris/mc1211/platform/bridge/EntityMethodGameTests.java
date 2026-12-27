// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.AttributeBridge;
import dev.brms.eris.bridge.AttributeModifierInfo;
import dev.brms.eris.bridge.Box3d;
import dev.brms.eris.bridge.DamageRequest;
import dev.brms.eris.bridge.EntityFlag;
import dev.brms.eris.bridge.HealthRegain;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PlayerStateMixinSupport;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** ADR-066 track E: the entity, living entity and attribute calls of the bridge. */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class EntityMethodGameTests {

    private static final String BATCH = "entity_methods";
    private static final String HEALTH = "minecraft:generic.max_health";
    private static final String SCALE = "minecraft:generic.scale";
    private static final String MOD_ATTRIBUTE = "neoforge:nametag_distance";

    private EntityMethodGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void readingAttributeValuesCreatesNoInstance(GameTestHelper helper) {
        LivingEntity pig = living(helper, EntityType.PIG, spot(helper));
        LivingEntityBridge bridge = of(helper, pig);
        int before = pig.getAttributes().save().size();
        AttributeBridge scale = bridge.attribute(SCALE).orElseThrow();
        AttributeBridge nametag = bridge.attribute(MOD_ATTRIBUTE).orElseThrow();
        require(helper, scale.value() == 1 && scale.baseValue() == 1, "scale of a pig");
        require(helper, nametag.value() == nametag.defaultValue(), "a mod's attribute");
        require(helper, scale.key().equals(SCALE), "key");
        require(helper, pig.getAttributes().save().size() == before, "a read made an instance");
        scale.setBaseValue(2);
        require(helper, scale.value() == 2 && pig.getScale() == 2, "set");
        require(helper, pig.getAttributes().save().size() == before + 1, "the instance");

        require(helper, bridge.attribute("minecraft:nothing").isEmpty(), "unknown key");
        require(helper, bridge.attribute("Not A Key").isEmpty(), "bad key");
        require(
                helper,
                bridge.attribute("minecraft:generic.attack_damage").isEmpty(),
                "an attribute a pig does not have");
        require(
                helper,
                bridge.attribute(HEALTH).orElseThrow().defaultValue() == 20,
                "the attribute's default, not the pig's");
        pig.discard();
        require(helper, scale.value() == 1 && scale.modifiers().isEmpty(), "a gone entity");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void modifiersAreAddedOnceAndTransientOnesAreNotSaved(GameTestHelper helper) {
        LivingEntity pig = living(helper, EntityType.PIG, spot(helper));
        AttributeBridge health = of(helper, pig).attribute(HEALTH).orElseThrow();
        AttributeModifierInfo kept =
                new AttributeModifierInfo(
                        "eris:kept", 4, AttributeModifierInfo.Operation.ADD_VALUE);
        AttributeModifierInfo passing =
                new AttributeModifierInfo(
                        "eris:passing", 1, AttributeModifierInfo.Operation.ADD_MULTIPLIED_TOTAL);
        health.addModifier(kept, true);
        health.addModifier(passing, false);
        require(helper, pig.getMaxHealth() == 28, "value " + pig.getMaxHealth());
        require(helper, health.modifiers().contains(kept), "list " + health.modifiers());
        require(helper, health.modifiers().contains(passing), "transient in the list");
        refused(helper, () -> health.addModifier(kept, true));
        refused(helper, () -> health.addModifier(passing, false));
        refused(
                helper,
                () ->
                        health.addModifier(
                                new AttributeModifierInfo(
                                        "No Key", 1, AttributeModifierInfo.Operation.ADD_VALUE),
                                true));
        String saved = pig.saveWithoutId(new CompoundTag()).toString();
        require(helper, saved.contains("eris:kept"), "a permanent modifier is saved");
        require(helper, !saved.contains("eris:passing"), "a transient modifier was saved");
        require(helper, health.removeModifier("eris:kept"), "remove");
        require(helper, !health.removeModifier("eris:kept"), "removed twice");
        pig.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    @SuppressWarnings("try") // the subscription is closed by the block
    public static void healFiresOneRegainEventWithItsCause(GameTestHelper helper) {
        ErisGameBridge game = bridge(helper);
        LivingEntity pig = living(helper, EntityType.PIG, spot(helper));
        pig.setHealth(1);
        LivingEntityBridge bridge = of(helper, pig);
        List<HealthRegain.Cause> causes = new ArrayList<>();
        try (Subscription heals =
                game.entityHooks()
                        .regainHealth()
                        .subscribe(event -> {
                            if (event.entity().uuid().equals(pig.getUUID())) {
                                causes.add(event.cause());
                            }
                        })) {
            bridge.heal(2, HealthRegain.Cause.MAGIC);
            require(helper, causes.equals(List.of(HealthRegain.Cause.MAGIC)), "heal " + causes);
            require(helper, pig.getHealth() == 3, "health " + pig.getHealth());

            Consumer<LivingHealEvent> veto =
                    event -> {
                        if (event.getEntity() == pig) {
                            event.setCanceled(true);
                        }
                    };
            NeoForge.EVENT_BUS.addListener(
                    EventPriority.NORMAL, false, LivingHealEvent.class, veto);
            try {
                bridge.heal(2, HealthRegain.Cause.MAGIC);
            } finally {
                NeoForge.EVENT_BUS.unregister(veto);
            }
            require(helper, causes.size() == 1, "a mod's cancel fired " + causes);
            pig.heal(1);
            require(
                    helper,
                    causes.get(causes.size() - 1) == HealthRegain.Cause.CUSTOM,
                    "the next heal got the note " + causes);

            // A note no event took, as of a heal a mod stopped before its event.
            PlayerStateMixinSupport.Heals hook = PlayerStateMixinSupport.heals();
            PlayerStateMixinSupport.healCause(hook, pig, HealthRegain.Cause.WITHER, false);
            hook.forget(pig);
            pig.heal(1);
            require(
                    helper,
                    causes.get(causes.size() - 1) == HealthRegain.Cause.CUSTOM,
                    "a dropped note " + causes);
        }
        pig.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void killerIsCreditedWithTheDrops(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        LivingEntity blaze = living(helper, EntityType.BLAZE, spot(helper));
        LivingEntityBridge bridge = of(helper, blaze);
        List<Boolean> recent = new ArrayList<>();
        Consumer<LivingDropsEvent> watch =
                event -> {
                    if (event.getEntity() == blaze) {
                        recent.add(event.isRecentlyHit());
                    }
                };
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LivingDropsEvent.class, watch);
        try {
            require(helper, bridge.killer().isEmpty(), "a killer already");
            bridge.setKiller((McPlayer) bridge(helper).entity(player));
            require(
                    helper,
                    bridge.killer().orElseThrow().uuid().equals(player.getUUID()),
                    "killer");
            require(helper, blaze.getLastHurtByMob() == player, "last attacker");
            bridge.setKiller(null);
            require(helper, bridge.killer().isEmpty(), "cleared");
            bridge.setKiller((McPlayer) bridge(helper).entity(player));
            blaze.hurt(blaze.damageSources().generic(), 1000);
            require(helper, recent.equals(List.of(true)), "no player kill: " + recent);
        } finally {
            NeoForge.EVENT_BUS.unregister(watch);
            remove(player);
            blaze.discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void damageCarriesItsTypeAndEntities(GameTestHelper helper) {
        LivingEntity pig = living(helper, EntityType.PIG, spot(helper));
        LivingEntity cow = living(helper, EntityType.COW, spot(helper).add(1, 0, 0));
        Entity arrow = living(helper, EntityType.ARMOR_STAND, spot(helper).add(2, 0, 0));
        List<String> seen = new ArrayList<>();
        Consumer<LivingDamageEvent.Pre> watch =
                event -> {
                    if (event.getEntity() == pig) {
                        var source = event.getSource();
                        seen.add(
                                source.typeHolder().unwrapKey().orElseThrow().location()
                                        + " "
                                        + (source.getDirectEntity() == arrow)
                                        + " "
                                        + (source.getEntity() == cow)
                                        + " "
                                        + source.sourcePositionRaw());
                    }
                };
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, false, LivingDamageEvent.Pre.class, watch);
        LivingEntityBridge bridge = of(helper, pig);
        try {
            refused(
                    helper,
                    () -> bridge.damage(1, new DamageRequest("eris:none", null, null, null)));
            require(helper, pig.getHealth() == pig.getMaxHealth(), "an unknown type hurt");
            bridge.damage(
                    1,
                    new DamageRequest(
                            DamageTypes.ARROW.location().toString(),
                            of(helper, arrow),
                            of(helper, cow),
                            null));
            require(
                    helper,
                    seen.equals(List.of("minecraft:arrow true true null")),
                    "source " + seen);
            require(helper, bridge.lastDamage() == 1, "last damage " + bridge.lastDamage());
            require(helper, bridge.noDamageTicks() > 0, "no damage ticks");
            bridge.setNoDamageTicks(0);
            bridge.setLastDamage(3);
            require(helper, bridge.noDamageTicks() == 0 && bridge.lastDamage() == 3, "set");
            require(helper, bridge.maximumNoDamageTicks() == 20, "maximum");
        } finally {
            NeoForge.EVENT_BUS.unregister(watch);
            pig.discard();
            cow.discard();
            arrow.discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void sightEndsAt128BlocksAndLoadsNoChunk(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // High above everything, so only the blocks this test places are in the way, and far west
        // of the test grid: the runner keeps the chunks of every test structure loaded, so near
        // the grid the chunk 127 blocks away may be loaded, depending on the layout of the run.
        Vec3 at = spot(helper).add(-20_000, 60, 0);
        ChunkPos home = new ChunkPos(BlockPos.containing(at));
        level.setChunkForced(home.x, home.z, true);
        LivingEntity pig = living(helper, EntityType.PIG, at);
        LivingEntityBridge bridge = of(helper, pig);
        double eye = pig.getEyeY();
        String world = level.dimension().location().toString();

        require(helper, bridge.hasLineOfSight(place(world, at.x + 3, eye, at.z)), "in the open");
        BlockPos wall = BlockPos.containing(at.x + 2, eye, at.z);
        level.setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
        require(helper, !bridge.hasLineOfSight(place(world, at.x + 3, eye, at.z)), "through stone");
        level.setBlockAndUpdate(wall, Blocks.AIR.defaultBlockState());

        double far = at.x + 127;
        require(
                helper,
                level.getChunkSource().getChunkNow(((int) far) >> 4, ((int) at.z) >> 4) == null,
                "the far chunk is loaded: the test proves nothing");
        require(helper, bridge.hasLineOfSight(place(world, far, eye, at.z)), "into the unloaded");
        require(
                helper,
                level.getChunkSource().getChunkNow(((int) far) >> 4, ((int) at.z) >> 4) == null,
                "a chunk was loaded");
        require(helper, !bridge.hasLineOfSight(place(world, at.x + 129, eye, at.z)), "past 128");
        require(
                helper,
                !bridge.hasLineOfSight(place("minecraft:the_nether", at.x, eye, at.z)),
                "another world");
        pig.discard();
        level.setChunkForced(home.x, home.z, false);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void targetEntityStopsAtAWall(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Vec3 at = spot(helper).add(0, 70, 0);
        LivingEntity viewer = living(helper, EntityType.ZOMBIE, at);
        LivingEntity target = living(helper, EntityType.PIG, at.add(0, 1, 4));
        target.setNoGravity(true);
        // Looks south, slightly down at nothing: eye height of a zombie is inside the pig.
        viewer.setYRot(0);
        viewer.setXRot(0);
        viewer.setYHeadRot(0);
        target.setPos(at.x, viewer.getEyeY() - 0.4, at.z + 4);
        LivingEntityBridge bridge = of(helper, viewer);
        require(
                helper,
                bridge.targetEntity(10, false)
                        .orElseThrow()
                        .entity()
                        .uuid()
                        .equals(target.getUUID()),
                "not targeted");
        require(helper, bridge.hasLineOfSight(of(helper, target)), "line of sight");
        List<BlockPos> wall = new ArrayList<>();
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 2; y++) {
                wall.add(BlockPos.containing(at.x + x, at.y + y, at.z + 2));
            }
        }
        wall.forEach(pos -> level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState()));
        require(helper, bridge.targetEntity(10, false).isEmpty(), "behind a wall");
        require(helper, bridge.targetEntity(10, true).isPresent(), "ignoring blocks");
        require(helper, !bridge.hasLineOfSight(of(helper, target)), "line of sight past a wall");
        refused(helper, () -> bridge.targetEntity(0, false));
        refused(helper, () -> bridge.targetEntity(121, false));
        wall.forEach(pos -> level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState()));
        viewer.discard();
        target.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void boxStateTagsAndMobSwitches(GameTestHelper helper) {
        LivingEntity pig = living(helper, EntityType.PIG, spot(helper));
        LivingEntityBridge bridge = of(helper, pig);
        Box3d box = bridge.boundingBox();
        require(helper, box.max().y() - box.min().y() == pig.getBbHeight(), "box " + box);
        require(helper, bridge.width() == pig.getBbWidth(), "width");
        require(helper, bridge.height() == pig.getBbHeight(), "height");
        for (EntityFlag flag : EntityFlag.values()) {
            boolean before = bridge.flag(flag);
            bridge.setFlag(flag, !before);
            require(helper, bridge.flag(flag) != before, "flag " + flag);
            bridge.setFlag(flag, before);
            require(helper, bridge.flag(flag) == before, "flag back " + flag);
        }
        bridge.setSneaking(true);
        require(helper, bridge.isSneaking() && pig.isShiftKeyDown(), "sneaking");
        bridge.setTicksLived(55);
        require(helper, bridge.ticksLived() == 55, "ticks");
        require(helper, bridge.addScoreboardTag("eris"), "add tag");
        require(helper, !bridge.addScoreboardTag("eris"), "add twice");
        require(helper, bridge.scoreboardTags().contains("eris"), "tags");
        require(helper, bridge.removeScoreboardTag("eris"), "remove tag");
        require(helper, !bridge.removeScoreboardTag("eris"), "remove twice");

        require(helper, bridge.removeWhenFarAway(), "a pig despawns by the flag");
        bridge.setRemoveWhenFarAway(false);
        require(helper, !bridge.removeWhenFarAway() && ((Mob) pig).isPersistenceRequired(), "keep");
        bridge.setRemoveWhenFarAway(true);
        require(helper, !((Mob) pig).isPersistenceRequired(), "the mark was not cleared");
        require(helper, bridge.setCanPickUpItems(true), "pickup of a mob");
        require(helper, bridge.canPickUpItems().orElseThrow(), "pickup");
        bridge.setAbsorption(0);
        require(helper, bridge.absorption() == 0, "absorption");
        bridge.swing(false);
        bridge.knockback(1, 1, 0);
        require(helper, pig.getDeltaMovement().x < 0, "knockback");
        require(helper, !bridge.isSleeping() && !bridge.isRiptiding(), "pose");
        require(helper, !bridge.isClimbing(), "climbing");

        ServerPlayer player = mockPlayer(helper);
        LivingEntityBridge playerBridge = of(helper, player);
        require(helper, playerBridge.canPickUpItems().isEmpty(), "a player has no switch");
        require(helper, !playerBridge.setCanPickUpItems(false), "a player's pickup");
        require(helper, !playerBridge.removeWhenFarAway(), "a player despawns");
        playerBridge.setNoDamageTicks(0);
        playerBridge.attack(bridge);
        require(helper, pig.getHealth() < pig.getMaxHealth(), "a player's attack");
        remove(player);

        CompletableFuture<String> offThread = CompletableFuture.supplyAsync(() -> missing(bridge));
        String failure = offThread.join();
        require(helper, failure.isEmpty(), failure);
        pig.discard();
        helper.succeed();
    }

    /** Every main thread method of ADR-066 throws elsewhere; the racy reads do not. */
    private static String missing(LivingEntityBridge bridge) {
        AttributeBridge health = bridge.attribute(HEALTH).orElse(null);
        List<Runnable> calls = new ArrayList<>();
        calls.add(() -> bridge.setTicksLived(1));
        calls.add(() -> bridge.setFlag(EntityFlag.SILENT, true));
        calls.add(() -> bridge.setSneaking(true));
        calls.add(bridge::scoreboardTags);
        calls.add(() -> bridge.addScoreboardTag("eris"));
        calls.add(() -> bridge.removeScoreboardTag("eris"));
        calls.add(() -> bridge.setAbsorption(1));
        calls.add(() -> bridge.heal(1, HealthRegain.Cause.CUSTOM));
        calls.add(() -> bridge.damage(1, new DamageRequest("minecraft:generic", null, null, null)));
        calls.add(() -> bridge.setNoDamageTicks(1));
        calls.add(() -> bridge.setLastDamage(1));
        calls.add(() -> bridge.setKiller(null));
        calls.add(bridge::clearEffects);
        calls.add(() -> bridge.hasLineOfSight(bridge));
        calls.add(() -> bridge.hasLineOfSight(place("minecraft:overworld", 0, 0, 0)));
        calls.add(() -> bridge.targetEntity(5, false));
        calls.add(() -> bridge.setRemoveWhenFarAway(true));
        calls.add(() -> bridge.setCanPickUpItems(true));
        calls.add(() -> bridge.swing(true));
        calls.add(() -> bridge.attack(bridge));
        calls.add(() -> bridge.knockback(1, 1, 1));
        calls.add(bridge::isClimbing);
        if (health != null) {
            calls.add(() -> health.setBaseValue(1));
            calls.add(health::modifiers);
            calls.add(() ->
                    health.addModifier(
                            new AttributeModifierInfo(
                                    "eris:off", 1, AttributeModifierInfo.Operation.ADD_VALUE),
                            true));
            calls.add(() -> health.removeModifier("eris:off"));
            health.value();
            health.baseValue();
        }
        bridge.boundingBox();
        bridge.flag(EntityFlag.INVULNERABLE);
        bridge.absorption();
        bridge.killer();
        for (int i = 0; i < calls.size(); i++) {
            try {
                calls.get(i).run();
                return "call " + i + " ran off the server thread";
            } catch (IllegalStateException expected) {
                // Asynchronous ...!
            }
        }
        return health == null ? "no attribute off the server thread" : "";
    }

    private static LocationRecord place(String world, double x, double y, double z) {
        return new LocationRecord(world, x, y, z, 0, 0);
    }

    private static LivingEntity living(GameTestHelper helper, EntityType<?> type, Vec3 at) {
        Entity entity = type.create(helper.getLevel());
        entity.moveTo(at);
        if (entity instanceof Mob mob) {
            mob.setNoAi(true);
        }
        helper.getLevel().addFreshEntity(entity);
        return (LivingEntity) entity;
    }

    private static LivingEntityBridge of(GameTestHelper helper, Entity entity) {
        return (LivingEntityBridge) bridge(helper).entity(entity);
    }

    private static Vec3 spot(GameTestHelper helper) {
        return Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 2, 1)));
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static ServerPlayer mockPlayer(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-e-" + id.toString().substring(0, 8)), false);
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
        return player;
    }

    private static void remove(ServerPlayer player) {
        player.server.getPlayerList().remove(player);
    }

    private static void refused(GameTestHelper helper, Runnable call) {
        try {
            call.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        helper.fail("No IllegalArgumentException");
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}

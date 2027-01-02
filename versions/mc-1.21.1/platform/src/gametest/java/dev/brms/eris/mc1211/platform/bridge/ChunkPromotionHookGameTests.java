// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.RidingMixinSupport;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A mod that changes the world from its {@code ChunkEvent.Load} listener must not reach a plugin
 * handler: one that loads a chunk there hangs the server (ADR-071). Every hook of the bridge is
 * subscribed, and each handler that is asked inside a promotion loads another chunk, so a hook
 * without the guard hangs under the watchdog. The same actions outside a promotion must reach the
 * hooks: that shows that they get there at all, and that nothing is lost after the promotion.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings({"try", "removal"}) // held subscriptions; the only way to a player in the level
public final class ChunkPromotionHookGameTests {

    /** The hooks the actions below reach, all of which hung before the guard. */
    private static final Set<String> REACHED =
            Set.of(
                    "entityHooks.combat.bodyArrows",
                    "hooks.items.loadCrossbow",
                    "blocks.gameplay.damage",
                    "blocks.gameplay.explosion",
                    "blocks.hooks.bell",
                    "blocks.hooks.breakByBlock",
                    "blocks.hooks.destroy",
                    "blocks.hooks.dispense",
                    "blocks.hooks.experience",
                    "blocks.hooks.flow",
                    "blocks.hooks.form",
                    "blocks.hooks.ignite",
                    "blocks.hooks.machines.campfireCook",
                    "blocks.hooks.machines.compost",
                    "blocks.hooks.machines.cookStart",
                    "blocks.hooks.machines.crafter",
                    "blocks.hooks.machines.dispenseArmor",
                    "blocks.hooks.machines.dispenseLoot",
                    "blocks.hooks.machines.failedDispense",
                    "blocks.hooks.machines.preDispense",
                    "blocks.hooks.sponge",
                    "blocks.hooks.tntPrime",
                    "entityHooks.combat.effect",
                    "entityHooks.dropItem",
                    "entityHooks.mobs.anger",
                    "entityHooks.mobs.escape",
                    "entityHooks.mobs.glide",
                    "entityHooks.mobs.horseJump",
                    "entityHooks.mobs.ignite",
                    "entityHooks.mobs.pose",
                    "entityHooks.mobs.swim",
                    "hooks.items.bucketEntity",
                    "hooks.items.harvest",
                    "hooks.items.nameEntity",
                    "hooks.items.placeEntity",
                    "hooks.items.shearBlock",
                    "entityHooks.combat.explosionPrime",
                    "entityHooks.combat.knockback",
                    "entityHooks.death",
                    "entityHooks.entityState.combust",
                    "entityHooks.entityState.convert",
                    "entityHooks.entityState.creeperPower",
                    "entityHooks.entityState.target",
                    "entityHooks.hangingBreak",
                    "entityHooks.objectDamage",
                    "entityHooks.playerDeath",
                    "entityHooks.regainHealth",
                    "entityHooks.teleport",
                    "entityHooks.vehicles.damage",
                    "entityHooks.vehicles.destroy",
                    "hooks.gameModeChange",
                    "inventoryHooks.close",
                    "inventoryHooks.drop",
                    "inventoryHooks.menus.prepare",
                    "inventoryHooks.open",
                    "worldHooks.border.size",
                    "worldHooks.portals.create",
                    "worldHooks.spawnChange",
                    "worldHooks.weather");

    /** The hooks {@link PromotionTickActions} reaches, all of which hung before the guard. */
    private static final Set<String> TICKED =
            Set.of(
                    "blocks.gameplay.piston",
                    "blocks.hooks.breakProgress",
                    "blocks.hooks.burn",
                    "blocks.hooks.canBuild",
                    "blocks.hooks.cauldron",
                    "blocks.hooks.dispense",
                    "blocks.hooks.fluidLevel",
                    "blocks.hooks.growth.fade",
                    "blocks.hooks.growth.fertilize",
                    "blocks.hooks.growth.grow",
                    "blocks.hooks.growth.leavesDecay",
                    "blocks.hooks.growth.structure",
                    "blocks.hooks.moisture",
                    "blocks.hooks.note",
                    "blocks.hooks.sculkBloom",
                    "blocks.hooks.spread",
                    "entityHooks.combat.cloudApply",
                    "entityHooks.combat.fireworkExplode",
                    "entityHooks.entityState.tame",
                    "entityHooks.entityWorld.changeBlock",
                    "entityHooks.entityWorld.formBlock",
                    "entityHooks.entityWorld.useBlock",
                    "entityHooks.itemDespawn",
                    "entityHooks.itemMerge",
                    "entityHooks.projectiles.expBottle",
                    "entityHooks.projectiles.hit",
                    "entityHooks.projectiles.lingeringSplash",
                    "entityHooks.projectiles.potionSplash",
                    "entityHooks.projectiles.shootBow",
                    "entityHooks.projectiles.targetHit",
                    "entityHooks.projectiles.waterSplash",
                    "entityHooks.shear",
                    "entityHooks.unleash",
                    "entityHooks.vehicles.hitBlock",
                    "entityHooks.vehicles.hitEntity",
                    "hooks.eggThrow",
                    "hooks.fish",
                    "inventoryHooks.furnaces.brew",
                    "inventoryHooks.furnaces.brewFuel",
                    "inventoryHooks.furnaces.burn",
                    "inventoryHooks.furnaces.smelt",
                    "inventoryHooks.furnaces.startSmelt",
                    "inventoryHooks.moveItem",
                    "inventoryHooks.pickupItem",
                    "worldHooks.loot",
                    "worldHooks.border.center",
                    "worldHooks.portals.enter");

    private ChunkPromotionHookGameTests() {}

    /** The same for what a mod reaches by running a tick or rolling a loot table itself. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "eris_promotion_hooks")
    public static void noHookOfATickAsksInsideAChunkPromotion(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Set<String> inside = new TreeSet<>();
        Set<String> outside = new TreeSet<>();
        List<Subscription> subscriptions = new ArrayList<>();
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        subscribeAll(
                PluginService.bridge(),
                GameBridge.class,
                "",
                name -> event -> ask(level, name, inside, outside),
                subscriptions);
        try {
            duringPromotion(helper, () -> PromotionTickActions.run(helper, owner));
            require(helper, inside.isEmpty(), "asked inside a promotion: " + inside);
            outside.clear();
            PromotionTickActions.run(helper, owner);
            Set<String> missed = new TreeSet<>(TICKED);
            missed.removeAll(outside);
            require(helper, missed.isEmpty(), "not asked after the promotion: " + missed);
        } finally {
            subscriptions.forEach(Subscription::close);
            level.getServer().getPlayerList().remove(owner);
            clear(helper);
        }
        helper.succeed();
    }

    /**
     * The post-processing of a chunk that starts to tick is no promotion: a handler asked from it
     * may load a chunk, and is asked.
     */
    @GameTest(template = "empty", timeoutTicks = 400, batch = "eris_promotion_hooks")
    public static void aHandlerMayLoadAChunkWhileAnotherIsPostProcessed(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos target = farChunk();
        int[] asked = new int[1];
        Subscription flow =
                PluginService.bridge()
                        .blocks()
                        .hooks()
                        .flow()
                        .subscribe(event -> {
                            boolean processing =
                                    StackWalker.getInstance()
                                            .walk(stack ->
                                                    stack.anyMatch(frame ->
                                                            frame.getMethodName()
                                                                    .contains(
                                                                            "postProcessGeneration")));
                            if (processing && asked[0]++ == 0) {
                                Thread watchdog = watchdog();
                                ChunkPos other = farChunk();
                                level.getChunk(other.x, other.z);
                                watchdog.interrupt();
                            }
                        });
        java.util.function.Consumer<ChunkEvent.Load> marking =
                event -> {
                    if (event.getLevel() == level && event.getChunk().getPos().equals(target)) {
                        var chunk = (LevelChunk) event.getChunk();
                        BlockPos water = target.getBlockAt(4, level.getMaxBuildHeight() - 40, 4);
                        chunk.setBlockState(water.below(), Blocks.STONE.defaultBlockState(), false);
                        chunk.setBlockState(water, Blocks.WATER.defaultBlockState(), false);
                        ChunkAccess.getOrCreateOffsetList(
                                        chunk.getPostProcessing(),
                                        level.getSectionIndex(water.getY()))
                                .add(ProtoChunk.packOffsetCoordinates(water));
                    }
                };
        NeoForge.EVENT_BUS.addListener(ChunkEvent.Load.class, marking);
        level.setChunkForced(target.x, target.z, true);
        // The test server ticks without pause: give the chunk's neighbours time to generate.
        helper.onEachTick(() -> LockSupport.parkNanos(20_000_000));
        helper.succeedWhen(() -> {
            require(helper, asked[0] > 0, "not asked yet");
            NeoForge.EVENT_BUS.unregister(marking);
            level.setChunkForced(target.x, target.z, false);
            flow.close();
        });
    }

    private static void ask(
            ServerLevel level, String name, Set<String> inside, Set<String> outside) {
        if (RidingMixinSupport.chunkLoading()) {
            inside.add(name);
            // Says which hook, should the load hang.
            System.getLogger("eris-test").log(System.Logger.Level.ERROR, "Asked: {0}", name);
            ChunkPos other = farChunk();
            level.getChunk(other.x, other.z);
        } else {
            outside.add(name);
        }
    }

    @GameTest(template = "empty", timeoutTicks = 200, batch = "eris_promotion_hooks")
    public static void noHookAsksInsideAChunkPromotion(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Set<String> inside = new TreeSet<>();
        Set<String> outside = new TreeSet<>();
        List<Subscription> subscriptions = new ArrayList<>();
        subscribeAll(
                PluginService.bridge(),
                GameBridge.class,
                "",
                name -> event -> ask(level, name, inside, outside),
                subscriptions);
        float spawnAngle = level.getSharedSpawnAngle();
        BlockPos spawn = level.getSharedSpawnPos();
        double border = level.getWorldBorder().getSize();
        boolean raining = level.getLevelData().isRaining();
        // Joining asks where to spawn, and no player joins from a chunk load: join before.
        ServerPlayer first = helper.makeMockServerPlayerInLevel();
        ServerPlayer second = helper.makeMockServerPlayerInLevel();
        // A death is recorded and reported later in the tick: skipped means never reported.
        Entity[] victim = new Entity[1];
        List<String> late = new ArrayList<>();
        Subscription deaths =
                PluginService.bridge()
                        .entityHooks()
                        .death()
                        .subscribe(death -> {
                            if (((McEntity) death.entity()).handle() == victim[0]) {
                                late.add("reported");
                            }
                        });
        try {
            Map<String, Boolean> effects = new LinkedHashMap<>();
            duringPromotion(helper, () -> victim[0] = act(helper, 0, first, effects));
            require(helper, inside.isEmpty(), "asked inside a promotion: " + inside);
            require(helper, !effects.containsValue(false), "the mod's action: " + effects);
            outside.clear();
            act(helper, 1, second, effects);
            Set<String> missed = new TreeSet<>(REACHED);
            missed.removeAll(outside);
            require(helper, missed.isEmpty(), "not asked after the promotion: " + missed);
            require(helper, !effects.containsValue(false), "the action: " + effects);
        } finally {
            subscriptions.forEach(Subscription::close);
            level.getServer().getPlayerList().remove(first);
            level.getServer().getPlayerList().remove(second);
            level.setDefaultSpawnPos(spawn, spawnAngle);
            level.getWorldBorder().setSize(border);
            level.setWeatherParameters(raining ? 0 : 6000, raining ? 6000 : 0, raining, false);
            clear(helper);
        }
        refusedAfterThePromotion(helper);
        clear(helper);
        helper.runAfterDelay(
                3,
                () -> {
                    deaths.close();
                    require(helper, late.isEmpty(), "the skipped death was reported later");
                    helper.succeed();
                });
    }

    /**
     * Joining asks where to spawn. No player joins from a chunk load, so only this hook is guarded:
     * the join and quit reports stay, a plugin that missed them would lose track of the player.
     */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "eris_promotion_hooks")
    public static void theSpawnPlaceIsNotAskedInsideAChunkPromotion(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<String> asked = new ArrayList<>();
        ServerPlayer[] joined = new ServerPlayer[1];
        try (Subscription place =
                PluginService.bridge()
                        .hooks()
                        .spawnLocation()
                        .subscribe(event -> {
                            asked.add("asked");
                            if (RidingMixinSupport.chunkLoading()) {
                                ChunkPos other = farChunk();
                                level.getChunk(other.x, other.z);
                            }
                        })) {
            duringPromotion(helper, () -> joined[0] = helper.makeMockServerPlayerInLevel());
            level.getServer().getPlayerList().remove(joined[0]);
            require(helper, asked.isEmpty(), "asked inside a promotion");
            level.getServer().getPlayerList().remove(helper.makeMockServerPlayerInLevel());
            require(helper, asked.size() == 1, "asked " + asked.size() + " times after it");
        }
        helper.succeed();
    }

    /** What a plugin refuses is still refused once the promotion is over. */
    private static void refusedAfterThePromotion(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var blocks = PluginService.bridge().blocks();
        floor(helper);
        var cow = helper.spawnWithNoFreeWill(EntityType.COW, new BlockPos(3, 2, 3));
        float health = cow.getHealth();
        try (Subscription form = blocks.hooks().form().subscribe(e -> e.cancelled(true));
                Subscription damage =
                        blocks.gameplay().damage().subscribe(e -> e.cancelled(true))) {
            helper.setBlock(new BlockPos(1, 2, 1), Blocks.WATER);
            helper.setBlock(new BlockPos(2, 2, 1), Blocks.LAVA);
            cow.hurt(level.damageSources().generic(), 4);
        }
        helper.assertBlockPresent(Blocks.LAVA, new BlockPos(2, 2, 1));
        require(helper, cow.getHealth() == health, "the refused damage was dealt");
    }

    /** What a mod may do to a mob from a chunk load (ADR-071 track E2). */
    private static void movement(GameTestHelper helper, ServerPlayer player) {
        ServerLevel level = helper.getLevel();
        var zombie = helper.spawn(EntityType.ZOMBIE, new BlockPos(3, 2, 3));
        zombie.setSwimming(true);
        zombie.setPose(net.minecraft.world.entity.Pose.CROUCHING);
        PluginService.bridge().living(zombie).setGliding(true);
        zombie.setOnGround(false);
        zombie.aiStep();
        helper.spawn(EntityType.HORSE, new BlockPos(3, 2, 3)).handleStartJump(50);
        helper.spawn(EntityType.CREEPER, new BlockPos(3, 2, 3)).ignite();
        var piglin = helper.spawn(EntityType.ZOMBIFIED_PIGLIN, new BlockPos(3, 2, 3));
        piglin.setPersistentAngerTarget(player.getUUID());
        piglin.startPersistentAngerTimer();
        var enderman = helper.spawn(EntityType.ENDERMAN, new BlockPos(3, 2, 3));
        var arrow = helper.spawn(EntityType.ARROW, new BlockPos(3, 2, 3));
        enderman.hurt(level.damageSources().arrow(arrow, null), 1);
        // An enderman that ran leaves the area the test clears.
        enderman.discard();
    }

    /** The changes a mod might make; {@code pass} keeps the second run from being a no-op. */
    private static Entity act(
            GameTestHelper helper, int pass, ServerPlayer player, Map<String, Boolean> effects) {
        ServerLevel level = helper.getLevel();
        clear(helper);
        floor(helper);
        helper.setBlock(new BlockPos(1, 2, 1), Blocks.WATER);
        helper.setBlock(new BlockPos(2, 2, 1), Blocks.LAVA);
        effects.put("lava formed a block", !at(helper, 2, 2, 1).is(Blocks.LAVA));
        helper.setBlock(new BlockPos(6, 2, 1), Blocks.WATER);
        BlockPos water = helper.absolutePos(new BlockPos(6, 2, 1));
        level.getFluidState(water).tick(level, water);
        helper.setBlock(new BlockPos(5, 2, 5), Blocks.WATER);
        helper.setBlock(new BlockPos(5, 3, 5), Blocks.SPONGE);
        helper.setBlock(new BlockPos(1, 2, 5), Blocks.TNT);
        helper.setBlock(new BlockPos(2, 2, 5), Blocks.REDSTONE_BLOCK);
        helper.setBlock(new BlockPos(4, 2, 6), Blocks.BELL);
        helper.setBlock(new BlockPos(5, 2, 6), Blocks.REDSTONE_BLOCK);
        for (int x = 0; x < 4; x++) {
            for (int y = 4; y < 9; y++) {
                boolean frame = x == 0 || x == 3 || y == 4 || y == 8;
                helper.setBlock(new BlockPos(x, y, 2), frame ? Blocks.OBSIDIAN : Blocks.AIR);
            }
        }
        helper.setBlock(new BlockPos(1, 5, 2), Blocks.FIRE);
        helper.setBlock(new BlockPos(7, 2, 1), Blocks.DIRT);
        level.destroyBlock(helper.absolutePos(new BlockPos(7, 2, 1)), true);

        machines(helper);
        var cow = helper.spawn(EntityType.COW, new BlockPos(3, 2, 3));
        cooking(helper, cow);
        // A mob loads a crossbow, and an arrow stays in it (ADR-071 track I3).
        cow.setArrowCount(pass + 1);
        var crossbow =
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.CROSSBOW);
        cow.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, crossbow);
        crossbow.releaseUsing(level, cow, 0);
        itemUses(helper, cow, player);
        movement(helper, player);
        cow.hurt(level.damageSources().generic(), 1);
        cow.setHealth(5);
        cow.heal(2);
        cow.addEffect(new MobEffectInstance(MobEffects.POISON, 100));
        cow.igniteForSeconds(5);
        cow.knockback(1, 1, 1);
        cow.hurt(level.damageSources().generic(), 1000);
        cow.invulnerableTime = 0;
        cow.hurt(level.damageSources().genericKill(), 1000);
        effects.put("the cow died", cow.isDeadOrDying());

        var zombie = helper.spawn(EntityType.ZOMBIE, new BlockPos(3, 2, 3));
        zombie.setTarget((LivingEntity) helper.spawn(EntityType.COW, new BlockPos(3, 2, 3)));
        var bolt = EntityType.LIGHTNING_BOLT.create(level);
        bolt.moveTo(helper.absoluteVec(new Vec3(3.5, 2, 3.5)));
        for (var type : List.of(EntityType.PIG, EntityType.CREEPER, EntityType.VILLAGER)) {
            helper.spawn(type, new BlockPos(3, 2, 3)).thunderHit(level, bolt);
        }

        var frame =
                new net.minecraft.world.entity.decoration.ItemFrame(
                        level, helper.absolutePos(new BlockPos(3, 2, 4)), Direction.UP);
        level.addFreshEntity(frame);
        frame.hurt(level.damageSources().generic(), 5);
        for (var type :
                List.of(
                        EntityType.ARMOR_STAND,
                        EntityType.END_CRYSTAL,
                        EntityType.BOAT,
                        EntityType.MINECART)) {
            Entity object = helper.spawn(type, new BlockPos(3, 2, 3));
            object.hurt(level.damageSources().generic(), 100);
        }

        helper.spawn(EntityType.COW, new BlockPos(3, 2, 4));
        helper.spawn(EntityType.ITEM_FRAME, new BlockPos(3, 2, 4));
        helper.setBlock(new BlockPos(3, 2, 5), Blocks.DIRT);
        Vec3 centre = helper.absoluteVec(new Vec3(3.5, 2.5, 4.5));
        level.explode(
                null, centre.x, centre.y, centre.z, 3, true, Level.ExplosionInteraction.BLOCK);
        effects.put("the explosion broke dirt", !at(helper, 3, 2, 5).is(Blocks.DIRT));

        level.setWeatherParameters(pass == 0 ? 0 : 6000, pass == 0 ? 6000 : 0, pass == 0, false);
        level.setDefaultSpawnPos(level.getSharedSpawnPos().above(), 0);
        level.getWorldBorder().setSize(level.getWorldBorder().getSize() - 1);

        player.setGameMode(GameType.ADVENTURE);
        player.hurt(level.damageSources().generic(), 1);
        player.teleportTo(player.getX() + 1, player.getY(), player.getZ());
        player.drop(
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK), true);
        player.openMenu(
                new net.minecraft.world.SimpleMenuProvider(
                        (id, inventory, viewer) ->
                                net.minecraft.world.inventory.ChestMenu.threeRows(id, inventory),
                        net.minecraft.network.chat.Component.literal("menu")));
        player.closeContainer();
        // A mod that changes an open crafting grid: PrepareItemCraftEvent (ADR-070 track X).
        player.openMenu(
                McMenus.workstation(
                        "minecraft:crafting",
                        net.minecraft.network.chat.Component.literal("crafting")));
        var grid = player.containerMenu.getSlot(1);
        grid.set(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.OAK_LOG));
        // Asked here, still inside the promotion when there is one.
        dev.brms.eris.mc1211.platform.MenuMixinSupport.settle();
        grid.set(net.minecraft.world.item.ItemStack.EMPTY);
        player.closeContainer();
        player.hurt(level.damageSources().genericKill(), 10_000);
        effects.put("the player died", player.isDeadOrDying());
        return cow;
    }

    /** A mod that drops, buckets, picks, shears, names and places itself (ADR-071 I4). */
    private static void itemUses(GameTestHelper helper, LivingEntity cow, ServerPlayer player) {
        ServerLevel level = helper.getLevel();
        cow.spawnAtLocation(new net.minecraft.world.item.ItemStack(Items.STICK));
        net.minecraft.world.entity.ai.behavior.BehaviorUtils.throwItem(
                cow,
                new net.minecraft.world.item.ItemStack(Items.STICK),
                helper.absoluteVec(new Vec3(5.5, 2, 3.5)));
        var spilled =
                new net.minecraft.world.entity.item.ItemEntity(
                        level,
                        cow.getX(),
                        cow.getY(),
                        cow.getZ(),
                        new net.minecraft.world.item.ItemStack(Items.BUNDLE));
        net.minecraft.world.item.ItemUtils.onContainerDestroyed(
                spilled, List.of(new net.minecraft.world.item.ItemStack(Items.STICK)));

        var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
        player.setItemInHand(hand, new net.minecraft.world.item.ItemStack(Items.WATER_BUCKET));
        var cod = helper.spawn(EntityType.COD, new BlockPos(5, 2, 3));
        player.interactOn(cod, hand);
        var tag = new net.minecraft.world.item.ItemStack(Items.NAME_TAG);
        tag.set(
                net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal("Rex"));
        player.setItemInHand(hand, tag);
        player.interactOn(cow, hand);

        BlockPos at = new BlockPos(6, 3, 6);
        var up =
                new net.minecraft.world.phys.BlockHitResult(
                        Vec3.atCenterOf(helper.absolutePos(at)),
                        Direction.UP,
                        helper.absolutePos(at),
                        false);
        helper.setBlock(at.below(), Blocks.GRASS_BLOCK);
        helper.setBlock(
                at,
                Blocks.SWEET_BERRY_BUSH
                        .defaultBlockState()
                        .setValue(net.minecraft.world.level.block.SweetBerryBushBlock.AGE, 3));
        helper.getBlockState(at).useWithoutItem(level, player, up);
        helper.setBlock(at, Blocks.PUMPKIN);
        var shears = new net.minecraft.world.item.ItemStack(Items.SHEARS);
        player.setItemInHand(hand, shears);
        helper.getBlockState(at).useItemOn(shears, level, player, hand, up);
        helper.setBlock(at, Blocks.AIR);
        // What was dropped here, or an earlier pass's stand, would leave no room for the stand.
        level.getEntities(
                        (Entity) null,
                        new net.minecraft.world.phys.AABB(helper.absolutePos(at)).inflate(1),
                        e -> !(e instanceof ServerPlayer))
                .forEach(Entity::discard);
        var stands = new net.minecraft.world.item.ItemStack(Items.ARMOR_STAND);
        player.setItemInHand(hand, stands);
        stands.useOn(
                new net.minecraft.world.item.context.UseOnContext(
                        player,
                        hand,
                        new net.minecraft.world.phys.BlockHitResult(
                                Vec3.atCenterOf(helper.absolutePos(at.below())),
                                Direction.UP,
                                helper.absolutePos(at.below()),
                                false)));
    }

    /** A mod that composts, brews, cooks and crafts itself. */
    private static void cooking(GameTestHelper helper, LivingEntity entity) {
        ServerLevel level = helper.getLevel();
        BlockPos at = new BlockPos(1, 3, 7);
        BlockPos pos = helper.absolutePos(at);
        helper.setBlock(at, Blocks.COMPOSTER);
        net.minecraft.world.level.block.ComposterBlock.insertItem(
                entity,
                helper.getBlockState(at),
                level,
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.PUMPKIN_PIE),
                pos);
        helper.setBlock(at, Blocks.BREWING_STAND);
        net.minecraft.world.level.block.entity.BrewingStandBlockEntity stand =
                helper.getBlockEntity(at);
        stand.setItem(
                0,
                net.minecraft.world.item.alchemy.PotionContents.createItemStack(
                        net.minecraft.world.item.Items.POTION,
                        net.minecraft.world.item.alchemy.Potions.WATER));
        stand.setItem(
                3,
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.NETHER_WART));
        stand.setItem(
                4,
                new net.minecraft.world.item.ItemStack(
                        net.minecraft.world.item.Items.BLAZE_POWDER));
        net.minecraft.world.level.block.entity.BrewingStandBlockEntity.serverTick(
                level, pos, level.getBlockState(pos), stand);
        helper.setBlock(at, Blocks.CAMPFIRE);
        net.minecraft.world.level.block.entity.CampfireBlockEntity campfire =
                helper.getBlockEntity(at);
        campfire.placeFood(
                null,
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BEEF),
                1);
        net.minecraft.world.level.block.entity.CampfireBlockEntity.cookTick(
                level, pos, level.getBlockState(pos), campfire);
        helper.setBlock(at, Blocks.CRAFTER);
        net.minecraft.world.level.block.entity.CrafterBlockEntity crafter =
                helper.getBlockEntity(at);
        for (int slot : new int[] {0, 3}) {
            crafter.setItem(
                    slot,
                    new net.minecraft.world.item.ItemStack(
                            net.minecraft.world.item.Items.OAK_PLANKS));
        }
        level.getBlockState(pos).tick(level, pos, level.random);
        helper.setBlock(at, Blocks.AIR);
    }

    /** A mod that runs machines itself: dispensers, a trial spawner and water on a flower. */
    private static void machines(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        dispense(
                helper,
                new BlockPos(0, 2, 7),
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE));
        dispense(helper, new BlockPos(2, 2, 7), net.minecraft.world.item.ItemStack.EMPTY);
        var stand = helper.spawn(EntityType.ARMOR_STAND, new BlockPos(5, 2, 7));
        dispense(
                helper,
                new BlockPos(4, 2, 7),
                new net.minecraft.world.item.ItemStack(
                        net.minecraft.world.item.Items.IRON_CHESTPLATE));
        stand.discard();
        brokenFurnace(helper);
        BlockPos spawner = new BlockPos(7, 2, 7);
        helper.setBlock(spawner, Blocks.TRIAL_SPAWNER);
        net.minecraft.world.level.block.entity.TrialSpawnerBlockEntity trial =
                helper.getBlockEntity(spawner);
        trial.getTrialSpawner()
                .ejectReward(
                        level,
                        helper.absolutePos(spawner),
                        net.minecraft.resources.ResourceKey.create(
                                net.minecraft.core.registries.Registries.LOOT_TABLE,
                                net.minecraft.resources.ResourceLocation.withDefaultNamespace(
                                        "spawners/trial_chamber/key")));
        helper.setBlock(new BlockPos(6, 1, 3), Blocks.DIRT);
        helper.setBlock(new BlockPos(6, 2, 3), Blocks.DANDELION);
        helper.setBlock(new BlockPos(5, 2, 3), Blocks.WATER);
        BlockPos water = helper.absolutePos(new BlockPos(5, 2, 3));
        level.getFluidState(water).tick(level, water);
    }

    /** A mod that removes a furnace with stored recipes: its experience drops. */
    private static void brokenFurnace(GameTestHelper helper) {
        BlockPos at = new BlockPos(6, 2, 7);
        helper.setBlock(at, Blocks.FURNACE);
        net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity furnace =
                helper.getBlockEntity(at);
        furnace.setRecipeUsed(
                helper.getLevel()
                        .getRecipeManager()
                        .byKey(
                                net.minecraft.resources.ResourceLocation.withDefaultNamespace(
                                        "gold_ingot_from_smelting_raw_gold"))
                        .orElseThrow());
        helper.setBlock(at, Blocks.AIR);
    }

    private static void dispense(
            GameTestHelper helper, BlockPos at, net.minecraft.world.item.ItemStack stack) {
        helper.setBlock(
                at,
                Blocks.DISPENSER
                        .defaultBlockState()
                        .setValue(
                                net.minecraft.world.level.block.DispenserBlock.FACING,
                                Direction.EAST));
        net.minecraft.world.level.block.entity.DispenserBlockEntity entity =
                helper.getBlockEntity(at);
        entity.setItem(0, stack);
        BlockPos pos = helper.absolutePos(at);
        helper.getLevel().getBlockState(pos).tick(helper.getLevel(), pos, helper.getLevel().random);
    }

    private static net.minecraft.world.level.block.state.BlockState at(
            GameTestHelper helper, int x, int y, int z) {
        return helper.getBlockState(new BlockPos(x, y, z));
    }

    private static void floor(GameTestHelper helper) {
        for (int x = 0; x < 8; x++) {
            for (int z = 0; z < 8; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            }
        }
    }

    /** Removes what the actions left in the test's area. */
    private static void clear(GameTestHelper helper) {
        for (int x = 0; x < 8; x++) {
            for (int y = 1; y < 10; y++) {
                for (int z = 0; z < 8; z++) {
                    helper.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                }
            }
        }
        AABB area =
                new AABB(
                        helper.absoluteVec(new Vec3(-4, 0, -4)),
                        helper.absoluteVec(new Vec3(12, 12, 12)));
        helper.getLevel()
                .getEntities((Entity) null, area, entity -> !(entity instanceof ServerPlayer))
                .forEach(Entity::discard);
    }

    /** Subscribes {@code handler} to every hook reachable from {@code owner}, by its path. */
    private static void subscribeAll(
            Object owner,
            Class<?> type,
            String path,
            java.util.function.Function<String, java.util.function.Consumer<Object>> handler,
            List<Subscription> subscriptions) {
        for (var method : type.getMethods()) {
            Class<?> result = method.getReturnType();
            boolean group =
                    result.isInterface()
                            && (result.getSimpleName().endsWith("Hooks")
                                    || type == GameBridge.class
                                            && result.getSimpleName().endsWith("Bridge"));
            if (method.getParameterCount() != 0
                    || java.lang.reflect.Modifier.isStatic(method.getModifiers())
                    || result != HookPoint.class && !group) {
                continue;
            }
            Object value;
            try {
                value = method.invoke(owner);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(method.toString(), e);
            }
            String name = path.isEmpty() ? method.getName() : path + "." + method.getName();
            if (result == HookPoint.class) {
                @SuppressWarnings("unchecked")
                HookPoint<Object> point = (HookPoint<Object>) value;
                subscriptions.add(point.subscribe(handler.apply(name)));
            } else {
                subscribeAll(value, result, name, handler, subscriptions);
            }
        }
    }

    static ChunkPos farChunk() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        return new ChunkPos(random.nextInt(2_000, 500_000), random.nextInt(2_000, 500_000));
    }

    /** Runs {@code mod} as a mod's listener of the promotion of a new chunk, under a watchdog. */
    static void duringPromotion(GameTestHelper helper, Runnable mod) {
        ServerLevel level = helper.getLevel();
        ChunkPos promoted = farChunk();
        boolean[] ran = new boolean[1];
        java.util.function.Consumer<ChunkEvent.Load> listener =
                event -> {
                    if (event.getLevel() == level && event.getChunk().getPos().equals(promoted)) {
                        ran[0] = true;
                        mod.run();
                    }
                };
        NeoForge.EVENT_BUS.addListener(ChunkEvent.Load.class, listener);
        Thread watchdog = watchdog();
        try {
            level.getChunk(promoted.x, promoted.z);
        } finally {
            watchdog.interrupt();
            NeoForge.EVENT_BUS.unregister(listener);
        }
        require(helper, ran[0], "the chunk was not promoted");
    }

    /** Halts the run, with the stack of the server thread, unless interrupted within 30 s. */
    static Thread watchdog() {
        Thread server = Thread.currentThread();
        Thread watchdog =
                new Thread(() -> {
                    try {
                        Thread.sleep(30_000);
                    } catch (InterruptedException done) {
                        return;
                    }
                    var log = System.getLogger("eris-test");
                    log.log(System.Logger.Level.ERROR, "The server hangs in a promotion");
                    for (StackTraceElement frame : server.getStackTrace()) {
                        log.log(System.Logger.Level.ERROR, "  at {0}", frame);
                    }
                    Runtime.getRuntime().halt(77);
                });
        watchdog.setDaemon(true);
        watchdog.start();
        return watchdog;
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}

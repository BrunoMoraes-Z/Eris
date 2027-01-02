// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BodyArrows;
import dev.brms.eris.bridge.CrossbowLoad;
import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.ProjectileLaunch;
import dev.brms.eris.bridge.ReadyArrow;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.living.LivingGetProjectileEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The hooks of ADR-071 track I3: launches from items, the arrow a weapon takes, loading a crossbow
 * and the arrows in a body. Above all, what each answer costs in ammunition. Hooks are global, so
 * every listener looks only at the player or entity of its own test.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings({"try", "removal"}) // a subscription is held open; the mock connection
public final class ShotGameTests {

    private static final String BATCH = "eris_shots";

    private static final BlockPos FLOOR = new BlockPos(2, 1, 2);

    private ShotGameTests() {}

    private enum Answer {
        ACCEPT,
        CANCEL,
        KEEP
    }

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

    /** A real survival player with a connection, looking straight up. */
    private static ServerPlayer player(GameTestHelper helper) {
        var level = helper.getLevel();
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-s-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        net.neoforged.neoforge.network.registration.NetworkRegistry.configureMockConnection(
                connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(FLOOR.above(2)));
        player.moveTo(at.x, at.y, at.z, 0.0F, -90.0F);
        player.getInventory().clearContent();
        return player;
    }

    private static void leave(ServerPlayer player) {
        if (!player.hasDisconnected()) {
            player.getServer().getPlayerList().remove(player);
        }
    }

    private static EmbeddedChannel channel(ServerPlayer player) {
        return (EmbeddedChannel) player.connection.getConnection().channel();
    }

    private static boolean resynced(ServerPlayer player) {
        return channel(player).outboundMessages().stream()
                .anyMatch(ClientboundContainerSetContentPacket.class::isInstance);
    }

    private static List<Projectile> projectiles(GameTestHelper helper) {
        Vec3 at = Vec3.atCenterOf(helper.absolutePos(FLOOR));
        return helper.getLevel()
                .getEntitiesOfClass(
                        Projectile.class, new AABB(at, at).inflate(3, 8, 3), e -> !e.isRemoved());
    }

    private static void clear(GameTestHelper helper) {
        projectiles(helper).forEach(Entity::discard);
    }

    private static Subscription onLaunch(
            GameTestHelper helper, ServerPlayer player, Consumer<ProjectileLaunch> handler) {
        return bridge(helper)
                .hooks()
                .items()
                .launch()
                .subscribe(launch -> {
                    if (launch.player().uuid().equals(player.getUUID())) {
                        handler.accept(launch);
                    }
                });
    }

    private static Consumer<ProjectileLaunch> answering(
            Answer answer, List<ProjectileLaunch> seen) {
        return launch -> {
            seen.add(launch);
            launch.cancelled(answer == Answer.CANCEL);
            launch.consume(answer != Answer.KEEP);
        };
    }

    private static Subscription refuseSpawns(GameTestHelper helper) {
        Vec3 at = Vec3.atCenterOf(helper.absolutePos(FLOOR));
        Consumer<EntitySpawn> listener =
                spawn -> {
                    var where = spawn.entity().location();
                    if (Math.abs(where.x() - at.x) < 4 && Math.abs(where.z() - at.z) < 4) {
                        spawn.cancelled(true);
                    }
                };
        return bridge(helper).entityHooks().spawn().subscribe(listener, () -> true);
    }

    private static ItemStack enchanted(
            GameTestHelper helper, ItemStack stack, ResourceKey<Enchantment> enchantment) {
        stack.enchant(
                helper.getLevel()
                        .registryAccess()
                        .lookupOrThrow(Registries.ENCHANTMENT)
                        .getOrThrow(enchantment),
                1);
        return stack;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void shotMixinsAreApplied(GameTestHelper helper) {
        for (String mixin :
                new String[] {
                    "PlayerReadyArrowMixin",
                    "CrossbowLoadMixin",
                    "CrossbowDrawMixin",
                    "ArrowCountMixin",
                    "TridentKeptPickupMixin",
                    "ThrownItemRefusalMixin",
                    "FireworkItemRefusalMixin",
                    "FireworkPlaceRefusalMixin",
                    "TridentItemRefusalMixin"
                }) {
            require(helper, MixinAudit.isApplied(mixin), mixin);
        }
        helper.succeed();
    }

    /** One use of a fresh stack of three, under one answer. */
    private static void launchOnce(
            GameTestHelper helper,
            ServerPlayer player,
            Item item,
            String how,
            Answer answer,
            boolean creative,
            Consumer<ItemStack> use) {
        String name = item + " " + how + " " + answer + (creative ? " creative" : "");
        clear(helper);
        player.setGameMode(creative ? GameType.CREATIVE : GameType.SURVIVAL);
        player.getCooldowns().removeCooldown(item);
        ItemStack stack = new ItemStack(item, 3);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        channel(player).outboundMessages().clear();
        List<ProjectileLaunch> seen = new ArrayList<>();
        try (Subscription plugin = onLaunch(helper, player, answering(answer, seen))) {
            use.accept(stack);
        }
        require(helper, seen.size() == 1, name + ": events " + seen.size());
        require(helper, seen.get(0).elytraBoost() == how.equals("boost"), name + ": boost flag");
        int left = answer == Answer.ACCEPT && !creative ? 2 : 3;
        int count = player.getMainHandItem().getCount();
        require(helper, count == left, name + ": left " + count);
        int flying = projectiles(helper).size();
        require(helper, flying == (answer == Answer.CANCEL ? 0 : 1), name + ": flying " + flying);
        if (answer != Answer.ACCEPT && !creative) {
            require(helper, resynced(player), name + ": the client was not corrected");
        }
        if (answer == Answer.CANCEL) {
            require(
                    helper,
                    !player.getCooldowns().isOnCooldown(item),
                    name + ": a cooldown was left");
        }
        clear(helper);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void everyThrowCostsWhatTheAnswerSays(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        try {
            for (Item item :
                    new Item[] {
                        Items.SNOWBALL,
                        Items.EGG,
                        Items.ENDER_PEARL,
                        Items.EXPERIENCE_BOTTLE,
                        Items.SPLASH_POTION,
                        Items.LINGERING_POTION,
                        Items.WIND_CHARGE
                    }) {
                Consumer<ItemStack> use =
                        stack -> stack.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
                for (Answer answer : Answer.values()) {
                    launchOnce(helper, player, item, "throw", answer, false, use);
                }
                launchOnce(helper, player, item, "throw", Answer.ACCEPT, true, use);
                refusedSpawnAfterAnAcceptedLaunch(helper, player, item, use);
            }
        } finally {
            leave(player);
        }
        helper.succeed();
    }

    /** {@code ProjectileLaunchEvent} comes second: one refusal, nothing given back twice. */
    private static void refusedSpawnAfterAnAcceptedLaunch(
            GameTestHelper helper, ServerPlayer player, Item item, Consumer<ItemStack> use) {
        clear(helper);
        player.setGameMode(GameType.SURVIVAL);
        player.getCooldowns().removeCooldown(item);
        for (Answer answer : new Answer[] {Answer.ACCEPT, Answer.KEEP}) {
            ItemStack stack = new ItemStack(item, 3);
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            List<ProjectileLaunch> seen = new ArrayList<>();
            try (Subscription plugin = onLaunch(helper, player, answering(answer, seen));
                    Subscription spawns = refuseSpawns(helper)) {
                use.accept(stack);
            }
            require(helper, seen.size() == 1, item + " spawn refused: events " + seen.size());
            require(
                    helper,
                    player.getInventory().countItem(item) == 3,
                    item + " spawn refused: " + player.getInventory().countItem(item));
            require(helper, projectiles(helper).isEmpty(), item + " spawn refused: it flies");
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void bothRocketsCostWhatTheAnswerSays(GameTestHelper helper) {
        helper.setBlock(FLOOR, Blocks.STONE);
        ServerPlayer player = player(helper);
        try {
            Consumer<ItemStack> place =
                    stack -> {
                        BlockPos floor = helper.absolutePos(FLOOR);
                        var ray =
                                new BlockHitResult(
                                        Vec3.atCenterOf(floor).add(0, 0.5, 0),
                                        Direction.UP,
                                        floor,
                                        false);
                        stack.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, ray));
                    };
            Consumer<ItemStack> boost =
                    stack -> {
                        player.startFallFlying();
                        stack.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
                        player.stopFallFlying();
                    };
            for (Answer answer : Answer.values()) {
                launchOnce(helper, player, Items.FIREWORK_ROCKET, "placed", answer, false, place);
                launchOnce(helper, player, Items.FIREWORK_ROCKET, "boost", answer, false, boost);
            }
            launchOnce(helper, player, Items.FIREWORK_ROCKET, "boost", Answer.ACCEPT, true, boost);
        } finally {
            leave(player);
        }
        helper.setBlock(FLOOR, Blocks.AIR);
        helper.succeed();
    }

    private static ItemStack throwTrident(
            GameTestHelper helper, ServerPlayer player, ItemStack trident) {
        player.setItemInHand(InteractionHand.MAIN_HAND, trident);
        trident.releaseUsing(helper.getLevel(), player, trident.getUseDuration(player) - 20);
        return trident;
    }

    private static int tridents(ServerPlayer player) {
        return player.getInventory().countItem(Items.TRIDENT);
    }

    /** With only a launch listener: nothing else arms the record of the durability. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aTridentCostsWhatTheAnswerSays(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        try {
            for (Answer answer : Answer.values()) {
                clear(helper);
                player.getInventory().clearContent();
                channel(player).outboundMessages().clear();
                List<ProjectileLaunch> seen = new ArrayList<>();
                try (Subscription plugin = onLaunch(helper, player, answering(answer, seen))) {
                    throwTrident(helper, player, new ItemStack(Items.TRIDENT));
                }
                require(helper, seen.size() == 1, answer + ": events " + seen.size());
                int held = answer == Answer.ACCEPT ? 0 : 1;
                require(helper, tridents(player) == held, answer + ": " + tridents(player));
                if (answer != Answer.ACCEPT) {
                    require(
                            helper,
                            player.getMainHandItem().getDamageValue() == 0,
                            answer + ": durability taken");
                    require(helper, resynced(player), answer + ": the client was not corrected");
                }
                require(
                        helper,
                        projectiles(helper).size() == (answer == Answer.CANCEL ? 0 : 1),
                        answer + ": flying");
                if (answer == Answer.KEEP) {
                    var thrown = (ThrownTrident) projectiles(helper).get(0);
                    require(
                            helper,
                            thrown.pickup == AbstractArrow.Pickup.CREATIVE_ONLY,
                            "a kept trident can be picked up");
                }
            }
        } finally {
            clear(helper);
            leave(player);
        }
        helper.succeed();
    }

    /** Loyalty gives the trident back without looking at the pickup rule. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aKeptLoyalTridentDoesNotComeBackAsASecond(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        try {
            for (Answer answer : new Answer[] {Answer.ACCEPT, Answer.KEEP}) {
                clear(helper);
                player.getInventory().clearContent();
                try (Subscription plugin =
                        onLaunch(helper, player, answering(answer, new ArrayList<>()))) {
                    throwTrident(
                            helper,
                            player,
                            enchanted(helper, new ItemStack(Items.TRIDENT), Enchantments.LOYALTY));
                }
                var thrown = (ThrownTrident) projectiles(helper).get(0);
                thrown.setNoPhysics(true);
                thrown.shakeTime = 0;
                thrown.playerTouch(player);
                require(helper, thrown.isRemoved(), answer + ": the trident did not return");
                require(helper, tridents(player) == 1, answer + ": " + tridents(player));
            }
        } finally {
            clear(helper);
            leave(player);
        }
        helper.succeed();
    }

    /** What a handler takes away refuses the launch: nothing is lost and nothing is doubled. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerThatTakesSomethingAwayRefusesTheThrow(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        try {
            ItemStack stack = new ItemStack(Items.SNOWBALL, 3);
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            try (Subscription plugin =
                    onLaunch(helper, player, launch -> launch.projectile().remove())) {
                stack.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
            }
            require(helper, stack.getCount() == 3, "projectile removed: " + stack.getCount());

            // The stack leaves the hand: consuming the moved object would lose or double it.
            try (Subscription plugin =
                    onLaunch(
                            helper,
                            player,
                            launch -> {
                                player.getInventory().setItem(9, stack);
                                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                            })) {
                stack.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
            }
            require(
                    helper,
                    player.getInventory().countItem(Items.SNOWBALL) == 3,
                    "moved: " + player.getInventory().countItem(Items.SNOWBALL));
            require(helper, projectiles(helper).isEmpty(), "moved: it flies");

            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            try (Subscription plugin =
                    onLaunch(
                            helper,
                            player,
                            launch -> player.connection.disconnect(Component.literal("out")))) {
                stack.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
            }
            require(helper, player.hasDisconnected(), "not kicked");
            require(helper, stack.getCount() == 3, "kicked: " + stack.getCount());
            require(helper, projectiles(helper).isEmpty(), "kicked: it flies");
        } finally {
            clear(helper);
            leave(player);
        }
        helper.succeed();
    }

    /** How many of {@code item} the player's saved file holds. */
    private static int saved(GameTestHelper helper, ServerPlayer player, Item item) {
        var file =
                helper.getLevel()
                        .getServer()
                        .getWorldPath(LevelResource.PLAYER_DATA_DIR)
                        .resolve(player.getStringUUID() + ".dat");
        try {
            var list =
                    NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap())
                            .getList("Inventory", Tag.TAG_COMPOUND);
            String id = BuiltInRegistries.ITEM.getKey(item).toString();
            int total = 0;
            for (int i = 0; i < list.size(); i++) {
                if (list.getCompound(i).getString("id").equals(id)) {
                    total += list.getCompound(i).getInt("count");
                }
            }
            return total;
        } catch (java.io.IOException e) {
            helper.fail("no saved file of the kicked player: " + e);
            return -1;
        }
    }

    /** As a plugin kicks: the player is saved and removed inside the call. */
    private static void kick(GameTestHelper helper, ServerPlayer player) {
        bridge(helper).wrap(player).kick("out");
    }

    /**
     * A handler that kicks: what was saved is everything, and nothing of it is also in the world.
     * The answer consumes the click, so that the game does not go on with it.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aKickDuringALaunchSavesTheItemAndSpawnsNothing(GameTestHelper helper) {
        helper.setBlock(FLOOR, Blocks.STONE);
        for (String how : new String[] {"throw", "placed", "boost", "trident"}) {
            clear(helper);
            ServerPlayer player = player(helper);
            Item item =
                    how.equals("throw")
                            ? Items.SNOWBALL
                            : how.equals("trident") ? Items.TRIDENT : Items.FIREWORK_ROCKET;
            ItemStack stack = new ItemStack(item, how.equals("trident") ? 1 : 3);
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            int had = stack.getCount();
            try (Subscription plugin = onLaunch(helper, player, launch -> kick(helper, player))) {
                switch (how) {
                    case "throw" -> {
                        var answer =
                                stack.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
                        require(
                                helper,
                                answer.getResult().consumesAction(),
                                how + ": " + answer.getResult());
                    }
                    case "placed" -> {
                        BlockPos floor = helper.absolutePos(FLOOR);
                        var ray =
                                new BlockHitResult(
                                        Vec3.atCenterOf(floor).add(0, 0.5, 0),
                                        Direction.UP,
                                        floor,
                                        false);
                        var answer =
                                stack.useOn(
                                        new UseOnContext(player, InteractionHand.MAIN_HAND, ray));
                        require(helper, answer.consumesAction(), how + ": " + answer);
                    }
                    case "boost" -> {
                        player.startFallFlying();
                        var answer =
                                stack.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
                        require(
                                helper,
                                answer.getResult().consumesAction(),
                                how + ": " + answer.getResult());
                    }
                    default ->
                            stack.releaseUsing(
                                    helper.getLevel(), player, stack.getUseDuration(player) - 20);
                }
            }
            require(helper, player.hasDisconnected(), how + ": not kicked");
            require(
                    helper,
                    saved(helper, player, item) == had,
                    how + ": saved " + saved(helper, player, item));
            require(helper, stack.getCount() == had, how + ": left " + stack.getCount());
            require(helper, projectiles(helper).isEmpty(), how + ": it flies too");
            require(helper, stack.getDamageValue() == 0, how + ": durability taken");
        }
        helper.setBlock(FLOOR, Blocks.AIR);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKickWhileTheArrowIsChosenShootsNothing(GameTestHelper helper) {
        for (GameType mode : new GameType[] {GameType.SURVIVAL, GameType.CREATIVE}) {
            clear(helper);
            ServerPlayer player = player(helper);
            player.setGameMode(mode);
            quiver(player, new ItemStack(Items.BOW));
            List<ReadyArrow> seen = new ArrayList<>();
            try (Subscription plugin =
                    onArrow(
                            helper,
                            player,
                            ready -> {
                                seen.add(ready);
                                kick(helper, player);
                            })) {
                shootBow(helper, player);
            }
            require(helper, player.hasDisconnected(), mode + ": not kicked");
            require(helper, seen.size() == 1, mode + ": asked " + seen.size() + " times");
            require(helper, saved(helper, player, Items.ARROW) == 3, mode + ": arrows saved");
            require(
                    helper,
                    saved(helper, player, Items.SPECTRAL_ARROW) == 3,
                    mode + ": spectral saved");
            require(helper, count(player, Items.ARROW) == 3, mode + ": arrows left");
            require(helper, projectiles(helper).isEmpty(), mode + ": an arrow flies");
        }
        helper.succeed();
    }

    /**
     * The right click of a bow or an unloaded crossbow looks for an arrow too. Through the game
     * mode, as the packet does.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aKickWhileTheClickLooksForAnArrowKeepsEverything(GameTestHelper helper) {
        for (Item weapon : new Item[] {Items.BOW, Items.CROSSBOW}) {
            ServerPlayer player = player(helper);
            ItemStack held = new ItemStack(weapon);
            quiver(player, held);
            List<ReadyArrow> seen = new ArrayList<>();
            try (Subscription plugin =
                    onArrow(
                            helper,
                            player,
                            ready -> {
                                seen.add(ready);
                                kick(helper, player);
                            })) {
                player.gameMode.useItem(player, helper.getLevel(), held, InteractionHand.MAIN_HAND);
            }
            require(helper, player.hasDisconnected() && seen.size() == 1, weapon + ": asked");
            require(helper, !player.isUsingItem(), weapon + ": the draw started");
            require(helper, saved(helper, player, Items.ARROW) == 3, weapon + ": arrows saved");
            require(
                    helper,
                    saved(helper, player, Items.SPECTRAL_ARROW) == 3,
                    weapon + ": spectral saved");
            require(helper, saved(helper, player, weapon) == 1, weapon + ": weapon saved");
            require(helper, projectiles(helper).isEmpty(), weapon + ": an arrow flies");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKickDuringACrossbowLoadKeepsTheArrows(GameTestHelper helper) {
        // From either question the load asks.
        for (boolean choosing : new boolean[] {false, true}) {
            ServerPlayer player = player(helper);
            ItemStack crossbow = new ItemStack(Items.CROSSBOW);
            quiver(player, crossbow);
            try (Subscription load =
                            onLoad(
                                    helper,
                                    player,
                                    asked -> {
                                        if (!choosing) {
                                            kick(helper, player);
                                        }
                                    });
                    Subscription arrow =
                            onArrow(
                                    helper,
                                    player,
                                    asked -> {
                                        if (choosing) {
                                            kick(helper, player);
                                        }
                                    })) {
                crossbow.releaseUsing(helper.getLevel(), player, 0);
            }
            String name = choosing ? "arrow choice" : "load";
            require(helper, player.hasDisconnected(), name + ": not kicked");
            require(helper, saved(helper, player, Items.ARROW) == 3, name + ": arrows saved");
            require(helper, count(player, Items.ARROW) == 3, name + ": arrows left");
            require(helper, loaded(crossbow).isEmpty(), name + ": loaded");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aMachinePlayerIsNotAskedAboutALaunch(GameTestHelper helper) {
        var machine = FakePlayerFactory.getMinecraft(helper.getLevel());
        Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(FLOOR.above(2)));
        machine.moveTo(at.x, at.y, at.z, 0.0F, -90.0F);
        ItemStack stack = new ItemStack(Items.SNOWBALL, 3);
        machine.setItemInHand(InteractionHand.MAIN_HAND, stack);
        List<ProjectileLaunch> seen = new ArrayList<>();
        try (Subscription plugin =
                bridge(helper)
                        .hooks()
                        .items()
                        .launch()
                        .subscribe(launch -> {
                            if (launch.player().uuid().equals(machine.getUUID())) {
                                seen.add(launch);
                            }
                        })) {
            stack.use(helper.getLevel(), machine, InteractionHand.MAIN_HAND);
        } finally {
            machine.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            clear(helper);
        }
        require(helper, seen.isEmpty(), "a machine was asked");
        helper.succeed();
    }

    private static Subscription onArrow(
            GameTestHelper helper, ServerPlayer player, Consumer<ReadyArrow> handler) {
        return bridge(helper)
                .hooks()
                .items()
                .readyArrow()
                .subscribe(ready -> {
                    if (ready.player().uuid().equals(player.getUUID())) {
                        handler.accept(ready);
                    }
                });
    }

    private static int count(Player player, Item item) {
        return player.getInventory().countItem(item);
    }

    private static void quiver(ServerPlayer player, ItemStack weapon) {
        player.getInventory().clearContent();
        player.setItemInHand(InteractionHand.MAIN_HAND, weapon);
        player.getInventory().setItem(5, new ItemStack(Items.ARROW, 3));
        player.getInventory().setItem(6, new ItemStack(Items.SPECTRAL_ARROW, 3));
    }

    private static void shootBow(GameTestHelper helper, ServerPlayer player) {
        ItemStack bow = player.getMainHandItem();
        bow.releaseUsing(helper.getLevel(), player, bow.getUseDuration(player) - 30);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedArrowIsPassedOver(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        try {
            quiver(player, new ItemStack(Items.BOW));
            try (Subscription plugin =
                    onArrow(
                            helper,
                            player,
                            ready ->
                                    ready.cancelled(
                                            ready.arrow().typeKey().equals("minecraft:arrow")))) {
                shootBow(helper, player);
            }
            require(helper, count(player, Items.ARROW) == 3, "the refused arrow was used");
            require(helper, count(player, Items.SPECTRAL_ARROW) == 2, "no other arrow was used");
            clear(helper);

            quiver(player, new ItemStack(Items.BOW));
            try (Subscription plugin = onArrow(helper, player, ready -> ready.cancelled(true))) {
                shootBow(helper, player);
            }
            require(
                    helper,
                    count(player, Items.ARROW) + count(player, Items.SPECTRAL_ARROW) == 6,
                    "an arrow was used after every one was refused");
            require(helper, projectiles(helper).isEmpty(), "shot without an arrow");

            // A lookup only looks, however often; a handler may look too.
            quiver(player, new ItemStack(Items.BOW));
            List<String> asked = new ArrayList<>();
            try (Subscription plugin =
                    onArrow(
                            helper,
                            player,
                            ready -> {
                                asked.add(ready.arrow().typeKey());
                                player.getProjectile(player.getMainHandItem());
                            })) {
                for (int i = 0; i < 5; i++) {
                    player.getProjectile(player.getMainHandItem());
                }
            }
            require(helper, asked.size() == 5, "asked " + asked.size() + " times for 5 looks");
            require(helper, count(player, Items.ARROW) == 3, "a look used an arrow");

            // Taken away by the handler: nothing left to shoot.
            try (Subscription plugin =
                    onArrow(
                            helper,
                            player,
                            ready -> player.getInventory().setItem(5, ItemStack.EMPTY))) {
                ItemStack found = player.getProjectile(player.getMainHandItem());
                require(helper, found.is(Items.SPECTRAL_ARROW), "answered " + found);
            }

            // The creative fallback comes out of nothing; nobody is asked about it.
            player.getInventory().clearContent();
            player.setGameMode(GameType.CREATIVE);
            ItemStack bow = new ItemStack(Items.BOW);
            player.setItemInHand(InteractionHand.MAIN_HAND, bow);
            List<ReadyArrow> seen = new ArrayList<>();
            try (Subscription plugin = onArrow(helper, player, seen::add)) {
                require(helper, player.getProjectile(bow).is(Items.ARROW), "no creative arrow");
            }
            require(helper, seen.isEmpty(), "asked about the creative arrow");
        } finally {
            clear(helper);
            leave(player);
        }
        helper.succeed();
    }

    /** A mod's quiver answers after the inventory; its answer can be refused too. */
    @GameTest(template = "empty", batch = BATCH)
    public static void anArrowAModPutsInItsPlaceIsAskedAbout(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        ItemStack quivered = new ItemStack(Items.TIPPED_ARROW, 4);
        Consumer<LivingGetProjectileEvent> mod =
                event -> {
                    if (event.getEntity() == player) {
                        event.setProjectileItemStack(quivered);
                    }
                };
        NeoForge.EVENT_BUS.addListener(LivingGetProjectileEvent.class, mod);
        try {
            quiver(player, new ItemStack(Items.BOW));
            try (Subscription plugin =
                    onArrow(
                            helper,
                            player,
                            ready ->
                                    ready.cancelled(
                                            ready.arrow()
                                                    .typeKey()
                                                    .equals("minecraft:tipped_arrow")))) {
                ItemStack found = player.getProjectile(player.getMainHandItem());
                require(helper, found.isEmpty(), "answered " + found);
            }
            require(helper, quivered.getCount() == 4, "the quiver lost arrows");
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
            leave(player);
        }
        helper.succeed();
    }

    private static Subscription onLoad(
            GameTestHelper helper, Entity shooter, Consumer<CrossbowLoad> handler) {
        return bridge(helper)
                .hooks()
                .items()
                .loadCrossbow()
                .subscribe(load -> {
                    if (load.entity().uuid().equals(shooter.getUUID())) {
                        handler.accept(load);
                    }
                });
    }

    private static List<ItemStack> loaded(ItemStack crossbow) {
        return crossbow.getOrDefault(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY)
                .getItems();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void loadingACrossbowCostsWhatTheAnswerSays(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        try {
            for (boolean multishot : new boolean[] {false, true}) {
                for (Answer answer : Answer.values()) {
                    String name = answer + (multishot ? " multishot" : "");
                    ItemStack crossbow = new ItemStack(Items.CROSSBOW);
                    if (multishot) {
                        enchanted(helper, crossbow, Enchantments.MULTISHOT);
                    }
                    quiver(player, crossbow);
                    channel(player).outboundMessages().clear();
                    List<CrossbowLoad> seen = new ArrayList<>();
                    try (Subscription plugin =
                            onLoad(
                                    helper,
                                    player,
                                    load -> {
                                        seen.add(load);
                                        load.cancelled(answer == Answer.CANCEL);
                                        load.consume(answer != Answer.KEEP);
                                    })) {
                        crossbow.releaseUsing(helper.getLevel(), player, 0);
                    }
                    require(helper, seen.size() == 1, name + ": events " + seen.size());
                    require(helper, !seen.get(0).offHand(), name + ": off hand");
                    int left = answer == Answer.ACCEPT ? 2 : 3;
                    require(
                            helper,
                            count(player, Items.ARROW) == left,
                            name + ": arrows " + count(player, Items.ARROW));
                    int charged = answer == Answer.CANCEL ? 0 : multishot ? 3 : 1;
                    require(
                            helper,
                            loaded(crossbow).size() == charged,
                            name + ": loaded " + loaded(crossbow).size());
                    if (answer != Answer.ACCEPT) {
                        require(helper, resynced(player), name + ": the client was not corrected");
                    }
                    if (answer == Answer.KEEP) {
                        crossbow.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
                        require(helper, !projectiles(helper).isEmpty(), name + ": no shot");
                        require(
                                helper,
                                projectiles(helper).stream()
                                        .allMatch(arrow ->
                                                ((AbstractArrow) arrow).pickup
                                                        == AbstractArrow.Pickup.CREATIVE_ONLY),
                                name + ": a free arrow can be picked up");
                    }
                    clear(helper);
                }
            }

            // From the off hand.
            quiver(player, ItemStack.EMPTY);
            ItemStack off = new ItemStack(Items.CROSSBOW);
            player.setItemInHand(InteractionHand.OFF_HAND, off);
            player.startUsingItem(InteractionHand.OFF_HAND);
            List<CrossbowLoad> seen = new ArrayList<>();
            try (Subscription plugin = onLoad(helper, player, seen::add)) {
                off.releaseUsing(helper.getLevel(), player, 0);
            }
            player.stopUsingItem();
            require(helper, seen.size() == 1 && seen.get(0).offHand(), "off hand not reported");
            require(helper, loaded(off).size() == 1, "off hand not loaded");

            // The handler takes the crossbow away: the arrows stay.
            ItemStack gone = new ItemStack(Items.CROSSBOW);
            quiver(player, gone);
            try (Subscription plugin =
                    onLoad(
                            helper,
                            player,
                            load ->
                                    player.setItemInHand(
                                            InteractionHand.MAIN_HAND, ItemStack.EMPTY))) {
                gone.releaseUsing(helper.getLevel(), player, 0);
            }
            require(helper, count(player, Items.ARROW) == 3, "taken away: arrows used");
        } finally {
            clear(helper);
            leave(player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aMobLoadingACrossbowIsAsked(GameTestHelper helper) {
        LivingEntity pillager = helper.spawnWithNoFreeWill(EntityType.PILLAGER, FLOOR.above(2));
        for (boolean cancel : new boolean[] {true, false}) {
            ItemStack crossbow = new ItemStack(Items.CROSSBOW);
            pillager.setItemInHand(InteractionHand.MAIN_HAND, crossbow);
            List<CrossbowLoad> seen = new ArrayList<>();
            try (Subscription plugin =
                    onLoad(
                            helper,
                            pillager,
                            load -> {
                                seen.add(load);
                                load.cancelled(cancel);
                            })) {
                crossbow.releaseUsing(helper.getLevel(), pillager, 0);
            }
            require(helper, seen.size() == 1, "events " + seen.size());
            require(helper, loaded(crossbow).isEmpty() == cancel, "cancel " + cancel);
        }
        pillager.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void arrowsInABodyCanBeEditedAndRefused(GameTestHelper helper) {
        LivingEntity pig = helper.spawnWithNoFreeWill(EntityType.PIG, FLOOR.above(2));
        List<int[]> seen = new ArrayList<>();
        try (Subscription plugin =
                bridge(helper)
                        .entityHooks()
                        .combat()
                        .bodyArrows()
                        .subscribe(change -> {
                            if (!change.entity().uuid().equals(pig.getUUID())) {
                                return;
                            }
                            seen.add(new int[] {change.oldCount(), change.newCount()});
                            if (change.newCount() == 5) {
                                change.cancelled(true);
                            } else if (change.newCount() == 3) {
                                change.newCount(1);
                            }
                        })) {
            pig.setArrowCount(3);
            require(helper, pig.getArrowCount() == 1, "edit: " + pig.getArrowCount());
            pig.setArrowCount(5);
            require(helper, pig.getArrowCount() == 1, "cancel: " + pig.getArrowCount());
        }
        require(helper, seen.size() == 2, "events " + seen.size());
        require(helper, seen.get(1)[0] == 1 && seen.get(1)[1] == 5, "counts of the second");
        pig.discard();
        helper.succeed();
    }

    /** Paper keeps the player and resets it, so the arrows that go with a death are reported. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aRespawnReportsTheArrowsThatGo(GameTestHelper helper) {
        for (boolean cancel : new boolean[] {false, true}) {
            ServerPlayer player = player(helper);
            ServerPlayer next = player;
            List<BodyArrows> seen = new ArrayList<>();
            player.setArrowCount(2);
            try (Subscription plugin =
                    bridge(helper)
                            .entityHooks()
                            .combat()
                            .bodyArrows()
                            .subscribe(change -> {
                                if (change.entity().uuid().equals(player.getUUID())) {
                                    seen.add(change);
                                    change.cancelled(cancel);
                                }
                            })) {
                next =
                        helper.getLevel()
                                .getServer()
                                .getPlayerList()
                                .respawn(player, false, Entity.RemovalReason.KILLED);
                require(helper, seen.size() == 1, "events " + seen.size());
                require(
                        helper,
                        seen.get(0).reset() && seen.get(0).oldCount() == 2,
                        "not a reset of 2 arrows");
                int has = next.getArrowCount();
                require(helper, has == (cancel ? 2 : 0), "new body: " + has);
            } finally {
                leave(next);
            }
        }
        helper.succeed();
    }
}

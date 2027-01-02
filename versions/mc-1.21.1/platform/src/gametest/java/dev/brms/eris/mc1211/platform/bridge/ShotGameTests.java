// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BodyArrows;
import dev.brms.eris.bridge.CrossbowLoad;
import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemUseHooks;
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
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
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
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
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
     * A handler that kicks. The removal, inside the call or after the action, saves the player; in
     * both cases what the save holds and what is in the world add up to what there was.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aKickDuringALaunchDoublesNothing(GameTestHelper helper) {
        helper.setBlock(FLOOR, Blocks.STONE);
        List<Runnable> checks = new ArrayList<>();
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
            int flying = projectiles(helper).size();
            clear(helper);
            checks.add(() -> {
                require(helper, player.hasDisconnected(), how + ": not kicked");
                int kept = saved(helper, player, item);
                require(
                        helper,
                        kept + flying == had,
                        how + ": saved " + kept + ", flying " + flying);
            });
        }
        helper.setBlock(FLOOR, Blocks.AIR);
        afterRemoval(helper, checks);
    }

    /** The removal may wait for the action: the saved files are read two ticks later. */
    private static void afterRemoval(GameTestHelper helper, List<Runnable> checks) {
        helper.runAfterDelay(
                2,
                () -> {
                    checks.forEach(Runnable::run);
                    helper.succeed();
                });
    }

    /** Arrows of both kinds the save holds, plus those in the world, are the six there were. */
    private static Runnable arrowsAddUp(
            GameTestHelper helper, ServerPlayer player, int flying, int loaded, String name) {
        return () -> {
            require(helper, player.hasDisconnected(), name + ": not kicked");
            int kept =
                    saved(helper, player, Items.ARROW)
                            + saved(helper, player, Items.SPECTRAL_ARROW);
            require(
                    helper,
                    kept + flying + loaded == 6,
                    name + ": saved " + kept + ", flying " + flying + ", loaded " + loaded);
        };
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKickWhileTheArrowIsChosenDoublesNothing(GameTestHelper helper) {
        List<Runnable> checks = new ArrayList<>();
        for (GameType mode : new GameType[] {GameType.SURVIVAL, GameType.CREATIVE}) {
            clear(helper);
            ServerPlayer player = player(helper);
            player.setGameMode(mode);
            quiver(player, new ItemStack(Items.BOW));
            try (Subscription plugin = onArrow(helper, player, ready -> kick(helper, player))) {
                shootBow(helper, player);
            }
            // A creative arrow is never paid for.
            int flying = mode == GameType.CREATIVE ? 0 : projectiles(helper).size();
            clear(helper);
            checks.add(arrowsAddUp(helper, player, flying, 0, mode.getName()));
        }
        afterRemoval(helper, checks);
    }

    /**
     * The right click of a bow or an unloaded crossbow looks for an arrow too. Through the game
     * mode, as the packet does.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aKickWhileTheClickLooksForAnArrowDoublesNothing(GameTestHelper helper) {
        List<Runnable> checks = new ArrayList<>();
        for (Item weapon : new Item[] {Items.BOW, Items.CROSSBOW}) {
            ServerPlayer player = player(helper);
            ItemStack held = new ItemStack(weapon);
            quiver(player, held);
            try (Subscription plugin = onArrow(helper, player, ready -> kick(helper, player))) {
                player.gameMode.useItem(player, helper.getLevel(), held, InteractionHand.MAIN_HAND);
            }
            checks.add(arrowsAddUp(helper, player, 0, 0, weapon.toString()));
            checks.add(() ->
                    require(helper, saved(helper, player, weapon) == 1, weapon + ": weapon saved"));
        }
        afterRemoval(helper, checks);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKickDuringACrossbowLoadDoublesNothing(GameTestHelper helper) {
        List<Runnable> checks = new ArrayList<>();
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
            checks.add(arrowsAddUp(helper, player, 0, loaded(crossbow).size(), name));
        }
        afterRemoval(helper, checks);
    }

    /** A handler that drops the weapon empties the very object the lookup was asked with. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aWeaponDroppedWhileTheArrowIsChosenShootsNothing(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        try {
            for (GameType mode : new GameType[] {GameType.SURVIVAL, GameType.CREATIVE}) {
                // "offhand": the arrow is tested before the rest of the inventory is read.
                for (String how : new String[] {"drop", "move", "packet", "offhand"}) {
                    clear(helper);
                    player.setGameMode(mode);
                    player.getInventory().selected = 0;
                    ItemStack bow = new ItemStack(Items.BOW);
                    quiver(player, bow);
                    if (how.equals("offhand")) {
                        player.setItemInHand(
                                InteractionHand.OFF_HAND, player.getInventory().getItem(5));
                        player.getInventory().setItem(5, ItemStack.EMPTY);
                    }
                    List<ReadyArrow> seen = new ArrayList<>();
                    try (Subscription plugin =
                            onArrow(
                                    helper,
                                    player,
                                    ready -> {
                                        seen.add(ready);
                                        if (how.equals("move")) {
                                            player.getInventory().setItem(20, bow);
                                            player.getInventory().setItem(0, ItemStack.EMPTY);
                                        } else {
                                            player.drop(true);
                                            // A handler may look again; the lookup it is asked
                                            // from keeps its record.
                                            player.getProjectile(bow);
                                        }
                                    })) {
                        if (how.equals("packet")) {
                            player.startUsingItem(InteractionHand.MAIN_HAND);
                            for (int tick = 0; tick < 25; tick++) {
                                player.doTick();
                            }
                            player.connection.handlePlayerAction(
                                    new ServerboundPlayerActionPacket(
                                            ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM,
                                            BlockPos.ZERO,
                                            Direction.DOWN));
                        } else {
                            shootBow(helper, bow, player);
                        }
                    }
                    String name = mode + " " + how;
                    require(helper, seen.size() == 1, name + ": asked " + seen.size() + " times");
                    require(helper, count(player, Items.ARROW) == 3, name + ": arrows used");
                    require(
                            helper,
                            count(player, Items.SPECTRAL_ARROW) == 3,
                            name + ": spectral used");
                    require(helper, projectiles(helper).isEmpty(), name + ": it flies");
                    helper.getLevel()
                            .getEntitiesOfClass(
                                    ItemEntity.class, player.getBoundingBox().inflate(8))
                            .forEach(Entity::discard);
                }
            }
        } finally {
            clear(helper);
            leave(player);
        }
        helper.succeed();
    }

    /** A mod's cancel of the join does not decide whether the thrower keeps the item. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aKeptThrowAModCancelsStillKeepsTheItem(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        Consumer<EntityJoinLevelEvent> mod =
                event -> {
                    if (event.getEntity() instanceof Projectile projectile
                            && projectile.getOwner() == player) {
                        event.setCanceled(true);
                    }
                };
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, mod);
        try (Subscription plugin =
                onLaunch(helper, player, answering(Answer.KEEP, new ArrayList<>()))) {
            throwTrident(helper, player, new ItemStack(Items.TRIDENT));
            require(helper, tridents(player) == 1, "the kept trident is gone");
            require(helper, player.getMainHandItem().getDamageValue() == 0, "durability taken");
            ItemStack balls = new ItemStack(Items.SNOWBALL, 3);
            player.setItemInHand(InteractionHand.MAIN_HAND, balls);
            balls.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
            require(helper, count(player, Items.SNOWBALL) == 3, "snowball used");
            require(helper, projectiles(helper).isEmpty(), "the mod's cancel was lost");
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
            leave(player);
        }
        helper.succeed();
    }

    /** What a handler writes on the trident is on the one that flies, as on Paper. */
    @GameTest(template = "empty", batch = BATCH)
    public static void anEditOfTheThrownTridentReachesTheProjectile(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        try {
            for (Answer answer : new Answer[] {Answer.ACCEPT, Answer.KEEP}) {
                clear(helper);
                player.getInventory().clearContent();
                try (Subscription plugin =
                        onLaunch(
                                helper,
                                player,
                                launch -> {
                                    player.getMainHandItem()
                                            .set(
                                                    DataComponents.CUSTOM_NAME,
                                                    Component.literal("marked"));
                                    launch.consume(answer != Answer.KEEP);
                                })) {
                    throwTrident(helper, player, new ItemStack(Items.TRIDENT));
                }
                var thrown = (ThrownTrident) projectiles(helper).get(0);
                require(
                        helper,
                        thrown.getPickupItemStackOrigin().has(DataComponents.CUSTOM_NAME),
                        answer + ": the edit did not reach the projectile");
            }
        } finally {
            clear(helper);
            leave(player);
        }
        helper.succeed();
    }

    /** A cancel takes back the game's cooldown, never one a plugin set itself. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCancelLeavesThePluginsCooldown(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        try {
            for (Item item : new Item[] {Items.ENDER_PEARL, Items.WIND_CHARGE}) {
                ItemStack stack = new ItemStack(item, 3);
                player.setItemInHand(InteractionHand.MAIN_HAND, stack);
                try (Subscription plugin =
                        onLaunch(
                                helper,
                                player,
                                launch -> {
                                    player.getCooldowns().addCooldown(item, 200);
                                    launch.cancelled(true);
                                })) {
                    stack.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
                }
                require(helper, stack.getCount() == 3, item + ": used");
                require(
                        helper,
                        player.getCooldowns().isOnCooldown(item),
                        item + ": the plugin's cooldown is gone");
            }
        } finally {
            leave(player);
        }
        helper.succeed();
    }

    /**
     * With keepInventory a handler may kill and respawn the thrower: the inventory went to the new
     * player, so the old one launches nothing.
     */
    @GameTest(template = "empty", batch = BATCH + "_keep_inventory")
    public static void aThrowerKilledByItsHandlerLaunchesNothing(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        var rule = server.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY);
        boolean before = rule.get();
        rule.set(true, server);
        try {
            for (boolean respawn : new boolean[] {false, true}) {
                for (Item item : new Item[] {Items.SNOWBALL, Items.TRIDENT}) {
                    clear(helper);
                    ServerPlayer player = player(helper);
                    ServerPlayer[] next = {player};
                    ItemStack stack = new ItemStack(item, item == Items.TRIDENT ? 1 : 3);
                    int had = stack.getCount();
                    player.setItemInHand(InteractionHand.MAIN_HAND, stack);
                    String name = item + (respawn ? " respawned" : " dead");
                    try (Subscription plugin =
                            onLaunch(
                                    helper,
                                    player,
                                    launch -> {
                                        player.hurt(
                                                helper.getLevel().damageSources().genericKill(),
                                                10_000);
                                        if (respawn) {
                                            next[0] =
                                                    server.getPlayerList()
                                                            .respawn(
                                                                    player,
                                                                    false,
                                                                    Entity.RemovalReason.KILLED);
                                        }
                                    })) {
                        if (item == Items.TRIDENT) {
                            stack.releaseUsing(
                                    helper.getLevel(), player, stack.getUseDuration(player) - 20);
                        } else {
                            var answer =
                                    player.gameMode.useItem(
                                            player,
                                            helper.getLevel(),
                                            stack,
                                            InteractionHand.MAIN_HAND);
                            require(helper, answer.consumesAction(), name + ": " + answer);
                        }
                    } finally {
                        leave(next[0]);
                    }
                    require(
                            helper,
                            count(next[0], item) == had,
                            name + ": " + count(next[0], item));
                    require(helper, projectiles(helper).isEmpty(), name + ": it flies too");
                }
            }
        } finally {
            rule.set(before, server);
        }
        helper.succeed();
    }

    /** Neither launches a projectile an item is used up for, so neither is asked, as on Paper. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aFishingRodAndARiptideRaiseNoLaunch(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        List<ProjectileLaunch> seen = new ArrayList<>();
        try (Subscription plugin = onLaunch(helper, player, seen::add)) {
            ItemStack rod = new ItemStack(Items.FISHING_ROD);
            player.setItemInHand(InteractionHand.MAIN_HAND, rod);
            rod.use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
            require(helper, player.fishing != null, "no hook");
            player.fishing.discard();

            helper.setBlock(FLOOR.above(2), Blocks.WATER);
            player.doTick();
            require(helper, player.isInWaterOrRain(), "not in water");
            ItemStack trident =
                    enchanted(helper, new ItemStack(Items.TRIDENT), Enchantments.RIPTIDE);
            throwTrident(helper, player, trident);
            require(helper, player.isAutoSpinAttack(), "no riptide");
            require(helper, tridents(player) == 1, "the trident left");
            require(helper, seen.isEmpty(), "asked " + seen.size() + " times");
        } finally {
            helper.setBlock(FLOOR.above(2), Blocks.AIR);
            leave(player);
        }
        helper.succeed();
    }

    /** A hook the delegator leaves out would answer the silent point and never fire. */
    @GameTest(template = "empty", batch = BATCH)
    public static void everyItemHookOfTheTracksIsDelegated(GameTestHelper helper) {
        var items = bridge(helper).hooks().items();
        var silent = new java.util.TreeSet<String>();
        for (var method : ItemUseHooks.class.getMethods()) {
            if (method.getReturnType() != HookPoint.class) {
                continue;
            }
            try {
                if (method.invoke(items) == HookPoint.none()) {
                    silent.add(method.getName());
                }
            } catch (ReflectiveOperationException e) {
                helper.fail(method.getName() + ": " + e);
            }
        }
        // Track I2 is not here yet.
        var notYet =
                java.util.Set.of(
                        "itemDamage", "itemBreak", "cooldown", "shieldDisable", "riptide");
        require(helper, silent.equals(notYet), "silent: " + silent);
        helper.succeed();
    }

    /**
     * A mod that throws out of a lookup leaves its record behind; the next lookup starts clean, and
     * a weapon emptied since is no weapon.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aLookupAModThrewOutOfLeavesNothingBehind(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        Consumer<LivingGetProjectileEvent> mod =
                event -> {
                    if (event.getEntity() == player) {
                        throw new IllegalStateException("a mod's own failure");
                    }
                };
        try {
            ItemStack bow = new ItemStack(Items.BOW);
            quiver(player, bow);
            List<ReadyArrow> seen = new ArrayList<>();
            try (Subscription plugin = onArrow(helper, player, seen::add)) {
                NeoForge.EVENT_BUS.addListener(LivingGetProjectileEvent.class, mod);
                try {
                    player.getProjectile(bow);
                    helper.fail("the mod did not throw");
                } catch (IllegalStateException expected) {
                    // The mod's own.
                } finally {
                    NeoForge.EVENT_BUS.unregister(mod);
                }
                require(helper, seen.size() == 1, "asked " + seen.size());
                bow.setCount(0);
                ItemStack found = player.getProjectile(bow);
                require(helper, found.isEmpty(), "an emptied bow found " + found);
                require(helper, seen.size() == 1, "asked about an emptied bow");
            }
        } finally {
            leave(player);
        }
        helper.succeed();
    }

    /** Durability a handler writes is its own, kept or refused. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlersDurabilityOnTheTridentStays(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        try {
            for (Answer answer : Answer.values()) {
                clear(helper);
                player.getInventory().clearContent();
                ItemStack trident = new ItemStack(Items.TRIDENT);
                try (Subscription plugin =
                        onLaunch(
                                helper,
                                player,
                                launch -> {
                                    trident.setDamageValue(50);
                                    launch.cancelled(answer == Answer.CANCEL);
                                    launch.consume(answer != Answer.KEEP);
                                })) {
                    throwTrident(helper, player, trident);
                }
                require(
                        helper,
                        trident.getDamageValue() == 50,
                        answer + ": damage " + trident.getDamageValue());
            }
        } finally {
            clear(helper);
            leave(player);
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
        shootBow(helper, player.getMainHandItem(), player);
    }

    private static void shootBow(GameTestHelper helper, ItemStack bow, ServerPlayer player) {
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

    /** A quiver mod may answer with a copy of the arrow already chosen. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCopyOfTheChosenArrowIsNotAskedAboutAgain(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        Consumer<LivingGetProjectileEvent> mod =
                event -> {
                    if (event.getEntity() == player) {
                        event.setProjectileItemStack(event.getProjectileItemStack().copy());
                    }
                };
        NeoForge.EVENT_BUS.addListener(LivingGetProjectileEvent.class, mod);
        try {
            quiver(player, new ItemStack(Items.BOW));
            List<ReadyArrow> seen = new ArrayList<>();
            try (Subscription plugin = onArrow(helper, player, seen::add)) {
                player.getProjectile(player.getMainHandItem());
            }
            require(helper, seen.size() == 1, "asked " + seen.size() + " times");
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

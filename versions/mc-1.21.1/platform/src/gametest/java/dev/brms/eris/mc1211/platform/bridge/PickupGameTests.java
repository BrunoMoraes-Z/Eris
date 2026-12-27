// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.ArrowPickup;
import dev.brms.eris.bridge.InventoryHooks;
import dev.brms.eris.bridge.ItemPickup;
import dev.brms.eris.bridge.ItemSnapshot;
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
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of the pickup hooks of ADR-067. Every case counts what the player holds and what
 * lies on the ground, so that nothing is lost or doubled. Hooks are global: an own batch.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class PickupGameTests {

    private static final String BATCH = "eris_pickup";

    private PickupGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static InventoryHooks hooks(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.inventoryHooks();
    }

    private static ItemCodec codec() {
        return PluginService.bridge().itemCodec();
    }

    private static ServerPlayer join(GameTestHelper helper) {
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
        player.setGameMode(GameType.SURVIVAL);
        BlockPos at = helper.absolutePos(new BlockPos(2, 3, 2));
        player.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        player.getInventory().clearContent();
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        ground(helper, player).forEach(ItemEntity::discard);
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    private static List<ItemEntity> ground(GameTestHelper helper, ServerPlayer player) {
        return helper.getLevel()
                .getEntitiesOfClass(ItemEntity.class, new AABB(player.blockPosition()).inflate(4));
    }

    private static int onGround(GameTestHelper helper, ServerPlayer player, Item item) {
        return ground(helper, player).stream()
                .filter(entity -> entity.getItem().is(item))
                .mapToInt(entity -> entity.getItem().getCount())
                .sum();
    }

    private static int held(ServerPlayer player, Item item) {
        return player.getInventory().countItem(item);
    }

    private static ItemEntity drop(GameTestHelper helper, ServerPlayer player, ItemStack stack) {
        ItemEntity entity =
                new ItemEntity(
                        helper.getLevel(),
                        player.getX(),
                        player.getY(),
                        player.getZ(),
                        stack,
                        0,
                        0,
                        0);
        entity.setNoPickUpDelay();
        helper.getLevel().addFreshEntity(entity);
        return entity;
    }

    /** Every slot of the inventory and the off hand but the first is full of cobblestone. */
    private static void fill(ServerPlayer player, int firstSlotCount) {
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.items.size(); i++) {
            inventory.items.set(i, new ItemStack(Items.COBBLESTONE, 64));
        }
        inventory.offhand.set(0, new ItemStack(Items.SHIELD));
        inventory.items.set(0, new ItemStack(Items.COBBLESTONE, firstSlotCount));
    }

    private static Subscription onPickup(GameTestHelper helper, Consumer<ItemPickup> handler) {
        return hooks(helper).pickup().subscribe(handler);
    }

    private static Runnable listen(Consumer<ItemEntityPickupEvent.Pre> handler) {
        NeoForge.EVENT_BUS.addListener(
                EventPriority.HIGH, false, ItemEntityPickupEvent.Pre.class, handler);
        return () -> NeoForge.EVENT_BUS.unregister(handler);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void silentDuringThePickupDelay(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        List<ItemPickup> seen = new ArrayList<>();
        try (Subscription subscription = onPickup(helper, seen::add)) {
            ItemEntity item = drop(helper, player, new ItemStack(Items.APPLE, 3));
            item.setPickUpDelay(40);
            item.playerTouch(player);
            require(helper, seen.isEmpty(), "delayed item asked nobody: " + seen.size());
            require(helper, held(player, Items.APPLE) == 0, "not taken");
            item.setNoPickUpDelay();
            item.playerTouch(player);
            require(helper, seen.size() == 1 && seen.get(0).fits() == 3, "asked once");
            require(helper, held(player, Items.APPLE) == 3, "taken");
            require(helper, onGround(helper, player, Items.APPLE) == 0, "gone");
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aForcedPickupAndAModsOwnPostIgnoreTheDelay(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        List<ItemPickup> seen = new ArrayList<>();
        try (Subscription subscription = onPickup(helper, seen::add)) {
            ItemEntity item = drop(helper, player, new ItemStack(Items.APPLE, 2));
            item.setPickUpDelay(40);
            EventHooks.fireItemPickupPre(item, player);
            require(helper, seen.size() == 1, "a magnet's own post is asked: " + seen.size());
            Runnable mod = listen(event -> event.setCanPickup(TriState.TRUE));
            try {
                item.playerTouch(player);
            } finally {
                mod.run();
            }
            require(helper, seen.size() == 2, "a forced pickup is asked: " + seen.size());
            require(helper, held(player, Items.APPLE) == 2, "taken");
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFullInventoryIsToldAsNoRoomAndAPartialOneAsItsRoom(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        List<ItemPickup> seen = new ArrayList<>();
        try (Subscription subscription = onPickup(helper, seen::add)) {
            fill(player, 64);
            ItemEntity item = drop(helper, player, new ItemStack(Items.COBBLESTONE, 10));
            item.playerTouch(player);
            require(helper, seen.size() == 1 && seen.get(0).fits() == 0, "no room");
            require(helper, onGround(helper, player, Items.COBBLESTONE) == 10, "all stays");
            int before = held(player, Items.COBBLESTONE);

            player.getInventory().items.set(0, new ItemStack(Items.COBBLESTONE, 60));
            item.playerTouch(player);
            require(helper, seen.get(1).fits() == 4, "fits " + seen.get(1).fits());
            require(helper, seen.get(1).remaining() == 6, "remaining");
            require(helper, held(player, Items.COBBLESTONE) == before, "topped up to full");
            require(helper, onGround(helper, player, Items.COBBLESTONE) == 6, "rest stays");
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    private static void replaced(
            GameTestHelper helper, int room, ItemStack replacement, int taken, int left) {
        ServerPlayer player = join(helper);
        try (Subscription subscription =
                onPickup(
                        helper,
                        e ->
                                PluginService.bridge()
                                        .items()
                                        .setEntityItem(
                                                e.itemEntity(), codec().snapshot(replacement)))) {
            fill(player, 64 - room);
            player.getInventory().items.set(1, ItemStack.EMPTY);
            if (room < 64) {
                player.getInventory().items.set(1, new ItemStack(Items.DIAMOND, 64 - room));
                player.getInventory().items.set(0, new ItemStack(Items.COBBLESTONE, 64));
            }
            Item given = replacement.getItem();
            int before = held(player, given);
            drop(helper, player, new ItemStack(Items.APPLE, 10)).playerTouch(player);
            String what = "replacement " + replacement + " with room " + room;
            if (!replacement.is(Items.APPLE)) {
                require(helper, held(player, Items.APPLE) == 0, what + ": old stack not given");
                require(helper, onGround(helper, player, Items.APPLE) == 0, what + ": old gone");
            }
            if (!replacement.isEmpty()) {
                int got = held(player, given) - before;
                require(helper, got == taken, what + ": held " + got);
                int rest = onGround(helper, player, given);
                require(helper, rest == left, what + ": ground " + rest);
            }
        } finally {
            leave(helper, player);
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aReplacedStackIsTheOneGivenAndNothingIsDoubled(GameTestHelper helper) {
        replaced(helper, 64, new ItemStack(Items.DIAMOND, 4), 4, 0);
        replaced(helper, 64, new ItemStack(Items.DIAMOND, 40), 40, 0);
        replaced(helper, 64, new ItemStack(Items.APPLE, 10).copyWithCount(1), 1, 0);
        replaced(helper, 3, new ItemStack(Items.DIAMOND, 8), 3, 5);
        replaced(helper, 64, ItemStack.EMPTY, 0, 0);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aMagnetHoldingTheOldStackCannotDoubleAReplacedOne(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ItemStack replacement = new ItemStack(Items.DIAMOND, 4);
        try (Subscription subscription =
                onPickup(
                        helper,
                        e ->
                                PluginService.bridge()
                                        .items()
                                        .setEntityItem(
                                                e.itemEntity(), codec().snapshot(replacement)))) {
            ItemEntity item = drop(helper, player, new ItemStack(Items.APPLE, 10));
            // As Advanced Peripherals' glasses: the stack is read before the event is posted.
            ItemStack stale = item.getItem();
            if (!EventHooks.fireItemPickupPre(item, player).canPickup().isFalse()) {
                player.getInventory().add(stale);
            }
            require(helper, held(player, Items.APPLE) == 0, "the old stack is not taken");
            require(helper, onGround(helper, player, Items.DIAMOND) == 4, "the new one stays");
            require(helper, onGround(helper, player, Items.APPLE) == 0, "only the new one");
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anEqualStackSetByAPluginChangesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        try (Subscription subscription =
                onPickup(
                        helper,
                        e ->
                                PluginService.bridge()
                                        .items()
                                        .setEntityItem(e.itemEntity(), e.stack()))) {
            ItemEntity item = drop(helper, player, new ItemStack(Items.APPLE, 10));
            ItemStack before = item.getItem();
            require(
                    helper,
                    !EventHooks.fireItemPickupPre(item, player).canPickup().isFalse(),
                    "a magnet is not refused");
            require(helper, item.getItem() == before, "the game's own object stays");
            item.playerTouch(player);
            require(helper, held(player, Items.APPLE) == 10, "taken once");
            require(helper, onGround(helper, player, Items.APPLE) == 0, "nothing left");
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aCancelLeavesEverythingAndAModsShrinkIsSeen(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        List<ItemPickup> seen = new ArrayList<>();
        try (Subscription subscription =
                onPickup(
                        helper,
                        e -> {
                            seen.add(e);
                            e.cancelled(true);
                        })) {
            ItemEntity item = drop(helper, player, new ItemStack(Items.APPLE, 10));
            // A backpack took four before the plugins are asked.
            Runnable mod = listen(event -> event.getItemEntity().getItem().shrink(4));
            try {
                item.playerTouch(player);
            } finally {
                mod.run();
            }
            require(helper, seen.get(0).stack().count() == 6, "the rest is asked about");
            require(helper, held(player, Items.APPLE) == 0, "not taken");
            require(helper, onGround(helper, player, Items.APPLE) == 6, "stays");
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void creativeWithAFullInventoryIsAsked(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        List<ItemPickup> seen = new ArrayList<>();
        try (Subscription subscription = onPickup(helper, seen::add)) {
            player.setGameMode(GameType.CREATIVE);
            fill(player, 64);
            int before = held(player, Items.COBBLESTONE);
            drop(helper, player, new ItemStack(Items.COBBLESTONE, 10)).playerTouch(player);
            require(helper, seen.size() == 1 && seen.get(0).fits() == 10, "all fits");
            require(helper, held(player, Items.COBBLESTONE) == before, "inventory unchanged");
            require(helper, onGround(helper, player, Items.COBBLESTONE) == 0, "swallowed");
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    private static <T extends AbstractArrow> T place(
            GameTestHelper helper, ServerPlayer player, T arrow) {
        arrow.setPos(player.getX(), player.getY(), player.getZ());
        arrow.setNoPhysics(true);
        arrow.pickup = AbstractArrow.Pickup.ALLOWED;
        helper.getLevel().addFreshEntity(arrow);
        return arrow;
    }

    private static Arrow arrow(GameTestHelper helper, ServerPlayer player) {
        return place(
                helper,
                player,
                new Arrow(
                        helper.getLevel(),
                        player.getX(),
                        player.getY(),
                        player.getZ(),
                        new ItemStack(Items.ARROW),
                        null));
    }

    private static Consumer<ArrowPickup> giving(ItemStack replacement) {
        return e ->
                PluginService.bridge()
                        .items()
                        .setEntityItem(e.itemEntity(), codec().snapshot(replacement));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anArrowIsAskedAndCanBeRefusedOrReplaced(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        List<ItemSnapshot> shown = new ArrayList<>();
        try {
            Arrow refused = arrow(helper, player);
            try (Subscription subscription =
                    hooks(helper)
                            .arrowPickup()
                            .subscribe(e -> {
                                shown.add(
                                        PluginService.bridge()
                                                .items()
                                                .entityItem(e.itemEntity())
                                                .orElseThrow());
                                e.cancelled(true);
                            })) {
                refused.playerTouch(player);
                require(helper, !refused.isRemoved(), "a refused arrow stays");
                require(helper, held(player, Items.ARROW) == 0, "nothing taken");
                require(helper, shown.get(0).typeKey().equals("minecraft:arrow"), "item");
                refused.pickup = AbstractArrow.Pickup.CREATIVE_ONLY;
                refused.playerTouch(player);
                require(helper, shown.size() == 1, "creative-only is not asked");
                refused.pickup = AbstractArrow.Pickup.ALLOWED;
                fill(player, 64);
                refused.playerTouch(player);
                require(helper, shown.size() == 1, "no room, not asked");
                player.getInventory().clearContent();
                refused.discard();
            }
            Arrow swapped = arrow(helper, player);
            try (Subscription subscription =
                    hooks(helper)
                            .arrowPickup()
                            .subscribe(giving(new ItemStack(Items.DIAMOND, 2)))) {
                swapped.playerTouch(player);
            }
            require(helper, swapped.isRemoved(), "taken");
            require(helper, held(player, Items.DIAMOND) == 2, "the replacement");
            require(helper, held(player, Items.ARROW) == 0, "not the arrow as well");

            Arrow emptied = arrow(helper, player);
            try (Subscription subscription =
                    hooks(helper).arrowPickup().subscribe(giving(ItemStack.EMPTY))) {
                emptied.playerTouch(player);
            }
            require(helper, !emptied.isRemoved(), "an empty stack takes nothing");
            require(helper, held(player, Items.ARROW) == 0, "nothing");
            emptied.playerTouch(player);
            require(helper, held(player, Items.ARROW) == 1, "the arrow itself afterwards");
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aReturningTridentNeverBecomesTheTridentAgainWhenReplaced(
            GameTestHelper helper) {
        ServerPlayer player = join(helper);
        try {
            ThrownTrident trident =
                    place(
                            helper,
                            player,
                            new ThrownTrident(
                                    helper.getLevel(), player, new ItemStack(Items.TRIDENT)));
            try (Subscription subscription =
                    hooks(helper).arrowPickup().subscribe(giving(ItemStack.EMPTY))) {
                trident.playerTouch(player);
            }
            require(helper, !trident.isRemoved(), "stays");
            require(helper, held(player, Items.TRIDENT) == 0, "the second way gave nothing");
            try (Subscription subscription =
                    hooks(helper).arrowPickup().subscribe(giving(new ItemStack(Items.DIAMOND)))) {
                trident.playerTouch(player);
            }
            require(helper, trident.isRemoved(), "taken");
            require(helper, held(player, Items.DIAMOND) == 1, "replacement");
            require(helper, held(player, Items.TRIDENT) == 0, "no trident beside it");
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void pickupMixinsAreApplied(GameTestHelper helper) {
        // Loading the classes applies the Mixins.
        List<Class<?>> targets =
                List.of(ItemEntity.class, AbstractArrow.class, ThrownTrident.class);
        for (String mixin :
                List.of(
                        "ItemEntityMixin",
                        "AbstractArrowPickupMixin",
                        "ThrownTridentPickupMixin")) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied to " + targets);
        }
        helper.succeed();
    }
}

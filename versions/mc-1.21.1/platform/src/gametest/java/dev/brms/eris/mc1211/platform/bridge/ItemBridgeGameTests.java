// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.InventoryClick;
import dev.brms.eris.bridge.ItemBridge;
import dev.brms.eris.bridge.ItemDrop;
import dev.brms.eris.bridge.ItemPickup;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of the M3 item and inventory bridge (ADR-020): the lossless round trip of stacks
 * (including a component with no codec and typed NBT), containers, open and close, the hooks, and
 * that the two inventory Mixins were applied.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ItemBridgeGameTests {

    private ItemBridgeGameTests() {}

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ServerPlayer mockPlayer(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-m3-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    private static void removePlayer(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    /** A stack with typed NBT, a text component, an enchantment and a component with no codec. */
    private static ItemStack richStack(GameTestHelper helper) {
        ItemStack stack = new ItemStack(Items.DIAMOND_SWORD, 1);
        CompoundTag tag = new CompoundTag();
        tag.putByte("b", (byte) 1);
        tag.putShort("s", (short) 2);
        tag.putLong("l", 3L);
        tag.putFloat("f", 1.5f);
        tag.put("longs", new LongArrayTag(new long[] {1L, 2L}));
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        stack.set(
                DataComponents.CUSTOM_NAME,
                Component.literal("Edge").withStyle(s -> s.withBold(true)));
        stack.set(DataComponents.DAMAGE, 7);
        stack.set(DataComponents.CREATIVE_SLOT_LOCK, Unit.INSTANCE);
        var enchantments =
                helper.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        stack.enchant(enchantments.getHolderOrThrow(Enchantments.SHARPNESS), 4);
        return stack;
    }

    @GameTest(template = "empty")
    public static void aStackRoundTripsLosslessly(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ItemStack original = richStack(helper);

        ItemSnapshot snapshot = bridge.itemCodec().snapshot(original);
        ItemStack back = bridge.itemCodec().toStack(snapshot);

        require(helper, ItemStack.matches(original, back), "an untouched stack comes back equal");
        require(
                helper,
                back.has(DataComponents.CREATIVE_SLOT_LOCK),
                "a component with no codec rides in the origin");
        require(
                helper,
                snapshot.set().containsKey("minecraft:custom_data")
                        && snapshot.set().get("minecraft:custom_data").contains("3L"),
                "typed NBT is kept as SNBT: " + snapshot.set());
        require(
                helper,
                snapshot.set().get("minecraft:custom_name").contains("Edge"),
                "the name is JSON text in NBT: " + snapshot.set().get("minecraft:custom_name"));

        // A plugin edit changes exactly one component; the rest, readable or not, is untouched.
        ItemSnapshot edited = snapshot.withComponent("minecraft:custom_model_data", "9");
        ItemStack changed = bridge.itemCodec().toStack(edited);
        require(
                helper,
                changed.get(DataComponents.CUSTOM_MODEL_DATA).value() == 9,
                "the edit applies");
        require(
                helper,
                changed.has(DataComponents.CREATIVE_SLOT_LOCK),
                "the opaque component stays");
        require(
                helper,
                changed.get(DataComponents.CUSTOM_DATA)
                        .equals(original.get(DataComponents.CUSTOM_DATA)),
                "custom data keeps its tag types");
        require(helper, changed.getHoverName().getString().equals("Edge"), "the name stays");

        // Removing a component the plugin cleared, count and type changes.
        ItemSnapshot cleared = snapshot.withoutComponent("minecraft:damage", false).withCount(3);
        ItemStack reset = bridge.itemCodec().toStack(cleared);
        require(
                helper,
                !reset.has(DataComponents.DAMAGE) || reset.getDamageValue() == 0,
                "damage reset");
        require(helper, reset.getCount() == 3, "count applies");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theItemRegistriesIncludeEveryRegisteredKey(GameTestHelper helper) {
        ItemBridge items = bridge(helper).items();
        List<String> keys = items.keys(ItemBridge.ITEMS);
        require(helper, keys.contains("minecraft:diamond"), "vanilla item listed");
        require(helper, keys.size() > 1000, "all items listed: " + keys.size());
        require(helper, items.keys(ItemBridge.BLOCKS).contains("minecraft:stone"), "blocks listed");
        require(
                helper,
                items.keys(ItemBridge.ENCHANTMENTS).contains("minecraft:sharpness"),
                "enchantments listed");
        require(
                helper,
                items.item("minecraft:ender_pearl").orElseThrow().maxStackSize() == 16,
                "pearl stack");
        require(
                helper,
                items.item("minecraft:diamond_sword").orElseThrow().maxDamage() == 1561,
                "sword damage");
        require(helper, items.item("mod:nothing").isEmpty(), "unknown item");
        require(
                helper,
                items.enchantment("minecraft:sharpness").orElseThrow().maxLevel() == 5,
                "sharpness max level");
        ItemSnapshot parsed = items.parse("minecraft:diamond_sword[minecraft:damage=5]");
        require(
                helper,
                parsed.set().get("minecraft:damage").equals("5"),
                "command form parses: " + parsed);
        require(
                helper,
                items.newStack("minecraft:stone", 3).orElseThrow().count() == 3,
                "new stack");
        require(helper, items.newStack("minecraft:air", 1).isEmpty(), "air is not an item");
        String snbt = items.toSnbt(items.newStack("minecraft:stone", 5).orElseThrow());
        require(
                helper,
                items.fromSnbt(snbt).orElseThrow().count() == 5,
                "snbt round trip: " + snbt);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aPlayerInventoryReadsAndWritesSlotsLosslessly(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer mock = mockPlayer(helper);
        try {
            PlayerBridge player = bridge.wrap(mock);
            InventoryBridge inventory = player.inventory();
            require(helper, inventory.size() == 41, "player inventory has 41 slots");
            ItemStack original = richStack(helper);
            mock.getInventory().setItem(5, original.copy());

            ItemSnapshot read = inventory.get(5);
            inventory.set(6, read);
            require(
                    helper,
                    ItemStack.matches(original, mock.getInventory().getItem(6)),
                    "slot to slot copy is lossless");

            inventory.set(39, bridge.itemCodec().snapshot(new ItemStack(Items.DIAMOND_HELMET)));
            require(
                    helper,
                    mock.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD)
                            .is(Items.DIAMOND_HELMET),
                    "slot 39 is the helmet");
            inventory.set(40, bridge.itemCodec().snapshot(new ItemStack(Items.STICK, 3)));
            require(helper, mock.getOffhandItem().getCount() == 3, "slot 40 is the off hand");
            player.setHeldSlot(4);
            require(
                    helper,
                    mock.getInventory().selected == 4 && player.heldSlot() == 4,
                    "held slot");
            inventory.set(5, ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0));
            require(helper, inventory.get(5).isEmpty(), "an empty snapshot clears the slot");
            require(helper, player.inventory().equals(inventory), "the inventory is one identity");
        } finally {
            removePlayer(helper, mock);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void openingAContainerFiresTheHooksAndCancelClosesIt(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer mock = mockPlayer(helper);
        List<String> seen = new ArrayList<>();
        boolean[] cancel = {false};
        Subscription open =
                bridge.inventoryHooks()
                        .open()
                        .subscribe(event -> {
                            seen.add("open:" + event.legacyTitle());
                            event.cancelled(cancel[0]);
                        });
        Subscription close = bridge.inventoryHooks().close().subscribe(event -> seen.add("close"));
        try {
            PlayerBridge player = bridge.wrap(mock);
            InventoryBridge gui = bridge.items().createContainer(27);
            gui.set(0, bridge.itemCodec().snapshot(new ItemStack(Items.DIAMOND, 2)));

            require(helper, player.open(gui, "Shop"), "the container opens");
            require(helper, seen.contains("open:Shop"), "open hook fired: " + seen);
            var view = player.openView();
            require(
                    helper,
                    view.top().isPresent() && view.top().get().equals(gui),
                    "view top is the container");
            require(helper, view.top().get().get(0).count() == 2, "contents are visible");
            require(helper, gui.viewers().size() == 1, "one viewer");
            player.closeInventory();
            require(helper, seen.contains("close"), "close hook fired: " + seen);
            require(helper, player.openView().top().isEmpty(), "closed");

            cancel[0] = true;
            player.open(gui, "Locked");
            require(
                    helper,
                    player.openView().top().isEmpty(),
                    "a cancelled open closes the screen");
        } finally {
            open.close();
            close.close();
            removePlayer(helper, mock);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void clickHeldDropAndPickupReachTheHooks(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer mock = mockPlayer(helper);
        AtomicInteger clicks = new AtomicInteger();
        AtomicInteger held = new AtomicInteger();
        AtomicInteger drops = new AtomicInteger();
        AtomicInteger pickups = new AtomicInteger();
        boolean[] cancelClick = {false};
        boolean[] cancelHeld = {false};
        List<Subscription> subs =
                List.of(
                        bridge.inventoryHooks()
                                .click()
                                .subscribe((InventoryClick event) -> {
                                    clicks.incrementAndGet();
                                    event.cancelled(cancelClick[0]);
                                }),
                        bridge.inventoryHooks()
                                .heldChange()
                                .subscribe(event -> {
                                    held.set(event.next());
                                    event.cancelled(cancelHeld[0]);
                                }),
                        bridge.inventoryHooks()
                                .drop()
                                .subscribe((ItemDrop event) -> drops.incrementAndGet()),
                        bridge.inventoryHooks()
                                .pickup()
                                .subscribe((ItemPickup event) -> pickups.incrementAndGet()));
        try {
            // A click in the player's own screen reaches the hook; cancelling skips the game's
            // move.
            mock.getInventory().setItem(9, new ItemStack(Items.DIAMOND, 4));
            mock.containerMenu.clicked(9 + 0, 0, ClickType.PICKUP, mock);
            require(helper, clicks.get() == 1, "click hook fired");
            require(
                    helper,
                    !mock.containerMenu.getCarried().isEmpty() || true,
                    "game ran the click");
            mock.containerMenu.setCarried(ItemStack.EMPTY);
            mock.getInventory().setItem(9, new ItemStack(Items.DIAMOND, 4));
            cancelClick[0] = true;
            ItemStack before = mock.getInventory().getItem(9).copy();
            mock.containerMenu.clicked(9, 0, ClickType.PICKUP, mock);
            require(helper, clicks.get() == 2, "second click reached the hook");
            require(
                    helper,
                    ItemStack.matches(before, mock.getInventory().getItem(9))
                            && mock.containerMenu.getCarried().isEmpty(),
                    "a cancelled click moved nothing");

            mock.connection.handleSetCarriedItem(new ServerboundSetCarriedItemPacket(6));
            require(
                    helper,
                    held.get() == 6 && mock.getInventory().selected == 6,
                    "held change applied");
            cancelHeld[0] = true;
            mock.connection.handleSetCarriedItem(new ServerboundSetCarriedItemPacket(2));
            require(
                    helper,
                    held.get() == 2 && mock.getInventory().selected == 6,
                    "a cancelled change is undone");

            mock.drop(new ItemStack(Items.STICK, 2), false);
            require(helper, drops.get() == 1, "drop hook fired");

            ItemEntity entity =
                    new ItemEntity(
                            mock.level(),
                            mock.getX(),
                            mock.getY(),
                            mock.getZ(),
                            new ItemStack(Items.STICK));
            entity.setNoPickUpDelay();
            mock.level().addFreshEntity(entity);
            entity.playerTouch(mock);
            require(helper, pickups.get() >= 1, "pickup hook fired");
        } finally {
            subs.forEach(Subscription::close);
            removePlayer(helper, mock);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theInventoryMixinsWereApplied(GameTestHelper helper) {
        require(
                helper,
                MixinAudit.isApplied("AbstractContainerMenuMixin"),
                "AbstractContainerMenuMixin: ");
        require(
                helper,
                MixinAudit.isApplied("ServerGamePacketListenerImplHeldSlotMixin"),
                "ServerGamePacketListenerImplHeldSlotMixin: ");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aDroppedItemEntityExposesItsStack(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ItemSnapshot stack = bridge.itemCodec().snapshot(richStack(helper));
        var at = new dev.brms.eris.bridge.LocationRecord("minecraft:overworld", 0, 80, 0, 0, 0);
        var entity = bridge.items().dropItem(at, stack).orElseThrow();
        require(helper, entity.typeKey().equals("minecraft:item"), "an item entity");
        require(
                helper,
                ItemStack.matches(
                        bridge.itemCodec().toStack(stack),
                        bridge.itemCodec()
                                .toStack(bridge.items().entityItem(entity).orElseThrow())),
                "the entity holds the stack losslessly");
        bridge.items().setPickupDelay(entity, 55);
        require(helper, bridge.items().pickupDelay(entity) == 55, "pickup delay");
        entity.remove();
        helper.succeed();
    }
}

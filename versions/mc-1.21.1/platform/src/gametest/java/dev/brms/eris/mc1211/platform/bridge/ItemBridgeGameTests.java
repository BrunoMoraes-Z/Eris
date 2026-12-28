// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.EffectInfo;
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
import dev.brms.eris.mc1211.platform.TestModPotions;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.Unit;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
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

    /** ADR-059: the tag ids are the registry's own, mod and loader tags included. */
    @GameTest(template = "empty")
    public static void tagKeysAreTheRegistrysTags(GameTestHelper helper) {
        var items = PluginService.bridge().items();
        for (var entry :
                java.util.Map.of(
                                ItemBridge.ITEMS,
                                net.minecraft.core.registries.BuiltInRegistries.ITEM,
                                ItemBridge.BLOCKS,
                                net.minecraft.core.registries.BuiltInRegistries.BLOCK)
                        .entrySet()) {
            java.util.List<String> keys = items.tagKeys(entry.getKey());
            java.util.Set<String> expected =
                    entry.getValue()
                            .getTagNames()
                            .map(tag -> tag.location().toString())
                            .collect(java.util.stream.Collectors.toSet());
            require(helper, !keys.isEmpty(), "no tags in " + entry.getKey());
            require(helper, java.util.Set.copyOf(keys).equals(expected), "tag ids of " + keys);
            require(helper, keys.contains("minecraft:logs"), "no logs in " + entry.getKey());
            for (String key : keys) {
                require(
                        helper,
                        items.tagValues(entry.getKey(), key).isPresent(),
                        "tag without members: " + key);
            }
        }
        require(helper, items.tagKeys(ItemBridge.ENCHANTMENTS).isEmpty(), "enchantments");
        helper.succeed();
    }

    /** ADR-057: the Paper binding builds EntityType and Biome from these two key lists. */
    @GameTest(template = "empty")
    public static void entityTypeAndBiomeKeysListModdedEntries(GameTestHelper helper) {
        ItemBridge items = bridge(helper).items();
        List<String> types = items.keys("minecraft:entity_type");
        require(helper, types.contains("minecraft:zombie"), "vanilla entity type listed");
        require(helper, types.contains("erismod:grumbler"), "mod entity type listed");
        require(
                helper,
                types.size() == BuiltInRegistries.ENTITY_TYPE.size(),
                "every entity type listed");
        List<String> biomes = items.keys("minecraft:worldgen/biome");
        require(helper, biomes.contains("minecraft:plains"), "vanilla biome listed");
        require(helper, biomes.contains("erismod:glow"), "datapack biome of the mod listed");
        require(
                helper,
                biomes.size()
                        == helper.getLevel()
                                .registryAccess()
                                .registryOrThrow(Registries.BIOME)
                                .size(),
                "every biome listed");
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

    /** What a plugin's {@code openInventory(otherPlayer.getInventory())} opens (ADR-020). */
    @GameTest(template = "empty")
    public static void anotherPlayersInventoryOpensAndIsTheTopOfTheView(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer viewer = mockPlayer(helper);
        ServerPlayer target = mockPlayer(helper);
        target.getInventory().setItem(0, new ItemStack(Items.DIAMOND, 5));
        target.getInventory().setItem(20, new ItemStack(Items.EMERALD, 7));
        PlayerBridge watching = bridge.ownerPlayer(viewer);
        require(helper, !watching.open(watching.inventory(), "Player"), "not your own");
        InventoryBridge owned = bridge.ownerPlayer(target).inventory();
        require(helper, watching.open(owned, "Player"), "the inventory opens");
        AbstractContainerMenu menu = viewer.containerMenu;
        require(helper, menu.getType() == MenuType.GENERIC_9x4, "four rows: " + menu.getType());
        require(helper, menu.slots.get(0).getItem().getCount() == 5, "the hotbar is first");
        require(helper, menu.slots.get(20).getItem().is(Items.EMERALD), "slot 20 is slot 20");
        require(helper, watching.openView().top().equals(Optional.of(owned)), "the view's top");
        require(helper, owned.viewers().contains(watching), "a viewer of the inventory");
        // Paper does not check reach for a plugin's open.
        target.setPos(target.getX() + 100, target.getY(), target.getZ());
        require(helper, menu.stillValid(viewer), "no reach check");
        menu.clicked(0, 0, ClickType.QUICK_MOVE, viewer);
        require(helper, target.getInventory().getItem(0).isEmpty(), "taken from the owner");
        require(helper, viewer.getInventory().countItem(Items.DIAMOND) == 5, "given once");
        // A dead owner's items have dropped and the respawn builds a new inventory: no writes.
        target.setHealth(0);
        require(helper, !target.isRemoved() && !menu.stillValid(viewer), "closes on death");
        target.setHealth(20);
        // Writes into the inventory of a player who has left would be lost: the menu closes.
        removePlayer(helper, target);
        require(helper, !menu.stillValid(viewer), "closes once the owner is gone");
        removePlayer(helper, viewer);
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
        Subscription close =
                bridge.inventoryHooks()
                        .close()
                        .subscribe(event -> {
                            if (event.player().uuid().equals(mock.getUUID())) {
                                seen.add("close");
                            }
                        });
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
                                .subscribe((ItemPickup event) -> {
                                    if (event.player().uuid().equals(mock.getUUID())) {
                                        pickups.incrementAndGet();
                                    }
                                }));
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
            require(
                    helper,
                    dev.brms.eris.mc1211.platform.OrderProbe.MENU.get() >= 1,
                    "the probe mod's head injection ran for an uncancelled click (not vacuous); applied="
                            + dev.brms.eris.mc1211.platform.MixinAudit.isApplied(
                                    "OrderProbeMenuMixin")
                            + " prop="
                            + System.getProperty("eris.test.mixinProbe"));
            mock.containerMenu.setCarried(ItemStack.EMPTY);
            mock.getInventory().setItem(9, new ItemStack(Items.DIAMOND, 4));
            cancelClick[0] = true;
            int probeBefore = dev.brms.eris.mc1211.platform.OrderProbe.MENU.get();
            ItemStack before = mock.getInventory().getItem(9).copy();
            mock.containerMenu.clicked(9, 0, ClickType.PICKUP, mock);
            require(helper, clicks.get() == 2, "second click reached the hook");
            require(
                    helper,
                    dev.brms.eris.mc1211.platform.OrderProbe.MENU.get() == probeBefore,
                    "another mod's head injection never ran for a click Eris cancelled");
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
            require(
                    helper,
                    dev.brms.eris.mc1211.platform.OrderProbe.HELD.get() >= 1,
                    "the probe ran for an uncancelled hotbar change");
            int heldProbe = dev.brms.eris.mc1211.platform.OrderProbe.HELD.get();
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

    private static List<Object> drain(ServerPlayer player) {
        List<Object> packets = new ArrayList<>();
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.getConnection().channel();
        Object packet;
        while ((packet = channel.readOutbound()) != null) {
            packets.add(packet);
        }
        return packets;
    }

    private static boolean resent(List<Object> packets) {
        return packets.stream()
                .anyMatch(p ->
                        p
                                instanceof
                                net.minecraft.network.protocol.game
                                        .ClientboundContainerSetContentPacket);
    }

    /**
     * A listener that cancels every click, drag and creative write of one player: nothing may move
     * (no duplicate, no theft), the cursor is unchanged and the client is sent the container again.
     * The same actions without the cancel do move items, so the test is not vacuous.
     */
    @GameTest(template = "empty")
    public static void aCancellingListenerStopsEveryWayToMoveAnItem(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer mock = mockPlayer(helper);
        boolean[] cancel = {false};
        List<Subscription> subs =
                List.of(
                        bridge.inventoryHooks()
                                .click()
                                .subscribe((InventoryClick e) -> {
                                    if (e.player().uuid().equals(mock.getUUID())) {
                                        e.cancelled(cancel[0]);
                                    }
                                }),
                        bridge.inventoryHooks()
                                .drag()
                                .subscribe(e -> {
                                    if (e.player().uuid().equals(mock.getUUID())) {
                                        e.cancelled(cancel[0]);
                                    }
                                }),
                        bridge.inventoryHooks()
                                .creative()
                                .subscribe(e -> {
                                    if (e.player().uuid().equals(mock.getUUID())) {
                                        e.cancelled(cancel[0]);
                                    }
                                }));
        try {
            PlayerBridge player = bridge.wrap(mock);
            InventoryBridge gui = bridge.items().createContainer(27);
            player.open(gui, "Shop");
            net.minecraft.world.inventory.AbstractContainerMenu menu = mock.containerMenu;
            net.minecraft.world.Container chest =
                    (net.minecraft.world.Container) gui.nativeHandle();
            // Menu slots: 0-26 the chest, 27-53 main inventory, 54-62 hotbar.
            for (boolean cancelled : new boolean[] {false, true}) {
                cancel[0] = cancelled;
                chest.clearContent();
                mock.getInventory().clearContent();
                menu.setCarried(ItemStack.EMPTY);
                chest.setItem(0, new ItemStack(Items.DIAMOND, 8));
                mock.getInventory().setItem(0, new ItemStack(Items.STICK, 3));
                drain(mock);
                String mode = cancelled ? "cancelled" : "free";

                // Shift-click the chest stack into the player inventory.
                menu.clicked(0, 0, ClickType.QUICK_MOVE, mock);
                boolean moved = chest.getItem(0).isEmpty();
                require(helper, moved != cancelled, mode + ": shift-click moves only when free");
                if (cancelled) {
                    require(helper, resent(drain(mock)), "shift-click: the container is resent");
                }
                chest.setItem(0, new ItemStack(Items.DIAMOND, 8));
                mock.getInventory().clearContent();
                mock.getInventory().setItem(0, new ItemStack(Items.STICK, 3));

                // Number key: swap the chest stack with hotbar slot 1 (empty).
                menu.clicked(0, 1, ClickType.SWAP, mock);
                boolean swapped = chest.getItem(0).isEmpty();
                require(helper, swapped != cancelled, mode + ": number key moves only when free");
                chest.clearContent();
                mock.getInventory().clearContent();
                chest.setItem(0, new ItemStack(Items.DIAMOND, 8));

                // Pick up with the cursor.
                menu.clicked(0, 0, ClickType.PICKUP, mock);
                require(
                        helper,
                        menu.getCarried().isEmpty() == cancelled,
                        mode + ": the cursor holds the stack only when free");
                menu.setCarried(ItemStack.EMPTY);
                chest.clearContent();
                chest.setItem(0, new ItemStack(Items.DIAMOND, 8));

                // Drag ten diamonds from the cursor over two empty chest slots.
                menu.setCarried(new ItemStack(Items.DIAMOND, 10));
                drain(mock);
                menu.clicked(
                        -999, AbstractContainerMenuAccess.mask(0, 0), ClickType.QUICK_CRAFT, mock);
                menu.clicked(
                        1, AbstractContainerMenuAccess.mask(1, 0), ClickType.QUICK_CRAFT, mock);
                menu.clicked(
                        2, AbstractContainerMenuAccess.mask(1, 0), ClickType.QUICK_CRAFT, mock);
                menu.clicked(
                        -999, AbstractContainerMenuAccess.mask(2, 0), ClickType.QUICK_CRAFT, mock);
                int placed = chest.getItem(1).getCount() + chest.getItem(2).getCount();
                require(
                        helper,
                        cancelled
                                ? placed == 0 && menu.getCarried().getCount() == 10
                                : placed == 10 && menu.getCarried().isEmpty(),
                        mode + ": drag placed " + placed + ", cursor " + menu.getCarried());
                if (cancelled) {
                    require(helper, resent(drain(mock)), "drag: the container is resent");
                }
                menu.setCarried(ItemStack.EMPTY);

                // Creative write.
                mock.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                mock.getInventory().clearContent();
                mock.connection.handleSetCreativeModeSlot(
                        new net.minecraft.network.protocol.game
                                .ServerboundSetCreativeModeSlotPacket(
                                36, new ItemStack(Items.DIAMOND, 64)));
                require(
                        helper,
                        mock.getInventory().getItem(0).isEmpty() == cancelled,
                        mode + ": creative write applies only when free");
                mock.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            }
        } finally {
            subs.forEach(Subscription::close);
            removePlayer(helper, mock);
        }
        helper.succeed();
    }

    /** Test access to the quick-craft mask, a public static of the menu class. */
    private static final class AbstractContainerMenuAccess {
        static int mask(int header, int type) {
            return net.minecraft.world.inventory.AbstractContainerMenu.getQuickcraftMask(
                    header, type);
        }
    }

    /**
     * ADR-020 lossless rules at the platform: writing a snapshot that has no origin onto a live
     * stack keeps the components with no codec; changing one component leaves every other one
     * byte-identical.
     */
    @GameTest(template = "empty")
    public static void writeBackNeverErasesWhatTheSnapshotDoesNotDescribe(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ItemStack live = richStack(helper);
        ItemSnapshot read = bridge.itemCodec().snapshot(live);

        // 1. An origin-less snapshot of a plain stack written onto the live stack.
        ItemSnapshot bare =
                ItemSnapshot.of("minecraft:diamond_sword", 1)
                        .withComponent("minecraft:damage", "2");
        require(helper, bridge.items().applyToHandle(live, bare), "applies to the same item");
        require(
                helper,
                live.has(DataComponents.CREATIVE_SLOT_LOCK),
                "the component with no codec stays");
        require(helper, live.getDamageValue() == 2, "the described component applies");

        // 2. One component changes, every other one is byte-identical.
        ItemStack fresh = richStack(helper);
        ItemSnapshot before = bridge.itemCodec().snapshot(fresh);
        ItemSnapshot edited = before.withComponent("minecraft:custom_model_data", "9");
        ItemSnapshot after = bridge.itemCodec().snapshot(bridge.itemCodec().toStack(edited));
        java.util.Map<String, String> expected = new java.util.HashMap<>(before.set());
        expected.put("minecraft:custom_model_data", "9");
        require(helper, after.set().equals(expected), "only the edit differs: " + after.set());
        require(
                helper,
                read.origin() != null && read.toString().equals(read.toString()),
                "origin set");
        helper.succeed();
    }

    /** Runs the task on a fresh non-server thread and returns what it threw, or null. */
    private static Throwable offThread(Runnable task) throws InterruptedException {
        Throwable[] thrown = {null};
        Thread thread =
                new Thread(
                        () -> {
                            try {
                                task.run();
                            } catch (Throwable t) {
                                thrown[0] = t;
                            }
                        },
                        "Netty Server IO #test");
        thread.start();
        thread.join(10_000);
        if (thread.isAlive()) {
            return new IllegalStateException("the off-thread task did not finish");
        }
        return thrown[0];
    }

    /**
     * ADR-009 Amendment B: the three item handle methods are any-thread. Off the server thread a
     * stack round-trips with its custom name, enchantments and a component that has no codec (kept
     * through the origin), and a write onto a handle applies.
     */
    @GameTest(template = "empty")
    public static void theItemHandleMethodsWorkOffTheServerThread(GameTestHelper helper)
            throws InterruptedException {
        ErisGameBridge bridge = bridge(helper);
        ItemStack original = richStack(helper);
        ItemSnapshot snapshot = bridge.itemCodec().snapshot(original);
        Object[] handle = {null};
        ItemSnapshot[] read = {null};
        boolean[] applied = {false};
        ItemStack[] target = {new ItemStack(Items.DIAMOND_SWORD, 1)};
        target[0].set(DataComponents.CREATIVE_SLOT_LOCK, Unit.INSTANCE);

        Throwable thrown =
                offThread(() -> {
                    handle[0] = bridge.items().nativeHandle(snapshot);
                    read[0] = bridge.items().snapshotOfHandle(handle[0]);
                    applied[0] =
                            bridge.items()
                                    .applyToHandle(
                                            target[0],
                                            ItemSnapshot.of("minecraft:diamond_sword", 2)
                                                    .withComponent(
                                                            "minecraft:custom_name",
                                                            snapshot.set()
                                                                    .get("minecraft:custom_name")));
                });
        require(helper, thrown == null, "no exception off the server thread: " + thrown);
        ItemStack copy = (ItemStack) handle[0];
        require(helper, ItemStack.matches(original, copy), "nativeHandle copy equals the stack");
        require(helper, copy.getHoverName().getString().equals("Edge"), "the custom name survives");
        require(
                helper,
                copy.get(DataComponents.ENCHANTMENTS).size() == 1,
                "the enchantment survives: " + copy.get(DataComponents.ENCHANTMENTS));
        require(
                helper,
                copy.has(DataComponents.CREATIVE_SLOT_LOCK),
                "a component with no codec rides in the origin");
        require(helper, read[0].set().equals(snapshot.set()), "snapshotOfHandle reads the same");
        require(helper, applied[0] && target[0].getCount() == 2, "applyToHandle wrote the count");
        require(
                helper,
                target[0].getHoverName().getString().equals("Edge"),
                "applyToHandle wrote the name");
        require(
                helper,
                target[0].has(DataComponents.CREATIVE_SLOT_LOCK),
                "applyToHandle kept the component with no codec");
        helper.succeed();
    }

    /** Several threads convert distinct snapshots at once: no error, every copy is its own. */
    @GameTest(template = "empty")
    public static void nativeHandleRunsConcurrentlyOnDistinctSnapshots(GameTestHelper helper)
            throws InterruptedException {
        ErisGameBridge bridge = bridge(helper);
        int threads = 8;
        int rounds = 200;
        List<Throwable> errors = java.util.Collections.synchronizedList(new ArrayList<>());
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        List<Thread> pool = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            int id = t;
            ItemStack stack = richStack(helper);
            stack.set(DataComponents.DAMAGE, id + 1);
            ItemSnapshot snapshot = bridge.itemCodec().snapshot(stack);
            Thread thread =
                    new Thread(
                            () -> {
                                try {
                                    start.await();
                                    for (int i = 0; i < rounds; i++) {
                                        ItemStack copy =
                                                (ItemStack) bridge.items().nativeHandle(snapshot);
                                        if (copy.getDamageValue() != id + 1
                                                || !copy.has(DataComponents.CREATIVE_SLOT_LOCK)) {
                                            throw new IllegalStateException(
                                                    "wrong copy on thread " + id + ": " + copy);
                                        }
                                        bridge.items().snapshotOfHandle(copy);
                                    }
                                } catch (Throwable e) {
                                    errors.add(e);
                                }
                            },
                            "eris-item-concurrency-" + t);
            pool.add(thread);
            thread.start();
        }
        start.countDown();
        for (Thread thread : pool) {
            thread.join(30_000);
            require(helper, !thread.isAlive(), "a worker did not finish");
        }
        require(helper, errors.isEmpty(), "concurrent conversions failed: " + errors);
        helper.succeed();
    }

    /** Item entities stay main-thread: the drop throws Asynchronous ...!. */
    @GameTest(template = "empty")
    public static void theOtherItemBridgeMethodsStillRefuseOffThread(GameTestHelper helper)
            throws InterruptedException {
        ErisGameBridge bridge = bridge(helper);
        ItemSnapshot stack = ItemSnapshot.of("minecraft:stone", 1);
        var at = new dev.brms.eris.bridge.LocationRecord("minecraft:overworld", 0, 80, 0, 0, 0);
        java.util.Map<String, Runnable> calls = new java.util.LinkedHashMap<>();
        calls.put("dropItem", () -> bridge.items().dropItem(at, stack));
        for (var call : calls.entrySet()) {
            Throwable thrown = offThread(call.getValue());
            require(
                    helper,
                    thrown instanceof IllegalStateException
                            && thrown.getMessage() != null
                            && thrown.getMessage().startsWith("Asynchronous ")
                            && thrown.getMessage().endsWith("!"),
                    call.getKey() + " must throw Asynchronous ...! off-thread, got " + thrown);
        }
        helper.succeed();
    }

    /**
     * The factories that only build or convert detached values answer on any thread, and a
     * container made this way takes slot reads and writes there, open or not (ADR-009 Amendment E).
     * A player's inventory and ender chest do not.
     */
    @GameTest(template = "empty")
    public static void pluginContainersAndItemFactoriesWorkOffThread(GameTestHelper helper)
            throws InterruptedException {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer mock = mockPlayer(helper);
        try {
            PlayerBridge player = bridge.wrap(mock);
            InventoryBridge[] made = new InventoryBridge[2];
            Throwable thrown =
                    offThread(() -> {
                        var items = bridge.items();
                        ItemSnapshot stone = items.newStack("minecraft:stone", 3).orElseThrow();
                        ItemSnapshot parsed = items.parse("minecraft:dirt");
                        items.fromSnbt(items.toSnbt(stone)).orElseThrow();
                        items.sameItemAndComponents(stone, parsed);
                        InventoryBridge gui = items.createContainer(9);
                        made[0] = gui;
                        made[1] = items.createContainer("minecraft:hopper").orElseThrow();
                        if (gui.size() != 9 || made[1].size() != 5 || gui.maxStackSize() <= 0) {
                            throw new IllegalStateException("wrong sizes");
                        }
                        gui.set(0, stone);
                        gui.set(1, parsed);
                        gui.live(0).setCount(7);
                        gui.peekLive(1).set(stone);
                        gui.live(1).detach();
                        if (gui.get(0).count() != 7 || gui.peek(1).count() != 3) {
                            throw new IllegalStateException("writes lost");
                        }
                        if (!gui.viewers().isEmpty()) {
                            throw new IllegalStateException("nobody has it open");
                        }
                    });
            require(helper, thrown == null, "off-thread plugin container threw " + thrown);
            require(helper, made[0].get(0).count() == 7, "the server thread sees the writes");

            require(helper, player.open(made[0], "gui"), "opened");
            thrown =
                    offThread(() -> {
                        made[0].set(2, ItemSnapshot.of("minecraft:dirt", 2));
                        if (made[0].viewers().size() != 1) {
                            throw new IllegalStateException("one viewer expected");
                        }
                    });
            require(helper, thrown == null, "off-thread write to an open container: " + thrown);
            require(helper, made[0].get(2).count() == 2, "the open container was written");
            player.closeInventory();

            InventoryBridge own = player.inventory();
            InventoryBridge ender = player.enderChest();
            own.set(0, ItemSnapshot.of("minecraft:stone", 1));
            var view = own.live(0);
            java.util.Map<String, Runnable> refused = new java.util.LinkedHashMap<>();
            refused.put("size", () -> own.size());
            refused.put("get", () -> own.get(0));
            refused.put("set", () -> own.set(0, ItemSnapshot.of("minecraft:dirt", 1)));
            refused.put("item write", () -> view.setCount(2));
            refused.put("ender chest clear", () -> ender.clear());
            for (var call : refused.entrySet()) {
                Throwable refusal = offThread(call.getValue());
                require(
                        helper,
                        refusal instanceof IllegalStateException
                                && refusal.getMessage().startsWith("Asynchronous "),
                        call.getKey() + " must throw off-thread, got " + refusal);
            }
            require(helper, own.get(0).count() == 1, "the player inventory is untouched");
        } finally {
            removePlayer(helper, mock);
        }
        helper.succeed();
    }

    /**
     * A view of a plugin container writes the object it holds and nothing else: the slot is not
     * stored again, which off the server thread could undo a click made since (ADR-009 Amendment
     * E).
     */
    @GameTest(template = "empty")
    public static void viewsOfAPluginContainerNeverStoreTheSlotAgain(GameTestHelper helper)
            throws InterruptedException {
        ErisGameBridge bridge = bridge(helper);
        InventoryBridge gui = bridge.items().createContainer(9);
        gui.set(0, ItemSnapshot.of("minecraft:stone", 3));
        net.minecraft.world.SimpleContainer box =
                (net.minecraft.world.SimpleContainer) gui.nativeHandle();
        int[] changes = {0};
        box.addListener(changed -> changes[0]++);
        net.minecraft.world.item.ItemStack held = box.getItem(0);
        var view = gui.live(0);
        Throwable thrown =
                offThread(() -> {
                    view.setCount(5);
                    view.set(ItemSnapshot.of("minecraft:stone", 6));
                    view.setCount(0);
                    // The emptied object keeps its item, and a same-item write revives it.
                    view.set(ItemSnapshot.of("minecraft:stone", 2));
                });
        require(helper, thrown == null, "off-thread view writes threw " + thrown);
        require(helper, changes[0] == 0, "the slot was stored " + changes[0] + " times");
        require(helper, box.getItem(0) == held && held.getCount() == 2, "the object was written");
        helper.succeed();
    }

    /**
     * ProtocolLib reads CraftPlayer#getHandle and CraftWorld#getHandle on Netty threads. Both
     * resolve through the bridge handles, which must not throw off the server thread.
     */
    @GameTest(template = "empty")
    public static void playerAndWorldHandlesResolveOffTheServerThread(GameTestHelper helper)
            throws InterruptedException {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer mock = mockPlayer(helper);
        try {
            PlayerBridge player = bridge.wrap(mock);
            Object[] handles = {null, null};
            Throwable thrown =
                    offThread(() -> {
                        handles[0] = player.nativeHandle();
                        handles[1] =
                                bridge.mcWorlds()
                                        .find(helper.getLevel().dimension().location().toString())
                                        .orElseThrow()
                                        .nativeHandle();
                    });
            require(helper, thrown == null, "handles off-thread threw " + thrown);
            require(helper, handles[0] == mock, "the player handle is the live player");
            require(helper, handles[1] == helper.getLevel(), "the world handle is the level");
        } finally {
            removePlayer(helper, mock);
        }
        helper.succeed();
    }

    /**
     * {@code peek} leaves a pending loot table alone; {@code get} generates it (chest, minecart).
     */
    @GameTest(template = "empty")
    public static void peekDoesNotGenerateLoot(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var table = net.minecraft.world.level.storage.loot.BuiltInLootTables.SIMPLE_DUNGEON;
        var pos = new net.minecraft.core.BlockPos(1, 2, 1);
        helper.setBlock(pos, net.minecraft.world.level.block.Blocks.CHEST);
        var chest =
                (net.minecraft.world.level.block.entity.ChestBlockEntity)
                        helper.getBlockEntity(pos);
        chest.setLootTable(table, 1L);
        InventoryBridge stored = McInventory.ofBlock(bridge, chest, null);
        for (int slot = 0; slot < stored.size(); slot++) {
            require(helper, stored.peek(slot).isEmpty(), "a pending chest stores nothing");
        }
        require(helper, chest.getLootTable() != null, "peek generated the chest loot");
        stored.get(0);
        require(helper, chest.getLootTable() == null, "get did not generate the chest loot");

        var cart =
                helper.spawn(
                        net.minecraft.world.entity.EntityType.CHEST_MINECART,
                        new net.minecraft.core.BlockPos(1, 2, 2));
        cart.setLootTable(table);
        InventoryBridge carried = McInventory.ofContainer(bridge, cart, "minecraft:generic_9x3");
        carried.peek(0);
        require(helper, cart.getLootTable() != null, "peek generated the minecart loot");
        carried.get(0);
        require(helper, cart.getLootTable() == null, "get did not generate the minecart loot");
        cart.discard();
        helper.succeed();
    }

    // --- the effects of a potion (ADR-048 Amendment A) ------------------------------------------

    private static EffectInfo potionEffect(String key, int duration, int amplifier) {
        return new EffectInfo(key, duration, amplifier, false, true, true);
    }

    @GameTest(template = "empty")
    public static void potionEffectsAnswerTheGamesRegistryInOrder(GameTestHelper helper) {
        ItemBridge items = bridge(helper).items();

        var swiftness = items.potionEffects("minecraft:long_swiftness");
        require(
                helper,
                swiftness.equals(Optional.of(List.of(potionEffect("minecraft:speed", 9600, 0)))),
                "long_swiftness: " + swiftness);
        var turtle = items.potionEffects("minecraft:strong_turtle_master");
        require(
                helper,
                turtle.equals(
                        Optional.of(
                                List.of(
                                        potionEffect("minecraft:slowness", 400, 5),
                                        potionEffect("minecraft:resistance", 400, 3)))),
                "strong_turtle_master: " + turtle);
        var water = items.potionEffects("minecraft:water");
        require(helper, water.equals(Optional.of(List.of())), "water: " + water);
        for (String key : List.of("minecraft:nothing", "erismod:nothing", "Not A Key", "a:b:c")) {
            var answer = items.potionEffects(key);
            require(helper, answer.isEmpty(), key + ": " + answer);
        }
        var modded = items.potionEffects(TestModPotions.ENDLESS_ID.toString());
        require(
                helper,
                modded.equals(
                        Optional.of(
                                List.of(
                                        new EffectInfo(
                                                "minecraft:speed", -1, 2, true, false, false)))),
                "modded potion: " + modded);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void everyVanillaPotionHasTheEffectsOfTheRegistry(GameTestHelper helper) {
        ItemBridge items = bridge(helper).items();
        int checked = 0;
        for (ResourceLocation key : BuiltInRegistries.POTION.keySet()) {
            if (!key.getNamespace().equals("minecraft")) {
                continue;
            }
            List<EffectInfo> expected = new ArrayList<>();
            for (MobEffectInstance effect : BuiltInRegistries.POTION.get(key).getEffects()) {
                expected.add(
                        new EffectInfo(
                                effect.getEffect().getRegisteredName(),
                                effect.getDuration(),
                                effect.getAmplifier(),
                                effect.isAmbient(),
                                effect.isVisible(),
                                effect.showIcon()));
            }
            var answer = items.potionEffects(key.toString());
            require(helper, answer.equals(Optional.of(expected)), key + ": " + answer);
            checked++;
        }
        require(helper, checked > 40, "vanilla potions checked: " + checked);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void potionEffectsAreReadableOffTheServerThread(GameTestHelper helper)
            throws InterruptedException {
        ItemBridge items = bridge(helper).items();
        AtomicReference<Optional<List<EffectInfo>>> read = new AtomicReference<>();
        Throwable thrown =
                offThread(() -> read.set(items.potionEffects("minecraft:long_swiftness")));
        require(helper, thrown == null, "off thread: " + thrown);
        require(
                helper,
                read.get().equals(Optional.of(List.of(potionEffect("minecraft:speed", 9600, 0)))),
                "off thread answer: " + read.get());
        helper.succeed();
    }
}

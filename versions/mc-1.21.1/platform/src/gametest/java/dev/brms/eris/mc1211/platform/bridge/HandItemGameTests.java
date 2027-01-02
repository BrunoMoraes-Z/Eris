// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.ArmorChange;
import dev.brms.eris.bridge.ArmorStandManipulate;
import dev.brms.eris.bridge.BookEdit;
import dev.brms.eris.bridge.EquipmentSlotKind;
import dev.brms.eris.bridge.FlowerPot;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemFrameChange;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.ItemUseHooks;
import dev.brms.eris.bridge.LecternInsert;
import dev.brms.eris.bridge.LecternPage;
import dev.brms.eris.bridge.PickItem;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.SwapHands;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.HandItemMixinSupport;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundEditBookPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundPickItemPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingSwapItemsEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-071 track I1: hands, armour, block picking, armour stands, item frames, flower pots, lecterns
 * and books. Each exchange is accepted, refused, edited and disturbed by its handler, and the items
 * are counted.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class HandItemGameTests {

    private static final String BATCH = "eris_hand_items";
    // The book test holds its subscription across ticks: not beside the test that wants none.
    private static final String BOOK_BATCH = "eris_hand_books";
    private static final BlockPos AT = new BlockPos(2, 2, 2);

    private HandItemGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void theHooksAreAppliedAndOffWithoutAListener(GameTestHelper helper) {
        for (String mixin :
                List.of(
                        "ServerGamePacketListenerImplHandsMixin",
                        "ArmorStandSwapMixin",
                        "ItemFrameChangeMixin",
                        "FlowerPotManipulateMixin",
                        "LecternBlockInsertMixin",
                        "LecternPageMixin")) {
            require(helper, MixinAudit.isApplied(mixin), mixin);
        }
        require(
                helper,
                HandItemMixinSupport.swap() == null
                        && HandItemMixinSupport.pick() == null
                        && HandItemMixinSupport.stand() == null
                        && HandItemMixinSupport.frame() == null
                        && HandItemMixinSupport.pot() == null
                        && HandItemMixinSupport.lecternInsert() == null
                        && HandItemMixinSupport.lecternPage() == null
                        && HandItemMixinSupport.book() == null,
                "on without a listener");
        try (Subscription one = on(helper, hooks(helper).frame(), e -> {})) {
            require(helper, HandItemMixinSupport.frame() != null, "not switched on");
            require(helper, HandItemMixinSupport.stand() == null, "another site switched on");
        }
        require(helper, HandItemMixinSupport.frame() == null, "stayed on");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theHandsAreSwappedAsTheHandlerSays(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ItemStack stone = new ItemStack(Items.STONE, 5);
        ItemStack dirt = new ItemStack(Items.DIRT, 3);
        hands(player, stone, dirt);
        List<String> seen = new ArrayList<>();
        try (Subscription one =
                on(
                        helper,
                        hooks(helper).swapHands(),
                        e -> seen.add(e.mainHand().typeKey() + " " + e.offHand().typeKey()))) {
            swap(player);
        }
        require(helper, seen.equals(List.of("minecraft:dirt minecraft:stone")), "saw " + seen);
        require(helper, player.getMainHandItem() == dirt, "not the game's own stack");
        require(helper, player.getOffhandItem() == stone, "not the game's own stack");

        try (Subscription one = on(helper, hooks(helper).swapHands(), e -> e.cancelled(true))) {
            swap(player);
        }
        require(helper, player.getMainHandItem() == dirt, "moved after a refusal");

        try (Subscription one =
                on(
                        helper,
                        hooks(helper).swapHands(),
                        e -> e.mainHand(ItemSnapshot.of("minecraft:apple", 2)))) {
            swap(player);
        }
        require(helper, player.getMainHandItem().is(Items.APPLE), "edit lost");
        require(helper, count(player, Items.APPLE) == 2, "apples");
        require(helper, count(player, Items.STONE) == 0, "the replaced stack stayed");
        require(helper, player.getOffhandItem() == dirt, "the other hand");
        finish(helper, player);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aModHasItsSayBeforeThePluginAndAHandlerCannotDuplicate(
            GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ItemStack stone = new ItemStack(Items.STONE, 5);
        hands(player, stone, ItemStack.EMPTY);
        List<SwapHands> seen = new ArrayList<>();
        Consumer<LivingSwapItemsEvent.Hands> mod = e -> e.setCanceled(true);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, false, LivingSwapItemsEvent.Hands.class, mod);
        try (Subscription one = on(helper, hooks(helper).swapHands(), seen::add)) {
            swap(player);
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
        }
        require(helper, seen.isEmpty(), "asked after a mod refused");
        require(helper, player.getMainHandItem() == stone, "moved");

        // The handler takes the stack away: nothing is put back from the event.
        try (Subscription one =
                on(helper, hooks(helper).swapHands(), e -> player.getInventory().clearContent())) {
            swap(player);
        }
        require(helper, count(player, Items.STONE) == 0, "a second stack");

        hands(player, new ItemStack(Items.STONE, 5), ItemStack.EMPTY);
        try (Subscription one = on(helper, hooks(helper).swapHands(), e -> kick(player))) {
            swap(player);
        }
        int stones = removed(helper, player, Items.STONE);
        require(helper, stones == 5, "stones saved " + stones);
        finish(helper, player);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void armourChangesAreReportedOncePerPiece(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        player.doTick();
        List<ArmorChange> seen = new ArrayList<>();
        try (Subscription one = on(helper, hooks(helper).armorChange(), seen::add)) {
            player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.STONE));
            player.doTick();
            player.doTick();
        }
        require(helper, seen.size() == 1, "events " + seen.size());
        require(helper, seen.get(0).slot() == EquipmentSlotKind.HEAD, "slot");
        require(helper, seen.get(0).previous().isEmpty(), "previous");
        require(helper, seen.get(0).current().typeKey().equals("minecraft:iron_helmet"), "current");
        player.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
        player.doTick();
        require(helper, seen.size() == 1, "asked without a listener");
        finish(helper, player);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPickedSlotFollowsTheHandler(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        var items = player.getInventory().items;
        items.set(20, new ItemStack(Items.STONE, 7));
        player.getInventory().selected = 0;
        List<PickItem> seen = new ArrayList<>();
        try (Subscription one =
                on(
                        helper,
                        hooks(helper).pickItem(),
                        e -> {
                            seen.add(e);
                            e.cancelled(true);
                        })) {
            pick(player, 20);
        }
        require(helper, seen.size() == 1 && seen.get(0).sourceSlot() == 20, "asked");
        require(helper, items.get(20).getCount() == 7, "moved after a refusal");
        try (Subscription one = on(helper, hooks(helper).pickItem(), e -> e.targetSlot(4))) {
            pick(player, 20);
        }
        require(helper, items.get(4).getCount() == 7, "not in the chosen slot");
        require(helper, player.getInventory().selected == 4, "not selected");
        require(helper, count(player, Items.STONE) == 7, "stones");
        try (Subscription one =
                on(helper, hooks(helper).pickItem(), e -> player.getInventory().clearContent())) {
            items.set(21, new ItemStack(Items.DIRT, 2));
            pick(player, 21);
        }
        require(helper, count(player, Items.DIRT) == 0, "a second stack");
        finish(helper, player);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anArmourStandExchangeIsAskedFirst(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ArmorStand stand = helper.spawn(EntityType.ARMOR_STAND, AT);
        ItemStack helmet = new ItemStack(Items.IRON_HELMET);
        hands(player, helmet, ItemStack.EMPTY);
        List<ArmorStandManipulate> seen = new ArrayList<>();
        try (Subscription one =
                on(
                        helper,
                        hooks(helper).armorStand(),
                        e -> {
                            seen.add(e);
                            e.cancelled(true);
                        })) {
            InteractionResult result =
                    stand.interactAt(player, Vec3.ZERO, InteractionHand.MAIN_HAND);
            require(helper, result == InteractionResult.SUCCESS, "result " + result);
        }
        require(helper, seen.size() == 1 && seen.get(0).slot() == EquipmentSlotKind.HEAD, "asked");
        require(helper, player.getMainHandItem() == helmet, "left the hand");
        require(helper, stand.getItemBySlot(EquipmentSlot.HEAD).isEmpty(), "on the stand");

        try (Subscription one = on(helper, hooks(helper).armorStand(), e -> {})) {
            stand.interactAt(player, Vec3.ZERO, InteractionHand.MAIN_HAND);
        }
        require(helper, stand.getItemBySlot(EquipmentSlot.HEAD) == helmet, "not the game's stack");
        require(helper, player.getMainHandItem().isEmpty(), "still held");

        // A handler that removes the stand, then one that kicks: the item stays where it was.
        hands(player, new ItemStack(Items.IRON_BOOTS), ItemStack.EMPTY);
        try (Subscription one = on(helper, hooks(helper).armorStand(), e -> stand.discard())) {
            stand.interactAt(player, Vec3.ZERO, InteractionHand.MAIN_HAND);
        }
        require(helper, count(player, Items.IRON_BOOTS) == 1, "the boots left");
        require(helper, stand.getItemBySlot(EquipmentSlot.FEET).isEmpty(), "on a removed stand");

        ArmorStand second = helper.spawn(EntityType.ARMOR_STAND, AT);
        try (Subscription one = on(helper, hooks(helper).armorStand(), e -> kick(player))) {
            second.interactAt(player, Vec3.ZERO, InteractionHand.MAIN_HAND);
        }
        int boots =
                removed(helper, player, Items.IRON_BOOTS)
                        + second.getItemBySlot(EquipmentSlot.FEET).getCount();
        require(helper, boots == 1, "boots " + boots);
        second.discard();
        finish(helper, player);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aStandTakesOneOfAHeldStackOrNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ArmorStand stand = helper.spawn(EntityType.ARMOR_STAND, AT);
        ItemStack pumpkins = new ItemStack(Items.CARVED_PUMPKIN, 3);
        hands(player, pumpkins, ItemStack.EMPTY);
        try (Subscription one = on(helper, hooks(helper).armorStand(), e -> {})) {
            stand.interactAt(player, Vec3.ZERO, InteractionHand.MAIN_HAND);
            require(helper, pumpkins.getCount() == 2, "paid " + (3 - pumpkins.getCount()));
            // The slot is taken now: a stack cannot be swapped with it.
            stand.interactAt(player, Vec3.ZERO, InteractionHand.MAIN_HAND);
        }
        require(helper, pumpkins.getCount() == 2, "the stack changed");
        require(helper, stand.getItemBySlot(EquipmentSlot.HEAD).getCount() == 1, "stand");
        stand.discard();
        finish(helper, player);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aProtectedStandOrFrameIsRefusedBeforeTheseHooks(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ArmorStand stand = helper.spawn(EntityType.ARMOR_STAND, AT.south(2));
        ItemFrame frame = frame(helper);
        frame.setItem(new ItemStack(Items.APPLE));
        hands(player, new ItemStack(Items.IRON_HELMET), ItemStack.EMPTY);
        List<Object> asked = new ArrayList<>();
        Consumer<AttackEntityEvent> claim = e -> e.setCanceled(true);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, AttackEntityEvent.class, claim);
        try (Subscription stands = on(helper, hooks(helper).armorStand(), asked::add);
                Subscription frames = on(helper, hooks(helper).frame(), asked::add);
                Subscription protection =
                        PluginService.bridge()
                                .blocks()
                                .gameplay()
                                .interactEntity()
                                .subscribe(e -> e.cancelled(true))) {
            player.connection.handleInteract(
                    ServerboundInteractPacket.createInteractionPacket(
                            stand, false, InteractionHand.MAIN_HAND, new Vec3(0, 1.8, 0)));
            player.connection.handleInteract(
                    ServerboundInteractPacket.createInteractionPacket(
                            frame, false, InteractionHand.MAIN_HAND));
            player.connection.handleInteract(
                    ServerboundInteractPacket.createAttackPacket(frame, false));
        } finally {
            NeoForge.EVENT_BUS.unregister(claim);
        }
        require(helper, asked.isEmpty(), "asked about a protected entity: " + asked.size());
        require(helper, count(player, Items.IRON_HELMET) == 1, "the helmet left the hand");
        require(helper, stand.getItemBySlot(EquipmentSlot.HEAD).isEmpty(), "on the stand");
        require(helper, frame.getItem().is(Items.APPLE) && frame.getRotation() == 0, "frame");
        // Unprotected, the same packets reach both hooks.
        try (Subscription stands = on(helper, hooks(helper).armorStand(), asked::add);
                Subscription frames = on(helper, hooks(helper).frame(), asked::add)) {
            player.connection.handleInteract(
                    ServerboundInteractPacket.createInteractionPacket(
                            stand, false, InteractionHand.MAIN_HAND, new Vec3(0, 1.8, 0)));
            player.connection.handleInteract(
                    ServerboundInteractPacket.createInteractionPacket(
                            frame, false, InteractionHand.MAIN_HAND));
        }
        require(helper, asked.size() == 2, "the packets do not reach: " + asked.size());
        stand.discard();
        frame.discard();
        finish(helper, player);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusalSendsTheClientWhatReallyHolds(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        helper.setBlock(AT, Blocks.FLOWER_POT);
        hands(player, new ItemStack(Items.POPPY), ItemStack.EMPTY);
        try (Subscription one = on(helper, hooks(helper).swapHands(), e -> e.cancelled(true))) {
            sent(player).clear();
            swap(player);
            requireSent(helper, player, ClientboundContainerSetContentPacket.class);
            requireSent(helper, player, ClientboundSetCarriedItemPacket.class);
        }
        try (Subscription one = on(helper, hooks(helper).pickItem(), e -> e.cancelled(true))) {
            sent(player).clear();
            pick(player, 20);
            requireSent(helper, player, ClientboundSetCarriedItemPacket.class);
        }
        try (Subscription one = on(helper, hooks(helper).flowerPot(), e -> e.cancelled(true))) {
            sent(player).clear();
            use(helper, player);
            requireSent(helper, player, ClientboundBlockUpdatePacket.class);
            requireSent(helper, player, ClientboundContainerSetContentPacket.class);
        }
        helper.setBlock(AT, Blocks.LECTERN.defaultBlockState());
        hands(player, new ItemStack(Items.WRITABLE_BOOK), ItemStack.EMPTY);
        try (Subscription one = on(helper, hooks(helper).lecternInsert(), e -> e.cancelled(true))) {
            sent(player).clear();
            use(helper, player);
            requireSent(helper, player, ClientboundBlockUpdatePacket.class);
            requireSent(helper, player, ClientboundContainerSetContentPacket.class);
        }
        use(helper, player);
        player.containerMenu = lectern(helper).createMenu(1, player.getInventory(), player);
        try (Subscription one = on(helper, hooks(helper).lecternPage(), e -> e.cancelled(true))) {
            sent(player).clear();
            player.containerMenu.clickMenuButton(player, 2);
            requireSent(helper, player, ClientboundContainerSetDataPacket.class);
        }
        player.containerMenu = player.inventoryMenu;
        finish(helper, player);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFrameIsChangedAsTheHandlerSays(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ItemFrame frame = frame(helper);
        ItemStack stone = new ItemStack(Items.STONE, 3);
        hands(player, stone, ItemStack.EMPTY);
        List<ItemFrameChange.Action> seen = new ArrayList<>();
        try (Subscription one =
                on(
                        helper,
                        hooks(helper).frame(),
                        e -> {
                            seen.add(e.action());
                            e.cancelled(true);
                        })) {
            InteractionResult result = frame.interact(player, InteractionHand.MAIN_HAND);
            require(helper, result == InteractionResult.FAIL, "result " + result);
            require(helper, frame.getItem().isEmpty() && stone.getCount() == 3, "placed");
        }
        try (Subscription one =
                on(
                        helper,
                        hooks(helper).frame(),
                        e -> e.item(ItemSnapshot.of("minecraft:apple", 5)))) {
            frame.interact(player, InteractionHand.MAIN_HAND);
        }
        require(helper, frame.getItem().is(Items.APPLE), "edit lost");
        require(helper, frame.getItem().getCount() == 1, "a stack in a frame");
        require(helper, stone.getCount() == 2, "the hand paid " + (3 - stone.getCount()));

        try (Subscription one =
                on(
                        helper,
                        hooks(helper).frame(),
                        e -> {
                            seen.add(e.action());
                            e.cancelled(true);
                        })) {
            frame.interact(player, InteractionHand.MAIN_HAND);
            require(helper, frame.getRotation() == 0, "turned");
            require(
                    helper,
                    frame.hurt(helper.getLevel().damageSources().playerAttack(player), 1),
                    "the hit was not used up");
            require(helper, frame.getItem().is(Items.APPLE), "knocked out");
        }
        require(
                helper,
                seen.equals(
                        List.of(
                                ItemFrameChange.Action.PLACE,
                                ItemFrameChange.Action.ROTATE,
                                ItemFrameChange.Action.REMOVE)),
                "actions " + seen);
        require(helper, lying(helper, Items.APPLE) == 0, "dropped after a refusal");
        try (Subscription one = on(helper, hooks(helper).frame(), e -> {})) {
            frame.interact(player, InteractionHand.MAIN_HAND);
            require(helper, frame.getRotation() == 1, "not turned");
            frame.hurt(helper.getLevel().damageSources().playerAttack(player), 1);
        }
        require(helper, frame.getItem().isEmpty(), "still framed");
        require(helper, lying(helper, Items.APPLE) == 1, "apples " + lying(helper, Items.APPLE));
        frame.discard();
        finish(helper, player);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aDisturbedFrameExchangeMovesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ItemFrame frame = frame(helper);
        hands(player, new ItemStack(Items.STONE, 3), ItemStack.EMPTY);
        try (Subscription one = on(helper, hooks(helper).frame(), e -> frame.discard())) {
            frame.interact(player, InteractionHand.MAIN_HAND);
        }
        require(helper, count(player, Items.STONE) == 3, "paid for a removed frame");
        ItemFrame second = frame(helper);
        try (Subscription one = on(helper, hooks(helper).frame(), e -> kick(player))) {
            second.interact(player, InteractionHand.MAIN_HAND);
        }
        int stones =
                removed(helper, player, Items.STONE) + (second.getItem().is(Items.STONE) ? 1 : 0);
        require(helper, stones == 3, "stones " + stones);
        second.discard();
        finish(helper, player);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFlowerPotIsFilledAndEmptiedAsAllowed(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        helper.setBlock(AT, Blocks.FLOWER_POT);
        hands(player, new ItemStack(Items.POPPY, 2), ItemStack.EMPTY);
        List<FlowerPot> seen = new ArrayList<>();
        try (Subscription one =
                on(
                        helper,
                        hooks(helper).flowerPot(),
                        e -> {
                            seen.add(e);
                            e.cancelled(true);
                        })) {
            use(helper, player);
        }
        require(helper, seen.size() == 1 && seen.get(0).placing(), "asked");
        require(helper, helper.getBlockState(AT).is(Blocks.FLOWER_POT), "planted");
        require(helper, count(player, Items.POPPY) == 2, "paid");
        try (Subscription one = on(helper, hooks(helper).flowerPot(), seen::add)) {
            use(helper, player);
            require(helper, helper.getBlockState(AT).is(Blocks.POTTED_POPPY), "not planted");
            require(helper, count(player, Items.POPPY) == 1, "paid " + count(player, Items.POPPY));
            hands(player, ItemStack.EMPTY, ItemStack.EMPTY);
            player.getInventory().clearContent();
        }
        try (Subscription one = on(helper, hooks(helper).flowerPot(), e -> e.cancelled(true))) {
            take(helper, player);
        }
        require(helper, helper.getBlockState(AT).is(Blocks.POTTED_POPPY), "emptied");
        require(helper, count(player, Items.POPPY) == 0, "handed out");
        try (Subscription one =
                on(
                        helper,
                        hooks(helper).flowerPot(),
                        e -> helper.getLevel().destroyBlock(helper.absolutePos(AT), false))) {
            take(helper, player);
        }
        require(helper, count(player, Items.POPPY) == 0, "from a broken pot");
        helper.setBlock(AT, Blocks.POTTED_POPPY);
        try (Subscription one = on(helper, hooks(helper).flowerPot(), seen::add)) {
            take(helper, player);
        }
        require(helper, count(player, Items.POPPY) == 1, "not handed out");
        require(helper, !seen.get(seen.size() - 1).placing(), "taking reported as placing");
        helper.setBlock(AT, Blocks.FLOWER_POT);
        hands(player, new ItemStack(Items.ALLIUM, 2), ItemStack.EMPTY);
        try (Subscription one =
                on(
                        helper,
                        hooks(helper).flowerPot(),
                        e -> helper.getLevel().destroyBlock(helper.absolutePos(AT), false))) {
            use(helper, player);
        }
        require(helper, count(player, Items.ALLIUM) == 2, "paid for a broken pot");
        require(helper, helper.getBlockState(AT).isAir(), "the pot came back");
        helper.setBlock(AT, Blocks.FLOWER_POT);
        try (Subscription one = on(helper, hooks(helper).flowerPot(), e -> kick(player))) {
            use(helper, player);
        }
        int alliums =
                removed(helper, player, Items.ALLIUM)
                        + (helper.getBlockState(AT).is(Blocks.POTTED_ALLIUM) ? 1 : 0);
        require(helper, alliums == 2, "alliums " + alliums);
        finish(helper, player);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPlayerKickedFromAPotLosesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        helper.setBlock(AT, Blocks.POTTED_POPPY);
        hands(player, new ItemStack(Items.DIAMOND_BLOCK, 4), ItemStack.EMPTY);
        try (Subscription one = on(helper, hooks(helper).flowerPot(), e -> kick(player))) {
            click(helper, player, InteractionHand.MAIN_HAND);
        }
        int blocks =
                removed(helper, player, Items.DIAMOND_BLOCK)
                        + (helper.getBlockState(AT.above()).is(Blocks.DIAMOND_BLOCK) ? 1 : 0);
        require(helper, blocks == 4, "blocks " + blocks);
        int poppies =
                saved(helper, player, Items.POPPY)
                        + lying(helper, Items.POPPY)
                        + (helper.getBlockState(AT).is(Blocks.POTTED_POPPY) ? 1 : 0);
        require(helper, poppies == 1, "poppies " + poppies);
        helper.setBlock(AT.above(), Blocks.AIR);
        finish(helper, player);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKickDuringAnyExchangeLosesNothingWithEitherHand(GameTestHelper helper) {
        for (InteractionHand hand : InteractionHand.values()) {
            String with = " with the " + hand;

            helper.setBlock(AT, Blocks.FLOWER_POT);
            kicked(
                    helper,
                    hand,
                    Items.POPPY,
                    hooks(helper).flowerPot(),
                    p -> click(helper, p, hand),
                    () -> helper.getBlockState(AT).is(Blocks.POTTED_POPPY) ? 1 : 0);

            helper.setBlock(AT, Blocks.LECTERN.defaultBlockState());
            kicked(
                    helper,
                    hand,
                    Items.WRITABLE_BOOK,
                    hooks(helper).lecternInsert(),
                    p -> click(helper, p, hand),
                    () -> helper.getBlockState(AT).getValue(LecternBlock.HAS_BOOK) ? 1 : 0);
            helper.setBlock(AT, Blocks.AIR);

            ArmorStand stand = helper.spawn(EntityType.ARMOR_STAND, AT.south(2));
            kicked(
                    helper,
                    hand,
                    Items.CARVED_PUMPKIN,
                    hooks(helper).armorStand(),
                    p ->
                            p.connection.handleInteract(
                                    ServerboundInteractPacket.createInteractionPacket(
                                            stand, false, hand, new Vec3(0, 1.8, 0))),
                    () -> stand.getItemBySlot(EquipmentSlot.HEAD).getCount());
            stand.discard();

            ItemFrame frame = frame(helper);
            Consumer<ServerPlayer> use =
                    p ->
                            p.connection.handleInteract(
                                    ServerboundInteractPacket.createInteractionPacket(
                                            frame, false, hand));
            java.util.function.IntSupplier framed =
                    () -> frame.getItem().is(Items.DIAMOND_BLOCK) ? 1 : 0;
            kicked(helper, hand, Items.DIAMOND_BLOCK, hooks(helper).frame(), use, framed);
            // A turn and a knock move only the framed apple, which is the only one there is.
            frame.setItem(new ItemStack(Items.APPLE));
            kicked(helper, hand, Items.DIAMOND_BLOCK, hooks(helper).frame(), use, framed);
            kicked(
                    helper,
                    hand,
                    Items.DIAMOND_BLOCK,
                    hooks(helper).frame(),
                    p ->
                            p.connection.handleInteract(
                                    ServerboundInteractPacket.createAttackPacket(frame, false)),
                    framed);
            int apples = lying(helper, Items.APPLE) + (frame.getItem().is(Items.APPLE) ? 1 : 0);
            require(helper, apples == 1, "apples " + apples + with);
            drops(helper).forEach(ItemEntity::discard);
            frame.discard();
        }
        helper.setBlock(AT.north(), Blocks.AIR);
        helper.succeed();
    }

    /**
     * A new player with some of {@code item} does {@code action} and is kicked at the question. The
     * action goes on: the saved count plus what {@code world} counts is what was held.
     */
    private static <T> void kicked(
            GameTestHelper helper,
            InteractionHand hand,
            Item item,
            HookPoint<T> hook,
            Consumer<ServerPlayer> action,
            java.util.function.IntSupplier world) {
        ServerPlayer player = join(helper);
        ItemStack held = new ItemStack(item, item == Items.WRITABLE_BOOK ? 1 : 3);
        player.setItemInHand(hand, held);
        int before = held.getCount();
        int[] asked = {0};
        try (Subscription one =
                on(
                        helper,
                        hook,
                        e -> {
                            asked[0]++;
                            kick(player);
                        })) {
            action.accept(player);
        }
        require(helper, asked[0] == 1, item + " with the " + hand + " asked " + asked[0]);
        int kept = removed(helper, player, item);
        int there = world.getAsInt();
        require(
                helper,
                kept + there == before,
                item + " with the " + hand + ": saved " + kept + ", world " + there);
    }

    /** What the server does once the action is over (ADR-009 amendment I); the saved count. */
    private static int removed(GameTestHelper helper, ServerPlayer player, Item item) {
        player.connection.getConnection().handleDisconnection();
        require(helper, player.hasDisconnected(), "still connected");
        return saved(helper, player, item);
    }

    private static int saved(GameTestHelper helper, ServerPlayer player, Item item) {
        var data = helper.getLevel().getServer().getPlayerList().load(player).orElseThrow();
        String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).toString();
        int count = 0;
        for (var tag : data.getList("Inventory", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            var stack = (net.minecraft.nbt.CompoundTag) tag;
            if (stack.getString("id").equals(id)) {
                count += stack.getInt("count");
            }
        }
        return count;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusalHoldsWhenTheResendFails(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        player.containerMenu =
                new AbstractContainerMenu(null, 99) {
                    @Override
                    public ItemStack quickMoveStack(Player who, int index) {
                        return ItemStack.EMPTY;
                    }

                    @Override
                    public boolean stillValid(Player who) {
                        return true;
                    }

                    @Override
                    public void sendAllDataToRemote() {
                        throw new IllegalStateException("a window that cannot be sent");
                    }
                };
        ItemStack stone = new ItemStack(Items.STONE, 3);
        hands(player, stone, ItemStack.EMPTY);
        ItemFrame frame = frame(helper);
        try (Subscription one = on(helper, hooks(helper).frame(), e -> e.cancelled(true))) {
            frame.interact(player, InteractionHand.MAIN_HAND);
        }
        require(helper, frame.getItem().isEmpty() && stone.getCount() == 3, "framed");
        frame.discard();
        ArmorStand stand = helper.spawn(EntityType.ARMOR_STAND, AT);
        try (Subscription one = on(helper, hooks(helper).armorStand(), e -> e.cancelled(true))) {
            stand.interactAt(player, Vec3.ZERO, InteractionHand.MAIN_HAND);
        }
        require(helper, stone.getCount() == 3, "on the stand");
        stand.discard();
        helper.setBlock(AT, Blocks.FLOWER_POT);
        hands(player, new ItemStack(Items.POPPY), ItemStack.EMPTY);
        try (Subscription one = on(helper, hooks(helper).flowerPot(), e -> e.cancelled(true))) {
            use(helper, player);
        }
        require(helper, helper.getBlockState(AT).is(Blocks.FLOWER_POT), "planted");
        helper.setBlock(AT, Blocks.LECTERN.defaultBlockState());
        hands(player, new ItemStack(Items.WRITABLE_BOOK), ItemStack.EMPTY);
        try (Subscription one = on(helper, hooks(helper).lecternInsert(), e -> e.cancelled(true))) {
            use(helper, player);
        }
        require(helper, !helper.getBlockState(AT).getValue(LecternBlock.HAS_BOOK), "placed");
        player.containerMenu = player.inventoryMenu;
        finish(helper, player);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anEditedMapLeavesNoMarkerInAFrame(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ItemFrame frame = frame(helper);
        BlockPos at = helper.absolutePos(AT);
        ItemStack map =
                MapItem.create(helper.getLevel(), at.getX(), at.getZ(), (byte) 0, true, false);
        MapItemSavedData data = MapItem.getSavedData(map, helper.getLevel());
        for (int rotate = 0; rotate < 2; rotate++) {
            frame.setItem(map.copy());
            data.tickCarriedBy(player, frame.getItem());
            require(helper, markers(helper, data) == 1, "no marker to begin with");
            try (Subscription one =
                    on(
                            helper,
                            hooks(helper).frame(),
                            e -> e.item(ItemSnapshot.of("minecraft:apple", 1)))) {
                if (rotate == 0) {
                    frame.interact(player, InteractionHand.MAIN_HAND);
                } else {
                    frame.hurt(helper.getLevel().damageSources().playerAttack(player), 1);
                }
            }
            require(
                    helper,
                    markers(helper, data) == 0,
                    (rotate == 0 ? "rotate" : "remove") + " left the marker");
        }
        frame.discard();
        finish(helper, player);
    }

    private static int markers(GameTestHelper helper, MapItemSavedData data) {
        return data.save(new CompoundTag(), helper.getLevel().registryAccess())
                .getList("frames", 10)
                .size();
    }

    private static InteractionResult click(
            GameTestHelper helper, ServerPlayer player, InteractionHand hand) {
        return player.gameMode.useItemOn(
                player, helper.getLevel(), player.getItemInHand(hand), hand, hit(helper));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aBookGoesOnALecternAsAllowed(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        helper.setBlock(AT, Blocks.LECTERN.defaultBlockState());
        ItemStack book = new ItemStack(Items.WRITABLE_BOOK);
        hands(player, book, ItemStack.EMPTY);
        List<LecternInsert> seen = new ArrayList<>();
        try (Subscription one =
                on(
                        helper,
                        hooks(helper).lecternInsert(),
                        e -> {
                            seen.add(e);
                            e.cancelled(true);
                        })) {
            use(helper, player);
        }
        require(helper, seen.size() == 1, "asked " + seen.size());
        require(helper, !helper.getBlockState(AT).getValue(LecternBlock.HAS_BOOK), "placed");
        require(helper, player.getMainHandItem() == book && book.getCount() == 1, "paid");
        try (Subscription one = on(helper, hooks(helper).lecternInsert(), e -> kick(player))) {
            use(helper, player);
        }
        int books =
                removed(helper, player, Items.WRITABLE_BOOK)
                        + (helper.getBlockState(AT).getValue(LecternBlock.HAS_BOOK) ? 1 : 0);
        require(helper, books == 1, "books " + books);
        helper.setBlock(AT, Blocks.AIR);
        helper.setBlock(AT, Blocks.LECTERN.defaultBlockState());
        ServerPlayer second = join(helper);
        hands(second, new ItemStack(Items.WRITABLE_BOOK), ItemStack.EMPTY);
        try (Subscription one =
                on(
                        helper,
                        hooks(helper).lecternInsert(),
                        e -> e.book(ItemSnapshot.of("minecraft:written_book", 1)))) {
            use(helper, second);
        }
        require(helper, lectern(helper).getBook().is(Items.WRITTEN_BOOK), "edit lost");
        require(helper, count(second, Items.WRITABLE_BOOK) == 0, "not paid");
        require(helper, count(second, Items.WRITTEN_BOOK) == 0, "a second book");
        leave(helper, second);
        finish(helper, player);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerThatBreaksTheLecternKeepsTheBook(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        helper.setBlock(AT, Blocks.LECTERN.defaultBlockState());
        ItemStack book = new ItemStack(Items.WRITABLE_BOOK);
        hands(player, book, ItemStack.EMPTY);
        try (Subscription one =
                on(
                        helper,
                        hooks(helper).lecternInsert(),
                        e -> helper.getLevel().destroyBlock(helper.absolutePos(AT), false))) {
            use(helper, player);
        }
        require(helper, player.getMainHandItem() == book && book.getCount() == 1, "paid");
        require(helper, helper.getBlockState(AT).isAir(), "the lectern came back");
        require(helper, lying(helper, Items.WRITABLE_BOOK) == 0, "a second book");
        finish(helper, player);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPageIsTurnedAsTheHandlerSays(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        helper.setBlock(AT, Blocks.LECTERN.defaultBlockState());
        ItemStack book = new ItemStack(Items.WRITABLE_BOOK);
        book.set(
                DataComponents.WRITABLE_BOOK_CONTENT,
                new net.minecraft.world.item.component.WritableBookContent(
                        List.of("a", "b", "c", "d").stream()
                                .map(net.minecraft.server.network.Filterable::passThrough)
                                .toList()));
        LecternBlock.tryPlaceBook(
                null, helper.getLevel(), helper.absolutePos(AT), helper.getBlockState(AT), book);
        LecternBlockEntity lectern = lectern(helper);
        AbstractContainerMenu menu = lectern.createMenu(1, player.getInventory(), player);
        player.containerMenu = menu;
        List<LecternPage> seen = new ArrayList<>();
        try (Subscription one =
                on(
                        helper,
                        hooks(helper).lecternPage(),
                        e -> {
                            seen.add(e);
                            e.cancelled(true);
                        })) {
            menu.clickMenuButton(player, 2);
        }
        require(helper, lectern.getPage() == 0, "turned after a refusal");
        require(
                helper,
                seen.size() == 1 && seen.get(0).oldPage() == 0 && seen.get(0).newPage() == 1,
                "asked");
        try (Subscription one = on(helper, hooks(helper).lecternPage(), e -> e.newPage(3))) {
            menu.clickMenuButton(player, 2);
        }
        require(helper, lectern.getPage() == 3, "page " + lectern.getPage());
        try (Subscription one = on(helper, hooks(helper).lecternPage(), seen::add)) {
            menu.clickMenuButton(player, 1);
            require(helper, lectern.getPage() == 2, "back");
            // A jump to a page is not reported, as on Paper.
            menu.clickMenuButton(player, 100);
        }
        require(helper, seen.size() == 2, "asked " + seen.size());
        player.containerMenu = player.inventoryMenu;
        finish(helper, player);
    }

    @GameTest(template = "empty", batch = BOOK_BATCH, timeoutTicks = 100)
    public static void aBookIsSavedAndSignedAsTheHandlerSays(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ServerPlayer signer = join(helper);
        ServerPlayer kicked = join(helper);
        ItemStack book = new ItemStack(Items.WRITABLE_BOOK);
        ItemStack signed = new ItemStack(Items.WRITABLE_BOOK);
        ItemStack lost = new ItemStack(Items.WRITABLE_BOOK);
        player.getInventory().setItem(2, book);
        signer.getInventory().setItem(40, signed);
        kicked.getInventory().setItem(0, lost);
        List<BookEdit> seen = new ArrayList<>();
        Subscription one =
                on(
                        helper,
                        hooks(helper).editBook(),
                        e -> {
                            seen.add(e);
                            if (e.slot() == 0) {
                                kick(kicked);
                            } else if (!e.signing()) {
                                e.cancelled(true);
                            }
                        });
        edit(player, 2, Optional.empty());
        edit(signer, 40, Optional.of("Title"));
        edit(kicked, 0, Optional.empty());
        helper.startSequence()
                .thenWaitUntil(() -> require(helper, seen.size() == 3, "asked " + seen.size()))
                .thenIdle(2)
                .thenExecute(() -> {
                    one.close();
                    require(
                            helper,
                            !book.has(DataComponents.WRITTEN_BOOK_CONTENT) && pages(book) == 0,
                            "saved after a refusal");
                    ItemStack written = signer.getInventory().getItem(40);
                    require(helper, written.is(Items.WRITTEN_BOOK), "not signed");
                    require(helper, count(signer, Items.WRITABLE_BOOK) == 0, "a second");
                    require(helper, count(signer, Items.WRITTEN_BOOK) == 1, "books");
                    int kept = removed(helper, kicked, Items.WRITABLE_BOOK);
                    require(helper, kept == 1, "books of the kicked player " + kept);
                    require(
                            helper,
                            seen.stream().anyMatch(e -> e.slot() == -1 && e.signing()),
                            "the off hand is slot -1");
                    leave(helper, signer);
                    finish(helper, player);
                });
    }

    /** What was written to the player's client, flushed. */
    private static java.util.Queue<Object> sent(ServerPlayer player) {
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.getConnection().channel();
        channel.runPendingTasks();
        channel.flushOutbound();
        return channel.outboundMessages();
    }

    private static void requireSent(GameTestHelper helper, ServerPlayer player, Class<?> packet) {
        require(
                helper,
                sent(player).stream().anyMatch(packet::isInstance),
                "not sent: " + packet.getSimpleName() + " of " + sent(player));
    }

    private static int pages(ItemStack book) {
        var content = book.get(DataComponents.WRITABLE_BOOK_CONTENT);
        return content == null ? 0 : content.pages().size();
    }

    private static void edit(ServerPlayer player, int slot, Optional<String> title) {
        player.connection.handleEditBook(
                new ServerboundEditBookPacket(slot, List.of("one page"), title));
    }

    private static ItemUseHooks hooks(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.hooks().items();
    }

    private static <T> Subscription on(
            GameTestHelper helper, HookPoint<T> hook, Consumer<T> handler) {
        return hook.subscribe(handler);
    }

    private static void swap(ServerPlayer player) {
        player.connection.handlePlayerAction(
                new ServerboundPlayerActionPacket(
                        ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND,
                        BlockPos.ZERO,
                        Direction.DOWN));
    }

    private static void pick(ServerPlayer player, int slot) {
        var buffer = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        buffer.writeVarInt(slot);
        player.connection.handlePickItem(ServerboundPickItemPacket.STREAM_CODEC.decode(buffer));
    }

    private static void hands(ServerPlayer player, ItemStack main, ItemStack off) {
        player.setItemInHand(InteractionHand.MAIN_HAND, main);
        player.setItemInHand(InteractionHand.OFF_HAND, off);
    }

    private static void use(GameTestHelper helper, ServerPlayer player) {
        helper.getBlockState(AT)
                .useItemOn(
                        player.getMainHandItem(),
                        helper.getLevel(),
                        player,
                        InteractionHand.MAIN_HAND,
                        hit(helper));
    }

    private static void take(GameTestHelper helper, ServerPlayer player) {
        helper.getBlockState(AT).useWithoutItem(helper.getLevel(), player, hit(helper));
    }

    private static BlockHitResult hit(GameTestHelper helper) {
        BlockPos pos = helper.absolutePos(AT);
        return new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
    }

    private static LecternBlockEntity lectern(GameTestHelper helper) {
        return (LecternBlockEntity) helper.getLevel().getBlockEntity(helper.absolutePos(AT));
    }

    private static ItemFrame frame(GameTestHelper helper) {
        helper.setBlock(AT.north(), Blocks.STONE);
        ItemFrame frame = new ItemFrame(helper.getLevel(), helper.absolutePos(AT), Direction.SOUTH);
        helper.getLevel().addFreshEntity(frame);
        return frame;
    }

    private static int count(ServerPlayer player, Item item) {
        return player.getInventory().countItem(item);
    }

    private static int lying(GameTestHelper helper, Item item) {
        return drops(helper).stream()
                .filter(drop -> drop.getItem().is(item))
                .mapToInt(drop -> drop.getItem().getCount())
                .sum();
    }

    private static List<ItemEntity> drops(GameTestHelper helper) {
        return helper.getLevel()
                .getEntitiesOfClass(ItemEntity.class, new AABB(helper.absolutePos(AT)).inflate(3));
    }

    private static void kick(ServerPlayer player) {
        player.connection.disconnect(Component.literal("kicked"));
    }

    private static ServerPlayer join(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-hi-" + id.toString().substring(0, 8)), false);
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
        player.getInventory().clearContent();
        player.setPos(Vec3.atBottomCenterOf(helper.absolutePos(AT.south())));
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        if (helper.getLevel().getServer().getPlayerList().getPlayers().contains(player)) {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    private static void finish(GameTestHelper helper, ServerPlayer player) {
        leave(helper, player);
        helper.setBlock(AT, Blocks.AIR);
        helper.setBlock(AT.north(), Blocks.AIR);
        drops(helper).forEach(ItemEntity::discard);
        helper.succeed();
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}

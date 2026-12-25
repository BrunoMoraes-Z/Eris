// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundOpenBookPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** In-game tests of ADR-022 Amendment H: {@code PlayerBridge#openBook}. */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class OpenBookGameTests {

    private static final String CONTENT = "minecraft:written_book_content";

    private OpenBookGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ServerPlayer mockPlayer(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-ob-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.moveTo(0, 100, 0);
        return player;
    }

    private static void removePlayer(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    /** Every packet a mock player's connection was sent since the last call. */
    private static List<Packet<?>> sent(ServerPlayer player) {
        List<Packet<?>> out = new ArrayList<>();
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.getConnection().channel();
        channel.runPendingTasks();
        channel.flush();
        Object packet;
        while ((packet = channel.readOutbound()) != null) {
            if (packet instanceof ClientboundBundlePacket bundle) {
                bundle.subPackets().forEach(out::add);
            } else if (packet instanceof Packet<?> single) {
                out.add(single);
            }
        }
        return out;
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static PlayerBridge wrapped(GameTestHelper helper, ServerPlayer player) {
        return bridge(helper).player(player.getUUID()).orElseThrow();
    }

    private static ItemStack nativeBook() {
        ItemStack stack = new ItemStack(Items.WRITTEN_BOOK);
        stack.set(
                DataComponents.WRITTEN_BOOK_CONTENT,
                new WrittenBookContent(
                        Filterable.passThrough("Title"),
                        "Author",
                        0,
                        List.of(Filterable.passThrough(Component.literal("page one"))),
                        false));
        return stack;
    }

    /** A book as a plugin builds it: components only, no origin. */
    private static ItemSnapshot book(GameTestHelper helper) {
        return bridge(helper).itemCodec().snapshot(nativeBook()).withoutOrigin();
    }

    private static List<ItemStack> slots(ServerPlayer player) {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            out.add(player.getInventory().getItem(i));
        }
        return out;
    }

    /**
     * Opens the book and checks the three packets, that no slot object or content changed and that
     * a later broadcast has nothing to correct.
     */
    private static void openAndCheck(GameTestHelper helper, ServerPlayer player, String state) {
        PlayerBridge view = wrapped(helper, player);
        ItemSnapshot book = book(helper);
        AbstractContainerMenu open = player.containerMenu;
        player.inventoryMenu.broadcastChanges();
        open.broadcastChanges();
        List<ItemStack> objects = slots(player);
        List<ItemStack> copies = objects.stream().map(ItemStack::copy).toList();
        ItemStack hand = player.getMainHandItem();
        int count = hand.getCount();
        int stateId = player.inventoryMenu.getStateId();
        int slot = 36 + player.getInventory().selected;
        sent(player);

        view.openBook(book);

        List<Packet<?>> got = sent(player);
        require(helper, got.size() == 3, state + ": three packets, got " + got);
        require(
                helper,
                got.get(0) instanceof ClientboundContainerSetSlotPacket
                        && got.get(1) instanceof ClientboundOpenBookPacket
                        && got.get(2) instanceof ClientboundContainerSetSlotPacket,
                state + ": order " + got);
        ClientboundContainerSetSlotPacket show = (ClientboundContainerSetSlotPacket) got.get(0);
        ClientboundContainerSetSlotPacket restore = (ClientboundContainerSetSlotPacket) got.get(2);
        for (ClientboundContainerSetSlotPacket packet : List.of(show, restore)) {
            require(helper, packet.getContainerId() == 0, state + ": container");
            require(helper, packet.getSlot() == slot, state + ": slot " + packet.getSlot());
            require(helper, packet.getStateId() == stateId, state + ": state id");
        }
        require(
                helper,
                ItemStack.matches(show.getItem(), nativeBook()),
                state + ": book " + show.getItem());
        require(
                helper,
                ((ClientboundOpenBookPacket) got.get(1)).getHand() == InteractionHand.MAIN_HAND,
                state + ": main hand");
        require(
                helper,
                ItemStack.matches(restore.getItem(), hand),
                state + ": real item " + restore.getItem());

        require(helper, player.getMainHandItem() == hand, state + ": same hand object");
        require(helper, hand.getCount() == count, state + ": hand count");
        require(helper, player.containerMenu == open, state + ": same open menu");
        require(helper, player.inventoryMenu.getStateId() == stateId, state + ": state id kept");
        for (int i = 0; i < objects.size(); i++) {
            ItemStack now = player.getInventory().getItem(i);
            require(
                    helper,
                    now == objects.get(i) && ItemStack.matches(now, copies.get(i)),
                    state + ": inventory slot " + i);
        }
        player.inventoryMenu.broadcastChanges();
        open.broadcastChanges();
        List<Packet<?>> after = sent(player);
        require(helper, after.isEmpty(), state + ": broadcast sent " + after);
    }

    @GameTest(template = "empty")
    public static void openBookSendsThreePacketsToThisPlayerOnly(GameTestHelper helper) {
        ServerPlayer target = mockPlayer(helper);
        ServerPlayer other = mockPlayer(helper);
        try {
            target.getInventory().setItem(0, new ItemStack(Items.DIAMOND, 64));
            sent(other);
            openAndCheck(helper, target, "full hand");
            // Server-wide chat (the diamond advancement) may reach it, so only these count.
            require(
                    helper,
                    sent(other).stream()
                            .noneMatch(packet ->
                                    packet instanceof ClientboundContainerSetSlotPacket
                                            || packet instanceof ClientboundOpenBookPacket),
                    "the other player gets no book packet");
        } finally {
            removePlayer(helper, target);
            removePlayer(helper, other);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void openBookKeepsEmptyHandSelectedSlotAndOpenChest(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        try {
            openAndCheck(helper, player, "empty hand");

            player.getInventory().setItem(0, new ItemStack(Items.DIRT, 3));
            player.getInventory().setItem(5, new ItemStack(Items.EMERALD, 7));
            player.getInventory().selected = 5;
            openAndCheck(helper, player, "selected slot 5");

            SimpleContainer chest = new SimpleContainer(27);
            chest.setItem(0, new ItemStack(Items.APPLE, 2));
            player.openMenu(
                    new SimpleMenuProvider(
                            (id, inventory, who) -> ChestMenu.threeRows(id, inventory, chest),
                            Component.literal("chest")));
            require(helper, player.containerMenu != player.inventoryMenu, "the chest is open");
            openAndCheck(helper, player, "open chest");
            require(helper, chest.getItem(0).getCount() == 2, "chest untouched");
        } finally {
            removePlayer(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void openBookRefusesNonBooksAndBadComponents(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        try {
            PlayerBridge view = wrapped(helper, player);
            ItemSnapshot book = book(helper);
            List<ItemSnapshot> bad =
                    List.of(
                            ItemSnapshot.of("minecraft:stone", 1),
                            ItemSnapshot.of("minecraft:writable_book", 1),
                            ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0),
                            ItemSnapshot.of("Not A Key", 1),
                            book.withComponent(CONTENT, "{title:1}"),
                            book.withComponent(CONTENT, "{"),
                            book.withComponent("eris:no_such_component", "1"),
                            new ItemSnapshot(
                                    "minecraft:written_book",
                                    1,
                                    Map.of(),
                                    Set.of("Not A Key"),
                                    null));
            sent(player);
            for (ItemSnapshot snapshot : bad) {
                Throwable thrown = null;
                try {
                    view.openBook(snapshot);
                } catch (Throwable t) {
                    thrown = t;
                }
                require(
                        helper,
                        thrown instanceof IllegalArgumentException,
                        snapshot + " threw " + thrown);
                require(helper, sent(player).isEmpty(), "nothing sent for " + snapshot);
            }
        } finally {
            removePlayer(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void openBookRefusesToRunOffTheServerThread(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        try {
            PlayerBridge view = wrapped(helper, player);
            ItemSnapshot book = book(helper);
            sent(player);
            AtomicReference<Throwable> thrown = new AtomicReference<>();
            Thread thread =
                    new Thread(
                            () -> {
                                try {
                                    view.openBook(book);
                                } catch (Throwable t) {
                                    thrown.set(t);
                                }
                            },
                            "eris-ob-offthread");
            thread.start();
            thread.join(10_000);
            require(
                    helper,
                    thrown.get() instanceof IllegalStateException,
                    "off-thread: " + thrown.get());
            require(helper, sent(player).isEmpty(), "no packet was sent");
        } catch (InterruptedException e) {
            helper.fail("interrupted");
        } finally {
            removePlayer(helper, player);
        }
        helper.succeed();
    }
}

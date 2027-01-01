// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import com.destroystokyo.paper.event.player.PlayerArmorChangeEvent;
import dev.brms.eris.bridge.ArmorChange;
import dev.brms.eris.bridge.BookEdit;
import dev.brms.eris.bridge.EquipmentSlotKind;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.PickItem;
import dev.brms.eris.bridge.SwapHands;
import io.papermc.paper.event.player.PlayerPickItemEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerEditBookEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HandItemEventsTest {

    private static final ItemSnapshot STONE = ItemSnapshot.of("minecraft:stone", 3);
    private static final ItemSnapshot DIRT = ItemSnapshot.of("minecraft:dirt", 1);

    private interface Body {
        void run(FakeBridge bridge, FakeBridge.FakePlayer player) throws Exception;
    }

    private void run(Path tmp, Body body) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        FakeBridge bridge = new FakeBridge();
        try (PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();
            body.run(bridge, new FakeBridge.FakePlayer("Probe"));
        }
    }

    private static <E extends Event> void listen(Class<E> type, Consumer<E> handler) {
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        new Listener() {},
                        EventPriority.NORMAL,
                        (listener, event) -> handler.accept(type.cast(event)),
                        Bukkit.getPluginManager().getPlugin("Hello"));
    }

    @Test
    void anUntouchedSwapKeepsTheGivenItemsAndAnEditedOneGivesTheNewOne(@TempDir Path tmp)
            throws Exception {
        run(
                tmp,
                (bridge, player) -> {
                    var hook = bridge.blocks.adr071.itemsSwapHands;
                    assertThat(hook.hasSubscribers()).isFalse();
                    List<PlayerSwapHandItemsEvent> seen = new ArrayList<>();
                    listen(
                            PlayerSwapHandItemsEvent.class,
                            event -> {
                                seen.add(event);
                                if (seen.size() == 2) {
                                    event.setOffHandItem(new ItemStack(Material.APPLE, 2));
                                    event.setCancelled(true);
                                }
                            });

                    SwapHands quiet = new SwapHands(player, STONE, DIRT);
                    hook.fire(quiet);
                    assertThat(seen.get(0).getMainHandItem().getType()).isEqualTo(Material.STONE);
                    assertThat(seen.get(0).getOffHandItem().getType()).isEqualTo(Material.DIRT);
                    assertThat(quiet.mainHand()).isSameAs(STONE);
                    assertThat(quiet.offHand()).isSameAs(DIRT);
                    assertThat(quiet.cancelled()).isFalse();

                    SwapHands edited = new SwapHands(player, STONE, DIRT);
                    hook.fire(edited);
                    assertThat(edited.mainHand()).isSameAs(STONE);
                    assertThat(edited.offHand().typeKey()).isEqualTo("minecraft:apple");
                    assertThat(edited.offHand().count()).isEqualTo(2);
                    assertThat(edited.cancelled()).isTrue();
                });
    }

    @Test
    void thePickedSlotsAreThoseAHandlerLeaves(@TempDir Path tmp) throws Exception {
        run(
                tmp,
                (bridge, player) -> {
                    listen(
                            PlayerPickItemEvent.class,
                            event -> {
                                assertThat(event.getTargetSlot()).isEqualTo(2);
                                assertThat(event.getSourceSlot()).isEqualTo(20);
                                event.setTargetSlot(5);
                                event.setSourceSlot(21);
                            });
                    PickItem pick = new PickItem(player, 2, 20);
                    bridge.blocks.adr071.itemsPickItem.fire(pick);
                    assertThat(pick.targetSlot()).isEqualTo(5);
                    assertThat(pick.sourceSlot()).isEqualTo(21);
                });
    }

    @Test
    void anArmourChangeNamesTheSlot(@TempDir Path tmp) throws Exception {
        run(
                tmp,
                (bridge, player) -> {
                    List<PlayerArmorChangeEvent> seen = new ArrayList<>();
                    listen(PlayerArmorChangeEvent.class, seen::add);
                    bridge.blocks.adr071.itemsArmorChange.fire(
                            new ArmorChange(player, EquipmentSlotKind.HEAD, DIRT, STONE));
                    assertThat(seen).hasSize(1);
                    assertThat(seen.get(0).getSlotType())
                            .isEqualTo(PlayerArmorChangeEvent.SlotType.HEAD);
                    assertThat(seen.get(0).getOldItem().getType()).isEqualTo(Material.DIRT);
                    assertThat(seen.get(0).getNewItem().getType()).isEqualTo(Material.STONE);
                });
    }

    @Test
    @SuppressWarnings("deprecation") // getSlot and setPages: what older plugins call
    void aBookIsRebuiltOnlyWhenAHandlerChangesIt(@TempDir Path tmp) throws Exception {
        run(
                tmp,
                (bridge, player) -> {
                    var hook = bridge.blocks.adr071.itemsEditBook;
                    List<Integer> calls = new ArrayList<>();
                    listen(
                            PlayerEditBookEvent.class,
                            event -> {
                                calls.add(event.getSlot());
                                if (calls.size() == 2) {
                                    BookMeta meta = event.getNewBookMeta();
                                    meta.setPages("changed");
                                    event.setNewBookMeta(meta);
                                }
                                if (calls.size() == 3) {
                                    event.setSigning(true);
                                }
                            });
                    ItemSnapshot book = ItemSnapshot.of("minecraft:writable_book", 1);

                    BookEdit quiet = new BookEdit(player, -1, book, book, false);
                    hook.fire(quiet);
                    assertThat(quiet.current()).isSameAs(book);
                    assertThat(quiet.signing()).isFalse();

                    BookEdit paged = new BookEdit(player, 3, book, book, false);
                    hook.fire(paged);
                    assertThat(paged.current().set())
                            .containsKey("minecraft:writable_book_content");
                    assertThat(paged.current().set().values().toString()).contains("changed");

                    BookEdit signed = new BookEdit(player, 3, book, paged.current(), false);
                    hook.fire(signed);
                    assertThat(signed.signing()).isTrue();
                    assertThat(signed.current().typeKey()).isEqualTo("minecraft:written_book");
                    assertThat(signed.current().set())
                            .containsKey("minecraft:written_book_content")
                            .doesNotContainKey("minecraft:writable_book_content");
                    assertThat(calls).containsExactly(-1, 3, 3);
                });
    }
}

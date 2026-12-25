// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.DeathDrops;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.bridge.PlayerDeath;
import dev.brms.eris.bridge.PlayerQuit;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Collections;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * What a stack taken from an inventory does (ADR-049 section 2 and the rows of its differential
 * test), over fake stack objects. A plugin-made inventory and a player's. {@link
 * InventoryViewFacadeTest} runs every row again with the stacks of a CraftBukkit facade.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings("deprecation")
class InventoryViewTest {

    private static final ItemSnapshot DIAMONDS = ItemSnapshot.of("minecraft:diamond", 5);
    private static final ItemSnapshot STICKS = ItemSnapshot.of("minecraft:stick", 16);
    private static final ItemSnapshot NAMED =
            DIAMONDS.withComponent("minecraft:custom_name", "'gem'");
    private static final ItemSnapshot DAMAGED =
            ItemSnapshot.of("minecraft:diamond_sword", 1).withComponent("minecraft:damage", "7");

    final FakeBridge game = new FakeBridge();
    PaperBinding binding;
    private final Listener marker = new Listener() {};
    private int players;
    private Inventory chest;
    private FakeSlots slots;

    PaperBinding binding(Path tmp) throws IOException {
        return new PaperBinding(
                game,
                getClass().getClassLoader(),
                Files.createDirectories(tmp.resolve("plugins")),
                System.getLogger("eris-test"));
    }

    @BeforeAll
    void start(@TempDir Path tmp) throws Exception {
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                Files.createDirectories(tmp.resolve("plugins")).resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        binding = binding(tmp);
        binding.start();
    }

    @AfterEach
    void forgetListeners() {
        HandlerList.unregisterAll(marker);
        binding.reconcileHooks();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    @BeforeEach
    void fill() {
        chest = Bukkit.createInventory(null, 9);
        slots = ((FakeItems.FakeInventory) ((ErisInventory) chest).bridge()).slots();
        slots.set(0, DIAMONDS);
        slots.set(1, STICKS);
    }

    private FakeBridge.FakePlayer fake() {
        return game.connect("Viewer" + players++);
    }

    private static Player player(FakeBridge.FakePlayer fake) {
        return Bukkit.getPlayer(fake.uuid());
    }

    private static FakeSlots slotsOf(FakeBridge.FakePlayer fake) {
        return ((FakeItems.FakeInventory) fake.inventory()).slots();
    }

    private static void holds(ItemStack view, Material type, int amount) {
        assertThat(view.getType()).isEqualTo(type);
        assertThat(view.getAmount()).isEqualTo(amount);
        assertThat(view.isEmpty()).isEqualTo(amount == 0);
    }

    private void slot(int slot, ItemSnapshot expected) {
        assertThat(slots.get(slot)).isEqualTo(expected);
    }

    private static ItemSnapshot empty() {
        return FakeStack.empty();
    }

    // --- restore, swap, move -----------------------------------------------------------------

    @Test
    void savedContentsSurviveClearAndComeBack() {
        slots.set(0, NAMED);
        slots.set(2, DAMAGED);

        ItemStack[] saved = chest.getContents();
        chest.clear();
        holds(saved[0], Material.DIAMOND, 5);
        chest.setContents(saved);

        slot(0, NAMED);
        slot(1, STICKS);
        slot(2, DAMAGED);
        slot(3, empty());
    }

    @Test
    void twoStacksSwap() {
        ItemStack first = chest.getItem(0);
        ItemStack second = chest.getItem(1);
        chest.setItem(0, second);
        chest.setItem(1, first);

        slot(0, STICKS);
        slot(1, DIAMONDS);
        holds(first, Material.DIAMOND, 5);
        holds(second, Material.STICK, 16);
    }

    @Test
    void aStackMovesToAnotherSlot() {
        ItemStack held = chest.getItem(0);
        chest.setItem(0, null);
        chest.setItem(4, held);

        slot(0, empty());
        slot(4, DIAMONDS);
        holds(held, Material.DIAMOND, 5);
    }

    @Test
    void namedAndDamagedStacksSwapAndMove() {
        slots.set(0, NAMED);
        slots.set(1, DAMAGED);
        ItemStack first = chest.getItem(0);
        ItemStack second = chest.getItem(1);
        chest.setItem(0, second);
        chest.setItem(1, first);
        slot(0, DAMAGED);
        slot(1, NAMED);

        ItemStack moved = chest.getItem(0);
        chest.setItem(0, null);
        chest.setItem(4, moved);
        slot(0, empty());
        slot(4, DAMAGED);
    }

    @Test
    void anArenaKitDoesNotChangeTheSavedStacks() {
        ItemStack[] saved = chest.getContents();
        chest.clear();
        chest.addItem(new ItemStack(Material.DIAMOND, 2), new ItemStack(Material.STONE, 3));
        // The game uses and moves the kit.
        slots.object(0).count(1);
        slots.put(7, slots.object(1));
        slots.put(1, null);
        chest.clear();
        chest.setContents(saved);

        slot(0, DIAMONDS);
        slot(1, STICKS);
        slot(7, empty());
    }

    @Test
    void sortingTheContentsKeepsEveryStack() {
        ItemStack[] contents = chest.getContents();
        Arrays.sort(
                contents,
                Collections.reverseOrder(
                        java.util.Comparator.comparingInt(
                                (ItemStack s) -> s == null ? -1 : s.getAmount())));
        chest.setContents(contents);

        slot(0, STICKS);
        slot(1, DIAMONDS);
    }

    // --- writing through a view ----------------------------------------------------------------

    @Test
    void writesThroughAViewChangeTheSlotInPlace() {
        FakeStack object = slots.object(0);
        ItemStack view = chest.getItem(0);

        view.setAmount(3);
        ItemMeta meta = view.getItemMeta();
        meta.setDisplayName("gem");
        view.setItemMeta(meta);
        view.editMeta(m -> m.setUnbreakable(true));

        assertThat(slots.object(0)).isSameAs(object);
        assertThat(slots.get(0).count()).isEqualTo(3);
        assertThat(slots.get(0).set()).containsKey("minecraft:custom_name");
        assertThat(slots.get(0).set()).containsKey("minecraft:unbreakable");
    }

    @Test
    void twoViewsOfASlotShowTheSameStack() {
        ItemStack one = chest.getItem(0);
        ItemStack two = chest.getContents()[0];
        one.setAmount(2);

        holds(two, Material.DIAMOND, 2);
        slot(0, DIAMONDS.withCount(2));
    }

    @Test
    void aViewOfAReplacedStackDoesNotReachTheSlot() {
        ItemStack view = chest.getItem(0);
        chest.setItem(0, new ItemStack(Material.STONE, 7));
        view.setAmount(1);

        holds(view, Material.DIAMOND, 1);
        slot(0, ItemSnapshot.of("minecraft:stone", 7));
    }

    @Test
    void aStackSetIntoItsOwnSlotLeavesTheOlderViewBehind() {
        ItemStack view = chest.getItem(0);
        chest.setItem(0, chest.getItem(0));
        chest.setContents(chest.getContents());
        chest.setItem(1, chest.getItem(0));
        view.setAmount(1);

        holds(view, Material.DIAMOND, 1);
        slot(0, DIAMONDS);
        slot(1, DIAMONDS);
    }

    @Test
    void aViewShowsWhatTheGameDoesToTheObjectAndKeepsItWhenTheSlotIsEmptied() {
        ItemStack view = chest.getItem(0);
        FakeStack object = slots.object(0);
        object.count(2);
        holds(view, Material.DIAMOND, 2);
        slots.put(4, object);
        slots.put(0, null);
        view.setAmount(4);
        slot(4, DIAMONDS.withCount(4));

        slots.put(4, null);
        holds(view, Material.DIAMOND, 4);
    }

    // --- addItem and removeItem ------------------------------------------------------------------

    @Test
    void aPartialAddItemShowsInAnOlderViewWhichIsThenDetached() {
        ItemStack view = chest.getItem(0);
        chest.addItem(new ItemStack(Material.DIAMOND, 3));
        holds(view, Material.DIAMOND, 8);
        view.setAmount(1);

        slot(0, DIAMONDS.withCount(8));
    }

    @Test
    void aPartialRemoveItemShowsInAnOlderViewWhichIsThenDetached() {
        ItemStack view = chest.getItem(0);
        chest.removeItem(new ItemStack(Material.DIAMOND, 2));
        holds(view, Material.DIAMOND, 3);
        view.setAmount(1);

        slot(0, DIAMONDS.withCount(3));
    }

    @Test
    void removingAWholeStackLeavesItInTheView() {
        ItemStack view = chest.getItem(0);
        chest.removeItem(new ItemStack(Material.DIAMOND, 5));

        slot(0, empty());
        holds(view, Material.DIAMOND, 5);
    }

    // --- partial changes in the death event (ADR-049 section 5) -------------------------------

    /** When the listener reads the drop list: not at all, before the changes or after them. */
    enum ListRead {
        NEVER,
        BEFORE,
        AFTER
    }

    /**
     * A real player with 5 diamonds dies and {@code change} runs on their inventory in the event.
     * Returns the count of the diamonds that fall.
     */
    private int drops(ListRead read, Consumer<PlayerInventory> change) {
        FakeBridge.FakePlayer fake = fake();
        slotsOf(fake).set(0, DIAMONDS);
        LiveStack recorded = fake.inventory().live(0);
        DeathDrops drops = new DeathDrops(1, index -> DIAMONDS, index -> recorded);
        Bukkit.getPluginManager()
                .registerEvent(
                        PlayerDeathEvent.class,
                        marker,
                        EventPriority.NORMAL,
                        (listener, event) -> {
                            PlayerDeathEvent death = (PlayerDeathEvent) event;
                            if (read == ListRead.BEFORE) {
                                death.getDrops().get(0);
                            }
                            change.accept(death.getEntity().getInventory());
                            if (read == ListRead.AFTER) {
                                death.getDrops().get(0);
                            }
                        },
                        Bukkit.getPluginManager().getPlugin("Hello"));
        game.playerDeath.fire(
                new PlayerDeath(fake, "minecraft:fall", Optional.empty(), drops, false));
        if (drops.isRemoved(0)) {
            return 0;
        }
        assertThat(drops.addedItems()).isEmpty();
        ItemSnapshot replaced = drops.replacement(0);
        return replaced == null ? DIAMONDS.count() : replaced.count();
    }

    private static ItemStack diamonds(int amount) {
        return new ItemStack(Material.DIAMOND, amount);
    }

    @ParameterizedTest
    @EnumSource
    void twoPartialRemovalsBothReachTheDrop(ListRead read) {
        int fallen =
                drops(
                        read,
                        inventory -> {
                            inventory.removeItem(diamonds(2));
                            inventory.removeItem(diamonds(2));
                        });
        assertThat(fallen).isEqualTo(1);
    }

    @ParameterizedTest
    @EnumSource
    void aPartialRemovalAndAdditionLoseNothing(ListRead read) {
        int fallen =
                drops(
                        read,
                        inventory -> {
                            inventory.removeItem(diamonds(2));
                            inventory.addItem(diamonds(2));
                        });
        assertThat(fallen).isEqualTo(5);
    }

    @ParameterizedTest
    @EnumSource
    void twoPartialAdditionsBothReachTheDrop(ListRead read) {
        int fallen =
                drops(
                        read,
                        inventory -> {
                            inventory.addItem(diamonds(2));
                            inventory.addItem(diamonds(2));
                        });
        assertThat(fallen).isEqualTo(9);
    }

    @ParameterizedTest
    @EnumSource
    void takingTheWholeRestLeavesTheDrop(ListRead read) {
        int fallen =
                drops(
                        read,
                        inventory -> {
                            inventory.removeItem(diamonds(3));
                            inventory.removeItem(diamonds(2));
                            assertThat(inventory.getItem(0)).isNull();
                        });
        assertThat(fallen).isEqualTo(2);
    }

    @ParameterizedTest
    @EnumSource
    void aViewStoredBetweenTwoChangesKeepsItsContentAfterTheEvent(ListRead read) {
        ItemStack[] stored = new ItemStack[1];
        FakeSlots[] died = new FakeSlots[1];
        drops(
                read,
                inventory -> {
                    inventory.removeItem(diamonds(2));
                    stored[0] = inventory.getItem(0);
                    inventory.removeItem(diamonds(2));
                    died[0] =
                            ((FakeItems.FakeInventory) ((ErisInventory) inventory).bridge())
                                    .slots();
                });
        // The platform drops the slot's own object and a pickup or merge changes it.
        died[0].object(0).count(40);

        holds(stored[0], Material.DIAMOND, 1);
    }

    @Test
    void outsideTheEventAPartialChangeLeavesTheOlderViewBehind() {
        drops(ListRead.NEVER, inventory -> {});
        FakeBridge.FakePlayer fake = fake();
        slotsOf(fake).set(0, DIAMONDS);
        PlayerInventory inventory = player(fake).getInventory();
        ItemStack view = inventory.getItem(0);

        inventory.removeItem(diamonds(2));
        inventory.removeItem(diamonds(2));

        holds(view, Material.DIAMOND, 3);
        assertThat(slotsOf(fake).get(0)).isEqualTo(DIAMONDS.withCount(1));
    }

    // --- zero and back, types ----------------------------------------------------------------

    @Test
    void anEmptiedViewComesBack() {
        ItemStack view = chest.getItem(0);
        view.setAmount(0);
        holds(view, Material.AIR, 0);
        slot(0, empty());
        assertThat(chest.getItem(0)).isNull();
        assertThat(chest.getContents()[0]).isNull();
        view.setAmount(-3);
        view.setType(Material.STONE);
        holds(view, Material.AIR, 0);
        slot(0, empty());

        view.setAmount(5);
        holds(view, Material.DIAMOND, 5);
        slot(0, DIAMONDS);
    }

    @Test
    void anotherTypeTakesThePlaceOfTheOldStack() {
        ItemStack view = chest.getItem(0);
        ItemStack other = chest.getItem(0);
        view.setType(Material.STONE);

        holds(view, Material.STONE, 5);
        holds(other, Material.DIAMOND, 5);
        slot(0, ItemSnapshot.of("minecraft:stone", 5));
        view.setAmount(2);
        slot(0, ItemSnapshot.of("minecraft:stone", 2));
    }

    @Test
    void settingAirEmptiesTheViewAndNotTheSlot() {
        ItemStack view = chest.getItem(0);
        view.setType(Material.AIR);
        holds(view, Material.AIR, 0);
        slot(0, DIAMONDS);

        view.setAmount(5);
        holds(view, Material.AIR, 0);
        view.setType(Material.STONE);
        holds(view, Material.STONE, 1);
        slot(0, DIAMONDS);
    }

    @Test
    void anEmptyHandIsAStackOfItsOwn() {
        FakeBridge.FakePlayer fake = fake();
        PlayerInventory inventory = player(fake).getInventory();
        for (ItemStack hand :
                new ItemStack[] {
                    inventory.getItemInMainHand(),
                    inventory.getItemInOffHand(),
                    inventory.getItem(EquipmentSlot.HAND),
                    inventory.getItem(EquipmentSlot.OFF_HAND),
                    inventory.getItem(EquipmentSlot.HEAD)
                }) {
            holds(hand, Material.AIR, 0);
            hand.setAmount(3);
            holds(hand, Material.AIR, 0);
            hand.setType(Material.STONE);
            holds(hand, Material.STONE, 1);
        }
        for (int i = 0; i < 41; i++) {
            assertThat(slotsOf(fake).object(i)).isNull();
        }
        assertThat(inventory.getHelmet()).isNull();
        assertThat(inventory.getItem(0)).isNull();
        assertThat(ItemStack.empty().isEmpty()).isTrue();
    }

    @Test
    void aFullHandIsAViewOfItsStack() {
        FakeBridge.FakePlayer fake = fake();
        slotsOf(fake).set(0, DIAMONDS);
        slotsOf(fake).set(40, STICKS);
        PlayerInventory inventory = player(fake).getInventory();

        inventory.getItemInMainHand().setAmount(2);
        inventory.getItemInOffHand().setAmount(3);

        assertThat(slotsOf(fake).get(0)).isEqualTo(DIAMONDS.withCount(2));
        assertThat(slotsOf(fake).get(40)).isEqualTo(STICKS.withCount(3));
    }

    @Test
    void staffModeRestoresTheInventoryAfterTheyLeaveAndJoinAgain() {
        FakeBridge.FakePlayer fake = fake();
        ItemSnapshot helmet = ItemSnapshot.of("minecraft:stone", 1);
        slotsOf(fake).set(0, NAMED);
        slotsOf(fake).set(39, helmet);
        slotsOf(fake).set(40, STICKS);
        PlayerInventory inventory = player(fake).getInventory();

        ItemStack[] saved = inventory.getContents();
        ItemStack[] armor = inventory.getArmorContents();
        inventory.clear();
        inventory.addItem(new ItemStack(Material.DIAMOND, 64));
        leave(fake);

        holds(saved[0], Material.DIAMOND, 5);
        holds(armor[3], Material.STONE, 1);

        FakeBridge.FakePlayer again = game.connect(fake.name());
        PlayerInventory rejoined = player(again).getInventory();
        rejoined.clear();
        rejoined.setContents(saved);

        assertThat(slotsOf(again).get(0)).isEqualTo(NAMED);
        assertThat(slotsOf(again).get(39)).isEqualTo(helmet);
        assertThat(slotsOf(again).get(40)).isEqualTo(STICKS);
    }

    @Test
    void theViewsOfAPlayerWhoLeftKeepTheirContent() {
        FakeBridge.FakePlayer fake = fake();
        slotsOf(fake).set(0, DAMAGED);
        PlayerInventory inventory = player(fake).getInventory();
        ItemStack view = inventory.getItem(0);
        ItemStack hand = inventory.getItemInMainHand();
        ItemStack[] contents = inventory.getContents();

        leave(fake);

        holds(view, Material.DIAMOND_SWORD, 1);
        holds(hand, Material.DIAMOND_SWORD, 1);
        holds(contents[0], Material.DIAMOND_SWORD, 1);
        assertThat(view.hasItemMeta()).isTrue();
    }

    private void leave(FakeBridge.FakePlayer fake) {
        game.quit.fire(new PlayerQuit(fake));
        game.online.remove(fake);
    }

    @Test
    void theSlotsOfAllAreViews() {
        ItemStack byType = chest.all(Material.DIAMOND).get(0);
        ItemStack byStack = chest.all(new ItemStack(Material.STICK, 16)).get(1);
        ItemStack iterated = chest.iterator().next();
        assertThat(chest.all(new ItemStack(Material.AIR))).isEmpty();
        byType.setAmount(2);
        byStack.setAmount(3);

        holds(iterated, Material.DIAMOND, 2);
        slot(0, DIAMONDS.withCount(2));
        slot(1, STICKS.withCount(3));
    }

    // --- stacks a plugin made ------------------------------------------------------------------

    @Test
    void aPluginMadeStackKeepsItsContentAtZero() {
        ItemStack stack = new ItemStack(Material.DIAMOND, 3);
        stack.setAmount(0);
        holds(stack, Material.AIR, 0);
        holds(stack.clone(), Material.AIR, 0);
        chest.setItem(0, stack);
        slot(0, empty());
        stack.setType(Material.STONE);
        holds(stack, Material.AIR, 0);
        stack.setAmount(5);
        holds(stack, Material.DIAMOND, 5);

        stack.setType(Material.AIR);
        stack.setAmount(5);
        holds(stack, Material.AIR, 0);
        ItemStack air = new ItemStack(Material.AIR);
        air.setAmount(5);
        holds(air, Material.AIR, 0);
    }

    // --- threads -------------------------------------------------------------------------------

    @Test
    void aStoredArrayIsReadOnAnotherThreadAndWritesThrowThere() {
        ItemStack[] saved = chest.getContents();
        CompletableFuture.runAsync(
                        () -> {
                            holds(saved[0], Material.DIAMOND, 5);
                            assertThat(saved[1].clone().getAmount()).isEqualTo(16);
                            assertThatThrownBy(() -> saved[0].setAmount(1))
                                    .hasMessage("Asynchronous item write!");
                        })
                .join();
        slot(0, DIAMONDS);
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.MenuResult;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MenuMixinSupport;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AnvilUpdateEvent;
import net.neoforged.neoforge.event.GrindstoneEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The result hook of the stations (ADR-070, track A). Every case counts the named stacks of its own
 * player wherever they are, so a lost or copied item fails it.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class StationResultGameTests {

    private static final String BATCH = "eris_station_results";
    private static final BlockPos STAND = new BlockPos(1, 2, 1);
    private static final ItemSnapshot NONE = ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0);
    private static final String OUT = "out";

    private StationResultGameTests() {}

    /** A station with its inputs and the slot the result is in. */
    private enum Station {
        ANVIL("minecraft:anvil", 2, 2),
        SMITHING("minecraft:smithing", 3, 3),
        GRINDSTONE("minecraft:grindstone", 2, 1),
        STONECUTTER("minecraft:stonecutter", 1, 1),
        LOOM("minecraft:loom", 3, 2),
        CARTOGRAPHY("minecraft:cartography_table", 2, 2);

        final String menu;
        final int result;

        /** The items one take of the plugin's result uses up, with an anvil item cost of 1. */
        final int uses;

        Station(String menu, int result, int uses) {
            this.menu = menu;
            this.result = result;
            this.uses = uses;
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aStationWithoutListenersInstallsNothing(GameTestHelper helper) {
        require(helper, MenuMixinSupport.handler() == null, "a handler is installed");
        try (Subscription listening = listen(helper, null, r -> {})) {
            require(helper, MenuMixinSupport.handler() != null, "no handler");
        }
        require(helper, MenuMixinSupport.handler() == null, "the handler stayed");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void everyStationAsksAndShowsItsResult(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        for (Station station : Station.values()) {
            List<MenuResult.Kind> kinds = new ArrayList<>();
            List<Integer> counts = new ArrayList<>();
            try (Subscription listening =
                    listen(
                            helper,
                            player,
                            r -> {
                                kinds.add(r.kind());
                                counts.add(r.station().get(r.resultSlot()).count());
                            })) {
                fill(helper, player, station);
            }
            require(helper, !kinds.isEmpty(), station + " was not asked");
            require(
                    helper,
                    kinds.getLast().name().equals(station.name()),
                    station + " kind " + kinds);
            require(helper, counts.getLast() > 0, station + " had no result: " + counts);
            player.closeContainer();
            player.getInventory().clearContent();
        }
        leave(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedResultCannotBeTakenAnyWay(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        for (Station station : Station.values()) {
            try (Subscription listening =
                    listen(helper, player, r -> r.station().set(r.resultSlot(), NONE))) {
                fill(helper, player, station);
                String before = inputs(player, station);
                click(player, station.result, 0, ClickType.PICKUP);
                click(player, station.result, 0, ClickType.PICKUP);
                click(player, station.result, 0, ClickType.QUICK_MOVE);
                click(player, station.result, 0, ClickType.SWAP);
                click(player, station.result, 1, ClickType.THROW);
                require(
                        helper,
                        player.containerMenu.getSlot(station.result).getItem().isEmpty(),
                        station + " result " + player.containerMenu.getSlot(station.result));
                require(
                        helper,
                        player.containerMenu.getCarried().isEmpty()
                                && player.getInventory().isEmpty(),
                        station + " took something");
                require(helper, before.equals(inputs(player, station)), station + " inputs");
            }
            player.closeContainer();
            player.getInventory().clearContent();
        }
        leave(helper, player);
        helper.succeed();
    }

    /** A plugin's result, taken by click, number key and drop: once, for one set of inputs. */
    @GameTest(template = "empty", batch = BATCH)
    public static void anEditedResultIsTakenOnce(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        for (Station station : Station.values()) {
            for (ClickType type :
                    new ClickType[] {ClickType.PICKUP, ClickType.SWAP, ClickType.THROW}) {
                try (Subscription listening = listen(helper, player, edit(helper))) {
                    fill(helper, player, station);
                    int before = inputCount(player, station);
                    click(player, station.result, type == ClickType.THROW ? 1 : 0, type);
                    int got = count(helper, player, OUT, station);
                    int left = inputCount(player, station);
                    // What is left in the window may be shown again as a result not yet taken.
                    ItemStack shown = player.containerMenu.getSlot(station.result).getItem();
                    got -= named(shown, OUT) ? shown.getCount() : 0;
                    require(helper, got == 2, station + " " + type + " took " + got);
                    require(
                            helper,
                            before - left == station.uses,
                            station + " " + type + " used " + (before - left));
                }
                player.closeContainer();
                clear(helper, player);
            }
        }
        leave(helper, player);
        helper.succeed();
    }

    /**
     * A handler that answers every change: the shift-click repeats while inputs are left and ends,
     * and each repeat is paid with inputs.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aShiftClickOfAnEditedResultEndsWithTheInputs(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        for (Station station : Station.values()) {
            int[] asked = new int[1];
            try (Subscription listening =
                    listen(helper, player, edit(helper).andThen(r -> asked[0]++))) {
                fill(helper, player, station);
                click(player, station.result, 0, ClickType.QUICK_MOVE);
                int got = count(helper, player, OUT, station);
                require(helper, got >= 2 && got <= 128, station + " took " + got);
                require(helper, asked[0] < 100, station + " asked " + asked[0] + " times");
                require(
                        helper,
                        player.containerMenu.getSlot(station.result).getItem().isEmpty()
                                || inputCount(player, station) > 0,
                        station + " offers a result over nothing");
            }
            player.closeContainer();
            clear(helper, player);
        }
        leave(helper, player);
        helper.succeed();
    }

    /** A handler that takes an input back: no result of the old inputs is left. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerThatRemovesAnInputLeavesNoStaleResult(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        int[] asked = new int[1];
        try (Subscription listening =
                listen(
                        helper,
                        player,
                        r -> {
                            asked[0]++;
                            r.station().set(0, NONE);
                        })) {
            for (Station station : Station.values()) {
                asked[0] = 0;
                fill(helper, player, station);
                require(helper, asked[0] > 0, station + " not asked");
                require(
                        helper,
                        player.containerMenu.getSlot(station.result).getItem().isEmpty(),
                        station
                                + " stale result "
                                + player.containerMenu.getSlot(station.result).getItem());
                player.closeContainer();
                player.getInventory().clearContent();
            }
        }
        leave(helper, player);
        helper.succeed();
    }

    /** A result over empty inputs would be free. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aResultOverEmptyInputsIsDropped(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        try (Subscription listening = listen(helper, player, edit(helper))) {
            for (Station station : Station.values()) {
                open(helper, player, station);
                player.containerMenu.getSlot(0).set(new ItemStack(Items.DIRT));
                MenuMixinSupport.settle();
                player.containerMenu.getSlot(0).set(ItemStack.EMPTY);
                MenuMixinSupport.settle();
                require(
                        helper,
                        player.containerMenu.getSlot(station.result).getItem().isEmpty(),
                        station + " free result");
                player.closeContainer();
            }
        }
        leave(helper, player);
        helper.succeed();
    }

    /**
     * A handler closes the window while the shift-click that fills an input is still running. The
     * source is the first free slot, where the game would put the item back.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCloseDuringAShiftClickIntoAnInputLosesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        String name = player.getGameProfile().getName();
        for (Station station : Station.values()) {
            open(helper, player, station);
            ItemStack input = inputsOf(helper, station).getFirst().copy();
            input.set(DataComponents.CUSTOM_NAME, Component.literal(name));
            int amount = input.getCount();
            player.getInventory().setItem(0, input);
            int slot = hotbarSlot(player, 0);
            try (Subscription listening = listen(helper, player, r -> player.closeContainer())) {
                click(player, slot, 0, ClickType.QUICK_MOVE);
            }
            int found = count(helper, player, name, station);
            require(helper, found == amount, station + ": " + amount + " became " + found);
            player.closeContainer();
            clear(helper, player);
        }
        leave(helper, player);
        helper.succeed();
    }

    /** A handler closes the window on the change a take makes: nothing is given back twice. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCloseDuringATakeCopiesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        String name = player.getGameProfile().getName();
        for (Station station : Station.values()) {
            for (ClickType type : new ClickType[] {ClickType.PICKUP, ClickType.QUICK_MOVE}) {
                boolean[] close = {false};
                try (Subscription listening =
                        listen(
                                helper,
                                player,
                                edit(helper)
                                        .andThen(r -> {
                                            if (close[0]) {
                                                player.closeContainer();
                                            }
                                        }))) {
                    fill(helper, player, station);
                    for (int i = 0; i < station.result; i++) {
                        player.containerMenu
                                .getSlot(i)
                                .getItem()
                                .set(DataComponents.CUSTOM_NAME, Component.literal(name));
                    }
                    // Named inputs still match: the recipes do not look at names.
                    player.containerMenu.getSlot(0).setChanged();
                    MenuMixinSupport.settle();
                    int before = inputCount(player, station);
                    close[0] = true;
                    click(player, station.result, 0, type);
                    int left = count(helper, player, name, station);
                    int got = count(helper, player, OUT, station);
                    require(
                            helper,
                            got == 2 && before - left == station.uses,
                            station + " " + type + ": got " + got + ", " + before + " -> " + left);
                }
                player.closeContainer();
                clear(helper, player);
            }
        }
        leave(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRenameIsAskedAboutAndCanBeChanged(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        List<String> texts = new ArrayList<>();
        try (Subscription listening =
                listen(
                        helper,
                        player,
                        r -> {
                            var state = r.station().anvil().orElseThrow();
                            texts.add(state.renameText().orElse(""));
                            if (!r.station().get(2).isEmpty()) {
                                state.cost(3);
                            }
                        })) {
            open(helper, player, Station.ANVIL);
            player.containerMenu.getSlot(0).set(new ItemStack(Items.IRON_SWORD));
            MenuMixinSupport.settle();
            texts.clear();
            ((AnvilMenu) player.containerMenu).setItemName("Excalibur");
            require(helper, texts.equals(List.of("Excalibur")), "texts " + texts);
            require(
                    helper,
                    ((AnvilMenu) player.containerMenu).getCost() == 3,
                    "cost " + ((AnvilMenu) player.containerMenu).getCost());
            ((AnvilMenu) player.containerMenu).setItemName("Excalibur");
            require(helper, texts.size() == 1, "asked for an unchanged name");
        }
        player.closeContainer();
        leave(helper, player);
        helper.succeed();
    }

    /** A mod that cancelled the anvil or grindstone is final; its own output is asked about. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aModsVetoStaysAndItsOutputIsAsked(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        boolean[] cancel = {true};
        Consumer<AnvilUpdateEvent> anvil =
                event -> {
                    if (event.getPlayer() != player) {
                        return;
                    }
                    if (cancel[0]) {
                        event.setCanceled(true);
                    } else {
                        event.setOutput(new ItemStack(Items.APPLE));
                        event.setCost(1);
                    }
                };
        Consumer<GrindstoneEvent.OnPlaceItem> grindstone =
                event -> {
                    if (cancel[0]) {
                        event.setCanceled(true);
                    } else {
                        event.setOutput(new ItemStack(Items.APPLE));
                    }
                };
        NeoForge.EVENT_BUS.addListener(anvil);
        NeoForge.EVENT_BUS.addListener(grindstone);
        try {
            for (Station station : new Station[] {Station.ANVIL, Station.GRINDSTONE}) {
                for (boolean refused : new boolean[] {true, false}) {
                    cancel[0] = refused;
                    int[] asked = new int[1];
                    try (Subscription listening =
                            listen(helper, player, edit(helper).andThen(r -> asked[0]++))) {
                        fill(helper, player, station);
                        ItemStack shown = player.containerMenu.getSlot(station.result).getItem();
                        require(
                                helper,
                                refused ? asked[0] == 0 && shown.isEmpty() : asked[0] > 0,
                                station + " refused=" + refused + " asked " + asked[0]);
                    }
                    player.closeContainer();
                    player.getInventory().clearContent();
                }
            }
        } finally {
            NeoForge.EVENT_BUS.unregister(anvil);
            NeoForge.EVENT_BUS.unregister(grindstone);
        }
        leave(helper, player);
        helper.succeed();
    }

    /** A mod's subclass of a station menu has its own slots and is not asked about. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aSubclassMenuIsNotAsked(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        int[] asked = new int[1];
        try (Subscription listening = listen(helper, player, r -> asked[0]++)) {
            player.openMenu(
                    new SimpleMenuProvider(
                            (id, inventory, who) ->
                                    new AnvilMenu(
                                            id,
                                            inventory,
                                            ContainerLevelAccess.create(
                                                    helper.getLevel(),
                                                    helper.absolutePos(STAND))) {},
                            Component.literal("Mod")));
            player.containerMenu.getSlot(0).set(new ItemStack(Items.IRON_SWORD));
            MenuMixinSupport.settle();
            ((AnvilMenu) player.containerMenu).setItemName("Modded");
        }
        require(helper, asked[0] == 0, "asked " + asked[0]);
        require(helper, player.containerMenu.getSlot(2).hasItem(), "the game gives its result");
        player.closeContainer();
        leave(helper, player);
        helper.succeed();
    }

    /**
     * A double-click that collects from an input changes the result and then reaches it in the same
     * click: the result is not taken before the plugins answered.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aDoubleClickTakesNoResultThePluginsHaveNotSeen(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        for (boolean refuse : new boolean[] {true, false}) {
            try (Subscription listening =
                    listen(
                            helper,
                            player,
                            r -> {
                                if (refuse) {
                                    r.station().set(r.resultSlot(), NONE);
                                } else {
                                    r.station().anvil().ifPresent(anvil -> anvil.cost(20));
                                }
                            })) {
                open(helper, player, Station.ANVIL);
                player.experienceLevel = 30;
                AnvilMenu menu = (AnvilMenu) player.containerMenu;
                menu.getSlot(0).set(new ItemStack(Items.DIRT, 5));
                menu.setItemName("X");
                ItemStack named = new ItemStack(Items.DIRT);
                named.set(DataComponents.CUSTOM_NAME, Component.literal("X"));
                menu.getSlot(1).set(named.copy());
                MenuMixinSupport.settle();
                menu.setCarried(named.copy());
                click(player, 10, 0, ClickType.PICKUP_ALL);
                require(
                        helper,
                        menu.getCarried().getCount() == 2
                                && menu.getSlot(0).getItem().getCount() == 5
                                && player.experienceLevel == 30,
                        "refuse="
                                + refuse
                                + " took "
                                + menu.getCarried()
                                + " level "
                                + player.experienceLevel);
                require(
                        helper,
                        refuse ? !menu.getSlot(2).hasItem() : menu.getCost() == 20,
                        "refuse=" + refuse + " not asked afterwards");
            }
            player.closeContainer();
            clear(helper, player);
        }
        leave(helper, player);
        helper.succeed();
    }

    /** A click handler that writes an input is answered before the click takes the result. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aClickHandlersWriteIsAskedAboutBeforeTheTake(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        for (Station station : Station.values()) {
            try (Subscription listening =
                            listen(helper, player, r -> r.station().set(r.resultSlot(), NONE));
                    Subscription clicks =
                            bridge(helper)
                                    .inventoryHooks()
                                    .click()
                                    .subscribe(c -> {
                                        if (c.player().uuid().equals(player.getUUID())) {
                                            c.top().set(0, c.top().get(0));
                                        }
                                    })) {
                fill(helper, player, station);
                String before = inputs(player, station);
                click(player, station.result, 0, ClickType.PICKUP);
                require(
                        helper,
                        player.containerMenu.getCarried().isEmpty()
                                && before.equals(inputs(player, station)),
                        station + " took " + player.containerMenu.getCarried());
            }
            player.closeContainer();
            clear(helper, player);
        }
        leave(helper, player);
        helper.succeed();
    }

    /** The game cannot save a stack above 99, and a number key would move it to the player. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aPluginResultIsAtMostNinetyNine(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        ItemSnapshot one = bridge(helper).itemCodec().snapshot(new ItemStack(Items.EMERALD));
        ItemSnapshot many = new ItemSnapshot(one.typeKey(), 120, one.set(), one.removed(), null);
        for (Station station : Station.values()) {
            try (Subscription listening =
                    listen(
                            helper,
                            player,
                            r -> {
                                r.station().set(r.resultSlot(), many);
                                r.station().anvil().ifPresent(anvil -> anvil.cost(1));
                            })) {
                fill(helper, player, station);
                click(player, station.result, 0, ClickType.SWAP);
                int moved = player.getInventory().getItem(0).getCount();
                require(helper, moved > 0 && moved <= 99, station + " moved " + moved);
            }
            player.closeContainer();
            clear(helper, player);
        }
        leave(helper, player);
        helper.succeed();
    }

    /**
     * A recipe viewer's transfer takes every ingredient from the player and then inserts them one
     * by one into the menu it holds. The plugins are asked after all of it, so a handler that
     * closes or reopens the window there loses nothing.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aModsTransferIsAskedAboutWhenItIsDone(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        String name = player.getGameProfile().getName();
        try {
            for (Station station : Station.values()) {
                for (boolean reopen : new boolean[] {false, true}) {
                    List<ItemStack> held = new ArrayList<>();
                    int amount = 0;
                    for (ItemStack input : inputsOf(helper, station)) {
                        ItemStack named = input.copy();
                        named.set(DataComponents.CUSTOM_NAME, Component.literal(name));
                        held.add(named);
                        amount += named.getCount();
                    }
                    open(helper, player, station);
                    int[] asked = {0};
                    try (Subscription listening =
                            listen(
                                    helper,
                                    player,
                                    r -> {
                                        asked[0]++;
                                        player.closeContainer();
                                        if (reopen) {
                                            open(helper, player, station);
                                        }
                                    })) {
                        var menu = player.containerMenu;
                        for (int slot = 0; slot < held.size(); slot++) {
                            menu.getSlot(slot).safeInsert(held.get(slot));
                        }
                        require(helper, asked[0] == 0, station + " asked during the transfer");
                        MenuMixinSupport.settle();
                        require(helper, asked[0] == 1, station + " asked " + asked[0]);
                    }
                    int found = count(helper, player, name, station);
                    for (ItemStack rest : held) {
                        found += rest.getCount();
                    }
                    require(
                            helper,
                            found == amount,
                            station + " reopen=" + reopen + ": " + amount + " became " + found);
                    player.closeContainer();
                    clear(helper, player);
                }
            }
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    // --- helpers -----------------------------------------------------------------------------

    /** The plugin's answer: two named emeralds, for one level of the anvil. */
    private static Consumer<MenuResult> edit(GameTestHelper helper) {
        ItemStack out = new ItemStack(Items.EMERALD, 2);
        out.set(DataComponents.CUSTOM_NAME, Component.literal(OUT));
        ItemSnapshot snapshot = bridge(helper).itemCodec().snapshot(out);
        return r -> {
            r.station().set(r.resultSlot(), snapshot);
            r.station()
                    .anvil()
                    .ifPresent(state -> {
                        state.cost(1);
                        state.itemCost(1);
                    });
        };
    }

    /** Well above what a shift-click that ends by itself asks; the handler gives up there. */
    private static final int ENDLESS = 20;

    /**
     * A handler that takes the shifted item out of the station and gives it back to the player, who
     * has it again where it came from: the shift-click must not move it again.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aShiftClickOfAnInputGivenBackEnds(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        for (Station station : Station.values()) {
            List<ItemStack> inputs = inputsOf(helper, station);
            // The loom asks only with banner and dye: the banner stays, the dye is shifted.
            int shifted = station == Station.LOOM ? 1 : 0;
            ItemStack item = inputs.get(shifted);
            int count = item.getCount();
            net.minecraft.world.item.Item type = item.getItem();
            int[] asked = {0};
            int[] given = {0};
            try (Subscription listening =
                    listen(
                            helper,
                            player,
                            r -> {
                                if (++asked[0] >= ENDLESS) {
                                    return;
                                }
                                for (int i = 0; i < r.resultSlot(); i++) {
                                    var held = player.containerMenu.getSlot(i);
                                    if (held.getItem().is(type)) {
                                        ItemStack back = held.getItem().copy();
                                        r.station().set(i, NONE);
                                        player.getInventory().add(back);
                                        given[0]++;
                                    }
                                }
                            })) {
                open(helper, player, station);
                if (station == Station.LOOM) {
                    player.containerMenu.getSlot(0).set(inputs.get(0));
                }
                MenuMixinSupport.settle();
                asked[0] = 0;
                player.getInventory().setItem(0, item.copy());
                click(player, hotbarSlot(player, 0), 0, ClickType.QUICK_MOVE);
                require(helper, given[0] > 0, station + " gave nothing back");
                require(
                        helper,
                        asked[0] > 0 && asked[0] < 4,
                        station + " asked " + asked[0] + " times");
                int left = player.getInventory().countItem(type);
                require(helper, left == count, station + " has " + left + " of " + count);
            }
            player.closeContainer();
            clear(helper, player);
        }
        leave(helper, player);
        helper.succeed();
    }

    /** The take of a result repeats, unless the handler refills what it used up. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aShiftClickOfAResultWithRefilledInputsEnds(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        int[] asked = {0};
        boolean[] refill = {false};
        try (Subscription listening =
                listen(
                        helper,
                        player,
                        r -> {
                            if (++asked[0] < ENDLESS && refill[0]) {
                                r.station().set(0, ItemSnapshot.of("minecraft:stone", 3));
                                player.containerMenu.clickMenuButton(player, 0);
                            }
                        })) {
            fill(helper, player, Station.STONECUTTER);
            click(player, Station.STONECUTTER.result, 0, ClickType.QUICK_MOVE);
            require(
                    helper,
                    player.containerMenu.getSlot(0).getItem().isEmpty(),
                    "inputs left " + player.containerMenu.getSlot(0).getItem());
            player.closeContainer();
            clear(helper, player);
            fill(helper, player, Station.STONECUTTER);
            refill[0] = true;
            asked[0] = 0;
            click(player, Station.STONECUTTER.result, 0, ClickType.QUICK_MOVE);
            require(helper, asked[0] > 0 && asked[0] < 4, "asked " + asked[0] + " times");
        }
        player.closeContainer();
        leave(helper, player);
        helper.succeed();
    }

    /**
     * ADR-071: what a {@code CartographyItemEvent} hangs on. A click on the cartography result
     * reaches the click handler with slot 2 and the result in it; refused, nothing moves; accepted,
     * the result is taken once for one set of inputs.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCartographyResultClickCanBeRefused(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        for (ClickType type :
                new ClickType[] {
                    ClickType.PICKUP, ClickType.QUICK_MOVE, ClickType.SWAP, ClickType.THROW
                }) {
            for (boolean cancel : new boolean[] {true, false}) {
                fill(helper, player, Station.CARTOGRAPHY);
                int result = Station.CARTOGRAPHY.result;
                String before = inputs(player, Station.CARTOGRAPHY);
                List<String> seen = new ArrayList<>();
                try (Subscription clicks =
                        bridge(helper)
                                .inventoryHooks()
                                .click()
                                .subscribe(c -> {
                                    if (c.player().uuid().equals(player.getUUID())) {
                                        seen.add(c.rawSlot() + " " + c.clicked().count());
                                        c.cancelled(cancel);
                                    }
                                })) {
                    click(player, result, type == ClickType.THROW ? 1 : 0, type);
                }
                require(helper, seen.equals(List.of("2 2")), type + " seen " + seen);
                int maps = maps(helper, player);
                // Each take uses one filled map and one empty one and gives two filled maps. From
                // two of each: refused keeps 2; one take leaves 1 + 2; a shift-click repeats.
                int expected = cancel ? 2 : type == ClickType.QUICK_MOVE ? 4 : 3;
                require(helper, maps == expected, type + " cancel=" + cancel + " maps " + maps);
                if (cancel) {
                    require(
                            helper,
                            before.equals(inputs(player, Station.CARTOGRAPHY)),
                            type + " changed the inputs");
                }
                player.closeContainer();
                clear(helper, player);
            }
        }
        leave(helper, player);
        helper.succeed();
    }

    /** Filled maps in the inputs, on the cursor, in the inventory and on the ground. */
    private static int maps(GameTestHelper helper, ServerPlayer player) {
        int found = 0;
        for (int slot = 0; slot < Station.CARTOGRAPHY.result; slot++) {
            ItemStack stack = player.containerMenu.getSlot(slot).getItem();
            found += stack.is(Items.FILLED_MAP) ? stack.getCount() : 0;
        }
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            found += stack.is(Items.FILLED_MAP) ? stack.getCount() : 0;
        }
        ItemStack carried = player.containerMenu.getCarried();
        found += carried.is(Items.FILLED_MAP) ? carried.getCount() : 0;
        for (ItemEntity entity : ground(helper)) {
            found += entity.getItem().is(Items.FILLED_MAP) ? entity.getItem().getCount() : 0;
        }
        return found;
    }

    private static Subscription listen(
            GameTestHelper helper, ServerPlayer player, Consumer<MenuResult> handler) {
        return bridge(helper)
                .inventoryHooks()
                .menus()
                .prepare()
                .subscribe(r -> {
                    if (player == null || r.player().uuid().equals(player.getUUID())) {
                        handler.accept(r);
                    }
                });
    }

    private static List<ItemStack> inputsOf(GameTestHelper helper, Station station) {
        return switch (station) {
            case ANVIL -> {
                ItemStack sword = new ItemStack(Items.IRON_SWORD);
                sword.setDamageValue(200);
                yield List.of(sword, new ItemStack(Items.IRON_INGOT, 6));
            }
            case SMITHING ->
                    List.of(
                            new ItemStack(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE, 2),
                            new ItemStack(Items.DIAMOND_SWORD),
                            new ItemStack(Items.NETHERITE_INGOT, 2));
            case GRINDSTONE -> {
                ItemStack sword = new ItemStack(Items.IRON_SWORD);
                sword.enchant(
                        helper.getLevel()
                                .registryAccess()
                                .registryOrThrow(Registries.ENCHANTMENT)
                                .getHolderOrThrow(Enchantments.SHARPNESS),
                        2);
                yield List.of(sword);
            }
            case STONECUTTER -> List.of(new ItemStack(Items.STONE, 3));
            case LOOM ->
                    List.of(
                            new ItemStack(Items.WHITE_BANNER, 2),
                            new ItemStack(Items.RED_DYE, 2),
                            new ItemStack(Items.FLOWER_BANNER_PATTERN));
            case CARTOGRAPHY -> {
                ItemStack map = MapItem.create(helper.getLevel(), 0, 0, (byte) 0, false, false);
                map.setCount(2);
                yield List.of(map, new ItemStack(Items.MAP, 2));
            }
        };
    }

    private static void open(GameTestHelper helper, ServerPlayer player, Station station) {
        require(
                helper,
                bridge(helper).wrap(player).openWorkstation(station.menu, "Station")
                        && player.containerMenu != player.inventoryMenu,
                station + " opens");
    }

    private static void fill(GameTestHelper helper, ServerPlayer player, Station station) {
        open(helper, player, station);
        player.experienceLevel = 30;
        List<ItemStack> inputs = inputsOf(helper, station);
        for (int i = 0; i < inputs.size(); i++) {
            player.containerMenu.getSlot(i).set(inputs.get(i));
        }
        MenuMixinSupport.settle();
        if (station == Station.STONECUTTER) {
            player.containerMenu.clickMenuButton(player, 0);
        }
    }

    private static void click(ServerPlayer player, int slot, int button, ClickType type) {
        player.containerMenu.clicked(slot, button, type, player);
    }

    private static int hotbarSlot(ServerPlayer player, int index) {
        for (var slot : player.containerMenu.slots) {
            if (slot.container == player.getInventory() && slot.getContainerSlot() == index) {
                return slot.index;
            }
        }
        throw new IllegalStateException("no hotbar slot");
    }

    private static String inputs(ServerPlayer player, Station station) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < station.result; i++) {
            ItemStack stack = player.containerMenu.getSlot(i).getItem();
            out.append(stack.getItem()).append('x').append(stack.getCount()).append(' ');
        }
        return out.toString();
    }

    private static int inputCount(ServerPlayer player, Station station) {
        int count = 0;
        for (int i = 0; i < station.result; i++) {
            count += player.containerMenu.getSlot(i).getItem().getCount();
        }
        return count;
    }

    private static boolean named(ItemStack stack, String name) {
        Component custom = stack.get(DataComponents.CUSTOM_NAME);
        return custom != null && custom.getString().equals(name);
    }

    /** Inventory, cursor, the open window and the ground. */
    private static int count(
            GameTestHelper helper, ServerPlayer player, String name, Station station) {
        int found = 0;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            found += named(stack, name) ? stack.getCount() : 0;
        }
        if (named(player.containerMenu.getCarried(), name)) {
            found += player.containerMenu.getCarried().getCount();
        }
        if (player.containerMenu != player.inventoryMenu) {
            for (var slot : player.containerMenu.slots) {
                if (slot.container != player.getInventory() && named(slot.getItem(), name)) {
                    found += slot.getItem().getCount();
                }
            }
        }
        for (ItemEntity entity : ground(helper)) {
            found += named(entity.getItem(), name) ? entity.getItem().getCount() : 0;
        }
        return found;
    }

    private static List<ItemEntity> ground(GameTestHelper helper) {
        AABB around = new AABB(helper.absolutePos(STAND)).inflate(16);
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, around, e -> true);
    }

    private static void clear(GameTestHelper helper, ServerPlayer player) {
        player.containerMenu.setCarried(ItemStack.EMPTY);
        player.getInventory().clearContent();
        ground(helper).forEach(ItemEntity::discard);
    }

    private static ServerPlayer join(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-a-" + id.toString().substring(0, 8)), false);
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
        clear(helper, player);
        player.moveTo(Vec3.atCenterOf(helper.absolutePos(STAND)));
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        ServerPlayer live =
                helper.getLevel().getServer().getPlayerList().getPlayer(player.getUUID());
        if (live != null) {
            live.disconnect();
            helper.getLevel().getServer().getPlayerList().remove(live);
        }
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("no bridge");
        }
        return bridge;
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}

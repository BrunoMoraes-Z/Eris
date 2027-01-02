// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.AnvilDamage;
import dev.brms.eris.bridge.BeaconChoice;
import dev.brms.eris.bridge.RecipePick;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.StationMixinSupport;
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
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.network.protocol.game.ServerboundSetBeaconPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.BeaconMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.LoomMenu;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.AnvilRepairEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The hooks of the anvil, the stonecutter, the loom and the beacon (ADR-071 track I6). */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class StationChoiceGameTests {

    private static final String BATCH = "eris_station_choice";
    private static final BlockPos STAND = new BlockPos(1, 2, 1);
    private static final BlockPos STATION = new BlockPos(2, 2, 1);
    private static final int LEVELS = 5;

    private StationChoiceGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void stationChoicesWithoutListenersInstallNothing(GameTestHelper helper) {
        require(helper, StationMixinSupport.anvil() == null, "anvil");
        require(helper, StationMixinSupport.pick() == null, "pick");
        require(helper, StationMixinSupport.beacon() == null, "beacon");
        var menus = bridge(helper).inventoryHooks().menus();
        try (Subscription anvil = menus.anvilDamage().subscribe(d -> {});
                Subscription pick = menus.pickRecipe().subscribe(p -> {});
                Subscription beacon = menus.beaconChoice().subscribe(c -> {})) {
            require(helper, StationMixinSupport.anvil() != null, "no anvil");
            require(helper, StationMixinSupport.pick() != null, "no pick");
            require(helper, StationMixinSupport.beacon() != null, "no beacon");
        }
        require(helper, StationMixinSupport.anvil() == null, "anvil stayed");
        require(helper, StationMixinSupport.pick() == null, "pick stayed");
        require(helper, StationMixinSupport.beacon() == null, "beacon stayed");
        helper.succeed();
    }

    // ---- Anvil ----

    @GameTest(template = "empty", batch = BATCH)
    public static void aPluginDecidesWhatBecomesOfTheAnvil(GameTestHelper helper) {
        List<Consumer<AnvilDamage>> answers =
                List.of(
                        d -> {},
                        d -> d.cancelled(true),
                        d -> d.state(AnvilDamage.State.BROKEN),
                        d -> d.state(AnvilDamage.State.DAMAGED),
                        d -> d.state(AnvilDamage.State.FULL));
        List<Block> becomes =
                List.of(
                        Blocks.CHIPPED_ANVIL,
                        Blocks.ANVIL,
                        Blocks.AIR,
                        Blocks.DAMAGED_ANVIL,
                        Blocks.ANVIL);
        for (int i = 0; i < answers.size(); i++) {
            Consumer<AnvilDamage> answer = answers.get(i);
            List<String> seen = new ArrayList<>();
            ServerPlayer player = join(helper);
            AnvilMenu menu = anvil(helper, player);
            try (Subscription breaks = breaking(player);
                    Subscription listening =
                            damage(
                                    helper,
                                    player,
                                    d -> {
                                        // Levels and input are gone when the damage is asked.
                                        seen.add(
                                                d.state()
                                                        + " "
                                                        + player.experienceLevel
                                                        + " "
                                                        + menu.getSlot(0).getItem().isEmpty());
                                        answer.accept(d);
                                    })) {
                menu.clicked(2, 0, ClickType.QUICK_MOVE, player);
            }
            require(
                    helper,
                    seen.equals(List.of("CHIPPED " + (LEVELS - 1) + " true")),
                    i + " seen " + seen);
            BlockState after = helper.getBlockState(STATION);
            require(helper, after.is(becomes.get(i)), i + " anvil " + after);
            if (after.hasProperty(AnvilBlock.FACING)) {
                require(
                        helper,
                        after.getValue(AnvilBlock.FACING) == Direction.EAST,
                        i + " facing " + after);
            }
            require(helper, count(helper, player, Items.STICK) == 1, i + " result");
            require(helper, player.experienceLevel == LEVELS - 1, i + " levels");
            finish(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anAnvilAHandlerChangedIsLeftAsItIs(GameTestHelper helper) {
        for (Block placed : new Block[] {Blocks.AIR, Blocks.STONE, Blocks.DAMAGED_ANVIL}) {
            ServerPlayer player = join(helper);
            AnvilMenu menu = anvil(helper, player);
            try (Subscription breaks = breaking(player);
                    Subscription listening =
                            damage(helper, player, d -> helper.setBlock(STATION, placed))) {
                menu.clicked(2, 0, ClickType.QUICK_MOVE, player);
            }
            require(helper, helper.getBlockState(STATION).is(placed), "anvil " + placed);
            finish(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aDeadPlayerLeavesTheAnvilAlone(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        AnvilMenu menu = anvil(helper, player);
        try (Subscription breaks = breaking(player);
                Subscription listening = damage(helper, player, d -> player.setHealth(0))) {
            menu.clicked(2, 0, ClickType.QUICK_MOVE, player);
        }
        require(helper, helper.getBlockState(STATION).is(Blocks.ANVIL), "damaged");
        finish(helper, player);
        helper.succeed();
    }

    /** The use is paid for and saved once, whether or not the anvil is damaged. */
    @GameTest(template = "empty", batch = BATCH + "_kick_anvil")
    public static void aKickAtTheAnvilSavesWhatItMade(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        AnvilMenu menu = anvil(helper, player);
        try (Subscription breaks = breaking(player);
                Subscription listening =
                        damage(
                                helper,
                                player,
                                d -> player.connection.disconnect(Component.literal("kicked")))) {
            menu.clicked(2, 0, ClickType.QUICK_MOVE, player);
        }
        helper.runAfterDelay(
                5,
                () -> {
                    require(helper, player.hasDisconnected(), "still connected");
                    var saved =
                            helper.getLevel()
                                    .getServer()
                                    .getPlayerList()
                                    .load(player)
                                    .orElseThrow();
                    require(helper, saved.getInt("XpLevel") == LEVELS - 1, "levels " + saved);
                    var items = saved.getList("Inventory", net.minecraft.nbt.Tag.TAG_COMPOUND);
                    int sticks = count(helper, player, Items.STICK);
                    require(helper, items.size() == 1, "saved " + items);
                    require(helper, sticks == 1, "sticks " + sticks);
                    finish(helper, player);
                    helper.succeed();
                });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aCreativePlayerOrAnAnvilThatHoldsIsNotAsked(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        AnvilMenu menu = anvil(helper, player);
        player.setGameMode(GameType.CREATIVE);
        int[] asked = {0};
        try (Subscription breaks = breaking(player);
                Subscription listening = damage(helper, player, d -> asked[0]++)) {
            menu.clicked(2, 0, ClickType.QUICK_MOVE, player);
        }
        require(helper, asked[0] == 0, "asked " + asked[0]);
        finish(helper, player);
        helper.succeed();
    }

    /** The bundle on the cursor is moved away while it takes the result: the result stays. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aResultTakenIntoABundleIsNotLostWithTheWindow(GameTestHelper helper) {
        List<Consumer<ServerPlayer>> ways =
                List.of(ServerPlayer::closeContainer, player -> anvil(helper, player));
        for (int way = 0; way < ways.size(); way++) {
            ServerPlayer player = join(helper);
            AnvilMenu menu = anvil(helper, player);
            ItemStack bundle = new ItemStack(Items.BUNDLE);
            bundle.set(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY);
            menu.setCarried(bundle);
            Consumer<ServerPlayer> handler = ways.get(way);
            int[] asked = {0};
            try (Subscription breaks = breaking(player);
                    Subscription listening =
                            damage(
                                    helper,
                                    player,
                                    d -> {
                                        if (asked[0]++ == 0) {
                                            handler.accept(player);
                                        }
                                    })) {
                menu.clicked(2, 1, ClickType.PICKUP, player);
            }
            require(helper, asked[0] == 1, way + " asked " + asked[0]);
            int sticks = count(helper, player, Items.STICK) + bundled(player, Items.STICK);
            // The second window brought a stick of its own as input.
            require(helper, sticks == 1 + way, way + " sticks " + sticks);
            finish(helper, player);
        }
        helper.succeed();
    }

    /** What the bundles of the inventory and the cursor hold. */
    private static int bundled(ServerPlayer player, Item item) {
        List<ItemStack> stacks = new ArrayList<>(player.getInventory().items);
        stacks.add(player.containerMenu.getCarried());
        int found = 0;
        for (ItemStack stack : stacks) {
            BundleContents contents = stack.get(DataComponents.BUNDLE_CONTENTS);
            if (contents != null) {
                for (ItemStack inside : contents.items()) {
                    found += inside.is(item) ? inside.getCount() : 0;
                }
            }
        }
        return found;
    }

    // ---- Stonecutter and loom ----

    @GameTest(template = "empty", batch = BATCH)
    public static void aPluginDecidesTheStonecutterRecipe(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        StonecutterMenu menu = stonecutter(helper, player);
        String first = menu.getRecipes().get(0).id().toString();
        String second = menu.getRecipes().get(1).id().toString();
        List<String> seen = new ArrayList<>();

        try (Subscription listening = picks(helper, player, p -> p.cancelled(true))) {
            button(player, 0);
        }
        require(helper, menu.getSelectedRecipeIndex() == -1, "selected");
        require(helper, menu.getSlot(1).getItem().isEmpty(), "result");

        try (Subscription listening =
                picks(
                        helper,
                        player,
                        p -> {
                            seen.add(
                                    p.kind() + " " + p.key() + " " + menu.getSelectedRecipeIndex());
                            p.key(second);
                        })) {
            button(player, 0);
        }
        require(helper, seen.equals(List.of("STONECUTTER " + first + " -1")), "seen " + seen);
        require(helper, menu.getSelectedRecipeIndex() == 1, "changed");
        require(helper, !menu.getSlot(1).getItem().isEmpty(), "no result");

        // A key the window does not offer leaves the pick.
        try (Subscription listening = picks(helper, player, p -> p.key("minecraft:not_a_recipe"))) {
            button(player, 0);
        }
        require(helper, menu.getSelectedRecipeIndex() == 0, "kept");

        // The input a handler takes away leaves nothing to pick.
        try (Subscription listening =
                picks(helper, player, p -> menu.getSlot(0).set(ItemStack.EMPTY))) {
            button(player, 1);
        }
        require(helper, menu.getSlot(1).getItem().isEmpty(), "result without input");
        finish(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPluginDecidesTheLoomPattern(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        LoomMenu menu = loom(helper, player);
        var patterns = menu.getSelectablePatterns();
        String first = patterns.get(0).unwrapKey().orElseThrow().location().toString();
        String second = patterns.get(1).unwrapKey().orElseThrow().location().toString();
        List<String> seen = new ArrayList<>();

        try (Subscription listening = picks(helper, player, p -> p.cancelled(true))) {
            button(player, 0);
        }
        require(helper, menu.getSelectedBannerPatternIndex() == -1, "selected");
        require(helper, menu.getSlot(3).getItem().isEmpty(), "result");

        try (Subscription listening =
                picks(
                        helper,
                        player,
                        p -> {
                            seen.add(p.kind() + " " + p.key());
                            p.key(second);
                        })) {
            button(player, 0);
        }
        require(helper, seen.equals(List.of("LOOM " + first)), "seen " + seen);
        require(helper, menu.getSelectedBannerPatternIndex() == 1, "changed");
        require(helper, !menu.getSlot(3).getItem().isEmpty(), "no result");

        try (Subscription listening = picks(helper, player, p -> player.closeContainer())) {
            button(player, 0);
        }
        require(helper, menu.getSelectedBannerPatternIndex() == 1, "picked in a closed window");
        require(helper, count(helper, player, Items.WHITE_DYE) == 1, "dye");
        finish(helper, player);
        helper.succeed();
    }

    // ---- Beacon ----

    @GameTest(template = "empty", batch = BATCH)
    public static void aPluginDecidesTheBeaconEffects(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        BeaconMenu menu = beacon(helper, player);
        List<String> seen = new ArrayList<>();

        try (Subscription listening = choices(helper, player, c -> c.cancelled(true))) {
            effects(player);
        }
        require(helper, menu.getPrimaryEffect() == null, "effect " + menu.getPrimaryEffect());
        require(helper, menu.getSlot(0).getItem().getCount() == 1, "payment taken");

        try (Subscription listening =
                choices(
                        helper,
                        player,
                        c -> {
                            seen.add(c.primary() + " " + c.secondary() + " " + c.consume());
                            c.primary(Optional.of("minecraft:haste"));
                            c.consume(false);
                        })) {
            effects(player);
        }
        require(
                helper,
                seen.equals(List.of("Optional[minecraft:speed] Optional.empty true")),
                "seen " + seen);
        require(helper, MobEffects.DIG_SPEED.equals(menu.getPrimaryEffect()), "changed");
        require(helper, menu.getSlot(0).getItem().getCount() == 1, "kept payment");

        try (Subscription listening = choices(helper, player, c -> {})) {
            effects(player);
        }
        require(helper, MobEffects.MOVEMENT_SPEED.equals(menu.getPrimaryEffect()), "accepted");
        require(helper, menu.getSlot(0).getItem().isEmpty(), "payment left");

        // Without a payment nothing is asked.
        try (Subscription listening = choices(helper, player, c -> seen.add("again"))) {
            effects(player);
        }
        require(helper, seen.size() == 1, "asked " + seen);
        finish(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aBeaconChoiceIsDroppedWithTheWindow(GameTestHelper helper) {
        List<Consumer<ServerPlayer>> ways =
                List.of(ServerPlayer::closeContainer, player -> player.setHealth(0));
        for (int way = 0; way < ways.size(); way++) {
            ServerPlayer player = join(helper);
            BeaconMenu menu = beacon(helper, player);
            Consumer<ServerPlayer> end = ways.get(way);
            try (Subscription listening = choices(helper, player, c -> end.accept(player))) {
                effects(player);
            }
            require(helper, menu.getPrimaryEffect() == null, way + " effect");
            require(
                    helper,
                    count(helper, player, Items.EMERALD) == 1,
                    way + " payment " + count(helper, player, Items.EMERALD));
            finish(helper, player);
        }
        helper.succeed();
    }

    /** The payment is spent on the effect or still there: never both, never neither. */
    @GameTest(template = "empty", batch = BATCH + "_kick_beacon")
    public static void aKickAtTheBeaconSpendsThePaymentOnce(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        BeaconMenu menu = beacon(helper, player);
        try (Subscription listening =
                choices(
                        helper,
                        player,
                        c -> player.connection.disconnect(Component.literal("kicked")))) {
            effects(player);
        }
        helper.runAfterDelay(
                5,
                () -> {
                    require(helper, player.hasDisconnected(), "still connected");
                    int left = 0;
                    AABB around = new AABB(helper.absolutePos(STAND)).inflate(8);
                    for (ItemEntity entity :
                            helper.getLevel()
                                    .getEntitiesOfClass(ItemEntity.class, around, e -> true)) {
                        left += entity.getItem().getCount();
                    }
                    left +=
                            helper.getLevel()
                                    .getServer()
                                    .getPlayerList()
                                    .load(player)
                                    .orElseThrow()
                                    .getList("Inventory", net.minecraft.nbt.Tag.TAG_COMPOUND)
                                    .size();
                    boolean set = menu.getPrimaryEffect() != null;
                    require(helper, left == (set ? 0 : 1), "left " + left + " set " + set);
                    finish(helper, player);
                    helper.succeed();
                });
    }

    // ---- Fixtures ----

    private static AnvilMenu anvil(GameTestHelper helper, ServerPlayer player) {
        helper.setBlock(STATION.below(), Blocks.STONE);
        helper.setBlock(
                STATION,
                Blocks.ANVIL.defaultBlockState().setValue(AnvilBlock.FACING, Direction.EAST));
        ContainerLevelAccess access = access(helper);
        player.openMenu(
                new SimpleMenuProvider(
                        (id, inventory, p) -> new AnvilMenu(id, inventory, access),
                        Component.literal("anvil")));
        AnvilMenu menu = (AnvilMenu) player.containerMenu;
        player.giveExperienceLevels(LEVELS);
        menu.getSlot(0).set(new ItemStack(Items.STICK));
        menu.setItemName("renamed");
        return menu;
    }

    /** Every anvil use breaks the anvil by one step, by the game's own roll. */
    private static Subscription breaking(ServerPlayer player) {
        Consumer<AnvilRepairEvent> listener =
                event -> {
                    if (event.getEntity() == player) {
                        event.setBreakChance(1);
                    }
                };
        NeoForge.EVENT_BUS.addListener(listener);
        return () -> NeoForge.EVENT_BUS.unregister(listener);
    }

    private static StonecutterMenu stonecutter(GameTestHelper helper, ServerPlayer player) {
        helper.setBlock(STATION, Blocks.STONECUTTER);
        ContainerLevelAccess access = access(helper);
        player.openMenu(
                new SimpleMenuProvider(
                        (id, inventory, p) -> new StonecutterMenu(id, inventory, access),
                        Component.literal("cutter")));
        StonecutterMenu menu = (StonecutterMenu) player.containerMenu;
        menu.getSlot(0).set(new ItemStack(Items.STONE));
        return menu;
    }

    private static LoomMenu loom(GameTestHelper helper, ServerPlayer player) {
        helper.setBlock(STATION, Blocks.LOOM);
        ContainerLevelAccess access = access(helper);
        player.openMenu(
                new SimpleMenuProvider(
                        (id, inventory, p) -> new LoomMenu(id, inventory, access),
                        Component.literal("loom")));
        LoomMenu menu = (LoomMenu) player.containerMenu;
        menu.getSlot(0).set(new ItemStack(Items.WHITE_BANNER));
        menu.getSlot(1).set(new ItemStack(Items.WHITE_DYE));
        return menu;
    }

    private static BeaconMenu beacon(GameTestHelper helper, ServerPlayer player) {
        helper.setBlock(STATION, Blocks.BEACON);
        player.openMenu(
                helper.getBlockState(STATION)
                        .getMenuProvider(helper.getLevel(), helper.absolutePos(STATION)));
        BeaconMenu menu = (BeaconMenu) player.containerMenu;
        menu.getSlot(0).set(new ItemStack(Items.EMERALD));
        return menu;
    }

    private static ContainerLevelAccess access(GameTestHelper helper) {
        return ContainerLevelAccess.create(helper.getLevel(), helper.absolutePos(STATION));
    }

    private static void button(ServerPlayer player, int index) {
        player.connection.handleContainerButtonClick(
                new ServerboundContainerButtonClickPacket(player.containerMenu.containerId, index));
    }

    private static void effects(ServerPlayer player) {
        player.connection.handleSetBeaconPacket(
                new ServerboundSetBeaconPacket(
                        Optional.of(MobEffects.MOVEMENT_SPEED), Optional.empty()));
    }

    private static Subscription damage(
            GameTestHelper helper, ServerPlayer player, Consumer<AnvilDamage> handler) {
        return bridge(helper)
                .inventoryHooks()
                .menus()
                .anvilDamage()
                .subscribe(d -> {
                    if (d.player().uuid().equals(player.getUUID())) {
                        handler.accept(d);
                    }
                });
    }

    private static Subscription picks(
            GameTestHelper helper, ServerPlayer player, Consumer<RecipePick> handler) {
        return bridge(helper)
                .inventoryHooks()
                .menus()
                .pickRecipe()
                .subscribe(p -> {
                    if (p.player().uuid().equals(player.getUUID())) {
                        handler.accept(p);
                    }
                });
    }

    private static Subscription choices(
            GameTestHelper helper, ServerPlayer player, Consumer<BeaconChoice> handler) {
        return bridge(helper)
                .inventoryHooks()
                .menus()
                .beaconChoice()
                .subscribe(c -> {
                    if (c.player().uuid().equals(player.getUUID())) {
                        handler.accept(c);
                    }
                });
    }

    private static int count(GameTestHelper helper, ServerPlayer player, Item item) {
        int found = 0;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            found += stack.is(item) ? stack.getCount() : 0;
        }
        if (player.containerMenu.getCarried().is(item)) {
            found += player.containerMenu.getCarried().getCount();
        }
        if (player.containerMenu != player.inventoryMenu) {
            for (var slot : player.containerMenu.slots) {
                if (!(slot.container instanceof net.minecraft.world.entity.player.Inventory)
                        && slot.getItem().is(item)) {
                    found += slot.getItem().getCount();
                }
            }
        }
        AABB around = new AABB(helper.absolutePos(STAND)).inflate(8);
        for (ItemEntity entity :
                helper.getLevel().getEntitiesOfClass(ItemEntity.class, around, e -> true)) {
            found += entity.getItem().is(item) ? entity.getItem().getCount() : 0;
        }
        return found;
    }

    private static ServerPlayer join(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-s-" + id.toString().substring(0, 8)), false);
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
        player.moveTo(Vec3.atCenterOf(helper.absolutePos(STAND)));
        return player;
    }

    private static void finish(GameTestHelper helper, ServerPlayer player) {
        ServerPlayer live =
                helper.getLevel().getServer().getPlayerList().getPlayer(player.getUUID());
        if (live != null) {
            live.connection.disconnect(Component.literal("done"));
        }
        helper.setBlock(STATION, Blocks.AIR);
        AABB around = new AABB(helper.absolutePos(STAND)).inflate(8);
        helper.getLevel()
                .getEntitiesOfClass(Entity.class, around, e -> !(e instanceof ServerPlayer))
                .forEach(Entity::discard);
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

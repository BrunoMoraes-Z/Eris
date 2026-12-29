// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.OpenView;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The player's own crafting grid behind the bridge (ADR-070, P2): no item is lost or doubled. */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class OwnGridGameTests {

    private static final String BATCH = "eris_own_grid";

    private OwnGridGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void theGridIsTheLiveMenuAlsoAfterARespawn(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        PlayerBridge wrapper = bridge(helper).wrap(player);
        InventoryBridge grid = wrapper.craftingGrid().orElseThrow();
        require(helper, grid.size() == 5, "size " + grid.size());
        require(helper, grid.viewers().equals(List.of(wrapper)), "viewers " + grid.viewers());
        require(
                helper,
                grid.menuTypeKey().equals(java.util.Optional.of("minecraft:crafting")),
                "key " + grid.menuTypeKey());

        grid.set(1, snapshot(helper, new ItemStack(Items.OAK_LOG, 2)));
        require(
                helper,
                player.inventoryMenu.getSlot(1).getItem().getCount() == 2,
                "not in the menu's grid");
        require(
                helper,
                player.inventoryMenu.getSlot(0).getItem().is(Items.OAK_PLANKS),
                "the menu did not recompute its result");
        require(helper, grid.get(0).typeKey().equals("minecraft:oak_planks"), "result not read");
        require(
                helper,
                grid.recipeKey().equals(java.util.Optional.of("minecraft:oak_planks")),
                "recipe " + grid.recipeKey());
        grid.set(1, ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0));

        ServerPlayer back =
                helper.getLevel()
                        .getServer()
                        .getPlayerList()
                        .respawn(player, false, Entity.RemovalReason.KILLED);
        grid.set(2, snapshot(helper, new ItemStack(Items.DIAMOND, 3)));
        require(
                helper,
                back.inventoryMenu.getSlot(2).getItem().getCount() == 3,
                "the grid did not follow the respawned player");
        back.inventoryMenu.getSlot(2).set(ItemStack.EMPTY);
        leave(helper, back);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aMenuWithoutAContainerOrTypeIsNotTheOwnScreen(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        PlayerBridge wrapper = bridge(helper).wrap(player);
        require(helper, wrapper.openView().menuTypeKey() == null, "own screen has a key");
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
                };
        OpenView open = wrapper.openView();
        player.containerMenu = player.inventoryMenu;
        require(helper, open.top().isEmpty() && open.menuTypeKey() != null, "key " + open);
        leave(helper, player);
        helper.succeed();
    }

    /** A handler empties the grid while the screen closes, before the game gives it back. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCloseHandlerThatEmptiesTheGridDoublesNothing(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        player.inventoryMenu.getSlot(1).set(new ItemStack(Items.DIAMOND, 7));
        List<Integer> seen = new ArrayList<>();
        try (Subscription closing =
                bridge(helper)
                        .inventoryHooks()
                        .close()
                        .subscribe(e -> {
                            if (!e.player().uuid().equals(player.getUUID())) {
                                return;
                            }
                            InventoryBridge grid = e.player().craftingGrid().orElseThrow();
                            ItemSnapshot taken = grid.get(1);
                            seen.add(taken.count());
                            e.player().inventory().set(0, taken);
                            grid.set(1, ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0));
                        })) {
            player.doCloseContainer();
        }
        require(helper, seen.equals(List.of(7)), "closes saw " + seen);
        require(helper, diamonds(helper, player) == 7, "diamonds " + diamonds(helper, player));
        player.getInventory().clearContent();
        leave(helper, player);
        helper.succeed();
    }

    /** As Paper: a quit with only the own screen fires no close, and the game drops the grid. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aQuitWithItemsInTheGridFiresNoCloseAndKeepsThem(GameTestHelper helper) {
        ServerPlayer player = join(helper);
        player.inventoryMenu.getSlot(1).set(new ItemStack(Items.DIAMOND, 7));
        int[] closes = new int[1];
        try (Subscription closing =
                bridge(helper)
                        .inventoryHooks()
                        .close()
                        .subscribe(e -> {
                            if (e.player().uuid().equals(player.getUUID())) {
                                closes[0]++;
                            }
                        })) {
            player.disconnect();
            leave(helper, player);
        }
        require(helper, closes[0] == 0, "closes " + closes[0]);
        // The departed object's slots are gone: only the ground and the saved data count.
        int dropped = ground(helper, player).stream().mapToInt(e -> e.getItem().getCount()).sum();
        require(helper, dropped == 7, "on the ground " + dropped);
        int saved = saved(helper, player);
        require(helper, saved == 0, "also saved with the player: " + saved);
        ground(helper, player).forEach(ItemEntity::discard);
        helper.succeed();
    }

    /** The diamonds in the saved data. Loads it into {@code player}: assert on the object first. */
    private static int saved(GameTestHelper helper, ServerPlayer player) {
        CompoundTag data = helper.getLevel().getServer().getPlayerList().load(player).orElseThrow();
        int count = 0;
        for (Tag tag : data.getList("Inventory", Tag.TAG_COMPOUND)) {
            CompoundTag item = (CompoundTag) tag;
            if (item.getString("id").equals("minecraft:diamond")) {
                count += item.getInt("count");
            }
        }
        return count;
    }

    private static List<ItemEntity> ground(GameTestHelper helper, ServerPlayer player) {
        return helper.getLevel()
                .getEntitiesOfClass(ItemEntity.class, new AABB(player.blockPosition()).inflate(8));
    }

    /** The diamonds in the player's inventory, grid, cursor and on the ground around. */
    private static int diamonds(GameTestHelper helper, ServerPlayer player) {
        int found = player.containerMenu.getCarried().getCount();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            found += player.getInventory().getItem(i).getCount();
        }
        for (int i = 1; i < 5; i++) {
            found += player.inventoryMenu.getSlot(i).getItem().getCount();
        }
        for (ItemEntity entity : ground(helper, player)) {
            found += entity.getItem().getCount();
        }
        return found;
    }

    private static ItemSnapshot snapshot(GameTestHelper helper, ItemStack stack) {
        return bridge(helper).itemCodec().snapshot(stack);
    }

    private static ServerPlayer join(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-g-" + id.toString().substring(0, 8)), false);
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
        player.moveTo(
                Vec3.atCenterOf(helper.absolutePos(new net.minecraft.core.BlockPos(1, 2, 1))));
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        var players = helper.getLevel().getServer().getPlayerList();
        if (players.getPlayer(player.getUUID()) != null) {
            players.remove(players.getPlayer(player.getUUID()));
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

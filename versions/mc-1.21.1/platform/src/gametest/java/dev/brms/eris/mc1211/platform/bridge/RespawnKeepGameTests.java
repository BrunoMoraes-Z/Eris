// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.PlayerHooks;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * What a plugin does to a player while the player respawns: Paper keeps the player object, so it
 * stays, and what the death dropped does not come back. A test subscribes, respawns and closes in
 * one tick, so no other test meets its handler.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings({"try", "removal"}) // held subscriptions; the only way to a player in the level
public final class RespawnKeepGameTests {

    private static final String BATCH = "eris_respawn_keep";

    private static final BlockPos AT = new BlockPos(2, 2, 2);

    private RespawnKeepGameTests() {}

    private static ErisGameBridge bridge() {
        return PluginService.bridge();
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static <T> void equal(GameTestHelper helper, T actual, T expected, String what) {
        require(helper, expected.equals(actual), what + ": " + actual + " instead of " + expected);
    }

    private static ServerPlayer player(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        BlockPos at = helper.absolutePos(AT);
        player.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        return player;
    }

    private static ServerPlayer respawn(GameTestHelper helper, ServerPlayer player) {
        ServerPlayer next =
                helper.getLevel()
                        .getServer()
                        .getPlayerList()
                        .respawn(player, false, Entity.RemovalReason.KILLED);
        next.connection.player = next;
        return next;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    private static void give(PlayerBridge player, int slot, Item item, int count) {
        player.inventory().set(slot, bridge().itemCodec().snapshot(new ItemStack(item, count)));
    }

    private static int held(ServerPlayer player, Item item) {
        return player.getInventory().countItem(item);
    }

    /** Takes what lies near the test's players, and says how much of {@code item} that was. */
    private static int sweep(GameTestHelper helper, Item item) {
        var found =
                helper.getLevel()
                        .getEntitiesOfClass(
                                ItemEntity.class, new AABB(helper.absolutePos(AT)).inflate(8));
        int count =
                found.stream()
                        .filter(entity -> entity.getItem().is(item))
                        .mapToInt(entity -> entity.getItem().getCount())
                        .sum();
        found.stream().filter(entity -> entity.getItem().is(item)).forEach(Entity::discard);
        return count;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKitGivenAtTheRespawnSurvivesADeath(GameTestHelper helper) {
        PlayerHooks hooks = bridge().hooks();
        ServerPlayer player = player(helper);
        sweep(helper, Items.DIRT);
        player.getInventory().setItem(5, new ItemStack(Items.DIRT, 10));
        player.getInventory().selected = 3;
        player.kill();
        try (Subscription s =
                hooks.respawn()
                        .subscribe(e -> {
                            // The handler's player is the dead one, and holds nothing.
                            give(e.player(), 3, Items.DIAMOND, 7);
                            give(e.player(), 39, Items.IRON_HELMET, 1);
                        })) {
            player = respawn(helper, player);
        }
        equal(helper, held(player, Items.DIAMOND), 7, "the kit");
        equal(helper, player.getInventory().armor.get(3).getItem(), Items.IRON_HELMET, "helmet");
        equal(helper, player.getMainHandItem().getItem(), Items.DIAMOND, "in the hand");
        equal(helper, held(player, Items.DIRT), 0, "dropped items that came back");
        equal(helper, sweep(helper, Items.DIRT), 10, "dropped items");
        leave(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aSavedInventoryWrittenBackExistsOnce(GameTestHelper helper) {
        PlayerHooks hooks = bridge().hooks();
        for (boolean keep : new boolean[] {false, true}) {
            var server = helper.getLevel().getServer();
            var rule = server.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY);
            boolean before = rule.get();
            rule.set(keep, server);
            try {
                ServerPlayer player = player(helper);
                sweep(helper, Items.DIRT);
                player.getInventory().setItem(5, new ItemStack(Items.DIRT, 10));
                player.kill();
                try (Subscription s =
                        hooks.respawn().subscribe(e -> give(e.player(), 5, Items.DIRT, 10))) {
                    player = respawn(helper, player);
                }
                equal(helper, held(player, Items.DIRT), 10, "held, keepInventory " + keep);
                // Without the rule the death dropped the dirt too, as on Paper for such a plugin.
                equal(helper, sweep(helper, Items.DIRT), keep ? 0 : 10, "dropped " + keep);
                // A handler that only reads changes nothing.
                player.getInventory().setItem(5, new ItemStack(Items.DIRT, 10));
                player.getInventory().selected = 6;
                player.kill();
                try (Subscription s =
                        hooks.respawn().subscribe(e -> e.player().inventory().get(5))) {
                    player = respawn(helper, player);
                }
                equal(helper, held(player, Items.DIRT), keep ? 10 : 0, "read only " + keep);
                equal(helper, player.getInventory().selected, 6, "held slot " + keep);
                sweep(helper, Items.DIRT);
                leave(helper, player);
            } finally {
                rule.set(before, server);
            }
        }
        helper.succeed();
    }

    /** A grave or keep-item mod gives back through NeoForge, as it does without plugins. */
    @GameTest(template = "empty", batch = BATCH)
    public static void whatAModRestoresStaysOnceBesideTheKit(GameTestHelper helper) {
        PlayerHooks hooks = bridge().hooks();
        ServerPlayer player = player(helper);
        UUID id = player.getUUID();
        sweep(helper, Items.DIRT);
        player.kill();
        // Kept by the mod in the dead player's own inventory, copied at the clone.
        player.getInventory().setItem(0, new ItemStack(Items.EMERALD, 2));
        Consumer<PlayerEvent.Clone> clone =
                e -> {
                    if (e.getEntity().getUUID().equals(id)) {
                        e.getEntity()
                                .getInventory()
                                .setItem(0, e.getOriginal().getInventory().getItem(0).copy());
                    }
                };
        // Kept by the mod elsewhere, given after the respawn into the first slot.
        Consumer<PlayerEvent.PlayerRespawnEvent> after =
                e -> {
                    if (e.getEntity().getUUID().equals(id)) {
                        e.getEntity().getInventory().add(new ItemStack(Items.GOLD_INGOT, 3));
                    }
                };
        NeoForge.EVENT_BUS.addListener(PlayerEvent.Clone.class, clone);
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerRespawnEvent.class, after);
        try (Subscription s =
                hooks.respawn()
                        .subscribe(e -> {
                            // The slot the mod fills at the clone, and an empty one.
                            give(e.player(), 1, Items.DIAMOND, 7);
                        })) {
            player = respawn(helper, player);
        } finally {
            NeoForge.EVENT_BUS.unregister(clone);
            NeoForge.EVENT_BUS.unregister(after);
        }
        equal(helper, held(player, Items.EMERALD), 2, "clone restore");
        equal(helper, held(player, Items.GOLD_INGOT), 3, "respawn restore");
        equal(helper, held(player, Items.DIAMOND), 7, "the kit");
        leave(helper, player);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKitGivenAtALostPointSurvivesADeath(GameTestHelper helper) {
        PlayerHooks hooks = bridge().hooks();
        ServerPlayer player = player(helper);
        player.setRespawnPosition(
                Level.OVERWORLD, helper.absolutePos(new BlockPos(1, 2, 1)), 0, false, false);
        player.kill();
        try (Subscription s =
                        hooks.respawn().subscribe(e -> give(e.player(), 0, Items.DIAMOND, 2));
                Subscription t =
                        hooks.spawnPoint().subscribe(e -> give(e.player(), 1, Items.EMERALD, 3))) {
            player = respawn(helper, player);
        }
        equal(helper, held(player, Items.DIAMOND), 2, "given at the respawn");
        equal(helper, held(player, Items.EMERALD), 3, "given at the lost point");
        leave(helper, player);
        helper.succeed();
    }

    /** Passes with the delayed removal of fix/kick-in-handlers (ADR-009 amendment). */
    @GameTest(template = "empty", batch = BATCH)
    public static void aKickDuringARespawnRemovesThePlayer(GameTestHelper helper) {
        PlayerHooks hooks = bridge().hooks();
        var list = helper.getLevel().getServer().getPlayerList();
        ServerPlayer first = player(helper);
        first.kill();
        try (Subscription s = hooks.respawn().subscribe(e -> e.player().kick("bye"))) {
            respawn(helper, first);
        }
        ServerPlayer second = player(helper);
        second.setRespawnPosition(
                Level.OVERWORLD, helper.absolutePos(new BlockPos(1, 2, 1)), 0, false, false);
        second.kill();
        try (Subscription s = hooks.spawnPoint().subscribe(e -> e.player().kick("bye"))) {
            respawn(helper, second);
        }
        helper.runAfterDelay(
                5,
                () -> {
                    for (ServerPlayer kicked : new ServerPlayer[] {first, second}) {
                        require(
                                helper,
                                list.getPlayer(kicked.getUUID()) == null
                                        && list.getPlayers().stream()
                                                .noneMatch(
                                                        p -> p.getUUID().equals(kicked.getUUID())),
                                "the kicked player is still listed");
                    }
                    sweep(helper, Items.DIRT);
                    helper.succeed();
                });
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import static dev.brms.eris.mc1211.platform.bridge.WearGameTests.bridge;
import static dev.brms.eris.mc1211.platform.bridge.WearGameTests.combat;
import static dev.brms.eris.mc1211.platform.bridge.WearGameTests.equal;
import static dev.brms.eris.mc1211.platform.bridge.WearGameTests.items;
import static dev.brms.eris.mc1211.platform.bridge.WearGameTests.mock;
import static dev.brms.eris.mc1211.platform.bridge.WearGameTests.require;
import static dev.brms.eris.mc1211.platform.bridge.WearGameTests.wear;

import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-071 track I2 with a player that leaves: a kick from a handler, and damage or death while the
 * player quits. Each test follows the items to the end: what was saved, what lies or flies in the
 * world, and what the player has after joining again and respawning. The kick tests rely on the
 * removal waiting for the action (ADR-009, amendment I).
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // held subscriptions
public final class WearKickGameTests {

    private static final BlockPos AT = new BlockPos(2, 2, 2);
    private static final int SETTLE = 10;

    private WearKickGameTests() {}

    private static ServerPlayer player(GameTestHelper helper) {
        ServerPlayer player = mock(helper).player();
        // A mock connection does not tick its player: past the spawn invulnerability by hand.
        for (int i = 0; i < 70; i++) {
            player.tick();
        }
        player.getInventory().selected = 0;
        return player;
    }

    private static void kick(ServerPlayer player) {
        player.connection.disconnect(Component.literal("by a handler"));
    }

    /** The projectiles of {@code owner}; its saved data names the owner, also after it left. */
    private static <T extends Entity> int flying(GameTestHelper helper, Class<T> type, UUID owner) {
        return helper.getLevel()
                .getEntitiesOfClass(
                        type,
                        new AABB(helper.absolutePos(AT)).inflate(16),
                        entity ->
                                owner.equals(
                                        entity.saveWithoutId(new CompoundTag()).getUUID("Owner")))
                .size();
    }

    private static int dropped(GameTestHelper helper, Item item) {
        return helper
                .getLevel()
                .getEntitiesOfClass(
                        ItemEntity.class,
                        new AABB(helper.absolutePos(AT)).inflate(16),
                        entity -> entity.getItem().is(item))
                .stream()
                .mapToInt(entity -> entity.getItem().getCount())
                .sum();
    }

    /**
     * After the player is gone: joins it again from what was saved, respawns it if that was a dead
     * player, and hands over the player of the end of the story. The saved player is dead exactly
     * when {@code died}.
     */
    private static void rejoin(
            GameTestHelper helper, ServerPlayer gone, boolean died, Consumer<ServerPlayer> check) {
        var players = helper.getLevel().getServer().getPlayerList();
        helper.runAfterDelay(
                SETTLE,
                () -> {
                    require(helper, players.getPlayer(gone.getUUID()) == null, "still listed");
                    var data = players.load(gone).orElseThrow();
                    float health = data.getFloat("Health");
                    require(
                            helper,
                            died ? health <= 0 : health > 0,
                            "saved health " + health + ", died " + died);
                    ServerPlayer back = WearGameTests.join(helper, gone.getGameProfile()).player();
                    if (back.isDeadOrDying()) {
                        back = players.respawn(back, false, Entity.RemovalReason.KILLED);
                    }
                    require(helper, back.isAlive(), "not alive after joining again");
                    try {
                        check.accept(back);
                    } finally {
                        players.remove(back);
                    }
                    helper.succeed();
                });
    }

    /** The copies the player and the ground hold together. */
    private static int held(GameTestHelper helper, ServerPlayer player, Item item) {
        return player.getInventory().countItem(item) + dropped(helper, item);
    }

    @GameTest(template = "empty", batch = "eris_wear_kick_throw")
    public static void aKickAtATridentThrowKeepsOneTrident(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        ItemStack trident = new ItemStack(Items.TRIDENT);
        player.setItemInHand(InteractionHand.MAIN_HAND, trident);
        try (Subscription s = items(helper).itemDamage().subscribe(e -> kick(player))) {
            player.startUsingItem(InteractionHand.MAIN_HAND);
            trident.releaseUsing(helper.getLevel(), player, trident.getUseDuration(player) - 20);
        }
        int thrown = flying(helper, ThrownTrident.class, player.getUUID());
        rejoin(
                helper,
                player,
                false,
                back -> equal(helper, thrown + held(helper, back, Items.TRIDENT), 1, "tridents"));
    }

    @GameTest(template = "empty", batch = "eris_wear_kick_armor")
    public static void aKickAtTheArmorOfALethalHitKeepsOneOfEach(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        player.getInventory().add(new ItemStack(Items.DIAMOND, 5));
        try (Subscription s = items(helper).itemDamage().subscribe(e -> kick(player))) {
            player.invulnerableTime = 0;
            player.hurt(player.damageSources().cactus(), 200);
        }
        require(helper, player.isDeadOrDying(), "the hit was not lethal");
        rejoin(
                helper,
                player,
                true,
                back -> {
                    equal(helper, held(helper, back, Items.DIAMOND), 5, "diamonds");
                    equal(helper, held(helper, back, Items.IRON_CHESTPLATE), 1, "chestplates");
                });
    }

    @GameTest(template = "empty", batch = "eris_wear_kick_break")
    public static void aKickAtABreakLetsTheItemBreak(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        ItemStack shears = new ItemStack(Items.SHEARS);
        shears.setDamageValue(shears.getMaxDamage() - 1);
        player.setItemInHand(InteractionHand.MAIN_HAND, shears);
        try (Subscription s = items(helper).itemBreak().subscribe(e -> kick(player))) {
            wear(shears, 1, player);
        }
        rejoin(
                helper,
                player,
                false,
                back -> equal(helper, held(helper, back, Items.SHEARS), 0, "broken shears"));
    }

    @GameTest(template = "empty", batch = "eris_wear_kick_pearl")
    public static void aKickAtACooldownSpendsOnePearl(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.ENDER_PEARL, 4));
        try (Subscription s = items(helper).cooldown().subscribe(e -> kick(player))) {
            player.gameMode.useItem(
                    player,
                    helper.getLevel(),
                    player.getItemInHand(InteractionHand.MAIN_HAND),
                    InteractionHand.MAIN_HAND);
        }
        int thrown = flying(helper, ThrownEnderpearl.class, player.getUUID());
        rejoin(
                helper,
                player,
                false,
                back -> equal(helper, thrown + held(helper, back, Items.ENDER_PEARL), 4, "pearls"));
    }

    private static void kickAtADeath(GameTestHelper helper, boolean totem, boolean cancel) {
        ServerPlayer player = player(helper);
        if (totem) {
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.TOTEM_OF_UNDYING));
        }
        player.getInventory().add(new ItemStack(Items.DIAMOND, 5));
        try (Subscription s =
                combat(helper)
                        .resurrect()
                        .subscribe(e -> {
                            kick(player);
                            e.cancelled(cancel);
                        })) {
            player.invulnerableTime = 0;
            player.hurt(player.damageSources().generic(), 1000);
        }
        boolean died = cancel;
        rejoin(
                helper,
                player,
                died,
                back -> {
                    equal(helper, held(helper, back, Items.DIAMOND), 5, "diamonds");
                    // A totem that saved is used up; one that did not drops with the rest.
                    equal(
                            helper,
                            held(helper, back, Items.TOTEM_OF_UNDYING),
                            totem && died ? 1 : 0,
                            "totems");
                });
    }

    @GameTest(template = "empty", batch = "eris_wear_kick_totem")
    public static void aKickAtATotemUsesIt(GameTestHelper helper) {
        kickAtADeath(helper, true, false);
    }

    @GameTest(template = "empty", batch = "eris_wear_kick_totem_refused")
    public static void aKickAtARefusedTotemDropsEverythingOnce(GameTestHelper helper) {
        kickAtADeath(helper, true, true);
    }

    @GameTest(template = "empty", batch = "eris_wear_kick_lifted")
    public static void aKickAtALiftedDeathKeepsEverything(GameTestHelper helper) {
        kickAtADeath(helper, false, false);
    }

    @GameTest(template = "empty", batch = "eris_wear_kick_death")
    public static void aKickAtADeathDropsEverythingOnce(GameTestHelper helper) {
        kickAtADeath(helper, false, true);
    }

    /** What a mod or a combat-log plugin does to a player that is leaving. */
    private static void whileQuitting(
            GameTestHelper helper, ServerPlayer player, Consumer<ServerPlayer> action) {
        Consumer<PlayerEvent.PlayerLoggedOutEvent> quit =
                event -> {
                    if (event.getEntity() == player) {
                        action.accept(player);
                    }
                };
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedOutEvent.class, quit);
        try {
            kick(player);
        } finally {
            NeoForge.EVENT_BUS.unregister(quit);
        }
    }

    private static void deathWhileQuitting(
            GameTestHelper helper, Consumer<ServerPlayer> death, int questions) {
        ServerPlayer player = player(helper);
        player.getInventory().add(new ItemStack(Items.DIAMOND, 5));
        int[] asked = new int[1];
        try (Subscription wear = items(helper).itemDamage().subscribe(e -> {});
                Subscription totem = combat(helper).resurrect().subscribe(e -> asked[0]++)) {
            whileQuitting(helper, player, death);
        }
        require(helper, player.isDeadOrDying(), "the player did not die");
        equal(helper, asked[0], questions, "resurrect questions");
        rejoin(
                helper,
                player,
                true,
                back -> equal(helper, held(helper, back, Items.DIAMOND), 5, "diamonds"));
    }

    @GameTest(template = "empty", batch = "eris_wear_quit_kill")
    public static void aKillWhileQuittingDropsTheInventory(GameTestHelper helper) {
        // A kill goes through totems, so nobody is asked.
        deathWhileQuitting(helper, ServerPlayer::kill, 0);
    }

    @GameTest(template = "empty", batch = "eris_wear_quit_hurt")
    public static void aLethalHitWhileQuittingDropsTheInventory(GameTestHelper helper) {
        deathWhileQuitting(
                helper,
                player -> {
                    player.invulnerableTime = 0;
                    player.hurt(player.damageSources().generic(), 1000);
                },
                1);
    }

    @GameTest(template = "empty", batch = "eris_wear_quit_wear")
    public static void wearWhileQuittingIsStillAsked(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        ItemStack pickaxe = new ItemStack(Items.IRON_PICKAXE);
        player.setItemInHand(InteractionHand.MAIN_HAND, pickaxe);
        int[] asked = new int[1];
        try (Subscription s =
                items(helper)
                        .itemDamage()
                        .subscribe(e -> {
                            asked[0]++;
                            e.damage(3);
                        })) {
            whileQuitting(helper, player, quitting -> wear(pickaxe, 1, quitting));
        }
        equal(helper, asked[0], 1, "questions");
        equal(helper, pickaxe.getDamageValue(), 3, "damage");
        rejoin(
                helper,
                player,
                false,
                back -> equal(helper, back.getMainHandItem().getDamageValue(), 3, "saved damage"));
    }

    /** One trident with listeners on the damage, the launch and the spawn; one of them kicks. */
    private static void kickAtACombinedThrow(GameTestHelper helper, String from) {
        ServerPlayer player = player(helper);
        ItemStack trident = new ItemStack(Items.TRIDENT);
        player.setItemInHand(InteractionHand.MAIN_HAND, trident);
        UUID id = player.getUUID();
        int[] kicks = new int[1];
        Runnable kick =
                () -> {
                    kicks[0]++;
                    kick(player);
                };
        try (Subscription damage =
                        items(helper)
                                .itemDamage()
                                .subscribe(e -> {
                                    if (from.equals("damage")) {
                                        kick.run();
                                    }
                                });
                Subscription launch =
                        items(helper)
                                .launch()
                                .subscribe(e -> {
                                    if (from.equals("launch")) {
                                        kick.run();
                                    }
                                });
                Subscription spawn =
                        bridge(helper)
                                .entityHooks()
                                .spawn()
                                .subscribe(e -> {
                                    var where = e.entity().location();
                                    if (from.equals("spawn")
                                            && Math.abs(where.x() - player.getX()) < 2
                                            && Math.abs(where.z() - player.getZ()) < 2) {
                                        kick.run();
                                    }
                                })) {
            player.startUsingItem(InteractionHand.MAIN_HAND);
            trident.releaseUsing(helper.getLevel(), player, trident.getUseDuration(player) - 20);
        }
        equal(helper, kicks[0], 1, "kicks from " + from);
        int thrown = flying(helper, ThrownTrident.class, id);
        rejoin(
                helper,
                player,
                false,
                back -> equal(helper, thrown + held(helper, back, Items.TRIDENT), 1, "tridents"));
    }

    @GameTest(template = "empty", batch = "eris_wear_kick_combined_damage")
    public static void aKickAtTheDamageOfAHeardThrowKeepsOneTrident(GameTestHelper helper) {
        kickAtACombinedThrow(helper, "damage");
    }

    @GameTest(template = "empty", batch = "eris_wear_kick_combined_launch")
    public static void aKickAtTheLaunchOfAHeardThrowKeepsOneTrident(GameTestHelper helper) {
        kickAtACombinedThrow(helper, "launch");
    }

    @GameTest(template = "empty", batch = "eris_wear_kick_combined_spawn")
    public static void aKickAtTheSpawnOfAHeardThrowKeepsOneTrident(GameTestHelper helper) {
        kickAtACombinedThrow(helper, "spawn");
    }
}

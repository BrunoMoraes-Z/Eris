// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.CombatHooks;
import dev.brms.eris.bridge.ItemBreak;
import dev.brms.eris.bridge.ItemCooldown;
import dev.brms.eris.bridge.ItemDamage;
import dev.brms.eris.bridge.ItemUseHooks;
import dev.brms.eris.bridge.Resurrect;
import dev.brms.eris.bridge.Riptide;
import dev.brms.eris.bridge.ShieldDisable;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModWear;
import dev.brms.eris.mc1211.platform.WearMixinSupport;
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
import net.minecraft.network.protocol.game.ClientboundCooldownPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingUseTotemEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-071 track I2: wear, cooldowns, shields, riptide and totems. A test subscribes, acts and
 * closes in one tick, except where the game needs ticks of its own; those filter by their own
 * player.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // held subscriptions
public final class WearGameTests {

    private static final String BATCH = "eris_wear";
    private static final BlockPos AT = new BlockPos(2, 2, 2);

    private WearGameTests() {}

    record Mock(ServerPlayer player, EmbeddedChannel channel) {}

    static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    static ItemUseHooks items(GameTestHelper helper) {
        return bridge(helper).hooks().items();
    }

    static CombatHooks combat(GameTestHelper helper) {
        return bridge(helper).entityHooks().combat();
    }

    static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    static <T> void equal(GameTestHelper helper, T actual, T expected, String what) {
        require(helper, expected.equals(actual), what + ": " + actual + " instead of " + expected);
    }

    static Mock mock(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        return join(helper, new GameProfile(id, "eris-w-" + id.toString().substring(0, 8)));
    }

    /** Joins a player of {@code profile}, which loads what was saved of it. */
    static Mock join(GameTestHelper helper, GameProfile profile) {
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(profile, false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        net.neoforged.neoforge.network.registration.NetworkRegistry.configureMockConnection(
                connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        BlockPos at = helper.absolutePos(AT);
        player.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        return new Mock(player, channel);
    }

    static void remove(GameTestHelper helper, Mock mock) {
        if (!mock.player().hasDisconnected()) {
            helper.getLevel().getServer().getPlayerList().remove(mock.player());
        }
    }

    /** The durations of the cooldown packets of {@code item} sent since the last call. */
    private static List<Integer> cooldownPackets(Mock mock, net.minecraft.world.item.Item item) {
        mock.channel().runPendingTasks();
        List<Integer> durations = new ArrayList<>();
        Object packet;
        while ((packet = mock.channel().readOutbound()) != null) {
            if (packet instanceof ClientboundCooldownPacket cooldown && cooldown.item() == item) {
                durations.add(cooldown.duration());
            }
        }
        return durations;
    }

    static void wear(ItemStack stack, int amount, LivingEntity holder) {
        stack.hurtAndBreak(amount, holder, EquipmentSlot.MAINHAND);
    }

    private static Zombie zombie(GameTestHelper helper) {
        Zombie zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, AT);
        zombie.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
        zombie.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        zombie.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
        return zombie;
    }

    private static void kill(LivingEntity entity) {
        entity.invulnerableTime = 0;
        entity.hurt(entity.damageSources().generic(), 1000);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void wearMixinsApplied(GameTestHelper helper) {
        for (String mixin :
                List.of(
                        "ItemStackWearMixin",
                        "ItemCooldownsWearMixin",
                        "ServerItemCooldownsAccess",
                        "CooldownInstanceAccess",
                        "ShieldDisableMixin",
                        "TridentItemWearMixin",
                        "TotemUseMixin",
                        "EnderpearlWearMixin")) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void switchesFollowTheSubscribers(GameTestHelper helper) {
        require(helper, WearMixinSupport.damage() == null, "damage armed without a subscriber");
        require(helper, WearMixinSupport.totem() == null, "totem armed without a subscriber");
        try (Subscription damage = items(helper).itemDamage().subscribe(e -> {});
                Subscription totem = combat(helper).resurrect().subscribe(e -> {})) {
            require(helper, WearMixinSupport.damage() != null, "damage not armed");
            require(helper, WearMixinSupport.totem() != null, "totem not armed");
            require(helper, WearMixinSupport.breaking() == null, "break armed by another hook");
        }
        require(helper, WearMixinSupport.damage() == null, "damage stayed armed");
        require(helper, WearMixinSupport.totem() == null, "totem stayed armed");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void damageIsAskedEditedAndRefused(GameTestHelper helper) {
        Mock mock = mock(helper);
        try {
            ItemStack pickaxe = new ItemStack(Items.IRON_PICKAXE);
            mock.player().setItemInHand(InteractionHand.MAIN_HAND, pickaxe);
            List<ItemDamage> asked = new ArrayList<>();
            try (Subscription s = items(helper).itemDamage().subscribe(asked::add)) {
                wear(pickaxe, 2, mock.player());
            }
            equal(helper, pickaxe.getDamageValue(), 2, "a heard damage");
            equal(helper, asked.size(), 1, "questions");
            equal(helper, asked.get(0).originalDamage(), 2, "original");
            equal(helper, asked.get(0).item().typeKey(), "minecraft:iron_pickaxe", "item");
            try (Subscription s = items(helper).itemDamage().subscribe(e -> e.cancelled(true))) {
                wear(pickaxe, 2, mock.player());
            }
            equal(helper, pickaxe.getDamageValue(), 2, "a refused damage");
            try (Subscription s = items(helper).itemDamage().subscribe(e -> e.damage(7))) {
                wear(pickaxe, 1, mock.player());
            }
            equal(helper, pickaxe.getDamageValue(), 9, "an edited damage");

            // Unbreaking comes first: the question carries the damage it left and the one before.
            ItemStack lasting = new ItemStack(Items.IRON_PICKAXE);
            lasting.enchant(
                    helper.getLevel()
                            .registryAccess()
                            .lookupOrThrow(Registries.ENCHANTMENT)
                            .getOrThrow(Enchantments.UNBREAKING),
                    3);
            List<ItemDamage> unbreaking = new ArrayList<>();
            try (Subscription s = items(helper).itemDamage().subscribe(unbreaking::add)) {
                wear(lasting, 200, mock.player());
            }
            equal(helper, unbreaking.get(0).originalDamage(), 200, "before Unbreaking");
            require(
                    helper,
                    unbreaking.get(0).damage() < 200,
                    "Unbreaking did not run before the question");
            equal(helper, lasting.getDamageValue(), unbreaking.get(0).damage(), "after it");
        } finally {
            remove(helper, mock);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theLastPointBreaksOnlyWhenNotRefused(GameTestHelper helper) {
        Mock mock = mock(helper);
        try {
            ItemStack shears = new ItemStack(Items.SHEARS);
            shears.setDamageValue(shears.getMaxDamage() - 1);
            mock.player().setItemInHand(InteractionHand.MAIN_HAND, shears);
            List<ItemBreak> broke = new ArrayList<>();
            try (Subscription breaks = items(helper).itemBreak().subscribe(broke::add)) {
                try (Subscription s =
                        items(helper).itemDamage().subscribe(e -> e.cancelled(true))) {
                    wear(shears, 1, mock.player());
                }
                equal(helper, shears.getCount(), 1, "a refused last point");
                equal(helper, broke.size(), 0, "breaks after a refusal");
                wear(shears, 1, mock.player());
                equal(helper, shears.getCount(), 0, "broken");
                equal(helper, broke.size(), 1, "break events");
                equal(helper, broke.get(0).item().typeKey(), "minecraft:shears", "broken item");
                equal(helper, broke.get(0).item().count(), 1, "still whole when reported");

                ItemStack fresh = new ItemStack(Items.SHEARS);
                mock.player().setItemInHand(InteractionHand.MAIN_HAND, fresh);
                try (Subscription s = items(helper).itemDamage().subscribe(e -> e.damage(10_000))) {
                    wear(fresh, 1, mock.player());
                }
                equal(helper, fresh.getCount(), 0, "broken by an edit");
                equal(helper, broke.size(), 2, "break events");
            }
        } finally {
            remove(helper, mock);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aMobIsAskedAndAPoweredToolIsNot(GameTestHelper helper) {
        Zombie zombie = zombie(helper);
        ItemStack sword = new ItemStack(Items.IRON_SWORD);
        zombie.setItemSlot(EquipmentSlot.MAINHAND, sword);
        List<ItemDamage> asked = new ArrayList<>();
        try (Subscription s =
                items(helper)
                        .itemDamage()
                        .subscribe(e -> {
                            asked.add(e);
                            e.cancelled(true);
                        })) {
            wear(sword, 1, zombie);
            equal(helper, asked.size(), 1, "questions about a mob");
            equal(helper, sword.getDamageValue(), 0, "refused");
            ItemStack powered = new ItemStack(TestModWear.POWERED);
            wear(powered, 5, zombie);
            equal(helper, asked.size(), 1, "a tool that takes its own damage is not asked about");
            equal(helper, powered.getDamageValue(), 0, "the mod's damage");
        }
        zombie.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerThatTakesTheItemOrTheHolderLosesNothing(GameTestHelper helper) {
        Mock mock = mock(helper);
        try {
            ItemStack pickaxe = new ItemStack(Items.IRON_PICKAXE);
            mock.player().setItemInHand(InteractionHand.MAIN_HAND, pickaxe);
            try (Subscription s =
                    items(helper)
                            .itemDamage()
                            .subscribe(e -> {
                                e.item().setCount(0);
                            })) {
                wear(pickaxe, 1, mock.player());
            }
            require(helper, mock.player().getMainHandItem().isEmpty(), "the item came back");
            ItemStack axe = new ItemStack(Items.IRON_AXE);
            Zombie zombie = zombie(helper);
            zombie.setItemSlot(EquipmentSlot.MAINHAND, axe);
            try (Subscription s = items(helper).itemDamage().subscribe(e -> zombie.discard())) {
                wear(axe, 1, zombie);
            }
            equal(helper, axe.getCount(), 1, "the axe of a removed mob");
        } finally {
            remove(helper, mock);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void cooldownsAreEditedAndRefused(GameTestHelper helper) {
        Mock mock = mock(helper);
        try {
            var cooldowns = mock.player().getCooldowns();
            List<ItemCooldown> asked = new ArrayList<>();
            cooldownPackets(mock, Items.ENDER_PEARL);
            try (Subscription s =
                    items(helper)
                            .cooldown()
                            .subscribe(e -> {
                                asked.add(e);
                                e.cancelled(true);
                            })) {
                cooldowns.addCooldown(Items.ENDER_PEARL, 20);
            }
            require(helper, !cooldowns.isOnCooldown(Items.ENDER_PEARL), "a refused cooldown runs");
            equal(helper, cooldownPackets(mock, Items.ENDER_PEARL), List.of(0), "to the client");
            equal(helper, asked.get(0).itemKey(), "minecraft:ender_pearl", "item");
            equal(helper, asked.get(0).ticks(), 20, "ticks");
            try (Subscription s = items(helper).cooldown().subscribe(e -> e.ticks(7))) {
                cooldowns.addCooldown(Items.ENDER_PEARL, 20);
            }
            require(helper, cooldowns.isOnCooldown(Items.ENDER_PEARL), "an edited cooldown");
            equal(helper, cooldownPackets(mock, Items.ENDER_PEARL), List.of(7), "to the client");
            try (Subscription s = items(helper).cooldown().subscribe(e -> e.cancelled(true))) {
                cooldowns.addCooldown(Items.ENDER_PEARL, 40);
            }
            equal(
                    helper,
                    cooldownPackets(mock, Items.ENDER_PEARL),
                    List.of(7),
                    "the older cooldown stays on the client");
        } finally {
            remove(helper, mock);
        }
        helper.succeed();
    }

    /** A hit on a raised shield with an axe, once the player can be hurt and the shield blocks. */
    private static void block(GameTestHelper helper, Consumer<Mock> setup, Consumer<Mock> check) {
        Mock mock = mock(helper);
        try {
            ServerPlayer player = mock.player();
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.SHIELD));
            // A mock connection does not tick its player: past the spawn invulnerability by hand.
            for (int i = 0; i < 70; i++) {
                player.tick();
            }
            player.startUsingItem(InteractionHand.OFF_HAND);
            for (int i = 0; i < 10; i++) {
                player.doTick();
            }
            Zombie attacker = zombie(helper);
            attacker.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_AXE));
            attacker.moveTo(player.getX(), player.getY(), player.getZ() + 1.5);
            player.setYRot(0);
            player.setYHeadRot(0);
            player.setXRot(0);
            require(helper, player.isBlocking(), "the shield is not up");
            setup.accept(mock);
            player.invulnerableTime = 0;
            player.hurt(player.damageSources().mobAttack(attacker), 4);
            check.accept(mock);
            attacker.discard();
        } finally {
            remove(helper, mock);
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedShieldDisableKeepsTheShieldUp(GameTestHelper helper) {
        List<ShieldDisable> asked = new ArrayList<>();
        Subscription[] held = new Subscription[1];
        block(
                helper,
                mock ->
                        held[0] =
                                items(helper)
                                        .shieldDisable()
                                        .subscribe(e -> {
                                            asked.add(e);
                                            e.cancelled(true);
                                        }),
                mock -> {
                    held[0].close();
                    equal(helper, asked.size(), 1, "questions");
                    equal(helper, asked.get(0).ticks(), 100, "ticks");
                    require(helper, mock.player().isUsingItem(), "the shield was lowered");
                    require(
                            helper,
                            !mock.player().getCooldowns().isOnCooldown(Items.SHIELD),
                            "a cooldown started");
                });
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anEditedShieldDisableReachesTheCooldown(GameTestHelper helper) {
        List<ItemCooldown> cooldowns = new ArrayList<>();
        Subscription[] held = new Subscription[2];
        block(
                helper,
                mock -> {
                    held[0] = items(helper).shieldDisable().subscribe(e -> e.ticks(13));
                    held[1] = items(helper).cooldown().subscribe(cooldowns::add);
                },
                mock -> {
                    held[0].close();
                    held[1].close();
                    equal(helper, cooldowns.size(), 1, "cooldown questions");
                    equal(helper, cooldowns.get(0).ticks(), 13, "ticks of the cooldown");
                    require(helper, !mock.player().isUsingItem(), "the shield stayed up");
                    equal(
                            helper,
                            WearMixinSupport.shieldTicks(),
                            WearMixinSupport.NOT_ASKED,
                            "the note");
                });
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void riptideIsReportedWithItsPush(GameTestHelper helper) {
        Mock mock = mock(helper);
        BlockPos feet = helper.absolutePos(AT);
        try {
            ServerPlayer player = mock.player();
            helper.setBlock(AT, Blocks.WATER);
            helper.setBlock(AT.above(), Blocks.WATER);
            player.moveTo(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5, 0, 0);
            player.baseTick();
            require(helper, player.isInWaterOrRain(), "not in water");
            ItemStack trident = new ItemStack(Items.TRIDENT);
            trident.enchant(
                    helper.getLevel()
                            .registryAccess()
                            .lookupOrThrow(Registries.ENCHANTMENT)
                            .getOrThrow(Enchantments.RIPTIDE),
                    1);
            player.setItemInHand(InteractionHand.MAIN_HAND, trident);
            List<Riptide> asked = new ArrayList<>();
            try (Subscription s = items(helper).riptide().subscribe(asked::add)) {
                player.startUsingItem(InteractionHand.MAIN_HAND);
                trident.releaseUsing(
                        helper.getLevel(), player, trident.getUseDuration(player) - 20);
            }
            equal(helper, asked.size(), 1, "riptide events");
            require(helper, asked.get(0).velocity().z() > 1, "velocity " + asked.get(0).velocity());
            equal(helper, asked.get(0).item().typeKey(), "minecraft:trident", "item");
        } finally {
            remove(helper, mock);
            helper.setBlock(AT, Blocks.AIR);
            helper.setBlock(AT.above(), Blocks.AIR);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aTridentBrokenByAnEditIsNotThrown(GameTestHelper helper) {
        Mock mock = mock(helper);
        try {
            ServerPlayer player = mock.player();
            ItemStack trident = new ItemStack(Items.TRIDENT);
            player.setItemInHand(InteractionHand.MAIN_HAND, trident);
            try (Subscription s = items(helper).itemDamage().subscribe(e -> e.damage(10_000))) {
                player.startUsingItem(InteractionHand.MAIN_HAND);
                trident.releaseUsing(
                        helper.getLevel(), player, trident.getUseDuration(player) - 20);
            }
            require(helper, trident.isEmpty(), "the trident did not break");
            require(helper, player.getInventory().isEmpty(), "something stayed in the inventory");
            equal(
                    helper,
                    helper.getLevel()
                            .getEntitiesOfClass(
                                    ThrownTrident.class,
                                    new AABB(helper.absolutePos(AT)).inflate(4))
                            .size(),
                    0,
                    "thrown tridents");
        } finally {
            remove(helper, mock);
        }
        helper.succeed();
    }

    private static int totems(LivingEntity entity) {
        int count = 0;
        for (InteractionHand hand : InteractionHand.values()) {
            if (entity.getItemInHand(hand).is(Items.TOTEM_OF_UNDYING)) {
                count += entity.getItemInHand(hand).getCount();
            }
        }
        return count;
    }

    private static Zombie totemHolder(GameTestHelper helper) {
        Zombie zombie = zombie(helper);
        zombie.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
        zombie.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
        return zombie;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aTotemIsAskedOnceAndExactlyOneIsUsed(GameTestHelper helper) {
        List<Resurrect> asked = new ArrayList<>();
        Zombie saved = totemHolder(helper);
        try (Subscription s = combat(helper).resurrect().subscribe(asked::add)) {
            kill(saved);
        }
        require(helper, saved.isAlive(), "the totem did not save");
        equal(helper, totems(saved), 1, "totems left");
        equal(helper, asked.size(), 1, "questions");
        equal(helper, asked.get(0).offHand().orElse(null), false, "hand");
        require(helper, !asked.get(0).cancelled(), "started cancelled with a totem");
        saved.discard();

        asked.clear();
        Zombie refused = totemHolder(helper);
        try (Subscription s =
                combat(helper)
                        .resurrect()
                        .subscribe(e -> {
                            asked.add(e);
                            e.cancelled(true);
                        })) {
            kill(refused);
        }
        require(helper, refused.isDeadOrDying(), "a refused totem saved");
        equal(helper, asked.size(), 1, "questions after a refusal");
        equal(helper, totems(refused), 2, "totems after a refusal");
        refused.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aDeathWithoutATotemStartsCancelledAndCanBeLifted(GameTestHelper helper) {
        List<Resurrect> asked = new ArrayList<>();
        Zombie dies = zombie(helper);
        try (Subscription s = combat(helper).resurrect().subscribe(asked::add)) {
            kill(dies);
        }
        require(helper, dies.isDeadOrDying(), "saved without anyone asking for it");
        equal(helper, asked.size(), 1, "questions");
        require(helper, asked.get(0).cancelled(), "not started cancelled");
        require(helper, asked.get(0).offHand().isEmpty(), "a hand without a totem");
        dies.discard();

        Zombie lifted = zombie(helper);
        try (Subscription s = combat(helper).resurrect().subscribe(e -> e.cancelled(false))) {
            kill(lifted);
        }
        require(helper, lifted.isAlive(), "the lifted death happened");
        equal(helper, lifted.getHealth(), 1.0F, "health");
        require(
                helper,
                // Regeneration does nothing to the undead.
                lifted.hasEffect(net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE),
                "no fire resistance");
        lifted.discard();

        // A source that gets through totems is not asked about.
        asked.clear();
        Zombie bypass = zombie(helper);
        try (Subscription s = combat(helper).resurrect().subscribe(asked::add)) {
            bypass.hurt(bypass.damageSources().genericKill(), 1000);
        }
        equal(helper, asked.size(), 0, "questions about a bypassing source");
        bypass.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aTotemAModRefusedStaysRefused(GameTestHelper helper) {
        List<Resurrect> asked = new ArrayList<>();
        Zombie zombie = totemHolder(helper);
        Zombie both = totemHolder(helper);
        Consumer<LivingUseTotemEvent> mod =
                event -> {
                    if (event.getEntity() == both
                            || event.getEntity() == zombie
                                    && event.getHandHolding() == InteractionHand.MAIN_HAND) {
                        event.setCanceled(true);
                    }
                };
        NeoForge.EVENT_BUS.addListener(LivingUseTotemEvent.class, mod);
        try (Subscription s = combat(helper).resurrect().subscribe(asked::add)) {
            kill(zombie);
            require(helper, zombie.isAlive(), "the other totem did not save");
            equal(helper, asked.size(), 1, "questions");
            equal(helper, asked.get(0).offHand().orElse(null), true, "the hand the mod allowed");
            equal(helper, totems(zombie), 1, "one used");
            asked.clear();
            kill(both);
            require(helper, both.isDeadOrDying(), "a totem a mod refused saved");
            equal(helper, asked.size(), 0, "asked about totems a mod refused");
            equal(helper, totems(both), 2, "totems");
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
        }
        zombie.discard();
        both.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerThatRemovesTheDyingUsesOneTotem(GameTestHelper helper) {
        Zombie zombie = totemHolder(helper);
        try (Subscription s = combat(helper).resurrect().subscribe(e -> zombie.discard())) {
            kill(zombie);
        }
        equal(helper, totems(zombie), 1, "totems");
        helper.succeed();
    }

    private static void release(GameTestHelper helper, ServerPlayer player, ItemStack trident) {
        player.startUsingItem(InteractionHand.MAIN_HAND);
        trident.releaseUsing(helper.getLevel(), player, trident.getUseDuration(player) - 20);
    }

    private static <T extends net.minecraft.world.entity.Entity> int flying(
            GameTestHelper helper, Class<T> type) {
        return helper.getLevel()
                .getEntitiesOfClass(type, new AABB(helper.absolutePos(AT)).inflate(8))
                .size();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aTridentAHandlerEmptiesOrMovesIsNotThrown(GameTestHelper helper) {
        Mock mock = mock(helper);
        try {
            ServerPlayer player = mock.player();
            ItemStack emptied = new ItemStack(Items.TRIDENT);
            player.setItemInHand(InteractionHand.MAIN_HAND, emptied);
            try (Subscription s = items(helper).itemDamage().subscribe(e -> e.item().setCount(0))) {
                release(helper, player, emptied);
            }
            equal(helper, flying(helper, ThrownTrident.class), 0, "thrown after emptying");
            require(helper, player.getInventory().isEmpty(), "the emptied trident stayed");

            ItemStack moved = new ItemStack(Items.TRIDENT);
            player.setItemInHand(InteractionHand.MAIN_HAND, moved);
            try (Subscription s =
                    items(helper)
                            .itemDamage()
                            .subscribe(e -> {
                                player.setItemInHand(InteractionHand.OFF_HAND, moved.copy());
                                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                            })) {
                release(helper, player, moved);
            }
            equal(helper, flying(helper, ThrownTrident.class), 0, "thrown after moving");
            equal(helper, player.getInventory().countItem(Items.TRIDENT), 1, "tridents");
        } finally {
            remove(helper, mock);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPearlAHandlerEmptiesOrMovesIsNotThrown(GameTestHelper helper) {
        Mock mock = mock(helper);
        try {
            ServerPlayer player = mock.player();
            ItemStack emptied = new ItemStack(Items.ENDER_PEARL, 4);
            player.setItemInHand(InteractionHand.MAIN_HAND, emptied);
            try (Subscription s =
                    items(helper).cooldown().subscribe(e -> player.getMainHandItem().setCount(0))) {
                throwPearl(helper, player);
            }
            equal(helper, pearls(helper), 0, "thrown after emptying");
            require(helper, player.getInventory().isEmpty(), "pearls came back");
            player.getCooldowns().removeCooldown(Items.ENDER_PEARL);

            ItemStack replaced = new ItemStack(Items.ENDER_PEARL, 4);
            player.setItemInHand(InteractionHand.MAIN_HAND, replaced);
            try (Subscription s =
                    items(helper)
                            .cooldown()
                            .subscribe(e -> {
                                replaced.setCount(0);
                                player.setItemInHand(
                                        InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
                            })) {
                throwPearl(helper, player);
            }
            equal(helper, pearls(helper), 0, "thrown after replacing");
            require(
                    helper,
                    player.getMainHandItem().is(Items.STICK),
                    "what replaced the pearls was lost");
            player.getCooldowns().removeCooldown(Items.ENDER_PEARL);

            for (int count : new int[] {1, 4}) {
                player.getInventory().clearContent();
                ItemStack moved = new ItemStack(Items.ENDER_PEARL, count);
                player.setItemInHand(InteractionHand.MAIN_HAND, moved);
                try (Subscription s =
                        items(helper)
                                .cooldown()
                                .subscribe(e -> {
                                    player.setItemInHand(InteractionHand.OFF_HAND, moved.copy());
                                    player.setItemInHand(
                                            InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
                                })) {
                    throwPearl(helper, player);
                }
                equal(helper, pearls(helper), 0, "thrown after moving");
                equal(helper, player.getInventory().countItem(Items.ENDER_PEARL), count, "pearls");
                require(
                        helper,
                        player.getMainHandItem().is(Items.STICK),
                        "what the handler put in the hand was lost");
                player.getCooldowns().removeCooldown(Items.ENDER_PEARL);
            }
        } finally {
            remove(helper, mock);
        }
        helper.succeed();
    }

    private static void throwPearl(GameTestHelper helper, ServerPlayer player) {
        player.gameMode.useItem(
                player,
                helper.getLevel(),
                player.getItemInHand(InteractionHand.MAIN_HAND),
                InteractionHand.MAIN_HAND);
    }

    private static int pearls(GameTestHelper helper) {
        return helper.getLevel()
                .getEntitiesOfClass(
                        ThrownEnderpearl.class, new AABB(helper.absolutePos(AT)).inflate(8))
                .size();
    }

    /** An equal copy put back into the hand, as a lore edit does, still throws and is spent. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aPearlPutBackAsACopyStillFlies(GameTestHelper helper) {
        Mock mock = mock(helper);
        try {
            ServerPlayer player = mock.player();
            for (int count : new int[] {1, 4}) {
                player.getInventory().clearContent();
                ItemStack pearls = new ItemStack(Items.ENDER_PEARL, count);
                player.setItemInHand(InteractionHand.MAIN_HAND, pearls);
                int before = pearls(helper);
                try (Subscription s =
                        items(helper)
                                .cooldown()
                                .subscribe(e -> {
                                    ItemStack edited = pearls.copy();
                                    edited.set(
                                            DataComponents.CUSTOM_NAME,
                                            Component.literal("marked"));
                                    player.setItemInHand(InteractionHand.MAIN_HAND, edited);
                                })) {
                    throwPearl(helper, player);
                }
                equal(helper, pearls(helper) - before, 1, "thrown of " + count);
                equal(
                        helper,
                        player.getInventory().countItem(Items.ENDER_PEARL),
                        count - 1,
                        "left of " + count);
                if (count > 1) {
                    require(
                            helper,
                            player.getMainHandItem().has(DataComponents.CUSTOM_NAME),
                            "the edit was lost");
                }
                player.getCooldowns().removeCooldown(Items.ENDER_PEARL);
            }
        } finally {
            remove(helper, mock);
        }
        helper.succeed();
    }

    /** A handler that unregisters itself, the last listener, is still checked. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerThatUnregistersItselfIsStillChecked(GameTestHelper helper) {
        Mock mock = mock(helper);
        try {
            ServerPlayer player = mock.player();
            Subscription[] held = new Subscription[1];
            ItemStack pearls = new ItemStack(Items.ENDER_PEARL, 4);
            player.setItemInHand(InteractionHand.MAIN_HAND, pearls);
            held[0] =
                    items(helper)
                            .cooldown()
                            .subscribe(e -> {
                                held[0].close();
                                player.setItemInHand(
                                        InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
                            });
            int before = pearls(helper);
            throwPearl(helper, player);
            require(helper, WearMixinSupport.cooldown() == null, "the handler stayed");
            equal(helper, pearls(helper) - before, 0, "thrown pearls");

            ItemStack trident = new ItemStack(Items.TRIDENT);
            player.setItemInHand(InteractionHand.MAIN_HAND, trident);
            held[0] =
                    items(helper)
                            .itemDamage()
                            .subscribe(e -> {
                                held[0].close();
                                e.item().setCount(0);
                            });
            release(helper, player, trident);
            require(helper, WearMixinSupport.damage() == null, "the handler stayed");
            equal(helper, flying(helper, ThrownTrident.class), 0, "thrown tridents");
        } finally {
            remove(helper, mock);
        }
        helper.succeed();
    }

    /**
     * One trident with listeners on the damage, the launch and the spawn: accepted, refused by
     * either, or kept, exactly one can be had afterwards.
     */
    @GameTest(template = "empty", batch = "eris_wear_combined")
    public static void aThrowHeardByThreeHooksLeavesOneTrident(GameTestHelper helper) {
        Mock mock = mock(helper);
        try {
            ServerPlayer player = mock.player();
            for (String answer : new String[] {"accept", "cancel", "nospawn", "keep"}) {
                player.getInventory().clearContent();
                helper.getLevel()
                        .getEntitiesOfClass(
                                ThrownTrident.class, new AABB(helper.absolutePos(AT)).inflate(8))
                        .forEach(net.minecraft.world.entity.Entity::discard);
                ItemStack trident = new ItemStack(Items.TRIDENT);
                player.setItemInHand(InteractionHand.MAIN_HAND, trident);
                int[] asked = new int[2];
                try (Subscription damage = items(helper).itemDamage().subscribe(e -> asked[0]++);
                        Subscription launch =
                                items(helper)
                                        .launch()
                                        .subscribe(e -> {
                                            asked[1]++;
                                            e.cancelled(answer.equals("cancel"));
                                            e.consume(!answer.equals("keep"));
                                        });
                        Subscription spawn =
                                bridge(helper)
                                        .entityHooks()
                                        .spawn()
                                        .subscribe(e -> {
                                            var where = e.entity().location();
                                            if (answer.equals("nospawn")
                                                    && Math.abs(where.x() - player.getX()) < 2
                                                    && Math.abs(where.z() - player.getZ()) < 2) {
                                                e.cancelled(true);
                                            }
                                        })) {
                    release(helper, player, trident);
                }
                equal(helper, asked[0], 1, answer + ": damage questions");
                equal(helper, asked[1], 1, answer + ": launch questions");
                var flying =
                        helper.getLevel()
                                .getEntitiesOfClass(
                                        ThrownTrident.class,
                                        new AABB(helper.absolutePos(AT)).inflate(8),
                                        entity -> !entity.isRemoved());
                boolean refused = answer.equals("cancel") || answer.equals("nospawn");
                equal(helper, flying.size(), refused ? 0 : 1, answer + ": flying");
                long takeable =
                        flying.stream()
                                .filter(entity -> entity.pickup == AbstractArrow.Pickup.ALLOWED)
                                .count();
                int carried = player.getInventory().countItem(Items.TRIDENT);
                equal(helper, carried + (int) takeable, 1, answer + ": tridents");
                if (!answer.equals("accept")) {
                    equal(
                            helper,
                            player.getMainHandItem().getDamageValue(),
                            0,
                            answer + ": durability");
                }
                flying.forEach(net.minecraft.world.entity.Entity::discard);
            }
        } finally {
            remove(helper, mock);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aResendThatThrowsKeepsTheRefusal(GameTestHelper helper) {
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        var menu = player.containerMenu;
        try {
            ItemStack pickaxe = new ItemStack(Items.IRON_PICKAXE);
            player.setItemInHand(InteractionHand.MAIN_HAND, pickaxe);
            player.containerMenu =
                    new ChestMenu(
                            MenuType.GENERIC_9x1,
                            1,
                            player.getInventory(),
                            new SimpleContainer(9),
                            1) {
                        @Override
                        public void sendAllDataToRemote() {
                            throw new IllegalStateException("eris-test resend failed");
                        }
                    };
            try (Subscription s = items(helper).itemDamage().subscribe(e -> e.cancelled(true))) {
                wear(pickaxe, 3, player);
            }
            equal(helper, pickaxe.getDamageValue(), 0, "a refused damage");
        } finally {
            player.containerMenu = menu;
            remove(helper, mock);
        }
        helper.succeed();
    }

    /** A riptide trident in the main hand of a player standing in water. */
    private static ItemStack riptideTrident(GameTestHelper helper, ServerPlayer player) {
        BlockPos feet = helper.absolutePos(AT);
        helper.setBlock(AT, Blocks.WATER);
        helper.setBlock(AT.above(), Blocks.WATER);
        player.moveTo(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5, 0, 0);
        player.baseTick();
        require(helper, player.isInWaterOrRain(), "not in water");
        ItemStack trident = new ItemStack(Items.TRIDENT);
        trident.enchant(
                helper.getLevel()
                        .registryAccess()
                        .lookupOrThrow(Registries.ENCHANTMENT)
                        .getOrThrow(Enchantments.RIPTIDE),
                1);
        player.setItemInHand(InteractionHand.MAIN_HAND, trident);
        return trident;
    }
}

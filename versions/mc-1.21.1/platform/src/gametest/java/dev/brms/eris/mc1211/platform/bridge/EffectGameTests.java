// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.CloudApply;
import dev.brms.eris.bridge.EffectInfo;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.PotionEffectChange;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.EffectMixinSupport;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.EffectCures;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of the potion effect and cloud hooks of ADR-071 track B2: causes, refusals, the
 * override, mod vetoes, and handlers that add and remove effects from inside the event while the
 * game walks the effect map.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class EffectGameTests {

    private static final String BATCH = "eris_effects";

    private EffectGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static Cow cow(GameTestHelper helper) {
        Cow cow = helper.spawn(EntityType.COW, new BlockPos(1, 2, 1));
        cow.setNoAi(true);
        return cow;
    }

    private static MobEffectInstance of(Holder<MobEffect> effect, int duration) {
        return new MobEffectInstance(effect, duration);
    }

    private static String line(PotionEffectChange change) {
        String key = change.previous().or(change::next).map(EffectInfo::key).orElseThrow();
        return change.action() + " " + change.cause() + " " + key.replace("minecraft:", "");
    }

    private static Subscription listen(
            GameTestHelper helper, Consumer<PotionEffectChange> handler) {
        return bridge(helper).entityHooks().combat().effect().subscribe(handler);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theEffectMixinsAreApplied(GameTestHelper helper) {
        // The targets of the cause notes are loaded here, so that their Mixins are applied.
        for (String target :
                List.of(
                        "entity.animal.Bee",
                        "entity.animal.Dolphin$DolphinSwimWithPlayerGoal",
                        "entity.animal.Parrot",
                        "entity.animal.Pufferfish",
                        "entity.animal.axolotl.Axolotl",
                        "entity.monster.CaveSpider",
                        "entity.monster.ElderGuardian",
                        "entity.monster.Husk",
                        "entity.monster.Illusioner$IllusionerBlindnessSpellGoal",
                        "entity.monster.Illusioner$IllusionerMirrorSpellGoal",
                        "entity.monster.Spider",
                        "entity.monster.Witch",
                        "entity.monster.WitherSkeleton",
                        "entity.monster.ZombieVillager",
                        "entity.monster.warden.Warden",
                        "entity.npc.Villager",
                        "entity.projectile.Arrow",
                        "entity.projectile.ShulkerBullet",
                        "entity.projectile.SpectralArrow",
                        "entity.projectile.ThrownPotion",
                        "entity.projectile.WitherSkull",
                        "item.OminousBottleItem",
                        "item.PotionItem",
                        "item.SuspiciousStewItem",
                        "item.enchantment.effects.ApplyMobEffect",
                        "level.block.WitherRoseBlock",
                        "level.block.entity.BeaconBlockEntity",
                        "level.block.entity.ConduitBlockEntity")) {
            try {
                Class.forName("net.minecraft.world." + target);
            } catch (ClassNotFoundException e) {
                helper.fail("No class " + target);
            }
        }
        try {
            Class.forName("net.minecraft.server.commands.EffectCommands");
        } catch (ClassNotFoundException e) {
            helper.fail("No class EffectCommands");
        }
        for (String mixin :
                List.of(
                        "LivingEntityEffectMixin",
                        "ServerPlayerEffectCopyMixin",
                        "AreaEffectCloudApplyMixin",
                        "ApplyMobEffectCauseMixin",
                        "ArrowEffectCauseMixin",
                        "AxolotlEffectCauseMixin",
                        "BeaconEffectCauseMixin",
                        "ConduitEffectCauseMixin",
                        "DolphinEffectCauseMixin",
                        "EffectCommandsCauseMixin",
                        "ElderGuardianEffectCauseMixin",
                        "IllusionerBlindnessEffectCauseMixin",
                        "IllusionerMirrorEffectCauseMixin",
                        "MeleeEffectCauseMixin",
                        "OminousBottleEffectCauseMixin",
                        "ParrotEffectCauseMixin",
                        "PotionItemEffectCauseMixin",
                        "ProjectileHitEffectCauseMixin",
                        "PufferfishEffectCauseMixin",
                        "SpiderEffectCauseMixin",
                        "SuspiciousStewEffectCauseMixin",
                        "ThrownPotionEffectCauseMixin",
                        "TurtleHelmetEffectCauseMixin",
                        "VillagerEffectCauseMixin",
                        "WardenEffectCauseMixin",
                        "WitchEffectCauseMixin",
                        "WitherRoseEffectCauseMixin",
                        "ZombieVillagerEffectCauseMixin")) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        require(helper, EffectMixinSupport.handler() == null, "on without listeners");
        try (Subscription s = listen(helper, c -> {})) {
            require(helper, EffectMixinSupport.handler() != null, "off with a listener");
        }
        require(helper, EffectMixinSupport.handler() == null, "stayed on");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void causesAndActionsOfTheWaysIn(GameTestHelper helper) {
        Cow cow = cow(helper);
        List<String> seen = new ArrayList<>();
        LivingEntityBridge wrapped = bridge(helper).living(cow);
        try (Subscription s = listen(helper, c -> seen.add(line(c)))) {
            // A mod's own call.
            cow.addEffect(of(MobEffects.MOVEMENT_SPEED, 100));
            require(helper, seen.equals(List.of("ADDED UNKNOWN speed")), "mod add " + seen);
            seen.clear();
            cow.removeEffect(MobEffects.MOVEMENT_SPEED);
            require(helper, seen.equals(List.of("REMOVED UNKNOWN speed")), "mod remove " + seen);
            seen.clear();
            cow.removeEffect(MobEffects.MOVEMENT_SPEED);
            require(helper, seen.isEmpty(), "removing nothing asks " + seen);

            // A plugin's write: one event, also over an existing effect.
            EffectInfo speed = new EffectInfo("minecraft:speed", 200, 0, false, true, true);
            wrapped.addEffect(speed);
            wrapped.addEffect(new EffectInfo("minecraft:speed", 400, 1, false, true, true));
            require(
                    helper,
                    seen.equals(List.of("ADDED PLUGIN speed", "CHANGED PLUGIN speed")),
                    "plugin add " + seen);
            seen.clear();
            wrapped.removeEffect("minecraft:speed");
            require(helper, seen.equals(List.of("REMOVED PLUGIN speed")), "plugin remove " + seen);
            seen.clear();

            var source = cow.createCommandSourceStack().withPermission(4).withSuppressedOutput();
            var commands = helper.getLevel().getServer().getCommands();
            commands.performPrefixedCommand(source, "effect give @s minecraft:speed 10");
            commands.performPrefixedCommand(source, "effect give @s minecraft:haste 10");
            commands.performPrefixedCommand(source, "effect clear @s minecraft:speed");
            commands.performPrefixedCommand(source, "effect clear @s");
            require(
                    helper,
                    seen.equals(
                            List.of(
                                    "ADDED COMMAND speed",
                                    "ADDED COMMAND haste",
                                    "REMOVED COMMAND speed",
                                    "CLEARED COMMAND haste")),
                    "command " + seen);
            seen.clear();

            cow.addEffect(of(MobEffects.POISON, 100));
            seen.clear();
            cow.removeEffectsCuredBy(EffectCures.HONEY);
            require(helper, seen.equals(List.of("REMOVED FOOD poison")), "honey " + seen);
            cow.addEffect(of(MobEffects.POISON, 100));
            seen.clear();
            require(helper, cow.removeEffectsCuredBy(EffectCures.MILK), "milk removed nothing");
            require(helper, seen.equals(List.of("CLEARED MILK poison")), "milk " + seen);
            require(helper, cow.getActiveEffects().isEmpty(), "milk left effects");
            seen.clear();

            ItemStack stew = new ItemStack(Items.OMINOUS_BOTTLE);
            stew.getItem().finishUsingItem(stew, helper.getLevel(), cow);
            require(helper, seen.equals(List.of("ADDED POTION_DRINK bad_omen")), "bottle " + seen);
            cow.removeAllEffects();
            seen.clear();

            cow.addEffect(of(MobEffects.GLOWING, 100));
            seen.clear();
            cow.kill();
            cow.remove(net.minecraft.world.entity.Entity.RemovalReason.KILLED);
            require(helper, seen.contains("CLEARED DEATH glowing"), "death " + seen);
            require(helper, cow.getActiveEffects().isEmpty(), "the game keeps nothing at death");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void refusalsAndOverride(GameTestHelper helper) {
        Cow cow = cow(helper);
        List<String> added = new ArrayList<>();
        Consumer<MobEffectEvent.Added> mod =
                e -> {
                    if (e.getEntity() == cow) {
                        added.add("added");
                    }
                };
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, false, MobEffectEvent.Added.class, mod);
        try {
            try (Subscription s = listen(helper, c -> c.cancelled(true))) {
                require(helper, !cow.addEffect(of(MobEffects.MOVEMENT_SPEED, 100)), "add returned");
                require(helper, !cow.hasEffect(MobEffects.MOVEMENT_SPEED), "refused add");
                require(helper, added.isEmpty(), "mods saw a refused add");
            }
            cow.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 200, 2));
            try (Subscription s = listen(helper, c -> c.cancelled(true))) {
                require(helper, !cow.removeEffect(MobEffects.MOVEMENT_SPEED), "remove returned");
                cow.removeAllEffects();
                require(helper, !cow.removeEffectsCuredBy(EffectCures.MILK), "milk returned");
                require(helper, cow.hasEffect(MobEffects.MOVEMENT_SPEED), "refused removal");
            }
            // A weaker effect: the game keeps the old one. A plugin may force the update.
            List<Boolean> offered = new ArrayList<>();
            try (Subscription s = listen(helper, c -> offered.add(c.override()))) {
                cow.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 100, 0));
            }
            require(helper, offered.equals(List.of(false)), "override offered " + offered);
            try (Subscription s = listen(helper, c -> c.override(true))) {
                require(
                        helper,
                        cow.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 100, 0)),
                        "a forced override changes");
            }
            // A stronger effect with the override turned off stays out.
            try (Subscription s = listen(helper, c -> c.override(false))) {
                require(
                        helper,
                        !cow.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 900, 4)),
                        "kept");
                require(
                        helper,
                        cow.getEffect(MobEffects.MOVEMENT_SPEED).getAmplifier() == 2,
                        "replaced");
            }
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void whatAModRefusedIsNotAsked(GameTestHelper helper) {
        Cow cow = cow(helper);
        cow.addEffect(of(MobEffects.DIG_SPEED, 100));
        Consumer<MobEffectEvent.Applicable> noAdd =
                e -> {
                    if (e.getEntity() == cow) {
                        e.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
                    }
                };
        Consumer<MobEffectEvent.Remove> noRemove =
                e -> {
                    if (e.getEntity() == cow) {
                        e.setCanceled(true);
                    }
                };
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, false, MobEffectEvent.Applicable.class, noAdd);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, false, MobEffectEvent.Remove.class, noRemove);
        List<String> seen = new ArrayList<>();
        try (Subscription s = listen(helper, c -> seen.add(line(c)))) {
            cow.addEffect(of(MobEffects.MOVEMENT_SPEED, 100));
            cow.removeEffect(MobEffects.DIG_SPEED);
            cow.removeAllEffects();
            cow.removeEffectsCuredBy(EffectCures.MILK);
            require(helper, seen.isEmpty(), "asked " + seen);
            require(helper, cow.hasEffect(MobEffects.DIG_SPEED), "the mod's effect stays");
        } finally {
            NeoForge.EVENT_BUS.unregister(noAdd);
            NeoForge.EVENT_BUS.unregister(noRemove);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void expiryIsAskedOncePerTickAndMayBeRefused(GameTestHelper helper) {
        Cow cow = cow(helper);
        cow.addEffect(of(MobEffects.MOVEMENT_SPEED, 2));
        List<String> seen = new ArrayList<>();
        boolean[] refuse = {true};
        try (Subscription s =
                listen(
                        helper,
                        c -> {
                            seen.add(line(c));
                            c.cancelled(refuse[0]);
                        })) {
            cow.baseTick();
            require(helper, seen.isEmpty(), "asked early " + seen);
            cow.baseTick();
            cow.baseTick();
            cow.baseTick();
            require(
                    helper,
                    seen.equals(
                            List.of(
                                    "REMOVED EXPIRATION speed",
                                    "REMOVED EXPIRATION speed",
                                    "REMOVED EXPIRATION speed")),
                    "once per tick " + seen);
            require(helper, cow.hasEffect(MobEffects.MOVEMENT_SPEED), "refused expiry");
            refuse[0] = false;
            cow.baseTick();
            require(helper, !cow.hasEffect(MobEffects.MOVEMENT_SPEED), "allowed expiry");
        }
        helper.succeed();
    }

    /**
     * A handler that adds a new effect, removes the one asked about, removes another and clears
     * all, from inside each event raised while the game walks the effect map.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void handlersMayChangeEffectsWhileTheGameWalksThem(GameTestHelper helper) {
        Cow cow = cow(helper);
        for (String walk : List.of("expiry", "clear", "milk")) {
            for (String move : List.of("add", "same", "other", "all")) {
                cow.removeAllEffects();
                cow.addEffect(of(MobEffects.MOVEMENT_SPEED, walk.equals("expiry") ? 1 : 100));
                cow.addEffect(of(MobEffects.DIG_SPEED, 100));
                int[] asks = {0};
                try (Subscription s =
                        listen(
                                helper,
                                c -> {
                                    if (++asks[0] > 20) {
                                        return;
                                    }
                                    Holder<MobEffect> asked =
                                            c.previous()
                                                            .map(e -> e.key())
                                                            .orElse("")
                                                            .endsWith("speed")
                                                    ? MobEffects.MOVEMENT_SPEED
                                                    : MobEffects.DIG_SPEED;
                                    switch (move) {
                                        case "add" -> cow.addEffect(of(MobEffects.GLOWING, 100));
                                        case "same" -> cow.removeEffect(asked);
                                        case "other" -> cow.removeEffect(MobEffects.DIG_SPEED);
                                        default -> cow.removeAllEffects();
                                    }
                                })) {
                    switch (walk) {
                        case "expiry" -> cow.baseTick();
                        case "clear" -> cow.removeAllEffects();
                        default -> cow.removeEffectsCuredBy(EffectCures.MILK);
                    }
                }
                String at = walk + "/" + move;
                require(helper, asks[0] > 0 && asks[0] <= 20, at + " asked " + asks[0]);
                require(helper, !cow.hasEffect(MobEffects.MOVEMENT_SPEED), at + " kept the effect");
                if (move.equals("add")) {
                    require(helper, cow.hasEffect(MobEffects.GLOWING), at + " lost the addition");
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aChangeOfTheSameEffectFromItsEventIsNotAsked(GameTestHelper helper) {
        Cow cow = cow(helper);
        cow.addEffect(of(MobEffects.MOVEMENT_SPEED, 100));
        int[] asks = {0};
        try (Subscription s =
                listen(
                        helper,
                        c -> {
                            asks[0]++;
                            cow.removeEffect(MobEffects.MOVEMENT_SPEED);
                        })) {
            cow.removeEffect(MobEffects.MOVEMENT_SPEED);
        }
        require(helper, asks[0] == 1, "asked " + asks[0]);
        require(helper, !cow.hasEffect(MobEffects.MOVEMENT_SPEED), "still there");
        try (Subscription s =
                listen(
                        helper,
                        c -> {
                            throw new IllegalStateException("boom");
                        })) {
            require(helper, cow.addEffect(of(MobEffects.MOVEMENT_SPEED, 100)), "throwing add");
            require(helper, cow.removeAllEffects(), "throwing clear");
            require(helper, cow.getActiveEffects().isEmpty(), "throwing handler keeps the game");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anEffectBelowZeroStillExpires(GameTestHelper helper) {
        Cow cow = cow(helper);
        List<String> seen = new ArrayList<>();
        try (Subscription s = listen(helper, c -> seen.add(line(c)))) {
            cow.addEffect(of(MobEffects.MOVEMENT_SPEED, -5));
            seen.clear();
            cow.baseTick();
            require(helper, seen.equals(List.of("REMOVED EXPIRATION speed")), "asked " + seen);
            require(helper, !cow.hasEffect(MobEffects.MOVEMENT_SPEED), "stayed");
        }
        // A listener of the clouds alone installs the same handler.
        var clouds = bridge(helper).entityHooks().combat().cloudApply();
        try (Subscription s = clouds.subscribe((CloudApply e) -> {})) {
            cow.addEffect(of(MobEffects.MOVEMENT_SPEED, -5));
            cow.baseTick();
            require(helper, !cow.hasEffect(MobEffects.MOVEMENT_SPEED), "stayed, clouds only");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aModsEffectKeepsItsKey(GameTestHelper helper) {
        Cow cow = cow(helper);
        var mod =
                net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT
                        .getHolder(dev.brms.eris.mc1211.platform.TestModPotions.EFFECT_ID)
                        .orElseThrow();
        List<String> seen = new ArrayList<>();
        boolean[] refuse = {true};
        try (Subscription s =
                listen(
                        helper,
                        c -> {
                            seen.add(line(c));
                            c.cancelled(refuse[0]);
                        })) {
            require(helper, !cow.addEffect(of(mod, 100)), "refused add");
            refuse[0] = false;
            require(helper, cow.addEffect(of(mod, 1)), "add");
            cow.baseTick();
            require(helper, !cow.hasEffect(mod), "expiry");
            cow.addEffect(of(mod, 100));
            cow.removeAllEffects();
        }
        require(
                helper,
                seen.equals(
                        List.of(
                                "ADDED UNKNOWN erismod:tingle",
                                "ADDED UNKNOWN erismod:tingle",
                                "REMOVED EXPIRATION erismod:tingle",
                                "ADDED UNKNOWN erismod:tingle",
                                "CLEARED UNKNOWN erismod:tingle")),
                "a mod's effect " + seen);
        helper.succeed();
    }

    private static AreaEffectCloud cloud(GameTestHelper helper, LivingEntity at) {
        AreaEffectCloud cloud =
                new AreaEffectCloud(helper.getLevel(), at.getX(), at.getY(), at.getZ());
        cloud.setRadius(2.0F);
        cloud.setWaitTime(0);
        cloud.addEffect(of(MobEffects.GLOWING, 200));
        cloud.tickCount = 5;
        return cloud;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aCloudIsAskedOnceAndObeys(GameTestHelper helper) {
        Cow first = cow(helper);
        Cow second = cow(helper);
        first.moveTo(second.getX(), second.getY(), second.getZ());
        List<Integer> offered = new ArrayList<>();
        List<String> causes = new ArrayList<>();
        var combat = bridge(helper).entityHooks().combat();
        var hook = combat.cloudApply();
        try (Subscription s =
                        hook.subscribe((CloudApply e) -> {
                            offered.add(e.targets().size());
                            e.cancelled(true);
                        });
                Subscription effects = listen(helper, c -> causes.add(line(c)))) {
            cloud(helper, first).tick();
            require(helper, offered.equals(List.of(2)), "offered " + offered);
            require(helper, !first.hasEffect(MobEffects.GLOWING), "cancelled");
        }
        try (Subscription s =
                        hook.subscribe((CloudApply e) ->
                                e.targets(
                                        e.targets().stream()
                                                .filter(t -> t.uuid().equals(first.getUUID()))
                                                .toList()));
                Subscription effects = listen(helper, c -> causes.add(line(c)))) {
            cloud(helper, first).tick();
            require(helper, first.hasEffect(MobEffects.GLOWING), "kept target");
            require(helper, !second.hasEffect(MobEffects.GLOWING), "removed target");
            require(
                    helper,
                    causes.equals(List.of("ADDED AREA_EFFECT_CLOUD glowing")),
                    "causes " + causes);
        }
        AreaEffectCloud removed = cloud(helper, second);
        try (Subscription s = hook.subscribe((CloudApply e) -> removed.discard())) {
            removed.tick();
            require(helper, !second.hasEffect(MobEffects.GLOWING), "a removed cloud acted");
        }
        helper.succeed();
    }

    // --- the wrapper of a player who left ----------------------------------------------------

    private static ServerPlayer join(GameTestHelper helper, UUID id) {
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-e-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    /** As the game's connection does it: disconnected first, then taken off the player list. */
    private static void quit(GameTestHelper helper, ServerPlayer player) {
        player.disconnect();
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    /** An effect changed on the object of a player who left stores nothing for them. */
    @GameTest(template = "empty", batch = BATCH)
    public static void anEffectOnADepartedPlayerStoresNoWrapper(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        UUID id = UUID.randomUUID();
        ServerPlayer first = join(helper, id);
        // Respawned, so that an object older than the one that quits is held as well.
        ServerPlayer second =
                helper.getLevel()
                        .getServer()
                        .getPlayerList()
                        .respawn(first, false, Entity.RemovalReason.KILLED);
        second.connection.player = second;
        List<PotionEffectChange> seen = new ArrayList<>();
        try (Subscription s = listen(helper, seen::add)) {
            quit(helper, second);
            require(helper, !bridge.hasPlayerWrapper(id), "stored at quit");
            second.addEffect(of(MobEffects.MOVEMENT_SPEED, 100));
            require(helper, !seen.isEmpty(), "the effect was not asked about");
            require(helper, !bridge.hasPlayerWrapper(id), "stored by the object that quit");
            first.addEffect(of(MobEffects.JUMP, 100));
            require(helper, !bridge.hasPlayerWrapper(id), "stored by the object before respawn");
            ServerPlayer again = join(helper, id);
            try {
                LivingEntityBridge wrapper = bridge.living(again);
                require(helper, bridge.hasPlayerWrapper(id), "not stored online");
                again.setHealth(7);
                require(helper, wrapper.health() == 7, "wraps another object " + wrapper.health());
            } finally {
                quit(helper, again);
            }
        }
        helper.succeed();
    }
}

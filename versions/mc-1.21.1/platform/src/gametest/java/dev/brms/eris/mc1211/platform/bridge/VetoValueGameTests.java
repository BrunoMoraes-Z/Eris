// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BlockBreak;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.EntityDamage;
import dev.brms.eris.bridge.EntityTeleport;
import dev.brms.eris.bridge.ExplosionBlocks;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerChat;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of ADR-031 Amendment A: a value a plugin edited survives every later NeoForge
 * listener. The fixture mod is a listener at {@code LOWEST}, registered after the bridge's own
 * listener, that edits the same value after the plugin. Each row runs through the real NeoForge
 * hook method with the plugin editing, with the value switch off, with a plugin that does not edit,
 * and with a vetoed event.
 *
 * <p>Drop contents (V3) and the {@code ALLOW} of an interaction (V5) needed a bridge-api change
 * first (ADR-031 Amendment B); their tests are in {@code BlockDropItemsGameTests}.
 */
@SuppressWarnings("try") // the Fine rig is only a scope
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class VetoValueGameTests {

    private VetoValueGameTests() {}

    // --- Rig ----------------------------------------------------------------------------------

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static void near(GameTestHelper helper, float actual, float expected, String what) {
        if (Math.abs(actual - expected) > 0.01F) {
            helper.fail(what + ": expected " + expected + " but was " + actual);
        }
    }

    private static ServerPlayer mockPlayer(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-v-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        channel.outboundMessages().clear();
        return player;
    }

    private static void remove(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    private static BlockPos spot(GameTestHelper helper, int dx, int dz) {
        return helper.absolutePos(new BlockPos(dx, 3, dz));
    }

    private static <N extends Event> Runnable listen(
            EventPriority priority, Class<N> type, Consumer<N> listener) {
        NeoForge.EVENT_BUS.addListener(priority, true, type, listener);
        return () -> NeoForge.EVENT_BUS.unregister(listener);
    }

    /** Captures the FINE lines of the verdicts and starts from an empty ring. */
    private static final class Fine implements AutoCloseable {
        final List<String> lines = new ArrayList<>();
        private final Consumer<String> previous = FinalVerdicts.fineSink;

        Fine() {
            FinalVerdicts.reset();
            FinalVerdicts.fineSink = lines::add;
        }

        @Override
        public void close() {
            FinalVerdicts.fineSink = previous;
            VetoSettings.valueDamage = true;
            VetoSettings.valueChat = true;
            VetoSettings.valueBlocks = true;
            VetoSettings.valueWorld = true;
            VetoSettings.valueEntities = true;
            FinalVerdicts.reset();
        }
    }

    // --- Audit --------------------------------------------------------------------------------

    @GameTest(template = "empty")
    public static void theValueRowsNeedNoExtraWrap(GameTestHelper helper) {
        // The value rows reuse the wraps of ADR-031 section 2: still all of them, none added.
        var check = dev.brms.eris.mc1211.platform.MixinAudit.lastWrapCheck();
        require(helper, check != null, "the wraps were inspected at server start");
        require(helper, check.unapplied().isEmpty(), "every wrap applied: " + check.unapplied());
        require(helper, check.checked() == 21, "the same 21 wraps: " + check.checked());
        helper.succeed();
    }

    // --- V1: damage amount --------------------------------------------------------------------

    /** Hits {@code pig} with {@code asked} damage from a source that does not bypass armour. */
    private static float lost(GameTestHelper helper, LivingEntity pig, float asked) {
        pig.setHealth(pig.getMaxHealth());
        pig.invulnerableTime = 0;
        float before = pig.getHealth();
        DamageSource source = helper.getLevel().damageSources().cactus();
        pig.hurt(source, asked);
        float lost = before - pig.getHealth();
        pig.setHealth(pig.getMaxHealth());
        pig.invulnerableTime = 0;
        return lost;
    }

    private static Subscription damagePlugin(ErisGameBridge bridge, double amount) {
        return bridge.blocks()
                .gameplay()
                .damage()
                .subscribe((EntityDamage event) -> event.amount(amount));
    }

    @GameTest(template = "empty")
    public static void aPluginDamageAmountSurvivesALowestMod(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var pig = helper.spawn(EntityType.PIG, 2, 2, 2);
        try (Fine fine = new Fine()) {
            Runnable mod =
                    listen(
                            EventPriority.LOWEST,
                            LivingIncomingDamageEvent.class,
                            event -> event.setAmount(20.0F));
            Subscription plugin = damagePlugin(bridge, 7.0);
            try {
                near(helper, lost(helper, pig, 1.0F), 7.0F, "the plugin's amount wins");
                near(helper, lost(helper, pig, 1.0F), 7.0F, "and again");
                require(helper, FinalVerdicts.pending == 0, "no stale record");
                require(
                        helper,
                        fine.lines.size() == 1
                                && fine.lines
                                        .get(0)
                                        .equals(
                                                "A mod changed a value a plugin set on"
                                                        + " LivingIncomingDamageEvent; Eris"
                                                        + " re-applied it (ADR-031)"),
                        "one FINE line per class: " + fine.lines);
                require(
                        helper,
                        FinalVerdicts.valueUndoneCount(LivingIncomingDamageEvent.class) == 2,
                        "counted twice");
            } finally {
                plugin.close();
                mod.run();
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aModThatZeroesTheDamageKeepsItsVeto(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var pig = helper.spawn(EntityType.PIG, 2, 2, 2);
        try (Fine fine = new Fine()) {
            Runnable mod =
                    listen(
                            EventPriority.LOWEST,
                            LivingIncomingDamageEvent.class,
                            event -> event.setAmount(0.0F));
            Subscription plugin = damagePlugin(bridge, 7.0);
            try {
                near(helper, lost(helper, pig, 1.0F), 0.0F, "the plugin cannot revive the hit");
                lost(helper, pig, 1.0F);
                require(
                        helper,
                        fine.lines.size() == 1 && fine.lines.get(0).contains("A mod vetoed"),
                        "one FINE line, a mod veto: " + fine.lines);
                require(
                        helper,
                        FinalVerdicts.modVetoCount(LivingIncomingDamageEvent.class) == 2,
                        "counted");
                require(helper, FinalVerdicts.pending == 0, "no stale record");
            } finally {
                plugin.close();
                mod.run();
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void reductionModifiersStillScaleTheFinalAmount(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var pig = helper.spawn(EntityType.PIG, 2, 2, 2);
        try (Fine ignored = new Fine()) {
            Runnable mod =
                    listen(
                            EventPriority.LOWEST,
                            LivingIncomingDamageEvent.class,
                            event -> {
                                event.setAmount(20.0F);
                                event.addReductionModifier(
                                        DamageContainer.Reduction.ARMOR,
                                        (container, reduction) -> reduction + 2.0F);
                            });
            Subscription plugin = damagePlugin(bridge, 7.0);
            try {
                near(
                        helper,
                        lost(helper, pig, 1.0F),
                        5.0F,
                        "7 from the plugin, 2 taken off by the armour modifier");
            } finally {
                plugin.close();
                mod.run();
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void damagePreKeepsTheLastWord(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var pig = helper.spawn(EntityType.PIG, 2, 2, 2);
        try (Fine ignored = new Fine()) {
            Runnable mod =
                    listen(
                            EventPriority.LOWEST,
                            LivingDamageEvent.Pre.class,
                            event -> event.setNewDamage(4.0F));
            Subscription plugin = damagePlugin(bridge, 7.0);
            try {
                near(helper, lost(helper, pig, 1.0F), 4.0F, "LivingDamageEvent.Pre wins");
            } finally {
                plugin.close();
                mod.run();
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void withTheDamageSwitchOffTheModWins(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var pig = helper.spawn(EntityType.PIG, 2, 2, 2);
        try (Fine fine = new Fine()) {
            VetoSettings.valueDamage = false;
            Runnable mod =
                    listen(
                            EventPriority.LOWEST,
                            LivingIncomingDamageEvent.class,
                            event -> event.setAmount(2.0F));
            Subscription plugin = damagePlugin(bridge, 7.0);
            try {
                near(helper, lost(helper, pig, 1.0F), 2.0F, "the mod wins: ADR-028 behaviour");
                require(helper, fine.lines.isEmpty(), "nothing is logged: " + fine.lines);
                require(helper, FinalVerdicts.pending == 0, "nothing recorded");
            } finally {
                plugin.close();
                mod.run();
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aPluginThatDoesNotEditLeavesTheModsAmount(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var pig = helper.spawn(EntityType.PIG, 2, 2, 2);
        try (Fine fine = new Fine()) {
            Runnable mod =
                    listen(
                            EventPriority.LOWEST,
                            LivingIncomingDamageEvent.class,
                            event -> event.setAmount(2.0F));
            Subscription plugin =
                    bridge.blocks().gameplay().damage().subscribe((EntityDamage event) -> {});
            try {
                near(helper, lost(helper, pig, 1.0F), 2.0F, "the mod's amount stands");
                require(helper, fine.lines.isEmpty(), "nothing is logged: " + fine.lines);
                require(helper, FinalVerdicts.pending == 0, "nothing was recorded");
            } finally {
                plugin.close();
                mod.run();
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aVetoedHitAppliesNoPluginAmount(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var pig = helper.spawn(EntityType.PIG, 2, 2, 2);
        try (Fine ignored = new Fine()) {
            Runnable mod =
                    listen(
                            EventPriority.NORMAL,
                            LivingIncomingDamageEvent.class,
                            event -> event.setCanceled(true));
            Subscription plugin =
                    bridge.blocks()
                            .gameplay()
                            .damage()
                            .subscribe((EntityDamage event) -> event.amount(7.0), () -> true);
            try {
                near(helper, lost(helper, pig, 1.0F), 0.0F, "the mod's cancel stands");
                require(helper, FinalVerdicts.pending == 0, "nothing was recorded");
            } finally {
                plugin.close();
                mod.run();
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void nestedHitsKeepTheirOwnSlots(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var outer = helper.spawn(EntityType.PIG, 2, 2, 2);
        var inner = helper.spawn(EntityType.PIG, 4, 2, 2);
        int[] pendingInside = {-1};
        boolean[] started = {false};
        try (Fine ignored = new Fine()) {
            Runnable mod =
                    listen(
                            EventPriority.LOWEST,
                            LivingIncomingDamageEvent.class,
                            event -> {
                                if (event.getEntity() == outer && !started[0]) {
                                    // The outer event is already recorded here: a second hit,
                                    // from inside the first one's post, runs with two live slots.
                                    started[0] = true;
                                    inner.invulnerableTime = 0;
                                    inner.hurt(helper.getLevel().damageSources().cactus(), 2.0F);
                                } else if (event.getEntity() == inner) {
                                    pendingInside[0] = FinalVerdicts.pending;
                                }
                                event.setAmount(20.0F);
                            });
            // The plugin keys on the amount it is given: 1.0 is the outer hit, 2.0 the inner one.
            Subscription plugin =
                    bridge.blocks()
                            .gameplay()
                            .damage()
                            .subscribe((EntityDamage event) ->
                                    event.amount(event.amount() == 1.0 ? 7.0 : 5.0));
            try {
                inner.setHealth(inner.getMaxHealth());
                float lostOuter = lost(helper, outer, 1.0F);
                near(helper, lostOuter, 7.0F, "the outer hit keeps its own amount");
                near(
                        helper,
                        inner.getMaxHealth() - inner.getHealth(),
                        5.0F,
                        "the inner hit keeps its own amount");
                require(
                        helper,
                        pendingInside[0] == 2,
                        "both slots were live at once: " + pendingInside[0]);
                require(helper, FinalVerdicts.pending == 0, "both slots were consumed");
            } finally {
                plugin.close();
                mod.run();
            }
        }
        helper.succeed();
    }

    // --- V2: chat text ------------------------------------------------------------------------

    private static Subscription chatPlugin(ErisGameBridge bridge, String text) {
        return bridge.hooks().chat().subscribe((PlayerChat event) -> event.message(text));
    }

    private static String send(ServerPlayer player) {
        Component result =
                CommonHooks.onServerChatSubmittedEvent(player, "hello", Component.literal("hello"));
        return result == null ? null : result.getString();
    }

    @GameTest(template = "empty")
    public static void aPluginChatTextSurvivesALowestMod(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        try (Fine fine = new Fine()) {
            Runnable mod =
                    listen(
                            EventPriority.LOWEST,
                            ServerChatEvent.class,
                            event -> event.setMessage(Component.literal("from the mod")));
            Subscription plugin = chatPlugin(bridge, "from plugin");
            try {
                require(helper, "from plugin".equals(send(player)), "the plugin's text wins");
                require(helper, "from plugin".equals(send(player)), "and again");
                require(
                        helper,
                        fine.lines.size() == 1 && fine.lines.get(0).contains("ServerChatEvent"),
                        "one FINE line per class: " + fine.lines);
                require(helper, FinalVerdicts.pending == 0, "no stale record");
            } finally {
                plugin.close();
                mod.run();
            }
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aCensorBeforeTheBridgeIsSeenByThePlugins(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        List<String> seen = new ArrayList<>();
        try (Fine ignored = new Fine()) {
            Subscription plain =
                    bridge.hooks()
                            .chat()
                            .subscribe((PlayerChat event) -> seen.add(event.message()));
            try {
                require(helper, "hello".equals(send(player)), "no mod: the text is untouched");
                require(
                        helper,
                        seen.equals(List.of("hello")),
                        "no mod: the plugin sees the raw text");
            } finally {
                plain.close();
            }
            seen.clear();
            Runnable mod =
                    listen(
                            EventPriority.HIGH,
                            ServerChatEvent.class,
                            event -> event.setMessage(Component.literal("censored")));
            try {
                // A plugin that does not edit: the censor's text is the message and the plugin
                // saw it.
                Subscription idle =
                        bridge.hooks()
                                .chat()
                                .subscribe((PlayerChat event) -> seen.add(event.message()));
                try {
                    require(helper, "censored".equals(send(player)), "the censor's text stands");
                    require(
                            helper,
                            seen.equals(List.of("censored")),
                            "the plugin saw the censored text: " + seen);
                    require(helper, FinalVerdicts.pending == 0, "nothing was recorded");
                } finally {
                    idle.close();
                }
                // A plugin that edits: its text is final, even against a LOWEST mod that would
                // restore the censor's.
                Runnable restore =
                        listen(
                                EventPriority.LOWEST,
                                ServerChatEvent.class,
                                event -> event.setMessage(Component.literal("censored")));
                Subscription plugin = chatPlugin(bridge, "censored, then edited");
                try {
                    require(
                            helper,
                            "censored, then edited".equals(send(player)),
                            "the plugin edit applies and stays");
                } finally {
                    plugin.close();
                    restore.run();
                }
            } finally {
                mod.run();
            }
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void withTheChatSwitchOffTheModWins(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        try (Fine fine = new Fine()) {
            VetoSettings.valueChat = false;
            Runnable mod =
                    listen(
                            EventPriority.LOWEST,
                            ServerChatEvent.class,
                            event -> event.setMessage(Component.literal("from the mod")));
            Subscription plugin = chatPlugin(bridge, "from plugin");
            try {
                require(helper, "from the mod".equals(send(player)), "the mod wins");
                require(helper, fine.lines.isEmpty(), "nothing is logged: " + fine.lines);
                require(helper, FinalVerdicts.pending == 0, "nothing recorded");
            } finally {
                plugin.close();
                mod.run();
            }
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aVetoedChatAppliesNoPluginText(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        try (Fine ignored = new Fine()) {
            Runnable mod =
                    listen(
                            EventPriority.NORMAL,
                            ServerChatEvent.class,
                            event -> event.setCanceled(true));
            Subscription plugin =
                    bridge.hooks()
                            .chat()
                            .subscribe(
                                    (PlayerChat event) -> event.message("from plugin"), () -> true);
            try {
                require(helper, send(player) == null, "the mod's cancel stands");
                require(helper, FinalVerdicts.pending == 0, "nothing was recorded");
            } finally {
                plugin.close();
                mod.run();
            }
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    // --- V4: explosion blocks -----------------------------------------------------------------

    private static void explode(GameTestHelper helper, BlockPos centre, BlockPos... solids) {
        helper.getLevel().setBlock(centre, Blocks.AIR.defaultBlockState(), 3);
        for (BlockPos solid : solids) {
            helper.getLevel().setBlock(solid, Blocks.DIRT.defaultBlockState(), 3);
        }
        helper.getLevel()
                .explode(
                        null,
                        centre.getX() + 0.5,
                        centre.getY() + 0.5,
                        centre.getZ() + 0.5,
                        4.0F,
                        Level.ExplosionInteraction.TNT);
    }

    private static Subscription removeFromExplosion(ErisGameBridge bridge, BlockPos... removed) {
        return bridge.blocks()
                .gameplay()
                .explosion()
                .subscribe((ExplosionBlocks event) ->
                        event.blocks()
                                .removeIf(b -> {
                                    for (BlockPos pos : removed) {
                                        if (b.equals(
                                                new BlockCoord(
                                                        pos.getX(), pos.getY(), pos.getZ()))) {
                                            return true;
                                        }
                                    }
                                    return false;
                                }));
    }

    private static Runnable readd(BlockPos... positions) {
        return listen(
                EventPriority.LOWEST,
                ExplosionEvent.Detonate.class,
                event -> {
                    for (BlockPos pos : positions) {
                        if (!event.getAffectedBlocks().contains(pos)) {
                            event.getAffectedBlocks().add(pos);
                        }
                    }
                });
    }

    @GameTest(template = "empty")
    public static void blocksAPluginRemovedStayOutOfTheExplosion(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        BlockPos centre = spot(helper, 4, 8);
        BlockPos east = centre.east();
        BlockPos west = centre.west();
        BlockPos north = centre.north();
        try (Fine fine = new Fine()) {
            Runnable mod = readd(east, west);
            Subscription plugin = removeFromExplosion(bridge, east, west);
            try {
                explode(helper, centre, east, west, north);
                require(
                        helper,
                        helper.getLevel().getBlockState(east).is(Blocks.DIRT)
                                && helper.getLevel().getBlockState(west).is(Blocks.DIRT),
                        "both protected blocks survived the mod that re-added them");
                require(
                        helper,
                        helper.getLevel().getBlockState(north).isAir(),
                        "a block the plugin left on the list was destroyed");
                require(
                        helper,
                        fine.lines.size() == 1 && fine.lines.get(0).contains("Detonate"),
                        "one FINE line: " + fine.lines);
                require(helper, FinalVerdicts.pending == 0, "no stale record");
            } finally {
                plugin.close();
                mod.run();
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void withTheWorldValueSwitchOffTheModReaddsTheBlocks(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        BlockPos centre = spot(helper, 4, 12);
        BlockPos east = centre.east();
        try (Fine fine = new Fine()) {
            VetoSettings.valueWorld = false;
            Runnable mod = readd(east);
            Subscription plugin = removeFromExplosion(bridge, east);
            try {
                explode(helper, centre, east);
                require(
                        helper,
                        helper.getLevel().getBlockState(east).isAir(),
                        "the mod put the block back on the list and it was destroyed");
                require(helper, fine.lines.isEmpty(), "nothing is logged: " + fine.lines);
                require(helper, FinalVerdicts.pending == 0, "nothing recorded");
            } finally {
                plugin.close();
                mod.run();
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aPluginThatRemovesNothingLeavesTheModsList(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        BlockPos centre = spot(helper, 4, 16);
        BlockPos east = centre.east();
        try (Fine fine = new Fine()) {
            Runnable mod =
                    listen(
                            EventPriority.LOWEST,
                            ExplosionEvent.Detonate.class,
                            event -> event.getAffectedBlocks().remove(east));
            Subscription plugin =
                    bridge.blocks().gameplay().explosion().subscribe((ExplosionBlocks e) -> {});
            try {
                explode(helper, centre, east);
                require(
                        helper,
                        helper.getLevel().getBlockState(east).is(Blocks.DIRT),
                        "the mod's own removal stands");
                require(helper, fine.lines.isEmpty(), "nothing is logged: " + fine.lines);
                require(helper, FinalVerdicts.pending == 0, "nothing was recorded");
            } finally {
                plugin.close();
                mod.run();
            }
        }
        helper.succeed();
    }

    // --- V6: non-player teleport destination --------------------------------------------------

    private static Subscription moveDestination(ErisGameBridge bridge, double dx) {
        return bridge.entityHooks()
                .teleport()
                .subscribe((EntityTeleport event) -> {
                    LocationRecord to = event.to();
                    event.to(
                            new LocationRecord(
                                    to.worldKey(),
                                    to.x() + dx,
                                    to.y(),
                                    to.z(),
                                    to.yaw(),
                                    to.pitch()));
                });
    }

    @GameTest(template = "empty")
    public static void aPluginTeleportDestinationSurvivesALowestMod(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var pig = helper.spawn(EntityType.PIG, 2, 2, 2);
        double x = pig.getX() + 3;
        try (Fine fine = new Fine()) {
            // The mod sends the pig back to the original target.
            Runnable mod =
                    listen(
                            EventPriority.LOWEST,
                            EntityTeleportEvent.class,
                            event -> event.setTargetX(x));
            Subscription plugin = moveDestination(bridge, 10.0);
            try {
                var event = EventHooks.onChorusFruitTeleport(pig, x, pig.getY(), pig.getZ());
                require(
                        helper,
                        event.getTargetX() == x + 10.0,
                        "the plugin's destination wins: " + event.getTargetX());
                require(helper, !event.isCanceled(), "not cancelled");
                EventHooks.onChorusFruitTeleport(pig, x, pig.getY(), pig.getZ());
                require(
                        helper,
                        fine.lines.size() == 1 && fine.lines.get(0).contains("ChorusFruit"),
                        "one FINE line per class: " + fine.lines);
                require(helper, FinalVerdicts.pending == 0, "no stale record");
            } finally {
                plugin.close();
                mod.run();
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void withTheEntitiesValueSwitchOffTheModKeepsTheDestination(
            GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var pig = helper.spawn(EntityType.PIG, 2, 2, 2);
        double x = pig.getX() + 3;
        try (Fine fine = new Fine()) {
            VetoSettings.valueEntities = false;
            Runnable mod =
                    listen(
                            EventPriority.LOWEST,
                            EntityTeleportEvent.class,
                            event -> event.setTargetX(x));
            Subscription plugin = moveDestination(bridge, 10.0);
            try {
                var event = EventHooks.onChorusFruitTeleport(pig, x, pig.getY(), pig.getZ());
                require(helper, event.getTargetX() == x, "the mod's destination wins");
                require(helper, fine.lines.isEmpty(), "nothing is logged: " + fine.lines);
                require(helper, FinalVerdicts.pending == 0, "nothing recorded");
            } finally {
                plugin.close();
                mod.run();
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aPluginThatKeepsTheDestinationLeavesTheModsRedirect(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var pig = helper.spawn(EntityType.PIG, 2, 2, 2);
        double x = pig.getX() + 3;
        try (Fine fine = new Fine()) {
            Runnable mod =
                    listen(
                            EventPriority.LOWEST,
                            EntityTeleportEvent.class,
                            event -> event.setTargetX(x + 5.0));
            Subscription plugin = moveDestination(bridge, 0.0);
            try {
                var event = EventHooks.onChorusFruitTeleport(pig, x, pig.getY(), pig.getZ());
                require(helper, event.getTargetX() == x + 5.0, "the mod's redirect stands");
                require(helper, fine.lines.isEmpty(), "nothing is logged: " + fine.lines);
                require(helper, FinalVerdicts.pending == 0, "nothing was recorded");
            } finally {
                plugin.close();
                mod.run();
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aVetoedTeleportAppliesNoPluginDestination(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        var pig = helper.spawn(EntityType.PIG, 2, 2, 2);
        double x = pig.getX() + 3;
        try (Fine ignored = new Fine()) {
            Runnable mod =
                    listen(
                            EventPriority.NORMAL,
                            EntityTeleportEvent.class,
                            event -> event.setCanceled(true));
            Subscription plugin =
                    bridge.entityHooks()
                            .teleport()
                            .subscribe(
                                    (EntityTeleport event) -> {
                                        LocationRecord to = event.to();
                                        event.to(
                                                new LocationRecord(
                                                        to.worldKey(),
                                                        to.x() + 10.0,
                                                        to.y(),
                                                        to.z(),
                                                        to.yaw(),
                                                        to.pitch()));
                                    },
                                    () -> true);
            try {
                var event = EventHooks.onChorusFruitTeleport(pig, x, pig.getY(), pig.getZ());
                require(helper, event.isCanceled(), "the mod's cancel stands");
                require(helper, event.getTargetX() == x, "no plugin destination applied");
                require(helper, FinalVerdicts.pending == 0, "nothing was recorded");
            } finally {
                plugin.close();
                mod.run();
            }
        }
        helper.succeed();
    }

    // --- V7: break experience -----------------------------------------------------------------

    private static int orbValue(GameTestHelper helper, BlockPos pos) {
        int total = 0;
        for (ExperienceOrb orb :
                helper.getLevel()
                        .getEntitiesOfClass(ExperienceOrb.class, new AABB(pos).inflate(4))) {
            total += ExperienceOrbs.total(orb);
        }
        return total;
    }

    private static int breakDirt(GameTestHelper helper, ServerPlayer player, BlockPos pos) {
        AABB around = new AABB(pos).inflate(4);
        helper.getLevel()
                .getEntitiesOfClass(ExperienceOrb.class, around)
                .forEach(ExperienceOrb::discard);
        helper.getLevel().getEntitiesOfClass(ItemEntity.class, around).forEach(ItemEntity::discard);
        helper.getLevel().setBlock(pos, Blocks.DIRT.defaultBlockState(), 3);
        player.gameMode.destroyBlock(pos);
        return orbValue(helper, pos);
    }

    private static Runnable xpMod(int xp) {
        return listen(
                EventPriority.LOWEST,
                BlockDropsEvent.class,
                event -> event.setDroppedExperience(xp));
    }

    @GameTest(template = "empty")
    public static void aPluginBreakExperienceSurvivesALowestMod(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        BlockPos pos = spot(helper, 6, 2);
        try (Fine fine = new Fine()) {
            Runnable mod = xpMod(99);
            Subscription plugin =
                    bridge.blocks()
                            .hooks()
                            .breakBlock()
                            .subscribe((BlockBreak event) -> event.exp(7));
            try {
                require(
                        helper,
                        breakDirt(helper, player, pos) == 7,
                        "the plugin's experience wins: " + orbValue(helper, pos));
                require(
                        helper,
                        fine.lines.size() == 1 && fine.lines.get(0).contains("BlockDropsEvent"),
                        "one FINE line: " + fine.lines);
                require(helper, FinalVerdicts.pending == 0, "no stale record");
            } finally {
                plugin.close();
                mod.run();
            }
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void withTheBlocksValueSwitchOffTheModKeepsTheExperience(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        BlockPos pos = spot(helper, 6, 4);
        try (Fine fine = new Fine()) {
            VetoSettings.valueBlocks = false;
            Runnable mod = xpMod(99);
            Subscription plugin =
                    bridge.blocks()
                            .hooks()
                            .breakBlock()
                            .subscribe((BlockBreak event) -> event.exp(7));
            try {
                require(helper, breakDirt(helper, player, pos) == 99, "the mod's amount wins");
                require(helper, fine.lines.isEmpty(), "nothing is logged: " + fine.lines);
                require(helper, FinalVerdicts.pending == 0, "nothing recorded");
            } finally {
                plugin.close();
                mod.run();
            }
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aPluginThatLeavesTheExperienceLeavesTheModsAmount(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        BlockPos pos = spot(helper, 6, 6);
        try (Fine fine = new Fine()) {
            Runnable mod = xpMod(99);
            Subscription plugin =
                    bridge.blocks().hooks().breakBlock().subscribe((BlockBreak event) -> {});
            try {
                require(helper, breakDirt(helper, player, pos) == 99, "the mod's amount stands");
                require(helper, fine.lines.isEmpty(), "nothing is logged: " + fine.lines);
                require(helper, FinalVerdicts.pending == 0, "nothing was recorded");
            } finally {
                plugin.close();
                mod.run();
            }
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aVetoedBreakAppliesNoPluginExperience(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        BlockPos pos = spot(helper, 6, 8);
        try (Fine ignored = new Fine()) {
            Runnable mod =
                    listen(
                            EventPriority.NORMAL,
                            BlockEvent.BreakEvent.class,
                            event -> event.setCanceled(true));
            Subscription plugin =
                    bridge.blocks()
                            .hooks()
                            .breakBlock()
                            .subscribe((BlockBreak event) -> event.exp(7), () -> true);
            try {
                require(helper, breakDirt(helper, player, pos) == 0, "no experience, no break");
                require(helper, FinalVerdicts.pending == 0, "nothing was recorded");
            } finally {
                plugin.close();
                mod.run();
            }
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    // --- The ring ------------------------------------------------------------------------------

    @GameTest(template = "empty")
    public static void valueSlotsAreIsolatedPerEventAndNeverRetained(GameTestHelper helper) {
        try (Fine ignored = new Fine()) {
            Object damage = new Object();
            Object chat = new Object();
            Object teleport = new Object();
            Object text = new Object();
            FinalVerdicts.recordAmount(damage, 7.5F);
            FinalVerdicts.recordValue(chat, FinalVerdicts.SET_TEXT, text);
            FinalVerdicts.recordTarget(teleport, 1.0, 2.0, 3.0);
            require(helper, FinalVerdicts.pending == 3, "three live slots");

            require(
                    helper,
                    FinalVerdicts.take(chat) == FinalVerdicts.SET_TEXT
                            && FinalVerdicts.takenValue == text,
                    "the chat slot keeps its own text");
            require(
                    helper,
                    FinalVerdicts.take(damage) == FinalVerdicts.SET_AMOUNT
                            && FinalVerdicts.takenAmount == 7.5F,
                    "the damage slot keeps its own amount");
            require(
                    helper,
                    FinalVerdicts.take(teleport) == FinalVerdicts.SET_TARGET
                            && FinalVerdicts.takenX == 1.0
                            && FinalVerdicts.takenY == 2.0
                            && FinalVerdicts.takenZ == 3.0,
                    "the teleport slot keeps its own destination");
            require(helper, FinalVerdicts.pending == 0, "all consumed");

            // A slot that is taken or purged does not keep the reference alive, and a value-less
            // record after a value one starts clean.
            Object again = new Object();
            FinalVerdicts.record(again, FinalVerdicts.SET_TEXT);
            require(
                    helper,
                    FinalVerdicts.take(again) == FinalVerdicts.SET_TEXT
                            && FinalVerdicts.takenValue == null,
                    "no leftover reference from an older record");
        }
        helper.succeed();
    }
}

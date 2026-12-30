// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BlockDamageAbort;
import dev.brms.eris.bridge.PlayerInputHooks;
import dev.brms.eris.bridge.RecipeBookSettings;
import dev.brms.eris.bridge.ResourcePackStatus;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.UnknownEntityUse;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.InputMixinSupport;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ServerboundClientInformationPacket;
import net.minecraft.network.protocol.common.ServerboundResourcePackPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerAbilitiesPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundRecipeBookChangeSettingsPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.inventory.RecipeBookType;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The player input hooks of ADR-071 track A1, driven through the game's packet handlers. The hooks
 * are global, so each test subscribes and closes its listeners within one tick.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class InputGameTests {

    private static final String BATCH = "eris_input";

    private InputGameTests() {}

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

    private static PlayerInputHooks input(GameTestHelper helper) {
        return bridge(helper).hooks().input();
    }

    private static ServerPlayer player(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-i-" + id.toString().substring(0, 8)), false);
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
        BlockPos at = helper.absolutePos(new BlockPos(1, 30, 1));
        player.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    private static void command(ServerPlayer player, ServerboundPlayerCommandPacket.Action action) {
        player.connection.handlePlayerCommand(new ServerboundPlayerCommandPacket(player, action));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void sneakAndSprintCanBeRefused(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        List<String> seen = new ArrayList<>();
        boolean[] refuse = {false};
        try (Subscription ignored =
                input(helper)
                        .toggle()
                        .subscribe(toggle -> {
                            seen.add(toggle.kind() + " " + toggle.on());
                            toggle.cancelled(refuse[0]);
                        })) {
            command(player, ServerboundPlayerCommandPacket.Action.PRESS_SHIFT_KEY);
            command(player, ServerboundPlayerCommandPacket.Action.PRESS_SHIFT_KEY);
            require(helper, player.isShiftKeyDown(), "An allowed sneak did not happen");
            command(player, ServerboundPlayerCommandPacket.Action.RELEASE_SHIFT_KEY);
            refuse[0] = true;
            command(player, ServerboundPlayerCommandPacket.Action.PRESS_SHIFT_KEY);
            command(player, ServerboundPlayerCommandPacket.Action.START_SPRINTING);
            require(helper, !player.isShiftKeyDown(), "A refused sneak happened");
            require(helper, !player.isSprinting(), "A refused sprint happened");
            command(player, ServerboundPlayerCommandPacket.Action.OPEN_INVENTORY);
            require(
                    helper,
                    seen.equals(
                            List.of(
                                    "SNEAK true",
                                    "SNEAK true",
                                    "SNEAK false",
                                    "SNEAK true",
                                    "SPRINT true")),
                    "Unexpected toggles: " + seen);
        } finally {
            leave(helper, player);
        }
        require(helper, InputMixinSupport.toggles() == null, "The handler outlived its listener");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRiderStaysWhenTheSneakIsRefused(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        Boat boat = EntityType.BOAT.create(helper.getLevel());
        boat.moveTo(player.getX(), player.getY(), player.getZ());
        boat.setNoGravity(true);
        helper.getLevel().addFreshEntity(boat);
        int[] asked = {0};
        try (Subscription ignored =
                input(helper)
                        .toggle()
                        .subscribe(toggle -> {
                            asked[0]++;
                            toggle.cancelled(true);
                        })) {
            require(helper, player.startRiding(boat, true), "The player did not board");
            ServerboundPlayerInputPacket sneaking =
                    new ServerboundPlayerInputPacket(0, 0, false, true);
            player.connection.handlePlayerInput(sneaking);
            player.connection.handlePlayerInput(sneaking);
            player.connection.handlePlayerInput(
                    new ServerboundPlayerInputPacket(0, 0, false, false));
            require(helper, !player.isShiftKeyDown(), "A refused rider sneak happened");
            // Asked at every tick that would change the flag, and only then.
            require(helper, asked[0] == 2, "Asked " + asked[0] + " times");
        } finally {
            player.stopRiding();
            boat.discard();
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void flightIsAskedOnlyWhenAllowedAndChanging(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        List<Boolean> seen = new ArrayList<>();
        boolean[] refuse = {false};
        try (Subscription ignored =
                input(helper)
                        .toggle()
                        .subscribe(toggle -> {
                            seen.add(toggle.on());
                            toggle.cancelled(refuse[0]);
                        })) {
            var abilities = player.getAbilities();
            abilities.flying = true;
            ServerboundPlayerAbilitiesPacket fly = new ServerboundPlayerAbilitiesPacket(abilities);
            abilities.flying = false;
            ServerboundPlayerAbilitiesPacket land = new ServerboundPlayerAbilitiesPacket(abilities);
            player.connection.handlePlayerAbilities(fly);
            require(helper, !abilities.flying && seen.isEmpty(), "A survival player was asked");
            player.setGameMode(GameType.CREATIVE);
            player.connection.handlePlayerAbilities(fly);
            require(helper, abilities.flying, "An allowed flight did not start");
            player.connection.handlePlayerAbilities(fly);
            player.connection.handlePlayerAbilities(land);
            refuse[0] = true;
            player.connection.handlePlayerAbilities(fly);
            require(helper, !abilities.flying, "A refused flight started");
            require(helper, seen.equals(List.of(true, false, true)), "Unexpected: " + seen);
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedSwingDoesNotSwing(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        List<Boolean> hands = new ArrayList<>();
        boolean[] refuse = {true};
        try (Subscription ignored =
                input(helper)
                        .swing()
                        .subscribe(swing -> {
                            hands.add(swing.offHand());
                            swing.cancelled(refuse[0]);
                        })) {
            player.swinging = false;
            player.connection.handleAnimate(new ServerboundSwingPacket(InteractionHand.OFF_HAND));
            require(helper, !player.swinging, "A refused swing happened");
            refuse[0] = false;
            player.connection.handleAnimate(new ServerboundSwingPacket(InteractionHand.MAIN_HAND));
            require(helper, player.swinging, "An allowed swing did not happen");
            require(helper, hands.equals(List.of(true, false)), "Unexpected: " + hands);
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void settingsAreReportedBeforeTheyApply(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        List<String> seen = new ArrayList<>();
        try (Subscription ignored =
                input(helper)
                        .options()
                        .subscribe(change ->
                                seen.add(
                                        change.previous().viewDistance()
                                                + " "
                                                + player.clientInformation().viewDistance()
                                                + " "
                                                + change.current().viewDistance()
                                                + " "
                                                + change.current().leftHanded()
                                                + " "
                                                + change.current().chat()))) {
            ClientInformation old = player.clientInformation();
            ClientInformation next =
                    new ClientInformation(
                            old.language(),
                            old.viewDistance() + 3,
                            ChatVisiblity.SYSTEM,
                            old.chatColors(),
                            old.modelCustomisation(),
                            HumanoidArm.LEFT,
                            old.textFilteringEnabled(),
                            old.allowsListing());
            player.connection.handleClientInformation(new ServerboundClientInformationPacket(next));
            String expected =
                    old.viewDistance()
                            + " "
                            + old.viewDistance()
                            + " "
                            + next.viewDistance()
                            + " true SYSTEM";
            require(helper, seen.equals(List.of(expected)), "Unexpected: " + seen);
            require(
                    helper,
                    player.clientInformation().viewDistance() == next.viewDistance(),
                    "The settings were not applied");
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    /** What a listening plugin costs per packet: logged, not budgeted. */
    @GameTest(template = "empty", batch = BATCH)
    public static void listeningAllocationIsMeasured(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        try {
            var release =
                    new ServerboundPlayerCommandPacket(
                            player, ServerboundPlayerCommandPacket.Action.RELEASE_SHIFT_KEY);
            var swing = new ServerboundSwingPacket(InteractionHand.MAIN_HAND);
            Runnable commandCall = () -> player.connection.handlePlayerCommand(release);
            Runnable swingCall = () -> player.connection.handleAnimate(swing);
            long commandIdle = bytesPerCall(commandCall);
            long swingIdle = bytesPerCall(swingCall);
            try (Subscription toggles = input(helper).toggle().subscribe(toggle -> {});
                    Subscription swings = input(helper).swing().subscribe(arm -> {})) {
                System.out.println(
                        "ERIS-ALLOC input hooks: handlePlayerCommand "
                                + commandIdle
                                + " -> "
                                + bytesPerCall(commandCall)
                                + " B/call, handleAnimate "
                                + swingIdle
                                + " -> "
                                + bytesPerCall(swingCall)
                                + " B/call");
            }
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    private static long bytesPerCall(Runnable call) {
        com.sun.management.ThreadMXBean bean =
                (com.sun.management.ThreadMXBean)
                        java.lang.management.ManagementFactory.getThreadMXBean();
        long thread = Thread.currentThread().threadId();
        for (int i = 0; i < 20_000; i++) {
            call.run();
        }
        long best = Long.MAX_VALUE;
        for (int round = 0; round < 3; round++) {
            long before = bean.getThreadAllocatedBytes(thread);
            for (int i = 0; i < 5_000; i++) {
                call.run();
            }
            best = Math.min(best, (bean.getThreadAllocatedBytes(thread) - before) / 5_000);
        }
        return best;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void answersUnknownEntitiesAndAbortsAreReported(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        List<String> seen = new ArrayList<>();
        // Never added to the level: the server does not know its id.
        Cow ghost = EntityType.COW.create(helper.getLevel());
        BlockPos at = player.blockPosition().below();
        PlayerInputHooks input = input(helper);
        try (Subscription pack =
                        input.packStatus()
                                .subscribe((ResourcePackStatus answer) ->
                                        seen.add("pack " + answer.status()));
                Subscription book =
                        input.recipeBook()
                                .subscribe((RecipeBookSettings settings) ->
                                        seen.add(
                                                "book "
                                                        + settings.book()
                                                        + " "
                                                        + settings.open()
                                                        + " "
                                                        + settings.filtering()));
                Subscription unknown =
                        input.unknownEntity()
                                .subscribe((UnknownEntityUse use) ->
                                        seen.add(
                                                "unknown "
                                                        + (use.entityId() == ghost.getId())
                                                        + " "
                                                        + use.attack()
                                                        + " "
                                                        + use.offHand()));
                Subscription abort =
                        bridge(helper)
                                .blocks()
                                .hooks()
                                .damageAbort()
                                .subscribe((BlockDamageAbort hook) ->
                                        seen.add("abort " + hook.block().pos().y()))) {
            player.connection.handleResourcePackResponse(
                    new ServerboundResourcePackPacket(
                            UUID.randomUUID(), ServerboundResourcePackPacket.Action.DOWNLOADED));
            player.connection.handleRecipeBookChangeSettingsPacket(
                    new ServerboundRecipeBookChangeSettingsPacket(
                            RecipeBookType.SMOKER, true, false));
            player.connection.handleInteract(
                    ServerboundInteractPacket.createAttackPacket(ghost, false));
            player.connection.handleInteract(
                    ServerboundInteractPacket.createInteractionPacket(
                            ghost, false, InteractionHand.OFF_HAND));
            player.gameMode.handleBlockBreakAction(
                    at,
                    ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK,
                    Direction.UP,
                    helper.getLevel().getMaxBuildHeight(),
                    1);
            List<String> expected =
                    List.of(
                            "pack DOWNLOADED",
                            "book SMOKER true false",
                            "unknown true true false",
                            "unknown true false true",
                            "abort " + at.getY());
            require(helper, seen.equals(expected), "Unexpected: " + seen);
        } finally {
            leave(helper, player);
        }
        require(helper, InputMixinSupport.packStatuses() == null, "The pack handler stayed");
        require(helper, InputMixinSupport.recipeBooks() == null, "The book handler stayed");
        for (String mixin :
                List.of(
                        "ServerGamePacketListenerImplInputMixin",
                        "ServerPlayerInputMixin",
                        "ServerCommonPacketListenerImplPackMixin",
                        "ServerboundInteractPacketAccess")) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        helper.succeed();
    }
}

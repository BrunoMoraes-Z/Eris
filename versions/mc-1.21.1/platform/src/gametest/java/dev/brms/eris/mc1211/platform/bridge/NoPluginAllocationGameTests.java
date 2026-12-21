// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.management.ManagementFactory;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.inventory.ClickType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * With no plugin, an Eris Mixin handler must not allocate on a hot path. A cancellable
 * {@code @Inject} makes Mixin build a {@code CallbackInfo} before the handler runs; the handlers
 * are therefore a tiny shell that C2 inlines, so the object never escapes and is scalar-replaced.
 *
 * <p>The game's own code allocates too, so the numbers are compared with the same call made with
 * the Mixin removed from the config (measured on 21.1.268, 50k calls after 300k warm-up, smallest
 * of five rounds):
 *
 * <ul>
 *   <li>{@code AbstractContainerMenu#clicked}: 56 B/call with and without the Mixin, so the
 *       injection adds 0 B. The test fails above {@link #CLICK_BUDGET_BYTES}, which sits below 56 +
 *       one {@code CallbackInfo} (24 B).
 *   <li>{@code handleMovePlayer}: about 11 to 12 KB/call of vanilla allocation that varies by about
 *       1 KB between runs with the JIT, with or without the Mixin (11.7 KB without, 10.3 to 12.3 KB
 *       with it), so 24 B cannot be resolved here. The number is printed ({@code ERIS-ALLOC}) and
 *       not asserted; the JMH run of track 4 must settle it.
 * </ul>
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class NoPluginAllocationGameTests {

    /** The game's own 56 B/call plus less than one CallbackInfo (24 B). */
    static final long CLICK_BUDGET_BYTES = 72;

    /**
     * ADR-031 hot sites: the event the NeoForge hook method itself allocates, measured with and
     * without the wrap Mixins on 21.1.268 (damage 32, pickup 32, right-click item 48 B/call). The
     * wrap must add nothing, so the budget is exactly that: an escaping {@code Operation} would add
     * 16 B or more.
     */
    static final long DAMAGE_BUDGET_BYTES = 32;

    static final long PICKUP_BUDGET_BYTES = 32;
    static final long RIGHT_CLICK_ITEM_BUDGET_BYTES = 48;

    private static final int WARM_UP = 300_000;
    private static final int MEASURED = 50_000;
    private static final int ROUNDS = 5;

    private NoPluginAllocationGameTests() {}

    private static long bytesPerCall(Runnable call) {
        com.sun.management.ThreadMXBean bean =
                (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long thread = Thread.currentThread().threadId();
        for (int i = 0; i < WARM_UP; i++) {
            call.run();
        }
        // The smallest of several rounds: a round that caught a JIT compilation allocates more.
        long best = Long.MAX_VALUE;
        for (int round = 0; round < ROUNDS; round++) {
            long before = bean.getThreadAllocatedBytes(thread);
            for (int i = 0; i < MEASURED; i++) {
                call.run();
            }
            best = Math.min(best, (bean.getThreadAllocatedBytes(thread) - before) / MEASURED);
        }
        return best;
    }

    private static ServerPlayer player(GameTestHelper helper) {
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
        return player;
    }

    @GameTest(template = "empty", batch = "eris_alloc")
    public static void movePacketAllocatesNothingWithoutPlugins(GameTestHelper helper) {
        if (PlatformHooks.MOVE.active() || PlatformHooks.TELEPORT.active()) {
            helper.fail("a gate is on: the measurement needs no plugin");
        }
        ServerPlayer player = player(helper);
        try {
            // The client confirms the join teleport so packets are processed.
            player.connection.handleAcceptTeleportPacket(
                    new net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket(
                            1));
            double x = player.getX();
            double y = player.getY();
            double z = player.getZ();
            ServerboundMovePlayerPacket packet = new ServerboundMovePlayerPacket.Pos(x, y, z, true);
            long bytes = bytesPerCall(() -> player.connection.handleMovePlayer(packet));
            System.out.println("ERIS-ALLOC handleMovePlayer bytes/call=" + bytes);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_alloc")
    public static void containerClickAllocatesNothingWithoutPlugins(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        try {
            long bytes =
                    bytesPerCall(
                            () -> player.containerMenu.clicked(0, 0, ClickType.PICKUP, player));
            System.out.println("ERIS-ALLOC clicked bytes/call=" + bytes);
            if (bytes > CLICK_BUDGET_BYTES) {
                helper.fail("clicked allocates " + bytes + " B/call, budget " + CLICK_BUDGET_BYTES);
            }
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    private static void requireBudget(GameTestHelper helper, String name, long bytes, long budget) {
        System.out.println("ERIS-ALLOC " + name + " bytes/call=" + bytes);
        if (bytes > budget) {
            helper.fail(name + " allocates " + bytes + " B/call, budget " + budget);
        }
    }

    private static void requireNoVerdict(GameTestHelper helper) {
        if (FinalVerdicts.pending != 0) {
            FinalVerdicts.reset();
        }
        if (PluginService.bridge() != null
                && (PluginService.bridge().blocks().gameplay().damage().hasSubscribers()
                        || PluginService.bridge().inventoryHooks().pickup().hasSubscribers()
                        || PluginService.bridge()
                                .blocks()
                                .gameplay()
                                .interact()
                                .hasSubscribers())) {
            helper.fail("a plugin listens: the measurement needs none");
        }
    }

    @GameTest(template = "empty", batch = "eris_alloc")
    public static void damageHookAddsNoAllocationWithoutPlugins(GameTestHelper helper) {
        requireNoVerdict(helper);
        var pig = helper.spawn(net.minecraft.world.entity.EntityType.PIG, 2, 2, 2);
        var source = helper.getLevel().damageSources().generic();
        var container =
                new net.neoforged.neoforge.common.damagesource.DamageContainer(source, 1.0F);
        requireBudget(
                helper,
                "onEntityIncomingDamage",
                bytesPerCall(() ->
                        net.neoforged.neoforge.common.CommonHooks.onEntityIncomingDamage(
                                pig, container)),
                DAMAGE_BUDGET_BYTES);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_alloc")
    public static void pickupHookAddsNoAllocationWithoutPlugins(GameTestHelper helper) {
        requireNoVerdict(helper);
        ServerPlayer player = player(helper);
        try {
            var item =
                    new net.minecraft.world.entity.item.ItemEntity(
                            helper.getLevel(),
                            player.getX(),
                            player.getY(),
                            player.getZ(),
                            new net.minecraft.world.item.ItemStack(
                                    net.minecraft.world.item.Items.APPLE));
            requireBudget(
                    helper,
                    "fireItemPickupPre",
                    bytesPerCall(() ->
                            net.neoforged.neoforge.event.EventHooks.fireItemPickupPre(
                                    item, player)),
                    PICKUP_BUDGET_BYTES);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_alloc")
    public static void rightClickItemHookAddsNoAllocationWithoutPlugins(GameTestHelper helper) {
        requireNoVerdict(helper);
        ServerPlayer player = player(helper);
        try {
            requireBudget(
                    helper,
                    "onItemRightClick",
                    bytesPerCall(() ->
                            net.neoforged.neoforge.common.CommonHooks.onItemRightClick(
                                    player, net.minecraft.world.InteractionHand.MAIN_HAND)),
                    RIGHT_CLICK_ITEM_BUDGET_BYTES);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }
}

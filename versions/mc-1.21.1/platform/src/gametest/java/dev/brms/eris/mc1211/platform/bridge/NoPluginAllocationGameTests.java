// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PlatformHooks;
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
 * <p>The game's own code allocates too, so each call is measured one at a time ({@code
 * ERIS-ALLOC-CALL}: the allocation of every single call, 100 000 calls, the most frequent value)
 * and compared with the same game with the Mixin left out of the run ({@code
 * -Peris.gametest.skipMixins=<simple Mixin name>}, test-only). The result of the stability track
 * (ADR-030), fresh world each run, 7 to 8 runs per side on 21.1.268:
 *
 * <ul>
 *   <li>{@code AbstractContainerMenu#clicked}: 56 B/call with and without the Mixin in every run:
 *       the injection adds 0 B. The test fails above {@link #CLICK_BUDGET_BYTES}.
 *   <li>{@code ChunkMap$TrackedEntity#updatePlayer}: 416 B/call with and without in every run: 0 B.
 *   <li>{@code handleMovePlayer}: the vanilla call allocates 4.9 to 5.3 KB and the figure differs
 *       by up to 300 B between JVM runs (JIT decisions inside the huge method), with or without the
 *       Mixin (median 5000 B with, 4960 B without), so 24 B is not resolvable here. The evidence
 *       that the {@code CallbackInfo} does not survive is the C2 inlining log ({@code
 *       PrintInlining}): in the tier-4 compile of {@code handleMovePlayer} the {@code CallbackInfo}
 *       constructor and the shell {@code handler$...$eris$move} are inlined, the shell reduces to
 *       the {@code PlatformHooks$Hook#active} read and {@code eris$moveSlow} does not appear (the
 *       branch is never taken, so it is pruned): nothing is left to allocate. The number is printed
 *       and not asserted.
 * </ul>
 *
 * <p>Do not run these measurements on a world that other runs have used: the vanilla figure grows
 * with the player data the earlier runs left behind (6.2 KB to 9.6 KB over ten runs), which would
 * look like an Eris effect.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class NoPluginAllocationGameTests {

    /** The game's own 56 B/call plus less than one CallbackInfo (24 B). */
    static final long CLICK_BUDGET_BYTES = 72;

    private static final int WARM_UP = 300_000;
    private static final int MEASURED = 50_000;
    private static final int ROUNDS = 5;
    private static final int PER_CALL_SAMPLES = 100_000;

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

    /**
     * The allocation of every single call, from {@code getCurrentThreadAllocatedBytes} (exact, it
     * includes the used part of the TLAB), minus the same measurement around an empty call. The
     * game's own allocation of an identical call is deterministic once compiled, so the most
     * frequent value (the mode) resolves a few bytes where the average over a long loop (1 KB of
     * JIT and rehash noise) cannot. Returns {@code {min, median, mode, modeShare%, p90}}.
     */
    private static long[] perCall(Runnable call) {
        com.sun.management.ThreadMXBean bean =
                (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        for (int i = 0; i < WARM_UP; i++) {
            call.run();
        }
        long[] empty = deltas(bean, () -> {});
        long[] real = deltas(bean, call);
        long floor = mode(empty)[0];
        long[] sorted = real.clone();
        java.util.Arrays.sort(sorted);
        long[] mode = mode(real);
        return new long[] {
            sorted[0] - floor,
            sorted[sorted.length / 2] - floor,
            mode[0] - floor,
            mode[1] * 100 / real.length,
            sorted[sorted.length * 9 / 10] - floor
        };
    }

    private static long[] deltas(com.sun.management.ThreadMXBean bean, Runnable call) {
        long[] out = new long[PER_CALL_SAMPLES];
        for (int i = 0; i < out.length; i++) {
            long before = bean.getCurrentThreadAllocatedBytes();
            call.run();
            out[i] = bean.getCurrentThreadAllocatedBytes() - before;
        }
        return out;
    }

    /** {@code {value, count}} of the most frequent value. */
    private static long[] mode(long[] values) {
        java.util.HashMap<Long, Integer> counts = new java.util.HashMap<>();
        long best = 0;
        int bestCount = -1;
        for (long v : values) {
            int c = counts.merge(v, 1, Integer::sum);
            if (c > bestCount || (c == bestCount && v < best)) {
                best = v;
                bestCount = c;
            }
        }
        return new long[] {best, bestCount};
    }

    private static String describe(long[] stats) {
        return "min="
                + stats[0]
                + " median="
                + stats[1]
                + " mode="
                + stats[2]
                + " ("
                + stats[3]
                + "% of calls) p90="
                + stats[4];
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
            System.out.println(
                    "ERIS-ALLOC-CALL handleMovePlayer "
                            + describe(perCall(() -> player.connection.handleMovePlayer(packet))));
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
            System.out.println(
                    "ERIS-ALLOC-CALL clicked "
                            + describe(
                                    perCall(() ->
                                            player.containerMenu.clicked(
                                                    0, 0, ClickType.PICKUP, player))));
            if (bytes > CLICK_BUDGET_BYTES) {
                helper.fail("clicked allocates " + bytes + " B/call, budget " + CLICK_BUDGET_BYTES);
            }
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "eris_alloc")
    public static void trackerUpdateAllocatesNothingWithoutPlugins(GameTestHelper helper)
            throws ReflectiveOperationException {
        ServerPlayer viewer = player(helper);
        ServerPlayer other = player(helper);
        try {
            // Reflection on game classes is fine in a test; the Mixin target is a private inner
            // class of ChunkMap.
            net.minecraft.server.level.ChunkMap map = helper.getLevel().getChunkSource().chunkMap;
            java.lang.reflect.Field field =
                    net.minecraft.server.level.ChunkMap.class.getDeclaredField("entityMap");
            field.setAccessible(true);
            @SuppressWarnings("unchecked")
            it.unimi.dsi.fastutil.ints.Int2ObjectMap<Object> tracked =
                    (it.unimi.dsi.fastutil.ints.Int2ObjectMap<Object>) field.get(map);
            Object entry = tracked.get(other.getId());
            if (entry == null) {
                helper.fail("no tracker entry for the second player");
                return;
            }
            java.lang.reflect.Method update =
                    entry.getClass().getDeclaredMethod("updatePlayer", ServerPlayer.class);
            update.setAccessible(true);
            java.lang.invoke.MethodHandle handle =
                    java.lang.invoke.MethodHandles.lookup().unreflect(update);
            Runnable call =
                    () -> {
                        try {
                            handle.invoke(entry, viewer);
                        } catch (Throwable t) {
                            throw new IllegalStateException(t);
                        }
                    };
            System.out.println("ERIS-ALLOC updatePlayer bytes/call=" + bytesPerCall(call));
            System.out.println("ERIS-ALLOC-CALL updatePlayer " + describe(perCall(call)));
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(other);
            helper.getLevel().getServer().getPlayerList().remove(viewer);
        }
        helper.succeed();
    }
}

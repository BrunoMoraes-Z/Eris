// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.PermissionsBridge;
import dev.brms.eris.bridge.ProviderKind;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.Tri;
import java.lang.management.ManagementFactory;
import java.util.function.Supplier;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.server.permission.events.PermissionGatherEvent;
import net.neoforged.neoforge.server.permission.handler.IPermissionHandler;
import net.neoforged.neoforge.server.permission.nodes.PermissionDynamicContext;
import net.neoforged.neoforge.server.permission.nodes.PermissionNode;
import net.neoforged.neoforge.server.permission.nodes.PermissionTypes;

/**
 * A silent query of the {@code eris:bridge} handler allocates nothing (ADR-014, Amendment E.4). It
 * runs in the allocation server (see {@link NoPluginAllocationGameTests}): in the shared GameTest
 * JVM the figure depends on which other providers were compiled into the same call sites.
 */
@GameTestHolder(NoPluginAllocationGameTests.NAMESPACE)
@PrefixGameTestTemplate(false)
public final class PermissionAllocationGameTests {

    private static final PermissionDynamicContext<?>[] NO_CONTEXT = {};
    private static final int WARM_UP = 300_000;
    private static final int MEASURED = 50_000;
    private static final int ROUNDS = 5;

    private static volatile Object sink;

    private PermissionAllocationGameTests() {}

    @GameTest(template = "empty", batch = "eris_alloc")
    @SuppressWarnings({"removal", "try"}) // try: a subscription that only needs to be open
    public static void silentPermissionQueryAllocatesNothing(GameTestHelper helper) {
        PermissionNode<Boolean> mod =
                new PermissionNode<>(
                        "eristest", "alloc", PermissionTypes.BOOLEAN, (p, uuid, context) -> false);
        PermissionGatherEvent.Nodes nodes = new PermissionGatherEvent.Nodes();
        nodes.addNodes(mod);
        NeoForge.EVENT_BUS.post(nodes);
        PermissionGatherEvent.Handler handlers = new PermissionGatherEvent.Handler();
        NeoForge.EVENT_BUS.post(handlers);
        IPermissionHandler handler =
                handlers.getAvailablePermissionHandlerFactories()
                        .get(ResourceLocation.fromNamespaceAndPath("eris", "bridge"))
                        .create(nodes.getNodes());
        @SuppressWarnings("unchecked")
        PermissionNode<Boolean> command =
                (PermissionNode<Boolean>)
                        nodes.getNodes().stream()
                                .filter(n -> n.getNodeName().equals("command.gamemode"))
                                .findFirst()
                                .orElseThrow();
        PermissionsBridge permissions = PermissionService.permissions();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        try (Subscription plugin =
                        permissions.addProvider(ProviderKind.PLUGIN, (s, n) -> Tri.UNDEFINED);
                Subscription other =
                        permissions.addProvider(ProviderKind.MOD, (s, n) -> Tri.UNDEFINED)) {
            long modBytes = bytesPerCall(() -> handler.getPermission(player, mod, NO_CONTEXT));
            long commandBytes =
                    bytesPerCall(() -> handler.getPermission(player, command, NO_CONTEXT));
            if (modBytes != 0 || commandBytes != 0) {
                helper.fail("B/call: mod node " + modBytes + ", command node " + commandBytes);
            }
        } finally {
            permissions.unregisterNode("eristest.alloc");
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /** The smallest of several rounds: a round that caught a JIT compilation allocates more. */
    private static long bytesPerCall(Supplier<Object> call) {
        com.sun.management.ThreadMXBean bean =
                (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long thread = Thread.currentThread().threadId();
        for (int i = 0; i < WARM_UP; i++) {
            sink = call.get();
        }
        long best = Long.MAX_VALUE;
        for (int round = 0; round < ROUNDS; round++) {
            long before = bean.getThreadAllocatedBytes(thread);
            for (int i = 0; i < MEASURED; i++) {
                sink = call.get();
            }
            best = Math.min(best, (bean.getThreadAllocatedBytes(thread) - before) / MEASURED);
        }
        return best;
    }
}

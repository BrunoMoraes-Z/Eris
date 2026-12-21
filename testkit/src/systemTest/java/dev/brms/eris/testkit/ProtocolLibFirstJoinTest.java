// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.PlibSupport.Run;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

/**
 * Eris gap G1 (found by T1, ADR-018): ProtocolLib alone accepts no player. A connection must work
 * even when no plugin touched {@code org.bukkit.Registry} before it; as it is, the T1 run on Eris
 * failed all 20 join attempts, because the registry access stays failed for the life of the JVM.
 * ProtocolLib's first inbound packet initialises {@code PacketContainer} on a Netty thread, which
 * reaches {@code CraftItemStack.asNMSCopy}, {@code ErisItems.snapshotOf}, {@code Material#isAir}
 * and so {@code org.bukkit.Registry.<clinit>}. Paper API's {@code RegistryAccessHolder} looks its
 * implementation up with {@code ServiceLoader.load(RegistryAccess.class)}, which uses the thread's
 * context class loader; a Netty thread has the game loader, not the plugin layer, so it finds
 * nothing ("No RegistryAccess implementation found"), {@code Registry} and the holder are left in a
 * failed initialisation for the whole JVM, and the connection is dropped at login. The evidence is
 * in the JVM's exception log ({@code -Xlog:exceptions=info}): {@code IllegalStateException} thrown
 * in {@code io.papermc.paper.registry.RegistryAccess.registryAccess} on thread "Netty Server IO
 * #1".
 *
 * <p>The other ProtocolLib tests set {@code prewarm: true} in the probe (it touches {@code
 * Material.AIR.isAir()} on the server thread at enable), so they do not depend on this. This test
 * is the raw scenario; it is disabled until the binding initialises the registry access on a thread
 * with the layer as its context loader (or looks it up without the context loader).
 */
class ProtocolLibFirstJoinTest {

    @Disabled(
            "Eris gap G1: Paper RegistryAccess is looked up through the thread context class loader")
    @Test
    void theFirstJoinWorksWhenNoPluginTouchedTheRegistry() throws Exception {
        Run<String> run =
                PlibSupport.runEris(
                        "plib-g1-firstjoin",
                        List.of(
                                TestEnvironment.protocolLibPlugin(),
                                TestEnvironment.plibProbePlugin()),
                        Map.of(
                                "plugins/ProtocolLib/config.yml",
                                PlibSupport.PLIB_CONFIG,
                                "plugins/PlibProbe/config.yml",
                                "mode: observe\nprewarm: false\n"),
                        List.of("ProtocolLib"),
                        port -> {
                            try (MinimalClient client =
                                    MinimalClient.connect(
                                            "127.0.0.1", port, Duration.ofSeconds(20))) {
                                MinimalClient.JoinResult result =
                                        client.join("127.0.0.1", port, "FirstBot");
                                return result.joined() + " " + result.disconnectReason();
                            } catch (java.io.IOException e) {
                                return "false " + e;
                            }
                        });
        System.out.println("G1 first join: " + run.result());
        assertThat(run.result()).startsWith("true");
        assertThat(run.log()).noneMatch(l -> l.contains("No RegistryAccess implementation found"));
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.Tri;
import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.permissions.PermissibleBase;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Asking a replaced permissible (LuckPerms) for its explicit answer allocates nothing in Eris. It
 * runs in the {@code allocationTest} task with escape analysis off, so an object the code creates
 * cannot be optimised away: the path allocates nothing by construction.
 */
class ReplacedPermissibleAllocationTest {

    private static final int WARM_UP = 200_000;
    private static final int MEASURED = 50_000;
    private static final int ROUNDS = 5;

    private static volatile Object sink;

    @Test
    void anExplicitAnswerFromAReplacedPermissibleAllocatesNothing(@TempDir Path tmp)
            throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        FakeBridge bridge = new FakeBridge();
        try (PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();
            bridge.tick(1);
            Bukkit.getPluginManager()
                    .addPermission(new Permission("alloc.default", PermissionDefault.TRUE));
            bridge.connect("Alice");
            ErisPlayer player = (ErisPlayer) Bukkit.getPlayer("Alice");
            Map<String, Boolean> set = new ConcurrentHashMap<>();
            set.put("alloc.granted", true);
            set.put("alloc.default", true);
            PermissibleBase replaced = replacement(player, set);
            player.permissibleSource(() -> replaced);
            ErisPermissions permissions = ((ErisServer) Bukkit.getServer()).permissions();

            // The answers are right before they are measured.
            assertThat(permissions.explicitAnswer(player.getUniqueId(), "alloc.granted"))
                    .isEqualTo(Tri.TRUE);
            for (String node : new String[] {"alloc.default", "alloc.unset"}) {
                assertThat(permissions.explicitAnswer(player.getUniqueId(), node))
                        .isEqualTo(Tri.UNDEFINED);
            }
            for (String node : new String[] {"alloc.granted", "alloc.default", "alloc.unset"}) {
                assertThat(bytesPerCall(permissions, player, node)).as(node).isZero();
            }
        }
    }

    /** The smallest of several rounds: a round that caught a compilation allocates more. */
    private static long bytesPerCall(ErisPermissions permissions, ErisPlayer player, String node) {
        com.sun.management.ThreadMXBean bean =
                (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long thread = Thread.currentThread().threadId();
        java.util.UUID uuid = player.getUniqueId();
        for (int i = 0; i < WARM_UP; i++) {
            sink = permissions.explicitAnswer(uuid, node);
        }
        long best = Long.MAX_VALUE;
        for (int round = 0; round < ROUNDS; round++) {
            long before = bean.getThreadAllocatedBytes(thread);
            for (int i = 0; i < MEASURED; i++) {
                sink = permissions.explicitAnswer(uuid, node);
            }
            best = Math.min(best, (bean.getThreadAllocatedBytes(thread) - before) / MEASURED);
        }
        return best;
    }

    /** As in {@code PermissionRegistryTest}: a class a plugin's loader defines. */
    private static PermissibleBase replacement(ErisPlayer player, Map<String, Boolean> set)
            throws Exception {
        String name = ReplacedPermissible.class.getName();
        ClassLoader parent =
                Bukkit.getPluginManager().getPlugin("Hello").getClass().getClassLoader();
        ClassLoader loader =
                new ClassLoader(parent) {
                    @Override
                    protected Class<?> loadClass(String wanted, boolean resolve)
                            throws ClassNotFoundException {
                        if (!wanted.equals(name)) {
                            return super.loadClass(wanted, resolve);
                        }
                        try (InputStream in =
                                ReplacedPermissible.class.getResourceAsStream(
                                        "ReplacedPermissible.class")) {
                            byte[] bytes = in.readAllBytes();
                            return defineClass(wanted, bytes, 0, bytes.length);
                        } catch (IOException e) {
                            throw new ClassNotFoundException(wanted, e);
                        }
                    }
                };
        return (PermissibleBase)
                loader.loadClass(name).getConstructors()[0].newInstance(player, set, null);
    }
}

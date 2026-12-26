// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** ADR-042: with no plugin, the periodic reconciliation subscribes no hook. */
class NoPluginHooksTest {

    @Test
    void noHookIsSubscribedWithoutPlugins(@TempDir Path tmp) throws Exception {
        Path plugins = Files.createDirectories(tmp.resolve("plugins"));
        FakeBridge bridge = new FakeBridge();
        try (PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();
            bridge.tick(40);
            assertThat(
                            List.of(
                                    bridge.changedWorld,
                                    bridge.respawn,
                                    bridge.worldLoad,
                                    bridge.entitySpawn,
                                    bridge.entityDeath,
                                    bridge.entityTeleport,
                                    bridge.preLogin,
                                    bridge.login,
                                    bridge.kick,
                                    bridge.move,
                                    bridge.blocks.dropItemsHook,
                                    bridge.changeBlock,
                                    bridge.useBlock,
                                    bridge.formBlock,
                                    bridge.hangingPlace,
                                    bridge.objectDamage,
                                    bridge.gameModeChange,
                                    bridge.foodChange,
                                    bridge.regainHealth))
                    .noneMatch(FakeBridge.FakeHook::hasSubscribers);
        }
    }
}

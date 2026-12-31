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
                                    bridge.regainHealth,
                                    bridge.worldSave,
                                    bridge.timeSkip,
                                    bridge.spawnChange,
                                    bridge.gameRule,
                                    bridge.loot,
                                    bridge.gameEvent,
                                    bridge.vehicleTick,
                                    bridge.vehicleHitEntity,
                                    bridge.vehicleHitBlock,
                                    bridge.suggestions,
                                    bridge.unknownCommand,
                                    bridge.inventoryHooks.menus.prepare,
                                    bridge.inventoryHooks.menus.enchantOffers,
                                    bridge.inventoryHooks.menus.enchant,
                                    bridge.inventoryHooks.menus.tradeSelect,
                                    bridge.inventoryHooks.furnaces.burn,
                                    bridge.inventoryHooks.furnaces.startSmelt,
                                    bridge.inventoryHooks.furnaces.smelt,
                                    bridge.inventoryHooks.furnaces.extract,
                                    bridge.inventoryHooks.furnaces.brewFuel,
                                    bridge.inventoryHooks.furnaces.brew,
                                    bridge.chunksHooks.load,
                                    bridge.chunksHooks.unload,
                                    bridge.chunksHooks.entitiesLoad,
                                    bridge.chunksHooks.entitiesUnload,
                                    bridge.chunksHooks.playerChunk,
                                    bridge.bordersHooks.center,
                                    bridge.bordersHooks.size,
                                    bridge.bordersHooks.finish,
                                    bridge.raidsHooks.trigger,
                                    bridge.raidsHooks.wave,
                                    bridge.raidsHooks.finish,
                                    bridge.raidsHooks.stop,
                                    bridge.serverPing,
                                    bridge.serverHooks.tickStart,
                                    bridge.serverHooks.tickEnd,
                                    bridge.serverHooks.reloaded,
                                    bridge.serverHooks.whitelistToggle,
                                    bridge.serverHooks.whitelistEntry,
                                    bridge.serverHooks.whitelistCheck,
                                    bridge.profilesHooks.lookup,
                                    bridge.profilesHooks.fill))
                    .noneMatch(FakeBridge.FakeHook::hasSubscribers);
            assertThat(bridge.blocks.adr071.all(bridge.inventoryHooks.menus))
                    .hasSize(146)
                    .noneMatch(FakeBridge.FakeHook::hasSubscribers);
        }
    }
}

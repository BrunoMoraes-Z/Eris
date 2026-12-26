// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.mc1211.platform.bridge.PermissionService;
import dev.brms.eris.mc1211.platform.command.CommandNodes;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Entry point of the Eris platform mod. It registers the {@code /eris} command, the permission
 * service, the plugin lifecycle listeners and the respawn carry-over of entity plugin data: an Eris
 * server without plugins must behave and log like official NeoForge (the lifecycle listeners return
 * after one directory check when {@code plugins/} holds no jar).
 */
@Mod(ErisPlatform.MOD_ID)
public final class ErisPlatform {

    /** Mod id, also the namespace of the platform in {@code neoforge.mods.toml}. */
    public static final String MOD_ID = "eris";

    private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public ErisPlatform(IEventBus modBus) {
        modBus.addListener(this::onCommonSetup);
        // ADR-018 D2: detect a stalled CONFIGURATION phase; every hook returns at once unless
        // plugins with the NMS grant run.
        modBus.addListener(NegotiationGuard::onRegisterConfigurationTasks);
        NeoForge.EVENT_BUS.addListener(NegotiationGuard::onPlayerLoggedIn);
        NeoForge.EVENT_BUS.addListener(NegotiationGuard::onServerTick);
        NeoForge.EVENT_BUS.addListener(this::onRegisterCommands);
        // eris.toml [diagnostics] skin: nothing is registered while it is off.
        if (SkinDiagnostic.enabled(FMLPaths.GAMEDIR.get().resolve("eris.toml"), LOGGER)) {
            modBus.addListener(SkinDiagnostic::onRegisterConfigurationTasks);
        }
        // ADR-019: with plugins or without, a respawned player keeps its plugin data.
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, EntityPluginData::onPlayerClone);
        // LOWEST: after every mod registered its commands; converts nothing, only resyncs
        // (A.8.7.4).
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, CommandNodes::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(CommandNodes::onServerStarted);
        // The permission service first: the plugin bridge shares it.
        NeoForge.EVENT_BUS.addListener(PermissionService::onAboutToStart);
        NeoForge.EVENT_BUS.addListener(PermissionService::onStopped);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStartedEvent e) ->
                MixinAudit.checkWraps(LOGGER));
        NeoForge.EVENT_BUS.addListener(PluginService::onAboutToStart);
        NeoForge.EVENT_BUS.addListener(PluginService::onStarting);
        NeoForge.EVENT_BUS.addListener(PluginService::onStarted);
        NeoForge.EVENT_BUS.addListener(PluginService::onStopping);
        // LOWEST: after every other listener of the stop (worlds are saved and closed by then).
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, PluginService::onStopped);
    }

    private void onCommonSetup(FMLCommonSetupEvent event) {
        PlatformVersions versions = PlatformVersions.detect();
        LOGGER.info(
                "Eris {} platform loaded (Minecraft {}, NeoForge {})",
                versions.eris(),
                versions.minecraft(),
                versions.neoForge());
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        ErisCommand.register(event.getDispatcher());
    }
}

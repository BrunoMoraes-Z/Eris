// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.mc1211.platform.bridge.PermissionService;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Entry point of the Eris platform mod. It registers the {@code /eris} command, the permission
 * service and the two plugin lifecycle listeners and nothing else: an Eris server without plugins
 * must behave and log like official NeoForge (the lifecycle listeners return after one directory
 * check when {@code plugins/} holds no jar).
 */
@Mod(ErisPlatform.MOD_ID)
public final class ErisPlatform {

    /** Mod id, also the namespace of the platform in {@code neoforge.mods.toml}. */
    public static final String MOD_ID = "eris";

    private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public ErisPlatform(IEventBus modBus) {
        modBus.addListener(this::onCommonSetup);
        NeoForge.EVENT_BUS.addListener(this::onRegisterCommands);
        // The permission service first: the plugin bridge shares it.
        NeoForge.EVENT_BUS.addListener(PermissionService::onAboutToStart);
        NeoForge.EVENT_BUS.addListener(PermissionService::onStopped);
        NeoForge.EVENT_BUS.addListener(PluginService::onAboutToStart);
        NeoForge.EVENT_BUS.addListener(PluginService::onStopping);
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

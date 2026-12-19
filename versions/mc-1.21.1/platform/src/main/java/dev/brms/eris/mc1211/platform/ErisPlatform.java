// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Entry point of the Eris platform mod. It registers two listeners and nothing else: an Eris server
 * without plugins must behave and log like official NeoForge.
 */
@Mod(ErisPlatform.MOD_ID)
public final class ErisPlatform {

    /** Mod id, also the namespace of the platform in {@code neoforge.mods.toml}. */
    public static final String MOD_ID = "eris";

    private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public ErisPlatform(IEventBus modBus) {
        modBus.addListener(this::onCommonSetup);
        NeoForge.EVENT_BUS.addListener(this::onRegisterCommands);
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

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Target: the private field {@code ServerConfigurationPacketListenerImpl#currentTask}. Reason
 * (ADR-018 E.5): the negotiation guard names the task a slow connection is at, and does not count
 * the time a player spends at the resource-pack prompt. An accessor only adds one method; it
 * injects nothing into any call site, so it changes no behaviour.
 */
@Mixin(value = ServerConfigurationPacketListenerImpl.class, priority = 1000)
public interface ConfigCurrentTaskAccess {

    @Accessor("currentTask")
    ConfigurationTask eris$currentTask();
}

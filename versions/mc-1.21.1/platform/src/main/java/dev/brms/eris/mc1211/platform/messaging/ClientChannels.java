// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.messaging;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

/**
 * What one client announced (ADR-037 amendment B): the channels it registered and, until the main
 * thread told the plugins, what changed. It is the only source of the register events. Everything
 * but {@link #held} is guarded by the object's own lock; {@code held} is concurrent so that the
 * send gate reads it without one.
 *
 * <p>NeoForge's {@code maxAdhocChannelLimit} bounds {@code held}: the changes come from the call
 * that fills NeoForge's own set, after its limit check. {@code dirty} holds the ids whose state
 * differs from what plugins were told, so it stays within twice that limit.
 */
final class ClientChannels {

    final Set<ResourceLocation> held = ConcurrentHashMap.newKeySet();

    final Set<ResourceLocation> dirty = new HashSet<>();

    /** Oversized inbound channels already warned about; bounded by the listened channels. */
    final Set<ResourceLocation> oversized = ConcurrentHashMap.newKeySet();

    /** The brand announced and not yet delivered to plugins. */
    String brand;

    /** Set at join; null before it, when there is no player to report to. */
    MinecraftServer server;

    /** A reconcile task is queued and has not run. */
    boolean scheduled;
}

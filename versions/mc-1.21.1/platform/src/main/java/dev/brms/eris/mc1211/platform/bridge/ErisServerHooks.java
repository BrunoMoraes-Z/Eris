// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.Reloaded;
import dev.brms.eris.bridge.ServerHooks;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.TickEnd;
import dev.brms.eris.bridge.TickStart;
import dev.brms.eris.bridge.WhitelistCheck;
import dev.brms.eris.bridge.WhitelistEntry;
import dev.brms.eris.bridge.WhitelistToggle;
import java.util.function.Consumer;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The server hooks of ADR-070. The tick hooks listen on the NeoForge bus only while a plugin
 * subscribes, so an idle server has no listener at all. The others are fired by Mixins through
 * {@link ServerFlow}.
 */
final class ErisServerHooks implements ServerHooks {

    private final MinecraftServer server;
    private final SimpleHookPoint<TickStart> tickStart;
    private final SimpleHookPoint<TickEnd> tickEnd;
    private final SimpleHookPoint<Reloaded> reloaded;
    private final SimpleHookPoint<WhitelistToggle> toggle;
    private final SimpleHookPoint<WhitelistEntry> entry;
    private final SimpleHookPoint<WhitelistCheck> check;
    private final HookPoint<TickStart> tickStartPoint;
    private final HookPoint<TickEnd> tickEndPoint;
    private final HookPoint<Reloaded> reloadedPoint;
    private final HookPoint<WhitelistToggle> togglePoint;
    private final HookPoint<WhitelistEntry> entryPoint;
    private final HookPoint<WhitelistCheck> checkPoint;

    // HIGH: before the plugin scheduler, which listens at the default priority.
    private final Consumer<ServerTickEvent.Pre> startListener = this::onTickStart;
    // HIGHEST: the clock starts before any other listener of the tick.
    private final Consumer<ServerTickEvent.Pre> clockListener = e -> startNanos = System.nanoTime();
    // LOWEST: the tick is over once every other listener of its end ran.
    private final Consumer<ServerTickEvent.Post> endListener = this::onTickEnd;
    private boolean startListening;
    private boolean endListening;
    private long startNanos;
    private boolean closed;

    ErisServerHooks(MinecraftServer server, System.Logger logger) {
        this.server = server;
        this.tickStart = new SimpleHookPoint<>("server.tickStart", logger);
        this.tickEnd = new SimpleHookPoint<>("server.tickEnd", logger);
        this.reloaded = new SimpleHookPoint<>("server.reloaded", logger);
        this.toggle = new SimpleHookPoint<>("server.whitelistToggle", logger);
        this.entry = new SimpleHookPoint<>("server.whitelistEntry", logger);
        this.check = new SimpleHookPoint<>("server.whitelistCheck", logger);
        this.tickStartPoint = new ActivatingHookPoint<>(tickStart, this::syncTicks);
        this.tickEndPoint = new ActivatingHookPoint<>(tickEnd, this::syncTicks);
        this.reloadedPoint = new ActivatingHookPoint<>(reloaded, ServerFlow::sync);
        this.togglePoint = new ActivatingHookPoint<>(toggle, ServerFlow::sync);
        this.entryPoint = new ActivatingHookPoint<>(entry, ServerFlow::sync);
        this.checkPoint = new ActivatingHookPoint<>(check, ServerFlow::sync);
        ServerFlow.install(this);
    }

    @Override
    public HookPoint<TickStart> tickStart() {
        return tickStartPoint;
    }

    @Override
    public HookPoint<TickEnd> tickEnd() {
        return tickEndPoint;
    }

    @Override
    public HookPoint<Reloaded> reloaded() {
        return reloadedPoint;
    }

    @Override
    public HookPoint<WhitelistToggle> whitelistToggle() {
        return togglePoint;
    }

    @Override
    public HookPoint<WhitelistEntry> whitelistEntry() {
        return entryPoint;
    }

    @Override
    public HookPoint<WhitelistCheck> whitelistCheck() {
        return checkPoint;
    }

    /** Whether any tick listener is on the NeoForge bus; for the idle check of the tests. */
    synchronized boolean listeningToTicks() {
        return startListening || endListening;
    }

    MinecraftServer server() {
        return server;
    }

    SimpleHookPoint<Reloaded> reloadedHook() {
        return reloaded;
    }

    SimpleHookPoint<WhitelistToggle> toggleHook() {
        return toggle;
    }

    SimpleHookPoint<WhitelistEntry> entryHook() {
        return entry;
    }

    SimpleHookPoint<WhitelistCheck> checkHook() {
        return check;
    }

    void close() {
        synchronized (this) {
            closed = true;
        }
        syncTicks();
        ServerFlow.uninstall(this);
    }

    private synchronized void syncTicks() {
        boolean start = !closed && tickStart.hasSubscribers();
        if (start != startListening) {
            if (start) {
                NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, startListener);
            } else {
                NeoForge.EVENT_BUS.unregister(startListener);
            }
            startListening = start;
        }
        boolean end = !closed && tickEnd.hasSubscribers();
        if (end != endListening) {
            if (end) {
                startNanos = 0;
                NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, clockListener);
                NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, endListener);
            } else {
                NeoForge.EVENT_BUS.unregister(clockListener);
                NeoForge.EVENT_BUS.unregister(endListener);
            }
            endListening = end;
        }
    }

    // KickDelivery matches this method by name (ADR-009 amendment I).
    private void onTickStart(ServerTickEvent.Pre event) {
        if (event.getServer() == server) {
            // The game counts the tick before this event, so this is the number the end reports.
            tickStart.fire(new TickStart(server.getTickCount()));
        }
    }

    // KickDelivery matches this method by name (ADR-009 amendment I).
    private void onTickEnd(ServerTickEvent.Post event) {
        long start = startNanos;
        if (event.getServer() != server || start == 0) {
            return; // subscribed in the middle of a tick: the next one is measured whole
        }
        long elapsed = System.nanoTime() - start;
        tickEnd.fire(
                new TickEnd(
                        server.getTickCount(),
                        elapsed / 1_000_000.0,
                        server.tickRateManager().nanosecondsPerTick() - elapsed));
    }
}

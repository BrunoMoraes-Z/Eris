// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.TickSource;
import java.util.Arrays;
import java.util.function.Consumer;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The server tick for the plugin runtime. The NeoForge listener ({@code ServerTickEvent.Pre}, the
 * start of the tick, where Paper runs its scheduler heartbeat) is registered on the first
 * subscription and removed on the last close, so a server whose plugins never schedule anything has
 * no tick listener at all.
 */
final class ServerTicks implements TickSource {

    private static final Logger LOGGER = LoggerFactory.getLogger("eris");
    private static final Runnable[] NONE = new Runnable[0];

    private final MinecraftServer server;
    private final Consumer<ServerTickEvent.Pre> listener = this::onTick;
    private final Object lock = new Object();
    private volatile Runnable[] tasks = NONE;
    private boolean listening;

    ServerTicks(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public Subscription subscribe(Runnable onTick) {
        synchronized (lock) {
            Runnable[] next = Arrays.copyOf(tasks, tasks.length + 1);
            next[next.length - 1] = onTick;
            tasks = next;
            if (!listening) {
                NeoForge.EVENT_BUS.addListener(listener);
                listening = true;
            }
        }
        return () -> {
            synchronized (lock) {
                Runnable[] current = tasks;
                for (int i = 0; i < current.length; i++) {
                    if (current[i] == onTick) {
                        Runnable[] next = new Runnable[current.length - 1];
                        System.arraycopy(current, 0, next, 0, i);
                        System.arraycopy(current, i + 1, next, i, next.length - i);
                        tasks = next;
                        break;
                    }
                }
            }
        };
    }

    @Override
    public long currentTick() {
        return server.getTickCount();
    }

    @Override
    public boolean isMainThread() {
        return server.isSameThread();
    }

    /** Removes the NeoForge listener. */
    void close() {
        synchronized (lock) {
            tasks = NONE;
            if (listening) {
                NeoForge.EVENT_BUS.unregister(listener);
                listening = false;
            }
        }
    }

    private void onTick(ServerTickEvent.Pre event) {
        for (Runnable task : tasks) {
            try {
                task.run();
            } catch (Throwable t) {
                LOGGER.error("A plugin tick task failed; isolated", t);
            }
        }
    }
}

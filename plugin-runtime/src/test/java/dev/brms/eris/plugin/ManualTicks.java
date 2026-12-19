// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.TickSource;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** A tick source driven by the test. The thread that creates it is the "main thread". */
final class ManualTicks implements TickSource {

    private final List<Runnable> subscribers = new CopyOnWriteArrayList<>();
    private final Thread mainThread = Thread.currentThread();
    private long ticks;

    @Override
    public Subscription subscribe(Runnable onTick) {
        subscribers.add(onTick);
        return () -> subscribers.remove(onTick);
    }

    @Override
    public long currentTick() {
        return ticks;
    }

    @Override
    public boolean isMainThread() {
        return Thread.currentThread() == mainThread;
    }

    void tick(int count) {
        for (int i = 0; i < count; i++) {
            ticks++;
            subscribers.forEach(Runnable::run);
        }
    }
}

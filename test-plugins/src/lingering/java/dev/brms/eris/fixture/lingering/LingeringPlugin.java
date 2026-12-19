// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.lingering;

import java.util.concurrent.CountDownLatch;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture: starts a non-daemon thread in {@code onEnable} and never stops it, the way a metrics
 * timer does. Paper still exits after {@code /stop} (it calls {@code System.exit}); so must Eris.
 */
public final class LingeringPlugin extends JavaPlugin {

    @Override
    public void onEnable() {
        Thread thread =
                new Thread(
                        () -> {
                            try {
                                new CountDownLatch(1).await();
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            }
                        },
                        "lingering-fixture-timer");
        thread.setDaemon(false);
        thread.start();
    }
}

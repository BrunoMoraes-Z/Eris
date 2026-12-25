// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BossBarBridge;
import dev.brms.eris.bridge.PlayerBridge;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.bossbar.BossBarImplementation;
import net.kyori.adventure.bossbar.BossBarViewer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;

/**
 * What an Adventure {@link BossBar} is on this server (ADR-053). Adventure keeps one per bar, for
 * as long as the bar lives. The bridge bar and the listener exist only while somebody sees the bar.
 *
 * <p>{@link #show} and {@link #hide} run on the server thread. A plugin may change its bar on any
 * thread, so a listener callback takes no value from its arguments: it queues a copy of what the
 * bar holds when the task runs, and two changes from two threads end with the last one.
 */
public final class ErisBossBarImplementation implements BossBarImplementation, BossBar.Listener {

    private final BossBar bar;
    private final Set<UUID> viewers = ConcurrentHashMap.newKeySet();
    private volatile ErisServer server;
    private volatile BossBarBridge handle;

    private ErisBossBarImplementation(BossBar bar) {
        this.bar = bar;
    }

    void show(ErisServer server, PlayerBridge player) {
        if (handle == null) {
            this.server = server;
            // Listening before the copy: a change made while we copy queues another copy.
            bar.addListener(this);
            try {
                BossBarBridge created =
                        server.bridge()
                                .bossBars()
                                .create(
                                        json(bar.name()),
                                        color(bar.color()),
                                        overlay(bar.overlay()),
                                        flags(bar.flags()));
                created.setProgress(bar.progress());
                handle = created;
            } catch (RuntimeException failure) {
                release();
                throw failure;
            }
        }
        viewers.add(player.uuid());
        handle.addViewer(player);
    }

    void hide(PlayerBridge player) {
        BossBarBridge current = handle;
        if (current == null || !viewers.remove(player.uuid())) {
            return;
        }
        try {
            current.removeViewer(player);
        } finally {
            if (viewers.isEmpty()) {
                release();
            }
        }
    }

    private void release() {
        bar.removeListener(this);
        handle = null;
        server = null;
    }

    @Override
    public Iterable<? extends BossBarViewer> viewers() {
        ErisServer current = server;
        if (current == null) {
            return java.util.List.of();
        }
        return viewers.stream()
                .map(current.objects()::onlinePlayer)
                .filter(Objects::nonNull)
                .toList();
    }

    @Override
    public void bossBarNameChanged(BossBar changed, Component oldName, Component newName) {
        copy(target -> target.setTitleJson(json(bar.name())));
    }

    @Override
    public void bossBarProgressChanged(BossBar changed, float oldProgress, float newProgress) {
        copy(target -> target.setProgress(bar.progress()));
    }

    @Override
    public void bossBarColorChanged(BossBar changed, BossBar.Color was, BossBar.Color now) {
        copy(target -> target.setColor(color(bar.color())));
    }

    @Override
    public void bossBarOverlayChanged(BossBar changed, BossBar.Overlay was, BossBar.Overlay now) {
        copy(target -> target.setOverlay(overlay(bar.overlay())));
    }

    @Override
    public void bossBarFlagsChanged(
            BossBar changed, Set<BossBar.Flag> added, Set<BossBar.Flag> removed) {
        copy(target -> {
            Set<BossBar.Flag> now = bar.flags();
            for (BossBar.Flag flag : BossBar.Flag.values()) {
                target.setFlag(flag(flag), now.contains(flag));
            }
        });
    }

    private void copy(Consumer<BossBarBridge> part) {
        ErisServer current = server;
        if (current == null) {
            return;
        }
        // Plugins change bars from async tasks as a matter of course: no warning.
        current.mainQueue()
                .execute(() -> {
                    BossBarBridge target = handle;
                    if (target != null) {
                        part.accept(target);
                    }
                });
    }

    private static String json(Component name) {
        return GsonComponentSerializer.gson().serialize(name);
    }

    static BossBarBridge.Color color(BossBar.Color color) {
        return BossBarBridge.Color.valueOf(color.name());
    }

    static BossBarBridge.Overlay overlay(BossBar.Overlay overlay) {
        return BossBarBridge.Overlay.valueOf(overlay.name());
    }

    static BossBarBridge.Flag flag(BossBar.Flag flag) {
        return BossBarBridge.Flag.valueOf(flag.name());
    }

    private static Set<BossBarBridge.Flag> flags(Set<BossBar.Flag> flags) {
        return flags.stream()
                .map(ErisBossBarImplementation::flag)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    /** Adventure's extension point for platforms, found through {@code META-INF/services}. */
    public static final class Provider implements BossBarImplementation.Provider {

        @Override
        public BossBarImplementation create(BossBar bar) {
            return new ErisBossBarImplementation(bar);
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BossBarBridge;
import dev.brms.eris.bridge.BossBars;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.ResourceLocationException;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.bossevents.CustomBossEvent;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.world.BossEvent;

/**
 * Boss bars over the game's own {@link ServerBossEvent}; keyed ones live in the game's {@code
 * CustomBossEvents}, the list {@code /bossbar} uses and the world saves (ADR-053). Installs
 * nothing: no listener, no Mixin.
 */
final class McBossBars implements BossBars {

    private final ErisGameBridge bridge;

    McBossBars(ErisGameBridge bridge) {
        this.bridge = bridge;
    }

    @Override
    public BossBarBridge create(
            String titleJson,
            BossBarBridge.Color color,
            BossBarBridge.Overlay overlay,
            Set<BossBarBridge.Flag> flags) {
        ServerBossEvent event =
                new ServerBossEvent(
                        Texts.json(titleJson, bridge.server().registryAccess()),
                        McBossBar.color(color),
                        McBossBar.overlay(overlay));
        McBossBar bar = new McBossBar(bridge, event);
        applyFlags(event, flags);
        return bar;
    }

    @Override
    public BossBarBridge createKeyed(
            String key,
            String titleJson,
            BossBarBridge.Color color,
            BossBarBridge.Overlay overlay,
            Set<BossBarBridge.Flag> flags) {
        bridge.requireMainThread("boss bar create");
        CustomBossEvent event =
                bridge.server()
                        .getCustomBossEvents()
                        .create(
                                parse(key),
                                Texts.json(titleJson, bridge.server().registryAccess()));
        event.setColor(McBossBar.color(color));
        event.setOverlay(McBossBar.overlay(overlay));
        applyFlags(event, flags);
        return new McBossBar(bridge, event);
    }

    @Override
    public Optional<BossBarBridge> keyed(String key) {
        ResourceLocation id = parse(key);
        CustomBossEvent event =
                read(() -> bridge.server().getCustomBossEvents().get(id), (CustomBossEvent) null);
        return event == null ? Optional.empty() : Optional.of(new McBossBar(bridge, event));
    }

    @Override
    public List<BossBarBridge> keyed() {
        List<CustomBossEvent> events =
                read(() -> copy(bridge.server().getCustomBossEvents().getEvents()), List.of());
        List<BossBarBridge> bars = new ArrayList<>(events.size());
        for (CustomBossEvent event : events) {
            bars.add(new McBossBar(bridge, event));
        }
        return List.copyOf(bars);
    }

    @Override
    public boolean removeKeyed(String key) {
        bridge.requireMainThread("boss bar remove");
        CustomBossEvent event = bridge.server().getCustomBossEvents().get(parse(key));
        if (event == null) {
            return false;
        }
        bridge.server().getCustomBossEvents().remove(event);
        return true;
    }

    /**
     * A read of a plain hash map or set from any thread: retried when a concurrent change breaks
     * it, then answered with {@code fallback}, never thrown (ADR-009).
     */
    static <T> T read(Supplier<? extends T> source, T fallback) {
        for (int attempt = 0; attempt < 5; attempt++) {
            try {
                return source.get();
            } catch (RuntimeException retry) {
                Thread.onSpinWait();
            }
        }
        return fallback;
    }

    /**
     * A copy made with the iterator, which notices a concurrent change. {@code new
     * ArrayList<>(collection)} fills an array sized beforehand and does not.
     */
    static <T> List<T> copy(Collection<? extends T> source) {
        List<T> copy = new ArrayList<>();
        for (T element : source) {
            copy.add(element);
        }
        return copy;
    }

    private static ResourceLocation parse(String key) {
        try {
            return ResourceLocation.parse(key);
        } catch (ResourceLocationException invalid) {
            throw new IllegalArgumentException(invalid.getMessage(), invalid);
        }
    }

    private static void applyFlags(BossEvent event, Set<BossBarBridge.Flag> flags) {
        for (BossBarBridge.Flag flag : flags) {
            McBossBar.apply(event, flag, true);
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BossBarBridge;
import dev.brms.eris.bridge.BossBars;
import dev.brms.eris.bridge.PlayerBridge;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Boss bars in memory (ADR-053). Writes demand the main thread, as the platform's do. */
final class FakeBossBars implements BossBars {

    private final FakeBridge game;
    private final Map<String, BossBarBridge> keyed = new LinkedHashMap<>();

    /** Every bar made, in order. */
    final List<FakeBossBar> made = new ArrayList<>();

    FakeBossBars(FakeBridge game) {
        this.game = game;
    }

    @Override
    public BossBarBridge create(
            String titleJson,
            BossBarBridge.Color color,
            BossBarBridge.Overlay overlay,
            Set<BossBarBridge.Flag> flags) {
        return make(Optional.empty(), titleJson, color, overlay, flags, 1);
    }

    @Override
    public BossBarBridge createKeyed(
            String key,
            String titleJson,
            BossBarBridge.Color color,
            BossBarBridge.Overlay overlay,
            Set<BossBarBridge.Flag> flags) {
        game.requireMain("boss bar create");
        BossBarBridge bar = make(Optional.of(key), titleJson, color, overlay, flags, 0);
        keyed.put(key, bar);
        return bar;
    }

    private synchronized FakeBossBar make(
            Optional<String> key,
            String titleJson,
            BossBarBridge.Color color,
            BossBarBridge.Overlay overlay,
            Set<BossBarBridge.Flag> flags,
            float progress) {
        FakeBossBar bar = new FakeBossBar(game, key, titleJson, color, overlay, flags, progress);
        made.add(bar);
        return bar;
    }

    @Override
    public Optional<BossBarBridge> keyed(String key) {
        return Optional.ofNullable(keyed.get(key));
    }

    @Override
    public List<BossBarBridge> keyed() {
        return List.copyOf(keyed.values());
    }

    @Override
    public boolean removeKeyed(String key) {
        game.requireMain("boss bar remove");
        return keyed.remove(key) != null;
    }

    static final class FakeBossBar implements BossBarBridge {

        private final FakeBridge game;
        private final UUID id = UUID.randomUUID();
        private final Optional<String> key;
        private final Map<UUID, PlayerBridge> viewers = new LinkedHashMap<>();
        private final Set<Flag> flags = EnumSet.noneOf(Flag.class);
        private String titleJson;
        private Color color;
        private Overlay overlay;
        private float progress;
        private boolean visible = true;

        private FakeBossBar(
                FakeBridge game,
                Optional<String> key,
                String titleJson,
                Color color,
                Overlay overlay,
                Set<Flag> flags,
                float progress) {
            this.game = game;
            this.key = key;
            this.titleJson = titleJson;
            this.color = color;
            this.overlay = overlay;
            this.flags.addAll(flags);
            this.progress = progress;
        }

        @Override
        public UUID id() {
            return id;
        }

        @Override
        public Optional<String> key() {
            return key;
        }

        @Override
        public String titleJson() {
            return titleJson;
        }

        @Override
        public void setTitleJson(String componentJson) {
            game.requireMain("boss bar title");
            titleJson = componentJson;
        }

        @Override
        public Color color() {
            return color;
        }

        @Override
        public void setColor(Color color) {
            game.requireMain("boss bar color");
            this.color = color;
        }

        @Override
        public Overlay overlay() {
            return overlay;
        }

        @Override
        public void setOverlay(Overlay overlay) {
            game.requireMain("boss bar overlay");
            this.overlay = overlay;
        }

        @Override
        public float progress() {
            return progress;
        }

        @Override
        public void setProgress(float progress) {
            game.requireMain("boss bar progress");
            this.progress = progress;
        }

        @Override
        public boolean hasFlag(Flag flag) {
            return flags.contains(flag);
        }

        @Override
        public void setFlag(Flag flag, boolean set) {
            game.requireMain("boss bar flag");
            if (set) {
                flags.add(flag);
            } else {
                flags.remove(flag);
            }
        }

        @Override
        public boolean visible() {
            return visible;
        }

        @Override
        public void setVisible(boolean visible) {
            game.requireMain("boss bar visibility");
            this.visible = visible;
        }

        @Override
        public List<PlayerBridge> viewers() {
            return List.copyOf(viewers.values());
        }

        @Override
        public void addViewer(PlayerBridge player) {
            game.requireMain("boss bar viewer");
            viewers.putIfAbsent(player.uuid(), player);
        }

        @Override
        public void removeViewer(PlayerBridge player) {
            game.requireMain("boss bar viewer");
            viewers.remove(player.uuid());
        }
    }
}

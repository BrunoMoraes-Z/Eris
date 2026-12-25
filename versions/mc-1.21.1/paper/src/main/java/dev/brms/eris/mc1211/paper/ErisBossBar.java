// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BossBarBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedBossBar;
import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarFlag;
import org.bukkit.boss.BarStyle;
import org.bukkit.entity.Player;

/**
 * A Bukkit boss bar over the bridge bar (ADR-053), with the checks of Paper's {@code CraftBossBar}.
 * Holds nothing but the bridge bar, so two objects of one bar are equal. A write off the server
 * thread runs in the next tick.
 */
class ErisBossBar extends UnsupportedBossBar {

    private final ErisServer server;
    private final BossBarBridge bar;

    ErisBossBar(ErisServer server, BossBarBridge bar) {
        this.server = server;
        this.bar = bar;
    }

    final BossBarBridge handle() {
        return bar;
    }

    @Override
    public String getTitle() {
        return ErisText.legacy(GsonComponentSerializer.gson().deserialize(bar.titleJson()));
    }

    @Override
    public void setTitle(String title) {
        String json = titleJson(title);
        write("BossBar#setTitle", handle -> handle.setTitleJson(json));
    }

    @Override
    public BarColor getColor() {
        return BarColor.valueOf(bar.color().name());
    }

    @Override
    public void setColor(BarColor color) {
        BossBarBridge.Color value = color(color);
        write("BossBar#setColor", handle -> handle.setColor(value));
    }

    @Override
    public BarStyle getStyle() {
        return switch (bar.overlay()) {
            case PROGRESS -> BarStyle.SOLID;
            case NOTCHED_6 -> BarStyle.SEGMENTED_6;
            case NOTCHED_10 -> BarStyle.SEGMENTED_10;
            case NOTCHED_12 -> BarStyle.SEGMENTED_12;
            case NOTCHED_20 -> BarStyle.SEGMENTED_20;
        };
    }

    @Override
    public void setStyle(BarStyle style) {
        BossBarBridge.Overlay value = overlay(style);
        write("BossBar#setStyle", handle -> handle.setOverlay(value));
    }

    @Override
    public void addFlag(BarFlag flag) {
        BossBarBridge.Flag value = flag(flag);
        write("BossBar#addFlag", handle -> handle.setFlag(value, true));
    }

    @Override
    public void removeFlag(BarFlag flag) {
        BossBarBridge.Flag value = flag(flag);
        write("BossBar#removeFlag", handle -> handle.setFlag(value, false));
    }

    @Override
    public boolean hasFlag(BarFlag flag) {
        return bar.hasFlag(flag(flag));
    }

    @Override
    public double getProgress() {
        return bar.progress();
    }

    @Override
    public void setProgress(double progress) {
        if (!(progress >= 0.0 && progress <= 1.0)) {
            throw new IllegalArgumentException(
                    "Progress must be between 0.0 and 1.0 (" + progress + ")");
        }
        write("BossBar#setProgress", handle -> handle.setProgress((float) progress));
    }

    @Override
    public boolean isVisible() {
        return bar.visible();
    }

    @Override
    public void setVisible(boolean visible) {
        write("BossBar#setVisible", handle -> handle.setVisible(visible));
    }

    @Override
    @SuppressWarnings("deprecation")
    public void show() {
        setVisible(true);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void hide() {
        setVisible(false);
    }

    @Override
    public void addPlayer(Player player) {
        PlayerBridge target = target(player);
        if (target != null) {
            write("BossBar#addPlayer", handle -> handle.addViewer(target));
        }
    }

    @Override
    public void removePlayer(Player player) {
        PlayerBridge target = target(player);
        if (target != null) {
            write("BossBar#removePlayer", handle -> handle.removeViewer(target));
        }
    }

    @Override
    public void removeAll() {
        // The viewers are read when the task runs, so a queued add before it is removed too.
        write("BossBar#removeAll", handle -> handle.viewers().forEach(handle::removeViewer));
    }

    @Override
    public List<Player> getPlayers() {
        return bar.viewers().stream().map(server.objects()::player).toList();
    }

    @Override
    public final boolean equals(Object other) {
        return other instanceof ErisBossBar that && that.bar.equals(bar);
    }

    @Override
    public final int hashCode() {
        return bar.hashCode();
    }

    /** The bridge player of a {@code Player} of either kind, null when it has left. */
    private PlayerBridge target(Player player) {
        if (player == null) {
            throw new IllegalArgumentException("player == null");
        }
        return server.objects().bridgeOf(player);
    }

    private void write(String method, Consumer<BossBarBridge> change) {
        AsyncGuard.run(server, method, () -> change.accept(bar));
    }

    /** A legacy title as the JSON component the bridge takes; null is empty text. */
    static String titleJson(String title) {
        return GsonComponentSerializer.gson()
                .serialize(ErisText.fromLegacy(title == null ? "" : title));
    }

    static BossBarBridge.Color color(BarColor color) {
        return BossBarBridge.Color.valueOf(color.name());
    }

    static BossBarBridge.Overlay overlay(BarStyle style) {
        return switch (style) {
            case SOLID -> BossBarBridge.Overlay.PROGRESS;
            case SEGMENTED_6 -> BossBarBridge.Overlay.NOTCHED_6;
            case SEGMENTED_10 -> BossBarBridge.Overlay.NOTCHED_10;
            case SEGMENTED_12 -> BossBarBridge.Overlay.NOTCHED_12;
            case SEGMENTED_20 -> BossBarBridge.Overlay.NOTCHED_20;
        };
    }

    static BossBarBridge.Flag flag(BarFlag flag) {
        return switch (flag) {
            case DARKEN_SKY -> BossBarBridge.Flag.DARKEN_SCREEN;
            case PLAY_BOSS_MUSIC -> BossBarBridge.Flag.PLAY_BOSS_MUSIC;
            case CREATE_FOG -> BossBarBridge.Flag.CREATE_WORLD_FOG;
        };
    }
}

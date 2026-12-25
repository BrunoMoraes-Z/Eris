// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.BossBarBridge;
import dev.brms.eris.plugin.loader.LayerFiles;
import dev.brms.eris.plugin.loader.PluginLayerLoader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.bossbar.BossBarImplementation;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarFlag;
import org.bukkit.boss.BarStyle;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** Boss bars of both APIs against a fake bridge (ADR-053). */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings("deprecation")
class BossBarTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private static void offThread(Runnable task) {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread thread =
                new Thread(() -> {
                    try {
                        task.run();
                    } catch (Throwable t) {
                        failure.set(t);
                    }
                });
        thread.start();
        try {
            thread.join(10_000);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        if (failure.get() instanceof RuntimeException runtime) {
            throw runtime;
        }
        assertThat(failure.get()).isNull();
    }

    private Player player(String name) {
        return Bukkit.getPlayer(bridge.connect(name).uuid());
    }

    private void quit(Player player) {
        FakeBridge.FakePlayer fake =
                (FakeBridge.FakePlayer) bridge.player(player.getUniqueId()).orElseThrow();
        bridge.quit.fire(new dev.brms.eris.bridge.PlayerQuit(fake));
        bridge.online.remove(fake);
    }

    private FakeBossBars.FakeBossBar lastMade() {
        return bridge.bossBars.made.get(bridge.bossBars.made.size() - 1);
    }

    private static org.bukkit.boss.BossBar bar() {
        return Bukkit.createBossBar("\u00a7cRed", BarColor.RED, BarStyle.SOLID);
    }

    private static BossBar adventure() {
        return BossBar.bossBar(
                Component.text("hex", TextColor.color(0x123456)),
                0.5f,
                BossBar.Color.GREEN,
                BossBar.Overlay.NOTCHED_10,
                java.util.Set.of(BossBar.Flag.CREATE_WORLD_FOG));
    }

    @Test
    void everyBukkitEnumValueMapsAndComesBack() {
        org.bukkit.boss.BossBar bar = bar();
        for (BarColor color : BarColor.values()) {
            bar.setColor(color);
            assertThat(bar.getColor()).isEqualTo(color);
            assertThat(lastMade().color().name()).isEqualTo(color.name());
        }
        List<BossBarBridge.Overlay> overlays =
                java.util.Arrays.stream(BarStyle.values())
                        .map(style -> {
                            bar.setStyle(style);
                            assertThat(bar.getStyle()).isEqualTo(style);
                            return lastMade().overlay();
                        })
                        .toList();
        assertThat(overlays).containsExactly(BossBarBridge.Overlay.values());
        assertThat(ErisBossBar.flag(BarFlag.DARKEN_SKY))
                .isEqualTo(BossBarBridge.Flag.DARKEN_SCREEN);
        assertThat(ErisBossBar.flag(BarFlag.PLAY_BOSS_MUSIC))
                .isEqualTo(BossBarBridge.Flag.PLAY_BOSS_MUSIC);
        assertThat(ErisBossBar.flag(BarFlag.CREATE_FOG))
                .isEqualTo(BossBarBridge.Flag.CREATE_WORLD_FOG);
        for (BarFlag flag : BarFlag.values()) {
            bar.addFlag(flag);
            assertThat(bar.hasFlag(flag)).isTrue();
            bar.removeFlag(flag);
            assertThat(bar.hasFlag(flag)).isFalse();
        }
    }

    @Test
    void everyAdventureEnumValueMaps() {
        for (BossBar.Color color : BossBar.Color.values()) {
            assertThat(ErisBossBarImplementation.color(color).name()).isEqualTo(color.name());
        }
        for (BossBar.Overlay overlay : BossBar.Overlay.values()) {
            assertThat(ErisBossBarImplementation.overlay(overlay).name()).isEqualTo(overlay.name());
        }
        for (BossBar.Flag flag : BossBar.Flag.values()) {
            assertThat(ErisBossBarImplementation.flag(flag).name()).isEqualTo(flag.name());
        }
        assertThat(BossBarBridge.Color.values()).hasSameSizeAs(BossBar.Color.values());
        assertThat(BossBarBridge.Overlay.values()).hasSameSizeAs(BossBar.Overlay.values());
        assertThat(BossBarBridge.Flag.values()).hasSameSizeAs(BossBar.Flag.values());
    }

    @Test
    void theChecksAndMessagesArePapers() {
        org.bukkit.boss.BossBar bar = bar();
        NamespacedKey key = new NamespacedKey("eris", "checks");
        assertThatThrownBy(() -> bar.setProgress(1.5))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Progress must be between 0.0 and 1.0 (1.5)");
        assertThatThrownBy(() -> bar.setProgress(Double.NaN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> offThread(() -> bar.setProgress(-1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> bar.addPlayer(null)).hasMessage("player == null");
        assertThatThrownBy(() -> bar.removePlayer(null)).hasMessage("player == null");
        assertThatThrownBy(() -> Bukkit.createBossBar(null, "t", BarColor.RED, BarStyle.SOLID))
                .hasMessage("NamespacedKey key cannot be null");
        assertThatThrownBy(() -> Bukkit.createBossBar(key, "t", null, BarStyle.SOLID))
                .hasMessage("BarColor key cannot be null");
        assertThatThrownBy(() -> Bukkit.createBossBar(key, "t", BarColor.RED, null))
                .hasMessage("BarStyle key cannot be null");
        assertThatThrownBy(() -> Bukkit.getBossBar(null)).hasMessage("key");
        assertThatThrownBy(() -> Bukkit.removeBossBar(null)).hasMessage("key");
    }

    @Test
    void aBukkitBarStartsFullAndShowsItsTitleAsLegacyText() {
        org.bukkit.boss.BossBar bar = bar();
        assertThat(bar.getProgress()).isEqualTo(1.0);
        assertThat(bar.getTitle()).isEqualTo("\u00a7cRed");
        assertThat(lastMade().titleJson()).contains("\"color\":\"red\"");
        bar.setTitle(null);
        assertThat(bar.getTitle()).isEmpty();
        bar.setProgress(0.25);
        assertThat(bar.getProgress()).isEqualTo(0.25);
        bar.hide();
        assertThat(bar.isVisible()).isFalse();
        bar.show();
        assertThat(bar.isVisible()).isTrue();
    }

    @Test
    void viewersAreThePlayersThemselves() {
        Player one = player("Ada");
        Player two = player("Bea");
        org.bukkit.boss.BossBar bar = bar();
        bar.addPlayer(one);
        bar.addPlayer(two);
        assertThat(bar.getPlayers()).containsExactly(one, two);
        assertThat(bar.getPlayers().get(0)).isSameAs(one);
        assertThatThrownBy(() -> bar.getPlayers().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        bar.removePlayer(one);
        assertThat(bar.getPlayers()).containsExactly(two);
        offThread(() -> {
            bar.addPlayer(one);
            bar.removeAll();
        });
        bridge.tick(1);
        assertThat(bar.getPlayers()).isEmpty();
    }

    @Test
    void keyedBarsAreFoundByKeyAndStartEmpty() {
        NamespacedKey key = new NamespacedKey("eris", "found");
        org.bukkit.boss.KeyedBossBar bar =
                Bukkit.createBossBar(
                        key, "k", BarColor.BLUE, BarStyle.SEGMENTED_6, null, BarFlag.CREATE_FOG);
        assertThat(bar.getProgress()).isZero();
        assertThat(bar.getKey()).isEqualTo(key);
        assertThat(bar.hasFlag(BarFlag.CREATE_FOG)).isTrue();
        assertThat(Bukkit.getBossBar(key)).isEqualTo(bar).hasSameHashCodeAs(bar);
        List<org.bukkit.boss.KeyedBossBar> listed = new java.util.ArrayList<>();
        Bukkit.getBossBars().forEachRemaining(listed::add);
        assertThat(listed).contains(bar);
        assertThatThrownBy(
                        () -> {
                            var iterator = Bukkit.getBossBars();
                            iterator.next();
                            iterator.remove();
                        })
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(Bukkit.removeBossBar(key)).isTrue();
        assertThat(Bukkit.removeBossBar(key)).isFalse();
        assertThat(Bukkit.getBossBar(key)).isNull();
    }

    @Test
    void offTheServerThreadOnlyTheUnkeyedBarIsMadeAndWritesAreQueued() {
        AtomicReference<org.bukkit.boss.BossBar> made = new AtomicReference<>();
        offThread(() -> made.set(bar()));
        offThread(() -> made.get().setProgress(0.5));
        assertThat(made.get().getProgress()).isEqualTo(1.0);
        bridge.tick(1);
        assertThat(made.get().getProgress()).isEqualTo(0.5);

        NamespacedKey key = new NamespacedKey("eris", "async");
        assertThatThrownBy(() ->
                        offThread(
                                () -> Bukkit.createBossBar(key, "k", BarColor.RED, BarStyle.SOLID)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Asynchronous boss bar create!");
        assertThatThrownBy(() -> offThread(() -> Bukkit.removeBossBar(key)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Asynchronous boss bar remove!");
    }

    @Test
    void anAdventureBarIsMadeAtTheFirstViewerAndFollowsTheBar() {
        Player one = player("Cyn");
        Player two = player("Dee");
        BossBar bar = adventure();
        int before = bridge.bossBars.made.size();
        assertThat(bar.viewers()).isEmpty();

        one.showBossBar(bar);
        two.showBossBar(bar);
        one.showBossBar(bar);

        assertThat(bridge.bossBars.made).hasSize(before + 1);
        FakeBossBars.FakeBossBar made = lastMade();
        assertThat(made.titleJson()).contains("#123456");
        assertThat(made.progress()).isEqualTo(0.5f);
        assertThat(made.color()).isEqualTo(BossBarBridge.Color.GREEN);
        assertThat(made.overlay()).isEqualTo(BossBarBridge.Overlay.NOTCHED_10);
        assertThat(made.hasFlag(BossBarBridge.Flag.CREATE_WORLD_FOG)).isTrue();
        assertThat(made.viewers()).hasSize(2);
        assertThat(bar.viewers()).map(Object.class::cast).containsExactlyInAnyOrder(one, two);
        assertThat(one.activeBossBars()).map(Object.class::cast).containsExactly(bar);

        bar.name(Component.text("new"));
        bar.progress(0.75f);
        bar.color(BossBar.Color.PINK);
        bar.overlay(BossBar.Overlay.PROGRESS);
        bar.flags(java.util.Set.of(BossBar.Flag.DARKEN_SCREEN));
        assertThat(made.titleJson()).contains("new");
        assertThat(made.progress()).isEqualTo(0.75f);
        assertThat(made.color()).isEqualTo(BossBarBridge.Color.PINK);
        assertThat(made.overlay()).isEqualTo(BossBarBridge.Overlay.PROGRESS);
        assertThat(made.hasFlag(BossBarBridge.Flag.DARKEN_SCREEN)).isTrue();
        assertThat(made.hasFlag(BossBarBridge.Flag.CREATE_WORLD_FOG)).isFalse();

        one.hideBossBar(bar);
        assertThat(one.activeBossBars()).isEmpty();
        assertThat(made.viewers()).hasSize(1);
        two.hideBossBar(bar);
        assertThat(bar.viewers()).isEmpty();
        // Listener gone: the bridge bar no longer follows, and the next show makes a new one.
        bar.progress(0.1f);
        assertThat(made.progress()).isEqualTo(0.75f);
        two.showBossBar(bar);
        assertThat(bridge.bossBars.made).hasSize(before + 2);
        two.hideBossBar(bar);
    }

    @Test
    void theLastValueWinsWhenTwoThreadsChangeABar() {
        Player player = player("Eve");
        BossBar bar = adventure();
        player.showBossBar(bar);
        FakeBossBars.FakeBossBar made = lastMade();

        offThread(() -> bar.progress(0.2f));
        assertThat(made.progress()).isEqualTo(0.5f);
        bar.progress(0.9f);
        bridge.tick(1);

        assertThat(made.progress()).isEqualTo(0.9f);
        player.hideBossBar(bar);
    }

    @Test
    void aQueuedCopyIsSkippedForABarThatLostItsViewers() {
        Player player = player("Fay");
        BossBar bar = adventure();
        player.showBossBar(bar);
        FakeBossBars.FakeBossBar made = lastMade();
        offThread(() -> bar.progress(0.2f));
        player.hideBossBar(bar);
        bridge.tick(1);
        assertThat(made.progress()).isEqualTo(0.5f);
    }

    @Test
    void quittingHidesEveryBarAndDropsTheListener() {
        Player player = player("Gil");
        BossBar bar = adventure();
        player.showBossBar(bar);
        FakeBossBars.FakeBossBar made = lastMade();

        quit(player);

        assertThat(made.viewers()).isEmpty();
        assertThat(bar.viewers()).isEmpty();
        assertThat(player.activeBossBars()).isEmpty();
        bar.progress(0.1f);
        assertThat(made.progress()).isEqualTo(0.5f);
        player.showBossBar(bar);
        assertThat(player.activeBossBars()).isEmpty();
    }

    @Test
    void aShowQueuedBeforeTheQuitIsIgnoredAfterIt() {
        Player player = player("Hal");
        BossBar bar = adventure();
        int before = bridge.bossBars.made.size();
        offThread(() -> player.showBossBar(bar));
        quit(player);
        bridge.tick(1);
        assertThat(bridge.bossBars.made).hasSize(before);
        assertThat(bar.viewers()).isEmpty();
    }

    /** The layer as the build packs it: Adventure finds the provider with its own loader. */
    @Test
    void thePluginLayerServesTheAdventureProvider() throws Exception {
        Path dir = Path.of(System.getProperty("eris.layerDir"));
        List<Path> jars;
        try (InputStream index = Files.newInputStream(dir.resolve("layer.sha256"))) {
            jars =
                    LayerFiles.parseIndex(new String(index.readAllBytes())).stream()
                            .map(entry -> dir.resolve(entry.name()))
                            .toList();
        }
        try (PluginLayerLoader layer = new PluginLayerLoader(jars, getClass().getClassLoader())) {
            Class<?> bossBar = layer.loadClass(BossBar.class.getName());
            Class<?> component = layer.loadClass(Component.class.getName());
            Class<?> color = layer.loadClass(BossBar.Color.class.getName());
            Class<?> overlay = layer.loadClass(BossBar.Overlay.class.getName());
            Object bar =
                    bossBar.getMethod("bossBar", component, float.class, color, overlay)
                            .invoke(
                                    null,
                                    component.getMethod("empty").invoke(null),
                                    1f,
                                    color.getField("RED").get(null),
                                    overlay.getField("PROGRESS").get(null));
            Class<?> type = layer.loadClass(BossBarImplementation.class.getName());

            Object implementation =
                    type.getMethod("get", bossBar, Class.class).invoke(null, bar, type);

            assertThat(implementation.getClass().getName())
                    .isEqualTo(ErisBossBarImplementation.class.getName());
            assertThat(implementation.getClass().getClassLoader()).isSameAs(layer);
        }
    }
}

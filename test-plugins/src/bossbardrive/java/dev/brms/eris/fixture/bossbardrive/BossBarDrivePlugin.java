// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.bossbardrive;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.stream.StreamSupport;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarFlag;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.KeyedBossBar;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-053): shows a Bukkit, a keyed and an Adventure bar to {@code ErisBot}, changes and
 * hides them, then does the same around a death and a second join. Every write sets a new value.
 * The client reads the packets; the plugin reports what the API answers.
 */
public final class BossBarDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";

    private final Deque<Runnable> steps = new ArrayDeque<>();

    private org.bukkit.boss.BossBar plain;
    private KeyedBossBar keyed;
    private BossBar adventure;
    private int joins;

    /** Set while the steps wait for the client to press the respawn button. */
    private boolean awaitingRespawn;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("bars: " + text);
    }

    @EventHandler
    public void on(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!player.getName().equals(BOT)) {
            return;
        }
        if (++joins == 1) {
            first(player);
        } else {
            second(player);
        }
        run(20);
    }

    @EventHandler
    public void on(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        if (player.getName().equals(BOT)) {
            say("respawn event");
            awaitingRespawn = false;
            run(20);
        }
    }

    /** One step every five ticks, until the queue is empty or a step waits for the client. */
    private void run(int delay) {
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            Runnable step = steps.poll();
                            if (step != null) {
                                step.run();
                                if (!awaitingRespawn) {
                                    run(5);
                                }
                            }
                        },
                        delay);
    }

    private void first(Player player) {
        NamespacedKey key = new NamespacedKey(this, "keyed");
        steps.add(() -> {
            plain = Bukkit.createBossBar("\u00a7cB one", BarColor.RED, BarStyle.SOLID);
            keyed =
                    Bukkit.createBossBar(
                            key, "K one", BarColor.BLUE, BarStyle.SEGMENTED_6, BarFlag.CREATE_FOG);
            adventure =
                    BossBar.bossBar(
                            Component.text("A one"),
                            0.75f,
                            BossBar.Color.GREEN,
                            BossBar.Overlay.NOTCHED_10);
            say("initial plain=" + plain.getProgress() + " keyed=" + keyed.getProgress());
            say("craftplayer=" + player.getClass().getSimpleName().equals("CraftPlayer"));
            keyed.setProgress(0.5);
        });
        steps.add(() -> show(player));
        steps.add(() -> answers("shown", player, true));
        steps.add(() -> plain.setTitle("B two"));
        steps.add(() -> plain.setProgress(0.25));
        steps.add(() -> plain.setColor(BarColor.YELLOW));
        steps.add(() -> plain.setStyle(BarStyle.SEGMENTED_20));
        steps.add(() -> plain.addFlag(BarFlag.DARKEN_SKY));
        steps.add(() -> plain.addFlag(BarFlag.PLAY_BOSS_MUSIC));
        steps.add(() -> plain.removeFlag(BarFlag.DARKEN_SKY));
        steps.add(() -> keyed.setTitle("K two"));
        steps.add(() -> keyed.setProgress(0.125));
        steps.add(() -> keyed.setColor(BarColor.WHITE));
        steps.add(() -> keyed.setStyle(BarStyle.SEGMENTED_12));
        steps.add(() -> keyed.removeFlag(BarFlag.CREATE_FOG));
        steps.add(() -> adventure.name(Component.text("A two")));
        steps.add(() -> adventure.progress(0.375f));
        steps.add(() -> adventure.color(BossBar.Color.PURPLE));
        steps.add(() -> adventure.overlay(BossBar.Overlay.NOTCHED_6));
        steps.add(() -> adventure.addFlag(BossBar.Flag.DARKEN_SCREEN));
        steps.add(() -> adventure.removeFlag(BossBar.Flag.DARKEN_SCREEN));
        steps.add(() ->
                say(
                        "read plain="
                                + plain.getTitle()
                                + " "
                                + plain.getColor()
                                + " "
                                + plain.getStyle()
                                + " "
                                + plain.getProgress()
                                + " music="
                                + plain.hasFlag(BarFlag.PLAY_BOSS_MUSIC)
                                + " found="
                                + (Bukkit.getBossBar(key) != null)));
        steps.add(() -> plain.setVisible(false));
        steps.add(() -> plain.setProgress(0.625));
        steps.add(() -> plain.setVisible(true));
        steps.add(() -> keyed.setVisible(false));
        steps.add(() -> keyed.setVisible(true));
        steps.add(() -> hide(player));
        steps.add(() -> answers("hidden", player, true));
        steps.add(() -> show(player));
        steps.add(() -> {
            steps.add(() -> plain.setProgress(0.75));
            steps.add(() -> keyed.setProgress(0.25));
            steps.add(() -> adventure.progress(0.5f));
            steps.add(() -> answers("respawned", bot(), true));
            steps.add(() -> hide(bot()));
            steps.add(() -> answers("respawned and hidden", bot(), true));
            steps.add(() -> show(bot()));
            steps.add(() -> bot().sendMessage("wg: done1"));
            awaitingRespawn = true;
            player.setHealth(0);
            player.sendMessage("wg: respawn");
        });
    }

    /** The second session: only the keyed bar remembers the player. */
    private void second(Player player) {
        // A player who left stays in Paper's unkeyed and Adventure bars and not in Eris's:
        // their counts are not reported in this session.
        steps.add(() -> answers("rejoined", player, false));
        steps.add(() -> show(player));
        steps.add(() -> plain.setProgress(0.875));
        steps.add(() -> keyed.setProgress(0.625));
        steps.add(() -> adventure.progress(0.25f));
        steps.add(() -> answers("shown again", player, false));
        steps.add(() -> hide(player));
        steps.add(() -> answers("hidden again", player, false));
        steps.add(() -> {
            say("removed=" + Bukkit.removeBossBar(new NamespacedKey(this, "keyed")));
            player.sendMessage("wg: done2");
        });
    }

    private Player bot() {
        return Bukkit.getPlayerExact(BOT);
    }

    private void show(Player player) {
        plain.addPlayer(player);
        keyed.addPlayer(player);
        player.showBossBar(adventure);
    }

    private void hide(Player player) {
        plain.removePlayer(player);
        keyed.removePlayer(player);
        player.hideBossBar(adventure);
    }

    private void answers(String label, Player player, boolean firstSession) {
        String active =
                " active="
                        + StreamSupport.stream(player.activeBossBars().spliterator(), false)
                                .count();
        String keyedCount = " keyed=" + keyed.getPlayers().size();
        if (!firstSession) {
            say(label + ":" + keyedCount + active);
            return;
        }
        say(
                label
                        + ": plain="
                        + plain.getPlayers().size()
                        + keyedCount
                        + active
                        + " viewers="
                        + StreamSupport.stream(adventure.viewers().spliterator(), false).count());
    }
}

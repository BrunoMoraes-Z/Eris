// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.scoreboarddrive;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.TreeSet;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.Statistic;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.RenderType;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

/**
 * Fixture (ADR-058), a {@code load: STARTUP} plugin. It reports when the scoreboard manager
 * appears, tries to take the name of a saved objective at the first moment it can, and prints what
 * the scoreboard API answers.
 */
@SuppressWarnings("deprecation") // the old calls plugins still make
public final class ScoreboardDrivePlugin extends JavaPlugin implements Listener {

    private Scoreboard watched;

    @Override
    public void onEnable() {
        say("startup manager-null=" + (Bukkit.getScoreboardManager() == null));
        getServer().getPluginManager().registerEvents(this, this);
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("sb: " + text);
    }

    private Path marker() {
        return getDataFolder().toPath().resolve("seeded");
    }

    private static Scoreboard main() {
        return Bukkit.getScoreboardManager().getMainScoreboard();
    }

    @EventHandler
    public void on(WorldLoadEvent event) {
        if (event.getWorld().getEnvironment() != World.Environment.NORMAL) {
            return;
        }
        say("worldload manager-null=" + (Bukkit.getScoreboardManager() == null));
        if (!Files.exists(marker())) {
            return;
        }
        say(
                "early register="
                        + answer(() -> main().registerNewObjective("saved", Criteria.DUMMY, "x")));
        say("early " + saved());
    }

    /** What is left of the scoreboard the console made before the restart. */
    private static String saved() {
        Objective objective = main().getObjective("saved");
        Team team = main().getTeam("keepers");
        return "alice="
                + (objective == null ? "gone" : objective.getScore("alice").getScore())
                + " bob="
                + (objective == null ? "gone" : objective.getScore("bob").getScore())
                + " keepers="
                + (team == null ? "gone" : new TreeSet<>(team.getEntries()));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (args.length == 0 ? "" : args[0]) {
            case "seed" -> {
                try {
                    Files.createDirectories(getDataFolder().toPath());
                    Files.writeString(marker(), "seeded");
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                say("seed marked");
            }
            case "touch" -> {
                main().getObjective("saved").getScore("bob").setScore(1);
                say("touched " + saved());
            }
            case "check" -> say("check " + saved());
            case "calls" -> calls();
            case "deaths" ->
                    say(
                            "deaths="
                                    + watched.getObjective("deaths").getScore("ErisBot").getScore()
                                    + " main-has="
                                    + (main().getObjective("deaths") != null));
            default -> say("unknown");
        }
        return true;
    }

    private static String answer(Supplier<Object> call) {
        try {
            return String.valueOf(call.get());
        } catch (RuntimeException e) {
            return e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    private static String run(Runnable call) {
        return answer(() -> {
            call.run();
            return "ok";
        });
    }

    private void calls() {
        Scoreboard board = Bukkit.getScoreboardManager().getNewScoreboard();
        say(
                "criteria "
                        + Criteria.HEALTH.getName()
                        + " "
                        + Criteria.HEALTH.isReadOnly()
                        + " "
                        + Criteria.HEALTH.getDefaultRenderType()
                        + " "
                        + Criteria.create("nonsense").getName()
                        + " "
                        + Criteria.statistic(Statistic.JUMP).getName()
                        + " "
                        + Criteria.statistic(Statistic.MINE_BLOCK, Material.STONE).getName()
                        + " "
                        + Criteria.statistic(Statistic.KILL_ENTITY, EntityType.ZOMBIE).getName());

        Objective o = board.registerNewObjective("o", "dummy");
        say(
                "objective "
                        + o.getName()
                        + " "
                        + o.getDisplayName()
                        + " "
                        + o.getCriteria()
                        + " "
                        + o.getRenderType()
                        + " modifiable="
                        + o.isModifiable()
                        + " slot="
                        + o.getDisplaySlot()
                        + " auto="
                        + o.willAutoUpdateDisplay()
                        + " format="
                        + o.numberFormat());
        Objective health = board.registerNewObjective("h", Criteria.HEALTH, "\u00a7cHealth");
        say(
                "health "
                        + health.getDisplayName().replace('\u00a7', '&')
                        + " "
                        + health.getRenderType()
                        + " "
                        + health.getCriteria());
        say(
                "slots "
                        + run(() -> o.setDisplaySlot(DisplaySlot.SIDEBAR))
                        + " "
                        + run(() -> o.setDisplaySlot(DisplaySlot.PLAYER_LIST))
                        + " "
                        + o.getDisplaySlot()
                        + " sidebar-empty="
                        + (board.getObjective(DisplaySlot.SIDEBAR) == null)
                        + " "
                        + run(() -> o.setRenderType(RenderType.HEARTS))
                        + " "
                        + o.getRenderType());

        Score a = o.getScore("a");
        String before = a.getScore() + " " + a.isScoreSet() + " " + a.customName();
        a.setScore(5);
        a.customName(Component.text("five"));
        say(
                "scores "
                        + before
                        + " -> "
                        + a.getScore()
                        + " "
                        + a.isScoreSet()
                        + " "
                        + Component.text("five").equals(a.customName())
                        + " entries="
                        + new TreeSet<>(board.getEntries())
                        + " all="
                        + board.getScores("a").size()
                        + " "
                        + run(a::resetScore)
                        + " "
                        + a.isScoreSet());

        StringBuilder formats = new StringBuilder("formats");
        for (NumberFormat format :
                List.of(
                        NumberFormat.blank(),
                        NumberFormat.styled(NamedTextColor.RED),
                        NumberFormat.fixed(Component.text("x")))) {
            o.numberFormat(format);
            a.numberFormat(format);
            formats.append(' ')
                    .append(format.equals(o.numberFormat()))
                    .append(' ')
                    .append(format.equals(a.numberFormat()));
        }
        o.numberFormat(null);
        a.numberFormat(null);
        say(
                formats.append(' ')
                        .append(o.numberFormat())
                        .append(' ')
                        .append(a.numberFormat())
                        .toString());

        Score t = board.registerNewObjective("t", Criteria.TRIGGER, "t").getScore("a");
        String locked = String.valueOf(t.isTriggerable());
        t.setTriggerable(true);
        locked += " " + t.isTriggerable();
        t.setTriggerable(false);
        say("trigger " + locked + " " + t.isTriggerable());

        Team team = board.registerNewTeam("team");
        String fresh = team.hasColor() + " " + team.getColor().name() + " " + team.getDisplayName();
        team.setPrefix("\u00a7a[A] ");
        team.suffix(Component.text("z"));
        team.setColor(ChatColor.GOLD);
        team.setOption(Team.Option.COLLISION_RULE, Team.OptionStatus.FOR_OWN_TEAM);
        team.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER);
        team.addEntries("x", "y");
        say(
                "team "
                        + fresh
                        + " -> "
                        + team.getPrefix().replace('\u00a7', '&')
                        + " "
                        + team.getSuffix()
                        + " "
                        + team.color()
                        + " "
                        + team.getOption(Team.Option.COLLISION_RULE)
                        + " "
                        + team.getOption(Team.Option.NAME_TAG_VISIBILITY)
                        + " "
                        + team.allowFriendlyFire()
                        + " "
                        + team.getSize()
                        + " "
                        + team.removeEntry("x")
                        + " "
                        + team.removeEntry("x")
                        + " "
                        + (board.getEntryTeam("x") == null)
                        + " "
                        + board.getEntryTeam("y").getName());

        Objective gone = board.registerNewObjective("gone", "dummy");
        gone.unregister();
        say(
                "errors "
                        + answer(() -> board.registerNewObjective("o", "dummy"))
                        + " | "
                        + answer(() -> board.registerNewTeam("team"))
                        + " | "
                        + answer(gone::getName)
                        + " | "
                        + answer(() -> run(() -> health.getScore("a").setScore(1)))
                        + " | "
                        + answer(() -> run(() -> a.setTriggerable(true)))
                        + " | "
                        + answer(() -> board.registerNewTeam("fresh").color()));
        StringBuilder keys = new StringBuilder("statistics");
        for (Statistic statistic : Statistic.values()) {
            keys.append(' ').append(Bukkit.getUnsafe().getStatisticCriteriaKey(statistic));
        }
        say(keys.toString());
        // Sidebar plugins use free text as entries.
        Score line = o.getScore("\u00a7a line 1");
        line.setScore(1);
        Team lines = board.registerNewTeam("lines");
        lines.addEntry("\u00a7a line 1");
        say(
                "lines "
                        + answer(() -> line.getPlayer().getName().replace('\u00a7', '&'))
                        + " | "
                        + answer(() -> lines.getPlayers().size())
                        + " | "
                        + answer(() -> board.getPlayers().size())
                        + " tracked="
                        + (health.getTrackedCriteria() == Criteria.HEALTH));
        say(
                "identity "
                        + (main() == main())
                        + " "
                        + (board != Bukkit.getScoreboardManager().getNewScoreboard())
                        + " "
                        + (o.getScoreboard() == board)
                        + " "
                        + o.equals(board.getObjective("o"))
                        + " "
                        + team.equals(board.getTeam("team"))
                        + " objectives="
                        + board.getObjectives().size()
                        + " teams="
                        + board.getTeams().size());
    }

    @EventHandler
    public void on(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        // Not compared with Paper, where every player is a CraftPlayer anyway.
        getLogger().info("craftplayer=" + player.getClass().getSimpleName());
        boolean startsOnMain = player.getScoreboard() == main();
        watched = Bukkit.getScoreboardManager().getNewScoreboard();
        Objective deaths = watched.registerNewObjective("deaths", Criteria.DEATH_COUNT, "d");
        deaths.setDisplaySlot(DisplaySlot.SIDEBAR);
        player.setScoreboard(watched);
        Team team = watched.registerNewTeam("mine");
        team.addPlayer(player);
        say(
                "player main="
                        + startsOnMain
                        + " own="
                        + (player.getScoreboard() == watched)
                        + " has="
                        + team.hasPlayer(player)
                        + " team="
                        + watched.getPlayerTeam(player).getName()
                        + " audience="
                        + team.audiences().iterator().hasNext()
                        + " score="
                        + deaths.getScoreFor(player).getScore());
        player.sendMessage("sb: joined");
    }
}

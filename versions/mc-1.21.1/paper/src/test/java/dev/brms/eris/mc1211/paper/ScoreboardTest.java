// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.Statistic;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.RenderType;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.ScoreboardManager;
import org.bukkit.scoreboard.Team;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The scoreboard API of ADR-058 T3 over the fake bridge. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings({"deprecation", "removal"}) // the old calls plugins still make
class ScoreboardTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private ScoreboardManager manager;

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
        manager = Bukkit.getScoreboardManager();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private Player player(String name) {
        return Bukkit.getPlayer(bridge.connect(name).uuid());
    }

    /** Runs on another thread and, meanwhile, ticks the server so its waits are answered. */
    private void offThread(Runnable task) {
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
        long deadline = System.nanoTime() + 20_000_000_000L;
        while (thread.isAlive() && System.nanoTime() < deadline) {
            bridge.tick(1);
            Thread.onSpinWait();
        }
        assertThat(thread.isAlive()).isFalse();
        bridge.tick(1);
        if (failure.get() instanceof RuntimeException runtime) {
            throw runtime;
        }
        assertThat(failure.get()).isNull();
    }

    private static String unique() {
        return "n" + UUID.randomUUID().toString().substring(0, 8);
    }

    private Objective objective(Scoreboard board) {
        return board.registerNewObjective(unique(), Criteria.DUMMY, "shown");
    }

    @Test
    void theManagerExistsOnlyOnceTheScoreboardIsLoaded() {
        bridge.worlds.worlds.forEach(world -> world.loaded = false);
        assertThat(Bukkit.getScoreboardManager()).isNull();
        bridge.worlds.worlds.forEach(world -> world.loaded = true);
        assertThat(Bukkit.getScoreboardManager()).isSameAs(manager);
    }

    @Test
    void scoreboardsAreTheSameObjectWhereverTheyComeFrom() {
        Scoreboard main = manager.getMainScoreboard();
        assertThat(manager.getMainScoreboard()).isSameAs(main);
        Player one = player(unique());
        assertThat(one.getScoreboard()).isSameAs(main);

        Scoreboard own = manager.getNewScoreboard();
        assertThat(own).isNotSameAs(main).isNotSameAs(manager.getNewScoreboard());
        one.setScoreboard(own);
        assertThat(one.getScoreboard()).isSameAs(own);
        Objective objective = objective(own);
        assertThat(objective.getScoreboard()).isSameAs(own);
        assertThat(objective.getScore("a").getScoreboard()).isSameAs(own);
        assertThat(own.getObjective(objective.getName())).isEqualTo(objective);
        assertThat(own.getObjective(objective.getName()).hashCode())
                .isEqualTo(objective.hashCode());
        assertThat(own.registerNewTeam("t").getScoreboard()).isSameAs(own);
        one.setScoreboard(main);
        assertThat(one.getScoreboard()).isSameAs(main);
    }

    @Test
    void setScoreboardRefusesAsPaperDoes() {
        Player one = player(unique());
        assertThatThrownBy(() -> one.setScoreboard(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Scoreboard cannot be null");
        Scoreboard foreign =
                (Scoreboard)
                        java.lang.reflect.Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {Scoreboard.class},
                                (proxy, method, args) -> null);
        assertThatThrownBy(() -> one.setScoreboard(foreign))
                .hasMessage("Cannot set player scoreboard to an unregistered Scoreboard");

        Player gone = player(unique());
        bridge.online.removeIf(fake -> fake.uuid().equals(gone.getUniqueId()));
        assertThatThrownBy(() -> gone.setScoreboard(manager.getNewScoreboard()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Cannot set scoreboard yet (invalid player connection)");
    }

    @Test
    void theChecksAndMessagesArePapers() {
        Scoreboard board = manager.getNewScoreboard();
        Objective objective = board.registerNewObjective("o", "dummy");
        assertThat(objective.getDisplayName()).isEqualTo("o");
        String longName = "x".repeat(32768);
        assertThatThrownBy(() -> board.registerNewObjective("o", "dummy"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("An objective of name 'o' already exists");
        assertThatThrownBy(() -> board.registerNewObjective(null, Criteria.DUMMY, "d"))
                .hasMessage("Objective name cannot be null");
        assertThatThrownBy(() -> board.registerNewObjective("p", (Criteria) null, "d"))
                .hasMessage("Criteria cannot be null");
        assertThatThrownBy(() ->
                        board.registerNewObjective("p", Criteria.DUMMY, "d", (RenderType) null))
                .hasMessage("RenderType cannot be null");
        assertThatThrownBy(() -> board.registerNewObjective(longName, "dummy"))
                .hasMessage(
                        "The name '"
                                + longName
                                + "' is longer than the limit of 32767 characters (32768)");
        assertThatThrownBy(() -> board.registerNewTeam(longName))
                .hasMessage(
                        "Team name '"
                                + longName
                                + "' is longer than the limit of 32767 characters (32768)");
        board.registerNewTeam("t");
        assertThatThrownBy(() -> board.registerNewTeam("t"))
                .hasMessage("Team name 't' is already in use");
        assertThatThrownBy(() -> board.registerNewTeam(null))
                .hasMessage("Team name cannot be null");
        assertThatThrownBy(() -> objective.getScore((String) null))
                .hasMessage("Entry cannot be null");
        assertThatThrownBy(() -> objective.getScore(longName))
                .hasMessage(
                        "Score '" + longName + "' is longer than the limit of 32767 characters");
        assertThatThrownBy(() -> board.getObjective((DisplaySlot) null))
                .hasMessage("Display slot cannot be null");
        assertThatThrownBy(() -> board.clearSlot(null)).hasMessage("Slot cannot be null");
        assertThatThrownBy(() -> objective.setDisplayName(null))
                .hasMessage("Display name cannot be null");
        assertThatThrownBy(() -> objective.getScore("a").setTriggerable(true))
                .hasMessage("the criteria isn't 'trigger'");
        assertThatThrownBy(() -> board.getTeam("t").setPrefix(null))
                .hasMessage("Prefix cannot be null");
        assertThatThrownBy(() -> board.getTeam("t").addEntries((List<String>) null))
                .hasMessage("Entries cannot be null");
    }

    @Test
    void aRemovedComponentStaysDeadEvenWhenTheNameIsUsedAgain() {
        Scoreboard board = manager.getNewScoreboard();
        Objective old = board.registerNewObjective("o", "dummy");
        Score score = old.getScore("a");
        Team team = board.registerNewTeam("t");
        old.unregister();
        team.unregister();
        board.registerNewObjective("o", "dummy");
        board.registerNewTeam("t");
        for (Runnable use :
                List.<Runnable>of(
                        old::getName,
                        old::unregister,
                        () -> old.setDisplayName("x"),
                        () -> old.getScore("a"),
                        score::getScore,
                        () -> score.setScore(1),
                        team::getName,
                        () -> team.addEntry("a"),
                        team::unregister)) {
            assertThatThrownBy(use::run)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Unregistered scoreboard component");
        }
    }

    @Test
    void slotsRenderTypesAndScoresRoundTrip() {
        Scoreboard board = manager.getNewScoreboard();
        Objective objective = objective(board);
        for (DisplaySlot slot : DisplaySlot.values()) {
            objective.setDisplaySlot(slot);
            assertThat(objective.getDisplaySlot()).isEqualTo(slot);
            // One slot at a time, as Paper does.
            for (DisplaySlot other : DisplaySlot.values()) {
                assertThat(board.getObjective(other)).isEqualTo(other == slot ? objective : null);
            }
        }
        objective.setDisplaySlot(null);
        assertThat(objective.getDisplaySlot()).isNull();
        for (RenderType render : RenderType.values()) {
            objective.setRenderType(render);
            assertThat(objective.getRenderType()).isEqualTo(render);
        }

        Score score = objective.getScore("a");
        assertThat(score.isScoreSet()).isFalse();
        assertThat(score.getScore()).isZero();
        assertThat(score.customName()).isNull();
        assertThat(score.numberFormat()).isNull();
        assertThat(score.isScoreSet()).as("reads create nothing").isFalse();
        score.setScore(7);
        score.customName(Component.text("seven"));
        assertThat(score.getScore()).isEqualTo(7);
        assertThat(score.customName()).isEqualTo(Component.text("seven"));
        assertThat(board.getEntries()).containsExactly("a");
        assertThat(board.getScores("a")).hasSize(1);
        board.resetScores("a");
        assertThat(score.isScoreSet()).isFalse();
    }

    @Test
    void numberFormatsMapBothWays() {
        Scoreboard board = manager.getNewScoreboard();
        Objective objective = objective(board);
        Score score = objective.getScore("a");
        assertThat(objective.numberFormat()).isNull();
        for (NumberFormat format :
                List.of(
                        NumberFormat.blank(),
                        NumberFormat.styled(Style.style(NamedTextColor.RED)),
                        NumberFormat.fixed(Component.text("x", NamedTextColor.GOLD)))) {
            objective.numberFormat(format);
            score.numberFormat(format);
            assertThat(objective.numberFormat()).isEqualTo(format);
            assertThat(score.numberFormat()).isEqualTo(format);
        }
        objective.numberFormat(null);
        score.numberFormat(null);
        assertThat(objective.numberFormat()).isNull();
        assertThat(score.numberFormat()).isNull();
    }

    @Test
    void teamEnumsAndTextMapBothWays() {
        Team team = manager.getNewScoreboard().registerNewTeam("t");
        assertThat(team.hasColor()).isFalse();
        assertThatThrownBy(team::color).hasMessage("Team colors must have hex values");
        for (ChatColor color : ChatColor.values()) {
            team.setColor(color);
            assertThat(team.getColor()).isEqualTo(color);
            assertThat(team.hasColor()).isEqualTo(color.isColor());
        }
        for (NamedTextColor color : NamedTextColor.NAMES.values()) {
            team.color(color);
            assertThat(team.color()).isEqualTo(color);
        }
        team.color(null);
        assertThat(team.getColor()).isEqualTo(ChatColor.RESET);
        for (Team.Option option : Team.Option.values()) {
            for (Team.OptionStatus status : Team.OptionStatus.values()) {
                team.setOption(option, status);
                assertThat(team.getOption(option)).isEqualTo(status);
            }
        }
        for (var visibility : org.bukkit.scoreboard.NameTagVisibility.values()) {
            team.setNameTagVisibility(visibility);
            assertThat(team.getNameTagVisibility()).isEqualTo(visibility);
        }
        team.setPrefix("\u00a7a[A] ");
        assertThat(team.getPrefix()).isEqualTo("\u00a7a[A] ");
        team.suffix(Component.text("s", NamedTextColor.BLUE));
        assertThat(team.suffix()).isEqualTo(Component.text("s", NamedTextColor.BLUE));
        team.suffix(null);
        assertThat(team.suffix()).isEqualTo(Component.empty());
        team.setAllowFriendlyFire(false);
        team.setCanSeeFriendlyInvisibles(false);
        assertThat(team.allowFriendlyFire()).isFalse();
        assertThat(team.canSeeFriendlyInvisibles()).isFalse();
    }

    @Test
    void teamMembersByNameEntryAndPlayer() {
        Scoreboard board = manager.getNewScoreboard();
        Team team = board.registerNewTeam("t");
        Player one = player(unique());
        team.addPlayer(one);
        team.addEntries("x", "y");
        assertThat(team.getSize()).isEqualTo(3);
        assertThat(team.hasPlayer(one)).isTrue();
        assertThat(team.hasEntity(one)).isTrue();
        assertThat(board.getPlayerTeam(one)).isEqualTo(team);
        assertThat(board.getEntryTeam("x")).isEqualTo(team);
        assertThat(board.getEntityTeam(one)).isEqualTo(team);
        assertThat(team.audiences()).map(Object.class::cast).containsExactly(one);
        assertThat(team.removeEntry("x")).isTrue();
        assertThat(team.removeEntry("x")).isFalse();
        assertThat(team.removeEntries("x", "y")).isTrue();
        assertThat(team.removePlayer(one)).isTrue();
        assertThat(team.getEntries()).isEmpty();
    }

    @Test
    void aNullEntryIsRefusedBeforeAnythingChanges() {
        Team team = manager.getNewScoreboard().registerNewTeam("t");
        team.addEntry("kept");
        assertThatThrownBy(() -> team.addEntries("a", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Entry cannot be null");
        assertThatThrownBy(() -> team.addEntries(java.util.Arrays.asList("a", null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> team.addEntry(null))
                .isInstanceOf(IllegalArgumentException.class);
        offThread(() ->
                assertThatThrownBy(() -> team.addEntries("a", null))
                        .isInstanceOf(IllegalArgumentException.class));
        assertThat(team.getEntries()).containsExactly("kept");
    }

    @Test
    void theTeamAudienceReachesItsOnlineMembers() {
        Team team = manager.getNewScoreboard().registerNewTeam("t");
        FakeBridge.FakePlayer fake = bridge.connect(unique());
        team.addEntry(fake.name());
        team.sendMessage(Component.text("hello team"));
        assertThat(fake.messages).anyMatch(message -> message.contains("hello team"));
    }

    @Test
    void theScoreOfAPlayerCarriesTheLiveEntity() {
        Objective objective = objective(manager.getNewScoreboard());
        Player one = player(unique());
        objective.getScore(one).setScore(1);
        assertThat(bridge.scoreboards.lastOwner).isPresent();
        assertThat(objective.getScoreFor(one).getEntry()).isEqualTo(one.getName());
        assertThat(objective.getScoreFor(one).getScore()).isEqualTo(1);
        objective.getScore("plain").setScore(1);
        assertThat(bridge.scoreboards.lastOwner).isEmpty();
    }

    @Test
    void criteriaFollowPapers() {
        assertThat(Criteria.HEALTH.getName()).isEqualTo("health");
        assertThat(Criteria.HEALTH.isReadOnly()).isTrue();
        assertThat(Criteria.HEALTH.getDefaultRenderType()).isEqualTo(RenderType.HEARTS);
        assertThat(Criteria.create("health")).isEqualTo(Criteria.HEALTH);
        Criteria unknown = Criteria.create("myplugin");
        assertThat(unknown.getName()).isEqualTo("myplugin");
        assertThat(unknown.isReadOnly()).isFalse();
        assertThat(Criteria.statistic(Statistic.JUMP).getName())
                .isEqualTo("minecraft.custom:minecraft.jump");
        assertThat(Criteria.statistic(Statistic.MINE_BLOCK, Material.STONE).getName())
                .isEqualTo("minecraft.mined:minecraft.stone");
        assertThat(Criteria.statistic(Statistic.KILL_ENTITY, EntityType.ZOMBIE).getName())
                .isEqualTo("minecraft.killed:minecraft.zombie");
        assertThat(Criteria.statistic(Statistic.PLAY_ONE_MINUTE).getName())
                .isEqualTo("minecraft.custom:minecraft.play_time");
        assertThat(Criteria.statistic(Statistic.CHEST_OPENED).getName())
                .isEqualTo("minecraft.custom:minecraft.open_chest");
        assertThat(Bukkit.getUnsafe().getStatisticCriteriaKey(Statistic.MINE_BLOCK))
                .isEqualTo("minecraft.custom:minecraft.mine_block");

        Scoreboard board = manager.getNewScoreboard();
        Objective health = board.registerNewObjective("h", Criteria.HEALTH, "h");
        assertThat(health.getCriteria()).isEqualTo("health");
        assertThat(health.getTrackedCriteria()).isSameAs(Criteria.HEALTH);
        assertThat(health.isModifiable()).isFalse();
        assertThat(board.getObjectivesByCriteria(Criteria.HEALTH)).containsExactly(health);
        assertThat(board.getObjectivesByCriteria("health")).containsExactly(health);
        assertThatThrownBy(() -> health.getScore("a").setScore(1))
                .hasMessage("Cannot modify read-only score");
        assertThat(board.registerNewObjective("u", unknown, "u").getCriteria()).isEqualTo("dummy");
    }

    @Test
    void triggerScoresStartLocked() {
        Objective objective =
                manager.getNewScoreboard().registerNewObjective("t", Criteria.TRIGGER, "t");
        Score score = objective.getScore("a");
        assertThat(score.isTriggerable()).isFalse();
        score.setTriggerable(true);
        assertThat(score.isTriggerable()).isTrue();
        score.setTriggerable(false);
        assertThat(score.isTriggerable()).isFalse();
    }

    @Test
    void offTheServerThread() {
        offThread(() ->
                assertThatThrownBy(manager::getNewScoreboard)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("Asynchronous scoreboard creation!"));

        Scoreboard board = manager.getNewScoreboard();
        Player one = player(unique());
        offThread(() -> {
            // Answering writes wait for the server thread and throw what it threw.
            Objective objective = board.registerNewObjective("o", "dummy");
            assertThatThrownBy(() -> board.registerNewObjective("o", "dummy"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("An objective of name 'o' already exists");
            Team team = board.registerNewTeam("t");
            // Void writes are queued, in order.
            objective.setDisplaySlot(DisplaySlot.SIDEBAR);
            objective.getScore("a").setScore(3);
            team.addEntry("a");
            one.setScoreboard(board);
            assertThat(team.removeEntry("a")).isTrue();
        });
        assertThat(one.getScoreboard()).isSameAs(board);
        Objective objective = board.getObjective("o");
        assertThat(board.getObjective(DisplaySlot.SIDEBAR)).isEqualTo(objective);
        assertThat(objective.getScore("a").getScore()).isEqualTo(3);
    }

    @Test
    void aQueuedWriteToARemovedComponentIsDropped() {
        Scoreboard board = manager.getNewScoreboard();
        Objective objective = objective(board);
        Thread thread = new Thread(() -> objective.getScore("a").setScore(1));
        thread.start();
        try {
            thread.join(10_000);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        objective.unregister();
        bridge.tick(1);
        assertThat(board.getEntries()).isEmpty();
    }

    @Test
    void theFixedCriteriaNeverWaitForTheServerThread() throws Exception {
        AtomicReference<String> name = new AtomicReference<>();
        // No tick runs while this thread works: a hop to the server thread would time out.
        Thread thread =
                new Thread(() -> name.set(Bukkit.getScoreboardCriteria("teamkill.red").getName()));
        thread.start();
        thread.join(5_000);
        assertThat(name.get()).isEqualTo("teamkill.red");
    }

    @Test
    void theJsonReachesTheBridge() {
        Scoreboard board = manager.getNewScoreboard();
        Objective objective = board.registerNewObjective("o", Criteria.DUMMY, "\u00a7cRed");
        var fake =
                (FakeScoreboards.FakeObjective)
                        ((ErisScoreboard) board).handle().objective("o").orElseThrow();
        assertThat(GsonComponentSerializer.gson().deserialize(fake.displayNameJson()))
                .isEqualTo(Component.text("Red", NamedTextColor.RED));
        assertThat(objective.getDisplayName()).isEqualTo("\u00a7cRed");
    }
}

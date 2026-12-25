// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.ObjectiveBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.ScoreCriterion;
import dev.brms.eris.bridge.ScoreNumberFormat;
import dev.brms.eris.bridge.ScoreOwner;
import dev.brms.eris.bridge.ScoreState;
import dev.brms.eris.bridge.ScoreboardBridge;
import dev.brms.eris.bridge.Scoreboards;
import dev.brms.eris.bridge.TeamBridge;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.ScoreboardMixinSupport;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundResetScorePacket;
import net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerScoreboard;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.ScoreHolder;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.ScoreboardSaveData;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of ADR-058 T2: the game's scoreboard, private ones and the two scoreboard Mixins.
 * The GameTest server runs the tests of one batch on one thread, one after the other within a tick,
 * so each body leaves the server's scoreboard as it found it.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ScoreboardGameTests {

    private static final String TEXT = "{\"text\":\"title\"}";

    private ScoreboardGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static void requireThrows(
            GameTestHelper helper,
            Class<? extends RuntimeException> type,
            Runnable body,
            String what) {
        try {
            body.run();
        } catch (RuntimeException thrown) {
            require(helper, type.isInstance(thrown), what + " threw " + thrown);
            return;
        }
        helper.fail(what + " did not throw");
    }

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static Scoreboards boards(GameTestHelper helper) {
        return bridge(helper).scoreboards();
    }

    private static ScoreboardBridge main(GameTestHelper helper) {
        return boards(helper).main().orElseThrow();
    }

    private static PlayerList players(GameTestHelper helper) {
        return server(helper).getPlayerList();
    }

    private static GameProfile profile() {
        UUID id = UUID.randomUUID();
        return new GameProfile(id, "sb" + id.toString().substring(0, 8));
    }

    private static ServerPlayer join(GameTestHelper helper, GameProfile profile) {
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(profile, false);
        ServerPlayer player =
                new ServerPlayer(
                        server(helper),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        players(helper).placeNewPlayer(connection, player, cookie);
        player.moveTo(0, 100, 0);
        return player;
    }

    private static void leave(GameTestHelper helper, GameProfile profile) {
        ServerPlayer player = players(helper).getPlayer(profile.getId());
        if (player != null) {
            players(helper).remove(player);
        }
    }

    private static PlayerBridge wrapped(GameTestHelper helper, ServerPlayer player) {
        return bridge(helper).player(player.getUUID()).orElseThrow();
    }

    private static void command(GameTestHelper helper, String command) {
        server(helper)
                .getCommands()
                .performPrefixedCommand(
                        server(helper).createCommandSourceStack().withSuppressedOutput(), command);
    }

    /** The scoreboard packets sent to a mock player's connection since the last call. */
    private static List<String> sent(ServerPlayer player) {
        List<String> out = new ArrayList<>();
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.getConnection().channel();
        channel.runPendingTasks();
        channel.flush();
        Object packet;
        while ((packet = channel.readOutbound()) != null) {
            if (packet instanceof ClientboundBundlePacket bundle) {
                for (Packet<?> sub : bundle.subPackets()) {
                    read(sub, out);
                }
            } else {
                read(packet, out);
            }
        }
        return out;
    }

    private static void read(Object packet, List<String> out) {
        if (packet instanceof ClientboundSetObjectivePacket objective) {
            out.add("objective " + objective.getMethod() + " " + objective.getObjectiveName());
        } else if (packet instanceof ClientboundSetDisplayObjectivePacket display) {
            out.add("display " + display.getSlot() + " " + display.getObjectiveName());
        } else if (packet instanceof ClientboundSetScorePacket score) {
            out.add("score " + score.owner() + " " + score.objectiveName() + " " + score.score());
        } else if (packet instanceof ClientboundResetScorePacket reset) {
            out.add("reset " + reset.owner() + " " + reset.objectiveName());
        } else if (packet instanceof ClientboundSetPlayerTeamPacket team) {
            out.add(
                    "team "
                            + team.getName()
                            + " "
                            + team.getTeamAction()
                            + " "
                            + team.getPlayerAction()
                            + " "
                            + team.getPlayers());
        }
    }

    /** Removes what a test left on the server's scoreboard. */
    private static void cleanMain(GameTestHelper helper, String prefix) {
        ServerScoreboard board = server(helper).getScoreboard();
        List.copyOf(board.getObjectives()).stream()
                .filter(objective -> objective.getName().startsWith(prefix))
                .forEach(board::removeObjective);
        List.copyOf(board.getPlayerTeams()).stream()
                .filter(team -> team.getName().startsWith(prefix))
                .forEach(board::removePlayerTeam);
    }

    private static ObjectiveBridge objective(ScoreboardBridge board, String name) {
        return board.createObjective(name, "dummy", TEXT, ScoreCriterion.Render.INTEGER);
    }

    @GameTest(template = "empty")
    public static void theScoreboardMixinsAreApplied(GameTestHelper helper) {
        require(helper, MixinAudit.isApplied("ServerScoreboardViewersMixin"), "viewers");
        require(helper, MixinAudit.isApplied("ScoreboardCriteriaMixin"), "criteria");
        require(
                helper,
                MixinAudit.wrappedScoreboardSends() == MixinAudit.SCOREBOARD_SENDS,
                "wrapped sends: " + MixinAudit.wrappedScoreboardSends());
        helper.succeed();
    }

    /** An objective made before the game reads the saved scoreboard would make it discard it. */
    @GameTest(template = "empty")
    public static void theMainScoreboardIsEmptyUntilTheOverworldLoaded(GameTestHelper helper) {
        AtomicBoolean loaded = new AtomicBoolean();
        McScoreboards early = new McScoreboards(bridge(helper), loaded::get);
        require(helper, early.main().isEmpty(), "before the overworld");
        loaded.set(true);
        require(helper, early.main().equals(Optional.of(main(helper))), "after the load");
        loaded.set(false);
        require(helper, early.main().isPresent(), "stays after the unload");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theBridgeAndTheCommandsShareTheMainScoreboard(GameTestHelper helper) {
        ServerScoreboard game = server(helper).getScoreboard();
        try {
            ScoreboardBridge board = main(helper);
            require(helper, board.isMain() && board == main(helper), "one main instance");
            ObjectiveBridge mine = objective(board, "t2a_mine");
            require(helper, game.getObjective("t2a_mine") != null, "the game holds it");
            command(helper, "scoreboard players set someone t2a_mine 7");
            require(helper, mine.score("someone").orElseThrow().value() == 7, "command write");
            mine.setScore(ScoreOwner.named("other"), 3);
            require(
                    helper,
                    game.listPlayerScores(game.getObjective("t2a_mine")).size() == 2,
                    "bridge write");

            command(helper, "scoreboard objectives add t2a_theirs dummy");
            require(helper, board.objective("t2a_theirs").isPresent(), "command objective");
            command(helper, "team add t2a_team");
            require(helper, board.team("t2a_team").isPresent(), "command team");
            require(helper, board.entries().containsAll(List.of("someone", "other")), "entries");
        } finally {
            cleanMain(helper, "t2a_");
        }
        helper.succeed();
    }

    /** One step per send of {@code ServerScoreboard}: together they cover both wraps. */
    @GameTest(template = "empty")
    public static void aPrivateViewerGetsNoPacketOfTheMainScoreboard(GameTestHelper helper) {
        GameProfile a = profile();
        GameProfile b = profile();
        try {
            ServerPlayer viewer = join(helper, a);
            ServerPlayer other = join(helper, b);
            require(
                    helper,
                    boards(helper).show(wrapped(helper, viewer), boards(helper).create()),
                    "shown");
            sent(viewer);
            sent(other);
            ScoreboardBridge board = main(helper);
            ObjectiveBridge[] objective = new ObjectiveBridge[2];
            TeamBridge[] team = new TeamBridge[1];
            List<Runnable> steps =
                    List.of(
                            () -> {
                                objective[0] = objective(board, "t2b_one");
                                board.display(
                                        ScoreboardBridge.Slot.SIDEBAR, Optional.of(objective[0]));
                            },
                            () -> objective[0].setScore(ScoreOwner.named("x"), 1),
                            () -> objective[0].setDisplayNameJson("{\"text\":\"new\"}"),
                            () ->
                                    board.display(
                                            ScoreboardBridge.Slot.PLAYER_LIST,
                                            Optional.of(objective[0])),
                            () ->
                                    board.display(
                                            ScoreboardBridge.Slot.PLAYER_LIST, Optional.empty()),
                            () -> {
                                objective[1] = objective(board, "t2b_two");
                                objective[1].setScore(ScoreOwner.named("x"), 2);
                                board.display(
                                        ScoreboardBridge.Slot.BELOW_NAME,
                                        Optional.of(objective[1]));
                            },
                            () -> objective[1].resetScore("x"),
                            () -> {
                                objective[0].setScore(ScoreOwner.named("y"), 1);
                                sent(viewer);
                                sent(other);
                                board.resetScores("y");
                            },
                            () -> team[0] = board.createTeam("t2b_team"),
                            () -> team[0].setPrefixJson("{\"text\":\"p\"}"),
                            () -> team[0].addEntries(List.of("x")),
                            () -> team[0].removeEntries(List.of("x")),
                            () -> team[0].unregister(),
                            () -> objective[1].unregister(),
                            () -> objective[0].unregister());
            for (int i = 0; i < steps.size(); i++) {
                steps.get(i).run();
                List<String> mine = sent(viewer);
                List<String> theirs = sent(other);
                require(helper, mine.isEmpty(), "step " + i + " reached the viewer: " + mine);
                require(helper, !theirs.isEmpty(), "step " + i + " reached nobody");
            }

            // A scoreboard of a mod's own is not the server's: it reaches everybody as before.
            ServerScoreboard modded = new ServerScoreboard(server(helper));
            modded.addPlayerTeam("t2b_modded");
            require(helper, sent(viewer).size() == 1, "a mod's own ServerScoreboard");
        } finally {
            leave(helper, a);
            leave(helper, b);
            cleanMain(helper, "t2b_");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aPrivateScoreboardReachesItsViewersOnly(GameTestHelper helper) {
        GameProfile a = profile();
        GameProfile b = profile();
        try {
            ServerPlayer viewer = join(helper, a);
            ServerPlayer other = join(helper, b);
            ScoreboardBridge board = boards(helper).create();
            require(helper, !board.isMain(), "private");
            boards(helper).show(wrapped(helper, viewer), board);
            sent(viewer);
            sent(other);

            ObjectiveBridge objective = objective(board, "t2c");
            require(helper, sent(viewer).isEmpty(), "no slot: nothing to send");
            objective.setScore(ScoreOwner.named("x"), 4);
            require(helper, sent(viewer).isEmpty(), "scores only while it has a slot");
            board.display(ScoreboardBridge.Slot.SIDEBAR, Optional.of(objective));
            require(
                    helper,
                    sent(viewer)
                            .equals(
                                    List.of(
                                            "objective 0 t2c",
                                            "display SIDEBAR t2c",
                                            "score x t2c 4")),
                    "tracking starts with the first slot");
            board.display(ScoreboardBridge.Slot.PLAYER_LIST, Optional.of(objective));
            require(helper, sent(viewer).equals(List.of("display LIST t2c")), "second slot");
            objective.setScore(ScoreOwner.named("x"), 5);
            require(helper, sent(viewer).equals(List.of("score x t2c 5")), "score");
            objective.setDisplayNameJson("{\"text\":\"new\"}");
            require(helper, sent(viewer).equals(List.of("objective 2 t2c")), "change");
            TeamBridge team = board.createTeam("t2c_team");
            team.addEntries(List.of("x"));
            team.setColor(TeamBridge.Color.RED);
            require(helper, sent(viewer).size() == 3, "team add, join, change");
            require(helper, team.removeEntries(List.of("x")), "removed");
            require(helper, !team.removeEntries(List.of("x")), "removed once");
            require(helper, sent(viewer).size() == 1, "leave");
            objective.resetScore("x");
            require(helper, sent(viewer).equals(List.of("reset x null")), "reset");
            objective.unregister();
            List<String> gone = sent(viewer);
            require(helper, gone.contains("objective 1 t2c"), "removal: " + gone);
            require(helper, sent(other).isEmpty(), "nobody else got anything");
            require(
                    helper,
                    server(helper).getScoreboard().getObjective("t2c") == null
                            && server(helper).getScoreboard().getPlayerTeam("t2c_team") == null,
                    "the server's scoreboard does not hold it");
        } finally {
            leave(helper, a);
            leave(helper, b);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aSwitchThereAndBackRestoresTheClient(GameTestHelper helper) {
        GameProfile profile = profile();
        try {
            ScoreboardBridge board = main(helper);
            ObjectiveBridge objective = objective(board, "t2d_obj");
            objective.setScore(ScoreOwner.named("x"), 9);
            board.display(ScoreboardBridge.Slot.SIDEBAR, Optional.of(objective));
            board.display(ScoreboardBridge.Slot.PLAYER_LIST, Optional.of(objective));
            board.createTeam("t2d_team").addEntries(List.of("x"));
            ServerPlayer player = join(helper, profile);
            List<String> atLogin =
                    sent(player).stream().filter(packet -> packet.contains("t2d_")).toList();
            PlayerBridge bridged = wrapped(helper, player);
            require(helper, boards(helper).shownTo(bridged) == board, "starts on the main one");
            require(helper, boards(helper).show(bridged, board), "same scoreboard");
            require(helper, sent(player).isEmpty(), "showing the same one sends nothing");

            ScoreboardBridge mine = boards(helper).create();
            ObjectiveBridge side = objective(mine, "own");
            mine.display(ScoreboardBridge.Slot.SIDEBAR, Optional.of(side));
            require(helper, boards(helper).show(bridged, mine), "shown");
            require(helper, boards(helper).shownTo(bridged) == mine, "same instance");
            List<String> there = sent(player);
            require(
                    helper,
                    there.contains("objective 1 t2d_obj")
                            && there.contains("team t2d_team REMOVE null []")
                            && there.indexOf("objective 0 own")
                                    > there.indexOf("team t2d_team REMOVE null []"),
                    "old removed, new sent: " + there);

            require(helper, boards(helper).show(bridged, board), "back");
            List<String> back = sent(player);
            require(helper, back.get(0).equals("objective 1 own"), "own removed: " + back);
            require(
                    helper,
                    back.stream()
                            .filter(packet -> packet.contains("t2d_"))
                            .toList()
                            .equals(atLogin),
                    "as at login " + atLogin + ", got " + back);
            require(helper, boards(helper).shownTo(bridged) == board, "main again");
        } finally {
            leave(helper, profile);
            cleanMain(helper, "t2d_");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theChoiceSurvivesRespawnAndEndsAtLogout(GameTestHelper helper) {
        GameProfile profile = profile();
        try {
            ServerPlayer player = join(helper, profile);
            ScoreboardBridge mine = boards(helper).create();
            boards(helper).show(wrapped(helper, player), mine);

            ServerPlayer back = players(helper).respawn(player, false, Entity.RemovalReason.KILLED);
            require(helper, boards(helper).shownTo(wrapped(helper, back)) == mine, "respawn");
            sent(back);
            mine.createTeam("t2e_private");
            require(helper, sent(back).size() == 1, "the new object still receives");

            leave(helper, profile);
            ServerPlayer again = join(helper, profile);
            require(
                    helper,
                    boards(helper).shownTo(wrapped(helper, again)) == main(helper),
                    "a new session starts on the main one");
            sent(again);
            mine.createTeam("t2e_private2");
            require(helper, sent(again).isEmpty(), "no private packet");
            main(helper).createTeam("t2e_main");
            require(helper, sent(again).size() == 1, "main packets again");
        } finally {
            leave(helper, profile);
            cleanMain(helper, "t2e_");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void criteriaUpdateBothKindsOfScoreboard(GameTestHelper helper) {
        GameProfile profile = profile();
        ObjectiveBridge own = null;
        ObjectiveBridge jumps = null;
        try {
            ServerPlayer player = join(helper, profile);
            String name = profile.getName();
            ObjectiveBridge shared =
                    main(helper)
                            .createObjective(
                                    "t2f_deaths",
                                    "deathCount",
                                    TEXT,
                                    ScoreCriterion.Render.INTEGER);
            ScoreboardBridge mine = boards(helper).create();
            own = mine.createObjective("deaths", "deathCount", TEXT, ScoreCriterion.Render.INTEGER);
            jumps =
                    mine.createObjective(
                            "jumps",
                            "minecraft.custom:minecraft.jump",
                            TEXT,
                            ScoreCriterion.Render.INTEGER);
            require(
                    helper,
                    jumps.criterion().name().equals("minecraft.custom:minecraft.jump"),
                    "statistic criterion");

            player.die(player.damageSources().generic());
            player.awardStat(Stats.JUMP);
            player.awardStat(Stats.JUMP);

            require(helper, shared.score(name).orElseThrow().value() == 1, "main death");
            require(helper, own.score(name).orElseThrow().value() == 1, "private death");
            require(helper, jumps.score(name).orElseThrow().value() == 2, "private statistic");

            own.unregister();
            jumps.unregister();
            player.awardStat(Stats.JUMP);
            require(helper, mine.entries().isEmpty(), "no objective, no score");
        } finally {
            leave(helper, profile);
            cleanMain(helper, "t2f_");
        }
        helper.succeed();
    }

    /** A private scoreboard that counts how often an update looks at it. */
    private static final class CountingBoard extends Scoreboard
            implements ScoreboardMixinSupport.Followed {

        private final Scoreboard server;
        private int visits;

        CountingBoard(Scoreboard server) {
            this.server = server;
        }

        @Override
        public Scoreboard serverScoreboard() {
            visits++;
            return server;
        }

        @Override
        public Scoreboard board() {
            return this;
        }
    }

    /** The update of a private board goes through the hook again and must end there. */
    @GameTest(template = "empty")
    public static void oneUpdateLooksAtEachPrivateScoreboardOnce(GameTestHelper helper) {
        ServerScoreboard game = server(helper).getScoreboard();
        List<CountingBoard> boards = new ArrayList<>();
        try {
            for (int i = 0; i < 5; i++) {
                CountingBoard board = new CountingBoard(game);
                boards.add(board);
                ScoreboardMixinSupport.follow(board);
            }
            game.forAllObjectives(
                    ObjectiveCriteria.TRIGGER, ScoreHolder.forNameOnly("t2h"), access -> {});
            List<Integer> visits = boards.stream().map(board -> board.visits).toList();
            require(helper, visits.equals(List.of(1, 1, 1, 1, 1)), "visits " + visits);
        } finally {
            boards.forEach(ScoreboardMixinSupport::unfollow);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void refusedWritesChangeNothing(GameTestHelper helper) {
        ScoreboardBridge board = boards(helper).create();
        ObjectiveBridge objective = objective(board, "o");
        TeamBridge team = board.createTeam("t");
        requireThrows(
                helper,
                IllegalArgumentException.class,
                () -> objective(board, "o"),
                "taken objective name");
        requireThrows(
                helper,
                IllegalArgumentException.class,
                () -> board.createTeam("t"),
                "taken team name");
        ObjectiveBridge health =
                board.createObjective("h", "health", TEXT, ScoreCriterion.Render.HEARTS);
        requireThrows(
                helper,
                IllegalStateException.class,
                () -> health.setScore(ScoreOwner.named("x"), 1),
                "read-only score");
        require(helper, health.score("x").isEmpty(), "no stray score");
        require(
                helper,
                board.createObjective("u", "no such thing", TEXT, ScoreCriterion.Render.INTEGER)
                        .criterion()
                        .name()
                        .equals("dummy"),
                "unknown criterion");
        require(helper, boards(helper).criterion("Bad:Name:x").isEmpty(), "malformed name");
        require(
                helper,
                boards(helper).fixedCriteria().stream()
                        .anyMatch(c -> c.name().equals("teamkill.red")),
                "fixed criteria");
        requireThrows(
                helper,
                IllegalArgumentException.class,
                () -> main(helper).display(ScoreboardBridge.Slot.SIDEBAR, Optional.of(objective)),
                "objective of another scoreboard");

        objective.unregister();
        team.unregister();
        ObjectiveBridge later = objective(board, "o");
        board.createTeam("t");
        require(helper, !objective.registered() && later.registered(), "old handle stays dead");
        require(helper, !team.registered() && !objective.equals(later), "team too");
        requireThrows(
                helper,
                IllegalStateException.class,
                () -> objective.setScore(ScoreOwner.named("x"), 1),
                "write to a removed objective");
        requireThrows(
                helper,
                IllegalStateException.class,
                () -> team.setFriendlyFire(false),
                "write to a removed team");
        requireThrows(
                helper,
                IllegalStateException.class,
                () -> board.display(ScoreboardBridge.Slot.SIDEBAR, Optional.of(objective)),
                "display of a removed objective");

        CompletableFuture<Void> offThread =
                CompletableFuture.runAsync(() -> later.setDisplayNameJson(TEXT));
        requireThrows(helper, RuntimeException.class, offThread::join, "off-thread write");
        require(
                helper,
                CompletableFuture.supplyAsync(() -> board.objective("o").isPresent()).join(),
                "off-thread read");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void valuesComeBackAsWritten(GameTestHelper helper) {
        ScoreboardBridge board = boards(helper).create();
        for (ScoreboardBridge.Slot slot : ScoreboardBridge.Slot.values()) {
            DisplaySlot game = McScoreboard.slot(slot);
            String expected =
                    slot == ScoreboardBridge.Slot.PLAYER_LIST
                            ? "LIST"
                            : slot.name().replace("SIDEBAR_TEAM_", "TEAM_");
            require(helper, game.name().equals(expected), slot + " is " + game);
        }
        ObjectiveBridge objective = objective(board, "v");
        require(helper, objective.autoUpdateDisplay(), "auto update as on Paper");
        require(helper, objective.numberFormat().isEmpty(), "no format");
        for (ScoreNumberFormat format :
                List.of(
                        new ScoreNumberFormat.Blank(),
                        new ScoreNumberFormat.Styled("{\"color\":\"red\",\"text\":\"\"}"),
                        new ScoreNumberFormat.Fixed("{\"text\":\"fixed\"}"))) {
            objective.setNumberFormat(Optional.of(format));
            ScoreNumberFormat read = objective.numberFormat().orElseThrow();
            require(helper, read.getClass() == format.getClass(), "format " + read);
            objective.setScoreFormat(ScoreOwner.named("x"), Optional.of(format));
            require(
                    helper,
                    objective.score("x").orElseThrow().format().equals(Optional.of(read)),
                    "score format");
            if (read instanceof ScoreNumberFormat.Styled styled) {
                require(helper, styled.styleJson().contains("red"), styled.styleJson());
            }
            if (read instanceof ScoreNumberFormat.Fixed fixed) {
                require(helper, fixed.componentJson().contains("fixed"), fixed.componentJson());
            }
        }
        objective.setScoreDisplay(ScoreOwner.named("y"), Optional.of("{\"text\":\"shown\"}"));
        objective.setScoreLocked(ScoreOwner.named("y"), false);
        ScoreState state = objective.score("y").orElseThrow();
        require(helper, state.value() == 0 && !state.locked(), "new score " + state);
        require(helper, state.displayJson().orElse("").contains("shown"), "display");

        TeamBridge team = board.createTeam("t");
        require(helper, team.color() == TeamBridge.Color.RESET, "no colour");
        for (TeamBridge.Color color : TeamBridge.Color.values()) {
            team.setColor(color);
            require(helper, team.color() == color, "color " + color);
        }
        for (TeamBridge.Visibility visibility : TeamBridge.Visibility.values()) {
            team.setNameTagVisibility(visibility);
            team.setDeathMessageVisibility(visibility);
            require(
                    helper,
                    team.nameTagVisibility() == visibility
                            && team.deathMessageVisibility() == visibility,
                    "visibility " + visibility);
        }
        for (TeamBridge.Collision collision : TeamBridge.Collision.values()) {
            team.setCollision(collision);
            require(helper, team.collision() == collision, "collision " + collision);
        }
        team.setFriendlyFire(false);
        team.setSeesFriendlyInvisibles(false);
        require(helper, !team.friendlyFire() && !team.seesFriendlyInvisibles(), "flags");
        team.setSuffixJson("{\"text\":\"suffix\"}");
        team.setDisplayNameJson("{\"text\":\"name\"}");
        require(
                helper,
                team.suffixJson().contains("suffix") && team.displayNameJson().contains("name"),
                "texts");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aNullTeamEntryIsRefusedAndTheScoreboardStillSaves(GameTestHelper helper) {
        try {
            TeamBridge team = main(helper).createTeam("t2g_null");
            team.addEntries(List.of("t2g_kept"));
            requireThrows(
                    helper,
                    IllegalArgumentException.class,
                    () -> team.addEntries(java.util.Arrays.asList("t2g_first", null)),
                    "a null entry");
            require(
                    helper,
                    team.entries().equals(java.util.Set.of("t2g_kept")),
                    "members " + team.entries());
            String saved =
                    new ScoreboardSaveData(server(helper).getScoreboard())
                            .save(
                                    new net.minecraft.nbt.CompoundTag(),
                                    server(helper).registryAccess())
                            .toString();
            require(helper, saved.contains("t2g_kept") && !saved.contains("t2g_first"), saved);
        } finally {
            cleanMain(helper, "t2g_null");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aPrivateScoreboardIsNotSaved(GameTestHelper helper) {
        ScoreboardBridge board = boards(helper).create();
        board.createObjective("t2g_private", "dummy", TEXT, ScoreCriterion.Render.INTEGER)
                .setScore(ScoreOwner.named("t2g_entry"), 1);
        board.createTeam("t2g_privateteam");
        String saved =
                new ScoreboardSaveData(server(helper).getScoreboard())
                        .save(new net.minecraft.nbt.CompoundTag(), server(helper).registryAccess())
                        .toString();
        require(helper, !saved.contains("t2g_"), saved);
        helper.succeed();
    }
}

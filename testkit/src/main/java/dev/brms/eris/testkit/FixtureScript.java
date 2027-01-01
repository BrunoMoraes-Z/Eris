// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * A differential fixture: the plugin jars to install and an ordered list of steps that is run, as
 * is, against the Paper reference and against Eris (G10 of the plugin roadmap). Every step yields
 * one normalised observation line; the two observation lists are then compared line by line, so a
 * script says what a plugin author would see, not how a server prints it.
 *
 * <p>Adding a plugin scenario (Vault, PlaceholderAPI, ...) is a few lines: the jars plus the steps.
 */
public record FixtureScript(
        String name,
        List<Path> plugins,
        List<Step> steps,
        Map<String, String> files,
        List<Prepare> prepares) {

    public FixtureScript {
        plugins = List.copyOf(plugins);
        steps = List.copyOf(steps);
        files = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(files));
        prepares = List.copyOf(prepares);
    }

    /** A script with seeded text files and no other preparation. */
    public FixtureScript(
            String name, List<Path> plugins, List<Step> steps, Map<String, String> files) {
        this(name, plugins, steps, files, List.of());
    }

    /**
     * Work done on the server directory after the warm-up boot and before the server starts, which
     * can differ per server: a Maven repository seeded into Paper's {@code libraries} and Eris's
     * {@code .eris/plugin-libraries}, a file that holds a port.
     */
    @FunctionalInterface
    public interface Prepare {
        void apply(DifferentialRun.Target target, Path serverDirectory) throws java.io.IOException;
    }

    /** A script that installs plugins only. */
    public FixtureScript(String name, List<Path> plugins, List<Step> steps) {
        this(name, plugins, steps, Map.of());
    }

    /** One scripted action with its expected observation. */
    public sealed interface Step {}

    /**
     * Waits for a console line whose message contains a match of {@code pattern}, searching the
     * whole log (boot included). The observation is the matched text.
     */
    public record AwaitConsole(String label, Pattern pattern) implements Step {}

    /**
     * Sends a console command and waits for the first later line whose message contains a match of
     * {@code answer}. The observation is the matched text.
     */
    public record Console(String command, Pattern answer) implements Step {}

    /**
     * Sends a console command again and again until its answer is a match of {@code answer} instead
     * of one of {@code notYet}: for a state the server reaches in its own time, such as a chunk
     * that finishes loading. The observation is the final match.
     */
    public record ConsoleUntil(String command, Pattern answer, Pattern notYet) implements Step {}

    /**
     * Joins as {@code player} with the minimal client and waits for every text in {@code
     * expectedChat} among the system chat messages. The observation is the join result plus the
     * expected texts that arrived.
     */
    public record Join(
            String player, List<String> expectedChat, java.time.Duration timeout, boolean walking)
            implements Step {
        public Join {
            expectedChat = List.copyOf(expectedChat);
        }

        public Join(String player, List<String> expectedChat, java.time.Duration timeout) {
            this(player, expectedChat, timeout, false);
        }

        /** A join that waits for the expected chat for the default step timeout. */
        public Join(String player, List<String> expectedChat) {
            this(player, expectedChat, null, false);
        }
    }

    /**
     * The other cue of a walking client: a system chat text {@code console <command>} makes the
     * harness type {@code command} on the server console (a real vanilla command, which {@code
     * Server#dispatchCommand} cannot reach on Eris).
     */
    public static final Pattern CONSOLE_CUE = Pattern.compile("^wg: console (.+?)\\s*$");

    /**
     * The chat cue of a walking client: a system chat text {@code wg: use <x> <y> <z> <face>} makes
     * the client right click that block face with the item in its main hand, or with the off hand
     * when {@code off} follows.
     */
    public static final Pattern USE_CUE =
            Pattern.compile("^wg: use (-?\\d+) (-?\\d+) (-?\\d+) ([0-5])( off)?\\s*$");

    /**
     * The chat cue of a walking client: {@code wg: bucket <x> <y> <z> <face> <main|off> <yaw>
     * <pitch>} makes the client right click with an item that acts by itself (see {@link
     * MinimalClient.Walk#useItem}).
     */
    public static final Pattern BUCKET_CUE =
            Pattern.compile(
                    "^wg: bucket (-?\\d+) (-?\\d+) (-?\\d+) ([0-5]) (main|off)"
                            + " (-?\\d+(?:\\.\\d+)?) (-?\\d+(?:\\.\\d+)?)\\s*$");

    /**
     * The chat cue of a walking client (ADR-030): a system chat text {@code walk <x> <z> <command>}
     * makes the client walk to the block centre {@code (x, z)} with real movement packets and then
     * send {@code /<command>}. The fixture sends the cue and waits for the command.
     */
    public static final Pattern WALK_CUE =
            Pattern.compile("^wg: walk (-?\\d+(?:\\.\\d+)?) (-?\\d+(?:\\.\\d+)?) (.+?)\\s*$");

    /** {@code wg: fall <y>}: falls straight down and lands at that height. */
    public static final Pattern FALL_CUE = Pattern.compile("^wg: fall (-?\\d+(?:\\.\\d+)?)\\s*$");

    /** {@code wg: respawn}: a dead client presses the respawn button. */
    public static final Pattern RESPAWN_CUE = Pattern.compile("^wg: respawn\\s*$");

    /**
     * {@code wg: shiftclick <slot>}: a shift click on a slot of the player's own inventory menu.
     */
    public static final Pattern SHIFT_CLICK_CUE = Pattern.compile("^wg: shiftclick (\\d+)\\s*$");

    /** {@code wg: clickslot <window> <slot> <mode>}: a left click on a slot of an open window. */
    public static final Pattern CLICK_SLOT_CUE =
            Pattern.compile("^wg: clickslot (\\d+) (\\d+) (\\d+)\\s*$");

    /** {@code wg: windowclick <window> <slot> <mode> <button>}: any click on a window's slot. */
    public static final Pattern WINDOW_CLICK_CUE =
            Pattern.compile("^wg: windowclick (\\d+) (-?\\d+) (\\d+) (\\d+)\\s*$");

    /** {@code wg: closewindow <window>}: the client closes a window, its own screen is 0. */
    public static final Pattern CLOSE_WINDOW_CUE = Pattern.compile("^wg: closewindow (\\d+)\\s*$");

    /** {@code wg: creativeclear <slot>}: a creative client empties a slot of its menu. */
    public static final Pattern CREATIVE_CLEAR_CUE =
            Pattern.compile("^wg: creativeclear (-?\\d+)\\s*$");

    /**
     * {@code wg: drive <x> <y> <z> <toX> <toZ>}: the client, riding, drives its vehicle from the
     * one position to the other in steps of a quarter block a tick.
     */
    public static final Pattern DRIVE_CUE =
            Pattern.compile(
                    "^wg: drive (-?\\d+(?:\\.\\d+)?) (-?\\d+(?:\\.\\d+)?) (-?\\d+(?:\\.\\d+)?)"
                            + " (-?\\d+(?:\\.\\d+)?) (-?\\d+(?:\\.\\d+)?)\\s*$");

    /** {@code wg: button <window> <button>}: a button of the open screen, such as a lectern's. */
    public static final Pattern BUTTON_CUE = Pattern.compile("^wg: button (\\d+) (\\d+)\\s*$");

    /**
     * {@code wg: packet <id> <hex>}: the client sends this play packet, for the actions no other cue
     * covers.
     */
    public static final Pattern PACKET_CUE =
            Pattern.compile("^wg: packet (\\d+) ((?:[0-9a-f]{2})*)\\s*$");

    /** {@code wg: trade <index>}: picks a trade of the open merchant window. */
    public static final Pattern TRADE_CUE = Pattern.compile("^wg: trade (\\d+)\\s*$");

    /** {@code wg: attack <entity id> <times>}: left clicks on one entity, a tick apart. */
    public static final Pattern ATTACK_CUE = Pattern.compile("^wg: attack (\\d+) (\\d+)\\s*$");

    /** {@code wg: click <entity id>}: a right click on an entity. */
    public static final Pattern CLICK_CUE = Pattern.compile("^wg: click (\\d+)\\s*$");

    /** {@code wg: shoot <yaw> <pitch>}: draws the held bow fully and releases it. */
    public static final Pattern SHOOT_CUE =
            Pattern.compile("^wg: shoot (-?\\d+(?:\\.\\d+)?) (-?\\d+(?:\\.\\d+)?)\\s*$");

    /**
     * The chat cue of a walking client: a system chat text {@code wg: dig <x> <y> <z>} makes the
     * client send "start destroying" for that block, as a left click does. A block that breaks in
     * one hit (a torch) and any block in creative mode break at once.
     */
    public static final Pattern DIG_CUE =
            Pattern.compile("^wg: dig (-?\\d+) (-?\\d+) (-?\\d+)\\s*$");

    /**
     * The chat cue of a walking client: {@code wg: sign <x> <y> <z> <l0>|<l1>|<l2>|<l3>} makes the
     * client send the lines of the front side of the sign it was asked to edit.
     */
    public static final Pattern SIGN_CUE =
            Pattern.compile("^wg: sign (-?\\d+) (-?\\d+) (-?\\d+) (.*)$");

    /**
     * Tries to join as {@code player} and expects the server to refuse. The observation is the
     * refusal as the player reads it; a player who gets in is a {@code MISSING} step.
     */
    public record JoinRefused(String player) implements Step {}

    /**
     * Joins as {@code player}, keeps the connection, sends {@code command} on the console, waits
     * for its answer and then for the server to disconnect the player. The observations are the
     * join, the console answer and the reason the player was shown.
     */
    public record JoinThenKick(String player, String command, Pattern answer) implements Step {}

    /**
     * A {@code watcher} joins and stays; then {@code joiner} joins and leaves while the watcher
     * keeps listening. The observations are every system chat line the joiner heard on joining,
     * every line the watcher heard when it joined itself, when the joiner joined, and after the
     * joiner left, each in order. Keep-alives are answered; nothing else is filtered.
     */
    public record JoinWatched(String watcher, String joiner) implements Step {}

    /** One line a client types, and the chat texts that must come back after it. */
    public record ClientCommand(String line, List<String> expectedChat) {
        public ClientCommand {
            expectedChat = List.copyOf(expectedChat);
        }

        /** {@code line} is typed without the leading slash. */
        public static ClientCommand of(String line, String... expectedChat) {
            return new ClientCommand(line, List.of(expectedChat));
        }
    }

    /**
     * Joins as {@code player}, keeps the connection and sends each command as a chat-box line (the
     * {@code chat_command} packet), waiting after each for its expected system chat. The
     * observations are the join and, per command, whether each expected text arrived.
     */
    public record JoinThenCommands(String player, List<ClientCommand> commands) implements Step {
        public JoinThenCommands {
            commands = List.copyOf(commands);
        }
    }

    /**
     * Waits for a file below the server directory (a plugin data file) whose content contains a
     * match of {@code content}. The observation is the matched text.
     */
    public record AwaitFile(String relativePath, Pattern content) implements Step {}

    /**
     * What a {@link Client} step does: talks to the running server with as many protocol clients as
     * it needs and returns one text per observation, in order.
     */
    @FunctionalInterface
    public interface ClientAction {
        java.util.List<String> run(int port) throws Exception;
    }

    /**
     * A scenario with its own clients (for example two players that watch each other). Each line
     * the action returns becomes the observation {@code label + ": " + line}; an exception becomes
     * a missing observation, so the report shows it instead of the run aborting.
     */
    public record Client(String label, ClientAction action) implements Step {}

    /**
     * Joins as {@code player} and keeps the client connected, reading in the background, while the
     * later steps run (console commands included), until {@link Restart} or the end of the script.
     */
    public record Hold(String player) implements Step {}

    /**
     * The held {@code player} types {@code line} (no slash) in the chat box; each expected text
     * must arrive afterwards as system chat to that player.
     */
    public record Type(String player, String line, List<String> expectedChat) implements Step {
        public Type {
            expectedChat = List.copyOf(expectedChat);
        }
    }

    /** Sends the client settings of a held {@code player} with this language, mid-session. */
    public record Language(String player, String code) implements Step {}

    /**
     * Disconnects the held clients, stops the server through the console and starts it again on the
     * same directory. The observation is the exit code of the first stop.
     */
    public record Restart() implements Step {}

    /** Stops the server through the console; the observation is the exit code. */
    public record Stop() implements Step {}

    /**
     * Records every console line so far whose message matches, in order, one observation each. For
     * a scenario with many reports, after the step that saw it finish.
     */
    public record CollectConsole(Pattern pattern) implements Step {}

    public static Builder named(String name) {
        return new Builder(name);
    }

    /** Fluent construction. */
    public static final class Builder {
        private final String name;
        private final List<Path> plugins = new ArrayList<>();
        private final List<Step> steps = new ArrayList<>();
        private final Map<String, String> files = new LinkedHashMap<>();
        private final List<Prepare> prepares = new ArrayList<>();

        private Builder(String name) {
            this.name = name;
        }

        public Builder plugin(Path jar) {
            plugins.add(jar);
            return this;
        }

        /**
         * Seeds a file below the server directory before the server starts and after its warm-up
         * boot, such as a plugin's {@code config.yml} that switches off update checks.
         */
        public Builder file(String relativePath, String content) {
            files.put(relativePath, content);
            return this;
        }

        /** Runs {@code prepare} on the server directory before the server starts. */
        public Builder prepare(Prepare prepare) {
            prepares.add(prepare);
            return this;
        }

        public Builder awaitConsole(String label, String regex) {
            steps.add(new AwaitConsole(label, Pattern.compile(regex)));
            return this;
        }

        public Builder collectConsole(String regex) {
            steps.add(new CollectConsole(Pattern.compile(regex)));
            return this;
        }

        public Builder console(String command, String answerRegex) {
            steps.add(new Console(command, Pattern.compile(answerRegex)));
            return this;
        }

        public Builder consoleUntil(String command, String answerRegex, String notYetRegex) {
            steps.add(
                    new ConsoleUntil(
                            command, Pattern.compile(answerRegex), Pattern.compile(notYetRegex)));
            return this;
        }

        public Builder join(String player, String... expectedChat) {
            steps.add(new Join(player, List.of(expectedChat)));
            return this;
        }

        /**
         * Joins and stays connected until every expected text arrived or {@code timeout} passed:
         * for scenarios that act as the player for a while (the connection closes after the last
         * expected text).
         */
        public Builder joinAndStay(
                String player, java.time.Duration timeout, String... expectedChat) {
            steps.add(new Join(player, List.of(expectedChat), timeout));
            return this;
        }

        public Builder joinRefused(String player) {
            steps.add(new JoinRefused(player));
            return this;
        }

        /**
         * {@link #joinAndStay} with a client that confirms teleports and walks on a {@link
         * #WALK_CUE}, sending real movement packets.
         */
        public Builder joinAndWalk(
                String player, java.time.Duration timeout, String... expectedChat) {
            steps.add(new Join(player, List.of(expectedChat), timeout, true));
            return this;
        }

        public Builder joinThenKick(String player, String command, String answerRegex) {
            steps.add(new JoinThenKick(player, command, Pattern.compile(answerRegex)));
            return this;
        }

        public Builder joinWatched(String watcher, String joiner) {
            steps.add(new JoinWatched(watcher, joiner));
            return this;
        }

        public Builder joinThenCommands(String player, ClientCommand... commands) {
            steps.add(new JoinThenCommands(player, List.of(commands)));
            return this;
        }

        public Builder client(String label, ClientAction action) {
            steps.add(new Client(label, action));
            return this;
        }

        public Builder awaitFile(String relativePath, String contentRegex) {
            steps.add(new AwaitFile(relativePath, Pattern.compile(contentRegex)));
            return this;
        }

        public Builder hold(String player) {
            steps.add(new Hold(player));
            return this;
        }

        public Builder type(String player, String line, String... expectedChat) {
            steps.add(new Type(player, line, List.of(expectedChat)));
            return this;
        }

        public Builder language(String player, String code) {
            steps.add(new Language(player, code));
            return this;
        }

        public Builder restart() {
            steps.add(new Restart());
            return this;
        }

        public Builder stop() {
            steps.add(new Stop());
            return this;
        }

        public FixtureScript build() {
            return new FixtureScript(name, plugins, steps, files, prepares);
        }
    }
}

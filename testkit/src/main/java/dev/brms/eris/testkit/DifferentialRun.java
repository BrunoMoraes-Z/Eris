// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import dev.brms.eris.testkit.FixtureScript.AwaitConsole;
import dev.brms.eris.testkit.FixtureScript.AwaitFile;
import dev.brms.eris.testkit.FixtureScript.Client;
import dev.brms.eris.testkit.FixtureScript.Console;
import dev.brms.eris.testkit.FixtureScript.ConsoleUntil;
import dev.brms.eris.testkit.FixtureScript.Join;
import dev.brms.eris.testkit.FixtureScript.JoinRefused;
import dev.brms.eris.testkit.FixtureScript.JoinThenCommands;
import dev.brms.eris.testkit.FixtureScript.JoinThenKick;
import dev.brms.eris.testkit.FixtureScript.JoinWatched;
import dev.brms.eris.testkit.FixtureScript.Step;
import dev.brms.eris.testkit.FixtureScript.Stop;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;

/**
 * Runs one {@link FixtureScript} on the pinned Paper reference and on Eris (sequentially: both are
 * small vanilla servers, and sequential runs keep the memory low) and compares what was observed. A
 * step that does not happen within its timeout is recorded as {@code MISSING}, so the comparison
 * shows it instead of the run aborting half way.
 */
public final class DifferentialRun {

    private static final Duration READY_TIMEOUT = Duration.ofMinutes(10);
    private static final Duration STOP_TIMEOUT = Duration.ofMinutes(2);
    private static final Duration STEP_TIMEOUT = Duration.ofSeconds(30);

    /** The server a script runs on. */
    public enum Target {
        PAPER,
        ERIS
    }

    /** How a step ended. Anything but {@link #OBSERVED} means the scenario itself did not run. */
    public enum Status {
        OBSERVED,
        MISSING,
        REFUSED
    }

    /**
     * One step's outcome, rendered uniformly by {@link #text()}.
     *
     * @param description what was seen, or what was expected for a non-observed step
     */
    public record Observation(Status status, String description) {
        public static Observation observed(String description) {
            return new Observation(Status.OBSERVED, description);
        }

        public static Observation missing(String description) {
            return new Observation(Status.MISSING, description);
        }

        public static Observation refused(String description) {
            return new Observation(Status.REFUSED, description);
        }

        /** The line that is compared and reported. */
        public String text() {
            return status == Status.OBSERVED ? description : status + ": " + description;
        }
    }

    /**
     * What one server showed.
     *
     * @param target which server
     * @param observations one normalised line per step, in script order
     * @param exitCode the exit code after {@code stop}, or -1 when the script never stopped it
     */
    public record Observed(Target target, List<Observation> observations, int exitCode) {
        public Observed {
            observations = List.copyOf(observations);
        }
    }

    /**
     * The two runs and where they differ.
     *
     * @param differences one entry per step whose observation differs, empty when they match
     */
    public record Result(
            FixtureScript script, Observed reference, Observed eris, List<String> differences) {

        public boolean matches() {
            return differences.isEmpty();
        }

        /**
         * Every step that was missing or refused, on either server (a shared failure is no match).
         */
        public List<String> failures() {
            List<String> failures = new ArrayList<>();
            for (Observed side : List.of(reference, eris)) {
                for (Observation observation : side.observations()) {
                    if (observation.status() != Status.OBSERVED) {
                        failures.add(side.target() + " " + observation.text());
                    }
                }
            }
            return failures;
        }

        /**
         * Fails when any step did not happen on either server (both sides failing identically would
         * otherwise compare as equal) or when the two sides differ.
         */
        public void requireMatch() {
            List<String> problems = new ArrayList<>(failures());
            problems.addAll(differences);
            if (!problems.isEmpty()) {
                throw new AssertionError(
                        "Differential run '" + script.name() + "' failed: " + problems);
            }
        }

        /** A markdown report: both observation lists side by side and the differences. */
        public String markdown() {
            StringBuilder text = new StringBuilder();
            text.append("# Differential run: ").append(script.name()).append("\n\n");
            text.append("| step | Paper reference | Eris |\n|---|---|---|\n");
            int rows = Math.max(reference.observations().size(), eris.observations().size());
            for (int i = 0; i < rows; i++) {
                text.append("| ")
                        .append(i + 1)
                        .append(" | ")
                        .append(cell(reference.observations(), i))
                        .append(" | ")
                        .append(cell(eris.observations(), i))
                        .append(" |\n");
            }
            text.append("\n");
            if (differences.isEmpty()) {
                text.append("Result: no differences.\n");
            } else {
                text.append("Result: ").append(differences.size()).append(" difference(s).\n\n");
                differences.forEach(line -> text.append("- ").append(line).append('\n'));
            }
            return text.toString();
        }

        private static String cell(List<Observation> list, int index) {
            return (index < list.size() ? list.get(index).text() : "(none)").replace("|", "\\|");
        }
    }

    private DifferentialRun() {}

    /** Compares two observation lists step by step. */
    public static List<String> compare(Observed reference, Observed eris) {
        List<String> differences = new ArrayList<>();
        int rows = Math.max(reference.observations().size(), eris.observations().size());
        for (int i = 0; i < rows; i++) {
            String expected =
                    i < reference.observations().size()
                            ? reference.observations().get(i).text()
                            : "(none)";
            String actual =
                    i < eris.observations().size() ? eris.observations().get(i).text() : "(none)";
            if (!expected.equals(actual)) {
                differences.add(
                        "step " + (i + 1) + ": Paper '" + expected + "' vs Eris '" + actual + "'");
            }
        }
        return differences;
    }

    /** Runs the script on both servers and writes {@code differential-<name>.md} to the reports. */
    public static Result both(FixtureScript script) throws IOException, InterruptedException {
        Observed reference = run(script, Target.PAPER);
        Observed eris = run(script, Target.ERIS);
        return report(script, reference, eris);
    }

    private static Result report(FixtureScript script, Observed reference, Observed eris)
            throws IOException {
        Result result = new Result(script, reference, eris, compare(reference, eris));
        Path reports = Files.createDirectories(TestEnvironment.reportsDir());
        Files.writeString(
                reports.resolve("differential-" + script.name() + ".md"), result.markdown());
        return result;
    }

    /** Physical memory two servers of up to 4 GB each need next to everything else. */
    private static final long BOTH_AT_ONCE_BYTES = 10L << 30;

    /**
     * {@link #both}, with the two servers side by side when the machine has the memory for them
     * now, else one after the other. For scripts whose sides share nothing: each has its own
     * directory, port and client.
     */
    public static Result bothTogetherIfTheyFit(FixtureScript script)
            throws IOException, InterruptedException {
        long free =
                ((com.sun.management.OperatingSystemMXBean)
                                java.lang.management.ManagementFactory.getOperatingSystemMXBean())
                        .getFreeMemorySize();
        System.out.println(
                "Differential run '" + script.name() + "': free memory " + (free >> 20) + " MB");
        if (free < BOTH_AT_ONCE_BYTES) {
            return both(script);
        }
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var reference = pool.submit(() -> run(script, Target.PAPER));
            var eris = pool.submit(() -> run(script, Target.ERIS));
            try {
                return report(script, reference.get(), eris.get());
            } catch (java.util.concurrent.ExecutionException e) {
                throw new IllegalStateException("A side of the run failed", e.getCause());
            }
        }
    }

    /**
     * Prepares a server of the given kind with the plugins installed, runs the script, stops it.
     */
    public static Observed run(FixtureScript script, Target target)
            throws IOException, InterruptedException {
        return run(script, target, List.of());
    }

    /** {@link #run(FixtureScript, Target)} with JVM arguments added to the server's. */
    public static Observed run(FixtureScript script, Target target, List<String> jvmArgs)
            throws IOException, InterruptedException {
        int port = TestEnvironment.freePort();
        String name =
                "diff-" + script.name() + "-" + target.name().toLowerCase(java.util.Locale.ROOT);
        Path directory;
        List<String> command;
        if (target == Target.PAPER) {
            PaperReference paper = PaperReference.pinned();
            directory = paper.newServer(name, Map.of("server-port", Integer.toString(port)));
            command = withJvmArgs(paper.command(), jvmArgs);
            warmUp(directory, command);
        } else {
            directory =
                    TestEnvironment.newServer(name, Map.of("server-port", Integer.toString(port)));
            TestEnvironment.warmUp(directory, LaunchMode.ERIS, READY_TIMEOUT, jvmArgs);
            command =
                    new ServerLaunch(
                                    directory,
                                    LaunchMode.ERIS,
                                    TestEnvironment.java(),
                                    TestEnvironment.erisJar(),
                                    TestEnvironment.baseJvmArgs(),
                                    List.of(),
                                    "differential")
                            .command();
            command = withJvmArgs(command, jvmArgs);
        }
        // The plugins go in after the warm-up so first-boot output and the world are the same.
        Path plugins = Files.createDirectories(directory.resolve("plugins"));
        for (Path jar : script.plugins()) {
            Files.copy(jar, plugins.resolve(jar.getFileName()));
        }
        for (Map.Entry<String, String> file : script.files().entrySet()) {
            Path seeded = directory.resolve(file.getKey()).normalize();
            if (!seeded.startsWith(directory)) {
                throw new IllegalArgumentException("Seeded file escapes the server: " + seeded);
            }
            Files.createDirectories(seeded.getParent());
            Files.writeString(seeded, file.getValue());
        }
        for (FixtureScript.Prepare prepare : script.prepares()) {
            prepare.apply(target, directory);
        }
        List<Observation> observations = new ArrayList<>();
        int exit = -1;
        int boot = 1;
        Map<String, HeldClient> held = new java.util.LinkedHashMap<>();
        ServerProcess server = ServerProcess.start(directory, command, "differential");
        try {
            server.awaitDone(READY_TIMEOUT);
            for (Step step : script.steps()) {
                if (step instanceof Stop) {
                    leave(held);
                    exit = server.stop(STOP_TIMEOUT);
                    observations.add(Observation.observed("stop: exit " + exit));
                } else if (step instanceof FixtureScript.Restart) {
                    leave(held);
                    observations.add(
                            Observation.observed("restart: exit " + server.stop(STOP_TIMEOUT)));
                    server.close();
                    server = ServerProcess.start(directory, command, "differential-" + ++boot);
                    server.awaitDone(READY_TIMEOUT);
                } else if (step instanceof FixtureScript.Hold hold) {
                    observations.add(hold(hold.player(), port, held));
                } else if (step instanceof FixtureScript.Type type) {
                    observations.addAll(type(type, held));
                } else if (step instanceof FixtureScript.Language language) {
                    held.get(language.player()).client.sendClientInformation(language.code());
                    observations.add(
                            Observation.observed(
                                    "language " + language.player() + ": " + language.code()));
                } else {
                    observations.addAll(execute(step, server, directory, port));
                }
            }
            leave(held);
            if (exit < 0) {
                exit = server.stop(STOP_TIMEOUT);
            }
        } finally {
            leave(held);
            server.close();
        }
        return new Observed(target, observations, exit);
    }

    private static List<String> withJvmArgs(List<String> command, List<String> jvmArgs) {
        List<String> result = new ArrayList<>(command);
        result.addAll(1, jvmArgs);
        return result;
    }

    /** A client that stays connected and collects its system chat on a background thread. */
    private static final class HeldClient {
        private final MinimalClient client;
        private final List<String> chat = new ArrayList<>();
        private Thread reader;

        private HeldClient(MinimalClient client) {
            this.client = client;
        }

        private void start(String player) {
            reader =
                    new Thread(
                            () -> {
                                try {
                                    client.pump(text -> {
                                        synchronized (chat) {
                                            chat.add(text);
                                            chat.notifyAll();
                                        }
                                    });
                                } catch (IOException | java.util.zip.DataFormatException end) {
                                    // Closed by leave() or by the server.
                                }
                            },
                            "testkit-client-" + player);
            reader.setDaemon(true);
            reader.start();
        }

        private int mark() {
            synchronized (chat) {
                return chat.size();
            }
        }

        private boolean await(int from, String text) throws InterruptedException {
            long deadline = System.nanoTime() + STEP_TIMEOUT.toNanos();
            synchronized (chat) {
                while (chat.subList(from, chat.size()).stream().noneMatch(c -> c.contains(text))) {
                    long remaining = (deadline - System.nanoTime()) / 1_000_000;
                    if (remaining <= 0) {
                        return false;
                    }
                    chat.wait(remaining);
                }
                return true;
            }
        }
    }

    private static Observation hold(String player, int port, Map<String, HeldClient> held)
            throws IOException, InterruptedException {
        IOException last = null;
        for (int attempt = 0; attempt < 20; attempt++) {
            MinimalClient client = null;
            try {
                client = MinimalClient.connect("127.0.0.1", port, Duration.ofSeconds(20));
                MinimalClient.JoinResult result = client.join("127.0.0.1", port, player);
                if (!result.joined()) {
                    client.close();
                    return Observation.refused("join " + player + ": " + result.disconnectReason());
                }
                HeldClient holding = new HeldClient(client);
                holding.start(player);
                held.put(player, holding);
                return Observation.observed("join " + player + ": joined");
            } catch (IOException | java.util.zip.DataFormatException e) {
                if (client != null) {
                    client.close();
                }
                last = e instanceof IOException io ? io : new IOException(e);
                Thread.sleep(250);
            }
        }
        throw last;
    }

    private static List<Observation> type(FixtureScript.Type type, Map<String, HeldClient> held)
            throws IOException, InterruptedException {
        HeldClient holding = held.get(type.player());
        int mark = holding.mark();
        holding.client.sendChatCommand(type.line());
        List<Observation> observations = new ArrayList<>();
        boolean all = true;
        for (String expected : type.expectedChat()) {
            String what = "chat " + type.player() + " after /" + type.line() + ": " + expected;
            boolean seen = holding.await(mark, expected);
            all &= seen;
            observations.add(seen ? Observation.observed(what) : Observation.missing(what));
        }
        if (!all) {
            synchronized (holding.chat) {
                System.out.println(
                        "heard by "
                                + type.player()
                                + " after /"
                                + type.line()
                                + ": "
                                + holding.chat.subList(mark, holding.chat.size()));
            }
        }
        return observations;
    }

    private static void leave(Map<String, HeldClient> held)
            throws IOException, InterruptedException {
        for (HeldClient holding : held.values()) {
            try {
                holding.client.hangUp();
                holding.reader.join(5_000);
            } finally {
                holding.client.close();
            }
        }
        held.clear();
    }

    private static void warmUp(Path directory, List<String> command)
            throws IOException, InterruptedException {
        try (ServerProcess server = ServerProcess.start(directory, command, "warmup")) {
            server.awaitDone(READY_TIMEOUT);
            int exit = server.stop(STOP_TIMEOUT);
            if (exit != 0) {
                throw new IllegalStateException("Paper warm-up boot exited with " + exit);
            }
        }
    }

    private static List<Observation> execute(
            Step step, ServerProcess server, Path directory, int port)
            throws IOException, InterruptedException {
        return switch (step) {
            case AwaitConsole await -> {
                yield List.of(
                        consoleMatch(
                                server,
                                0,
                                await.pattern(),
                                "console " + await.label(),
                                "console: "));
            }
            case FixtureScript.CollectConsole collect ->
                    server.lines().stream()
                            .map(line -> ConsoleLine.message(line).orElse(""))
                            .filter(message -> collect.pattern().matcher(message).find())
                            .map(message -> Observation.observed("console: " + message))
                            .toList();
            case Console console -> {
                int mark = server.mark();
                server.send(console.command());
                yield List.of(
                        consoleMatch(
                                server,
                                mark,
                                console.answer(),
                                "command " + console.command(),
                                "command " + console.command() + ": "));
            }
            case ConsoleUntil until -> List.of(consoleUntil(until, server));
            case Join join -> join(join, server, port);
            case JoinRefused refused -> joinRefused(refused, port);
            case JoinThenKick kick -> joinThenKick(kick, server, port);
            case JoinThenCommands commands -> joinThenCommands(commands, port);
            case JoinWatched watched -> joinWatched(watched, port);
            case AwaitFile file -> List.of(awaitFile(file, directory));
            case Client client -> client(client, port);
            case Stop stop -> List.of();
            case FixtureScript.Restart restart -> List.of();
            case FixtureScript.Hold hold -> List.of();
            case FixtureScript.Type type -> List.of();
            case FixtureScript.Language language -> List.of();
        };
    }

    private static Observation consoleUntil(ConsoleUntil until, ServerProcess server)
            throws IOException, InterruptedException {
        String what = "command " + until.command();
        long deadline = System.nanoTime() + STEP_TIMEOUT.toNanos();
        while (System.nanoTime() < deadline) {
            int mark = server.mark();
            server.send(until.command());
            Observation seen =
                    consoleMatch(
                            server,
                            mark,
                            java.util.regex.Pattern.compile(
                                    until.answer().pattern() + "|" + until.notYet().pattern()),
                            what,
                            what + ": ");
            if (seen.status() != Status.OBSERVED) {
                return seen;
            }
            String text = seen.text().substring((what + ": ").length());
            if (until.answer().matcher(text).find()) {
                return seen;
            }
            Thread.sleep(100);
        }
        return Observation.missing(what + ": " + until.answer().pattern());
    }

    private static Observation consoleMatch(
            ServerProcess server,
            int from,
            java.util.regex.Pattern pattern,
            String what,
            String prefix)
            throws InterruptedException {
        try {
            String raw =
                    server.awaitLine(
                            from,
                            line ->
                                    ConsoleLine.message(line)
                                            .map(message -> pattern.matcher(message).find())
                                            .orElse(false),
                            STEP_TIMEOUT);
            Matcher matcher = pattern.matcher(ConsoleLine.message(raw).orElseThrow());
            matcher.find();
            return Observation.observed(prefix + matcher.group());
        } catch (IllegalStateException e) {
            return Observation.missing(what + " within " + STEP_TIMEOUT.toSeconds() + "s");
        }
    }

    private static List<Observation> join(Join join, ServerProcess server, int port)
            throws IOException, InterruptedException {
        List<Observation> observations = new ArrayList<>();
        IOException last = null;
        // A ping or login that lands between "Done" and the server status being built is closed;
        // the join is retried like ClientJoinTest retries the status.
        for (int attempt = 0; attempt < 20; attempt++) {
            try (MinimalClient client =
                    MinimalClient.connect("127.0.0.1", port, Duration.ofSeconds(20))) {
                MinimalClient.JoinResult result = client.join("127.0.0.1", port, join.player());
                observations.add(
                        result.joined()
                                ? Observation.observed("join " + join.player() + ": joined")
                                : Observation.refused(
                                        "join "
                                                + join.player()
                                                + ": "
                                                + result.disconnectReason()));
                if (result.joined()) {
                    Duration window = join.timeout() == null ? STEP_TIMEOUT : join.timeout();
                    List<String> chat =
                            join.walking()
                                    ? client.play(
                                            join.expectedChat(), window, text -> cue(text, server))
                                    : client.collectChat(join.expectedChat(), window);
                    for (String expected : join.expectedChat()) {
                        boolean seen = chat.stream().anyMatch(text -> text.contains(expected));
                        String what = "chat " + join.player() + ": " + expected;
                        observations.add(
                                seen ? Observation.observed(what) : Observation.missing(what));
                    }
                    if (join.walking()) {
                        // What the plugins told the real player while it walked, in order: the
                        // fixture's own cues are not part of it.
                        chat.stream()
                                .filter(text -> !text.startsWith("wg: "))
                                // Counted apart below, so that a difference in it cannot shift
                                // the rows that follow.
                                .filter(text -> !text.startsWith("<multiplayer.player.joined"))
                                .forEach(text ->
                                        observations.add(
                                                Observation.observed(
                                                        "heard by "
                                                                + join.player()
                                                                + ": "
                                                                + text)));
                        long joined =
                                chat.stream()
                                        .filter(text ->
                                                text.startsWith("<multiplayer.player.joined"))
                                        .count();
                        observations.add(
                                Observation.observed("console: wg: join message heard=" + joined));
                    }
                }
                return observations;
            } catch (IOException | java.util.zip.DataFormatException e) {
                last = e instanceof IOException io ? io : new IOException(e);
                Thread.sleep(250);
            }
        }
        throw last;
    }

    private static List<Observation> client(Client step, int port) {
        List<Observation> observations = new ArrayList<>();
        try {
            for (String line : step.action().run(port)) {
                observations.add(Observation.observed(step.label() + ": " + line));
            }
        } catch (Exception e) {
            observations.add(Observation.missing(step.label() + " failed with " + e));
        }
        return observations;
    }

    /** The walk a chat text asks for, or null (see {@link FixtureScript#WALK_CUE}). */
    private static MinimalClient.Walk cue(String text, ServerProcess server) {
        Matcher console = FixtureScript.CONSOLE_CUE.matcher(text);
        if (console.find()) {
            try {
                server.send(console.group(1));
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            return null;
        }
        Matcher fall = FixtureScript.FALL_CUE.matcher(text);
        if (fall.find()) {
            return MinimalClient.Walk.fall(Double.parseDouble(fall.group(1)));
        }
        if (FixtureScript.RESPAWN_CUE.matcher(text).find()) {
            return MinimalClient.Walk.pressRespawn();
        }
        Matcher shiftClick = FixtureScript.SHIFT_CLICK_CUE.matcher(text);
        if (shiftClick.find()) {
            return MinimalClient.Walk.shiftClick(Integer.parseInt(shiftClick.group(1)));
        }
        Matcher window = FixtureScript.WINDOW_CLICK_CUE.matcher(text);
        if (window.find()) {
            return MinimalClient.Walk.windowClick(
                    Integer.parseInt(window.group(1)),
                    Integer.parseInt(window.group(2)),
                    Integer.parseInt(window.group(3)),
                    Integer.parseInt(window.group(4)));
        }
        Matcher close = FixtureScript.CLOSE_WINDOW_CUE.matcher(text);
        if (close.find()) {
            return MinimalClient.Walk.closeWindow(Integer.parseInt(close.group(1)));
        }
        Matcher creative = FixtureScript.CREATIVE_CLEAR_CUE.matcher(text);
        if (creative.find()) {
            return MinimalClient.Walk.creativeClear(Integer.parseInt(creative.group(1)));
        }
        Matcher clickSlot = FixtureScript.CLICK_SLOT_CUE.matcher(text);
        if (clickSlot.find()) {
            return MinimalClient.Walk.clickSlot(
                    Integer.parseInt(clickSlot.group(1)),
                    Integer.parseInt(clickSlot.group(2)),
                    Integer.parseInt(clickSlot.group(3)));
        }
        Matcher dig = FixtureScript.DIG_CUE.matcher(text);
        if (dig.find()) {
            return MinimalClient.Walk.dig(
                    Integer.parseInt(dig.group(1)),
                    Integer.parseInt(dig.group(2)),
                    Integer.parseInt(dig.group(3)));
        }
        Matcher use = FixtureScript.USE_CUE.matcher(text);
        if (use.find()) {
            return MinimalClient.Walk.use(
                    Integer.parseInt(use.group(1)),
                    Integer.parseInt(use.group(2)),
                    Integer.parseInt(use.group(3)),
                    Integer.parseInt(use.group(4)),
                    use.group(5) != null);
        }
        Matcher bucket = FixtureScript.BUCKET_CUE.matcher(text);
        if (bucket.find()) {
            return MinimalClient.Walk.useItem(
                    Integer.parseInt(bucket.group(1)),
                    Integer.parseInt(bucket.group(2)),
                    Integer.parseInt(bucket.group(3)),
                    Integer.parseInt(bucket.group(4)),
                    bucket.group(5).equals("off"),
                    Float.parseFloat(bucket.group(6)),
                    Float.parseFloat(bucket.group(7)));
        }
        Matcher sign = FixtureScript.SIGN_CUE.matcher(text);
        if (sign.find()) {
            return MinimalClient.Walk.sign(
                    Integer.parseInt(sign.group(1)),
                    Integer.parseInt(sign.group(2)),
                    Integer.parseInt(sign.group(3)),
                    sign.group(4).split("\\|", -1));
        }
        Matcher drive = FixtureScript.DRIVE_CUE.matcher(text);
        if (drive.find()) {
            return MinimalClient.Walk.drive(
                    Double.parseDouble(drive.group(1)),
                    Double.parseDouble(drive.group(2)),
                    Double.parseDouble(drive.group(3)),
                    Double.parseDouble(drive.group(4)),
                    Double.parseDouble(drive.group(5)));
        }
        Matcher button = FixtureScript.BUTTON_CUE.matcher(text);
        if (button.find()) {
            return MinimalClient.Walk.button(
                    Integer.parseInt(button.group(1)), Integer.parseInt(button.group(2)));
        }
        Matcher packet = FixtureScript.PACKET_CUE.matcher(text);
        if (packet.find()) {
            return MinimalClient.Walk.packet(
                    Integer.parseInt(packet.group(1)),
                    java.util.HexFormat.of().parseHex(packet.group(2)));
        }
        Matcher trade = FixtureScript.TRADE_CUE.matcher(text);
        if (trade.find()) {
            return MinimalClient.Walk.trade(Integer.parseInt(trade.group(1)));
        }
        Matcher attack = FixtureScript.ATTACK_CUE.matcher(text);
        if (attack.find()) {
            return MinimalClient.Walk.attack(
                    Integer.parseInt(attack.group(1)), Integer.parseInt(attack.group(2)));
        }
        Matcher click = FixtureScript.CLICK_CUE.matcher(text);
        if (click.find()) {
            return MinimalClient.Walk.attack(Integer.parseInt(click.group(1)), 0);
        }
        Matcher shoot = FixtureScript.SHOOT_CUE.matcher(text);
        if (shoot.find()) {
            return MinimalClient.Walk.shoot(
                    Float.parseFloat(shoot.group(1)), Float.parseFloat(shoot.group(2)));
        }
        Matcher matcher = FixtureScript.WALK_CUE.matcher(text);
        return matcher.find()
                ? new MinimalClient.Walk(
                        Double.parseDouble(matcher.group(1)),
                        Double.parseDouble(matcher.group(2)),
                        matcher.group(3))
                : null;
    }

    private static List<Observation> joinThenKick(JoinThenKick step, ServerProcess server, int port)
            throws IOException, InterruptedException {
        IOException last = null;
        for (int attempt = 0; attempt < 20; attempt++) {
            try (MinimalClient client =
                    MinimalClient.connect("127.0.0.1", port, Duration.ofSeconds(20))) {
                MinimalClient.JoinResult result = client.join("127.0.0.1", port, step.player());
                if (!result.joined()) {
                    return List.of(
                            Observation.refused(
                                    "join " + step.player() + ": " + result.disconnectReason()));
                }
                List<Observation> observations = new ArrayList<>();
                observations.add(Observation.observed("join " + step.player() + ": joined"));
                int mark = server.mark();
                server.send(step.command());
                observations.add(
                        consoleMatch(
                                server,
                                mark,
                                step.answer(),
                                "command " + step.command(),
                                "command " + step.command() + ": "));
                observations.add(
                        Observation.observed(
                                "kicked "
                                        + step.player()
                                        + ": "
                                        + client.awaitDisconnect(STEP_TIMEOUT)));
                return observations;
            } catch (IOException | java.util.zip.DataFormatException e) {
                last = e instanceof IOException io ? io : new IOException(e);
                Thread.sleep(250);
            }
        }
        throw last;
    }

    /** How long a client listens for a line that may never come (a nulled message). */
    private static final Duration QUIET = Duration.ofSeconds(3);

    private static List<Observation> joinWatched(JoinWatched step, int port)
            throws IOException, InterruptedException {
        IOException last = null;
        for (int attempt = 0; attempt < 20; attempt++) {
            try (MinimalClient watcher =
                    MinimalClient.connect("127.0.0.1", port, Duration.ofSeconds(20))) {
                MinimalClient.JoinResult first = watcher.join("127.0.0.1", port, step.watcher());
                if (!first.joined()) {
                    return List.of(
                            Observation.refused(
                                    "join " + step.watcher() + ": " + first.disconnectReason()));
                }
                List<Observation> observations = new ArrayList<>();
                observations.add(Observation.observed("join " + step.watcher() + ": joined"));
                heard(
                        observations,
                        step.watcher() + " heard on its own join",
                        watcher.listen(QUIET));
                try (MinimalClient joiner =
                        MinimalClient.connect("127.0.0.1", port, Duration.ofSeconds(20))) {
                    MinimalClient.JoinResult second = joiner.join("127.0.0.1", port, step.joiner());
                    if (!second.joined()) {
                        observations.add(
                                Observation.refused(
                                        "join "
                                                + step.joiner()
                                                + ": "
                                                + second.disconnectReason()));
                        return observations;
                    }
                    observations.add(Observation.observed("join " + step.joiner() + ": joined"));
                    heard(observations, step.joiner() + " heard on joining", joiner.listen(QUIET));
                    heard(
                            observations,
                            step.watcher() + " heard while " + step.joiner() + " joined",
                            watcher.listen(QUIET));
                }
                heard(
                        observations,
                        step.watcher() + " heard after " + step.joiner() + " left",
                        watcher.listen(QUIET));
                return observations;
            } catch (IOException | java.util.zip.DataFormatException e) {
                last = e instanceof IOException io ? io : new IOException(e);
                Thread.sleep(250);
            }
        }
        throw last;
    }

    private static void heard(List<Observation> observations, String who, List<String> chat) {
        observations.add(Observation.observed(who + ": " + (chat.isEmpty() ? "(nothing)" : chat)));
    }

    private static List<Observation> joinThenCommands(JoinThenCommands step, int port)
            throws IOException, InterruptedException {
        IOException last = null;
        for (int attempt = 0; attempt < 20; attempt++) {
            try (MinimalClient client =
                    MinimalClient.connect("127.0.0.1", port, Duration.ofSeconds(20))) {
                MinimalClient.JoinResult result = client.join("127.0.0.1", port, step.player());
                if (!result.joined()) {
                    return List.of(
                            Observation.refused(
                                    "join " + step.player() + ": " + result.disconnectReason()));
                }
                List<Observation> observations = new ArrayList<>();
                observations.add(Observation.observed("join " + step.player() + ": joined"));
                for (FixtureScript.ClientCommand command : step.commands()) {
                    client.sendChatCommand(command.line());
                    List<String> chat = client.collectChat(command.expectedChat(), STEP_TIMEOUT);
                    for (String expected : command.expectedChat()) {
                        boolean seen = chat.stream().anyMatch(text -> text.contains(expected));
                        String what =
                                "chat "
                                        + step.player()
                                        + " after /"
                                        + command.line()
                                        + ": "
                                        + expected;
                        observations.add(
                                seen ? Observation.observed(what) : Observation.missing(what));
                    }
                }
                return observations;
            } catch (IOException | java.util.zip.DataFormatException e) {
                last = e instanceof IOException io ? io : new IOException(e);
                Thread.sleep(250);
            }
        }
        throw last;
    }

    private static List<Observation> joinRefused(JoinRefused step, int port)
            throws IOException, InterruptedException {
        IOException last = null;
        for (int attempt = 0; attempt < 20; attempt++) {
            try (MinimalClient client =
                    MinimalClient.connect("127.0.0.1", port, Duration.ofSeconds(20))) {
                MinimalClient.JoinResult result = client.join("127.0.0.1", port, step.player());
                return List.of(
                        result.joined()
                                ? Observation.missing(step.player() + " was refused, but joined")
                                : Observation.observed(
                                        "refused "
                                                + step.player()
                                                + ": "
                                                + result.disconnectReason()));
            } catch (IOException | java.util.zip.DataFormatException e) {
                last = e instanceof IOException io ? io : new IOException(e);
                Thread.sleep(250);
            }
        }
        throw last;
    }

    private static Observation awaitFile(FixtureScript.AwaitFile file, Path directory)
            throws IOException, InterruptedException {
        Path path = directory.resolve(file.relativePath());
        long deadline = System.nanoTime() + STEP_TIMEOUT.toNanos();
        while (true) {
            if (Files.isRegularFile(path)) {
                Matcher matcher = file.content().matcher(Files.readString(path));
                if (matcher.find()) {
                    return Observation.observed(
                            "file " + file.relativePath() + ": " + matcher.group());
                }
            }
            if (System.nanoTime() > deadline) {
                return Observation.missing(
                        "file "
                                + file.relativePath()
                                + " within "
                                + STEP_TIMEOUT.toSeconds()
                                + "s");
            }
            Thread.sleep(200);
        }
    }
}

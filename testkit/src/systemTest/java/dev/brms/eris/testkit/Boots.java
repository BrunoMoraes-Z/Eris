// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Shared helpers of the system tests. */
final class Boots {

    static final Duration READY_TIMEOUT = Duration.ofMinutes(10);
    static final Duration STOP_TIMEOUT = Duration.ofMinutes(2);

    private Boots() {}

    /**
     * The outcome of one boot.
     *
     * @param mode how it was booted
     * @param lines every output line
     * @param entries the parsed log
     * @param exitCode the process exit code after {@code stop}
     * @param bootTime process start to {@code Done}
     * @param answers the first matching line for each command sent after the boot
     */
    record Boot(
            LaunchMode mode,
            List<String> lines,
            List<LogEntry> entries,
            int exitCode,
            Duration bootTime,
            List<String> answers) {}

    /** A console command and the predicate that recognises its answer. */
    record Command(String text, Predicate<String> answer) {}

    static ServerLaunch launch(
            Path directory, LaunchMode mode, String name, List<String> extraJvmArgs) {
        List<String> jvmArgs = new ArrayList<>(TestEnvironment.baseJvmArgs());
        jvmArgs.addAll(extraJvmArgs);
        return new ServerLaunch(
                directory,
                mode,
                TestEnvironment.java(),
                TestEnvironment.erisJar(),
                jvmArgs,
                List.of(),
                name);
    }

    /** Boots, sends the commands, stops, and returns everything observed. */
    static Boot boot(
            Path directory,
            LaunchMode mode,
            String name,
            List<String> extraJvmArgs,
            List<Command> commands)
            throws IOException, InterruptedException {
        try (ServerProcess server =
                ServerProcess.start(launch(directory, mode, name, extraJvmArgs))) {
            Duration bootTime = server.awaitDone(READY_TIMEOUT);
            List<String> answers = new ArrayList<>();
            for (Command command : commands) {
                answers.add(
                        command.text()
                                + " -> "
                                + server.command(
                                        command.text(), command.answer(), Duration.ofSeconds(30)));
            }
            int exit = server.stop(STOP_TIMEOUT);
            // The answers to our own commands exist only in the run that sent them; they are
            // returned separately and left out of the log that is compared.
            List<String> lines = server.lines();
            for (String answer : answers) {
                lines.remove(answer.substring(answer.indexOf(" -> ") + 4));
            }
            return new Boot(mode, lines, LogParser.parse(lines), exit, bootTime, answers);
        }
    }

    static Boot boot(Path directory, LaunchMode mode, String name)
            throws IOException, InterruptedException {
        return boot(directory, mode, name, List.of(), List.of());
    }

    /** A prepared directory for one mode: copy of the base, optional mods, warm-up boot. */
    static Path prepared(String name, LaunchMode mode, boolean withMods)
            throws IOException, InterruptedException {
        Path dir =
                TestEnvironment.newServer(
                        name + "-" + mode.name().toLowerCase(java.util.Locale.ROOT), Map.of());
        if (withMods) {
            ModFixtures.stressSet()
                    .install(TestEnvironment.workRoot().resolve("cache/mods"), dir.resolve("mods"));
        }
        TestEnvironment.warmUp(dir, mode, READY_TIMEOUT);
        return dir;
    }

    /** A prepared directory for Eris with the product default, the bundled spark on (ADR-021). */
    static Path preparedSpark(String name) throws IOException, InterruptedException {
        Path dir = TestEnvironment.newServer(name, Map.of(), true);
        TestEnvironment.warmUp(dir, LaunchMode.ERIS, READY_TIMEOUT);
        return dir;
    }

    /**
     * Boots the same runtime in every mode, each in its own directory warmed up in that mode, so
     * that no mode inherits world data written by another. Commands are sent in Eris mode only.
     */
    static Map<LaunchMode, Boot> threeWay(
            String name, boolean withMods, List<String> jvmArgs, List<Command> erisCommands)
            throws IOException, InterruptedException {
        Map<LaunchMode, Boot> boots = new EnumMap<>(LaunchMode.class);
        for (LaunchMode mode : LaunchMode.values()) {
            Path dir = prepared(name, mode, withMods);
            List<Command> commands = mode == LaunchMode.ERIS ? erisCommands : List.of();
            boots.put(
                    mode,
                    boot(
                            dir,
                            mode,
                            mode.name().toLowerCase(java.util.Locale.ROOT),
                            jvmArgs,
                            commands));
        }
        return boots;
    }
}

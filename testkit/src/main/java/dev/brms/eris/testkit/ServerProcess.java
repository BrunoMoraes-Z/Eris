// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/**
 * A server started as a child JVM: captures every output line, waits for readiness, sends console
 * commands and stops the server through the console. The harness uses a child process; the product
 * itself never does (ADR-002).
 */
public final class ServerProcess implements AutoCloseable {

    private static final String DONE_MARKER = "! For help, type \"help\"";

    private final ServerLaunch launch;
    private final Process process;
    private final BufferedWriter stdin;
    private final List<String> lines = new ArrayList<>();
    private final Object monitor = new Object();
    private final Thread reader;
    private final long startNanos = System.nanoTime();
    private final Path logFile;
    private volatile long doneNanos = -1;
    private boolean readerFinished;

    private ServerProcess(ServerLaunch launch, String name, Process process, Path logFile) {
        this.launch = launch;
        this.process = process;
        this.logFile = logFile;
        this.stdin =
                new BufferedWriter(
                        new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
        this.reader = new Thread(this::pump, "testkit-reader-" + name);
        this.reader.setDaemon(true);
        this.reader.start();
    }

    /** Starts the server; the clock for {@link #bootTime()} starts here. */
    public static ServerProcess start(ServerLaunch launch) throws IOException {
        Path logDir = launch.directory().resolve("test-logs");
        Files.createDirectories(logDir);
        Path logFile = logDir.resolve(launch.logName() + ".log");
        ProcessBuilder builder =
                new ProcessBuilder(launch.command())
                        .directory(launch.directory().toFile())
                        .redirectErrorStream(true);
        Process process = builder.start();
        return new ServerProcess(launch, launch.logName(), process, logFile);
    }

    /**
     * Starts an arbitrary server command (for example the Paper reference server of the
     * differential tests). {@link #launch()} is not available for such a process.
     *
     * @param directory working directory; the log is written under {@code test-logs} there
     * @param command the full command line
     * @param logName base name of the captured log
     */
    public static ServerProcess start(Path directory, List<String> command, String logName)
            throws IOException {
        Path logDir = directory.resolve("test-logs");
        Files.createDirectories(logDir);
        Path logFile = logDir.resolve(logName + ".log");
        Process process =
                new ProcessBuilder(command)
                        .directory(directory.toFile())
                        .redirectErrorStream(true)
                        .start();
        return new ServerProcess(null, logName, process, logFile);
    }

    private void pump() {
        try (BufferedReader in =
                        new BufferedReader(
                                new InputStreamReader(
                                        process.getInputStream(), StandardCharsets.UTF_8));
                BufferedWriter log = Files.newBufferedWriter(logFile, StandardCharsets.UTF_8)) {
            String line;
            while ((line = in.readLine()) != null) {
                log.write(line);
                log.newLine();
                log.flush();
                synchronized (monitor) {
                    lines.add(line);
                    if (doneNanos < 0 && line.contains(" Done (") && line.contains(DONE_MARKER)) {
                        doneNanos = System.nanoTime();
                    }
                    monitor.notifyAll();
                }
            }
        } catch (IOException e) {
            // The process ended or the log is not writable; waiters see the process state.
        } finally {
            synchronized (monitor) {
                readerFinished = true;
                monitor.notifyAll();
            }
        }
    }

    /** The launch description; fails for a process started from a raw command. */
    public ServerLaunch launch() {
        if (launch == null) {
            throw new IllegalStateException("Started from a raw command: no ServerLaunch");
        }
        return launch;
    }

    public Path logFile() {
        return logFile;
    }

    /** A copy of every line captured so far. */
    public List<String> lines() {
        synchronized (monitor) {
            return new ArrayList<>(lines);
        }
    }

    /**
     * Waits for the {@code Done (...)! For help} line.
     *
     * @return the time from {@link #start} to that line
     * @throws IllegalStateException when the server exits first or the timeout passes
     */
    public Duration awaitDone(Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        synchronized (monitor) {
            while (doneNanos < 0) {
                if (readerFinished) {
                    throw new IllegalStateException(
                            "The server exited before it was ready. Log: " + logFile);
                }
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    throw new IllegalStateException(
                            "The server was not ready after " + timeout + ". Log: " + logFile);
                }
                TimeUnit.NANOSECONDS.timedWait(monitor, remaining);
            }
        }
        return bootTime();
    }

    /** Time from process start to the {@code Done} line. */
    public Duration bootTime() {
        if (doneNanos < 0) {
            throw new IllegalStateException("The server is not ready yet");
        }
        return Duration.ofNanos(doneNanos - startNanos);
    }

    /** Sends one console command. */
    public void send(String command) throws IOException {
        stdin.write(command);
        stdin.newLine();
        stdin.flush();
    }

    /** Index to pass to {@link #awaitLine} so that only later output is considered. */
    public int mark() {
        synchronized (monitor) {
            return lines.size();
        }
    }

    /**
     * Waits for a line after {@code fromIndex} that matches.
     *
     * @return the matching line
     */
    public String awaitLine(int fromIndex, Predicate<String> match, Duration timeout)
            throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        int next = fromIndex;
        synchronized (monitor) {
            while (true) {
                while (next < lines.size()) {
                    String line = lines.get(next++);
                    if (match.test(line)) {
                        return line;
                    }
                }
                long remaining = deadline - System.nanoTime();
                if (readerFinished || remaining <= 0) {
                    throw new IllegalStateException(
                            "No matching line within " + timeout + ". Log: " + logFile);
                }
                TimeUnit.NANOSECONDS.timedWait(monitor, remaining);
            }
        }
    }

    /** Sends a command and returns the first later line that matches. */
    public String command(String command, Predicate<String> answer, Duration timeout)
            throws IOException, InterruptedException {
        int mark = mark();
        send(command);
        return awaitLine(mark, answer, timeout);
    }

    /** Stops through the console and returns the exit code; kills the process on timeout. */
    public int stop(Duration timeout) throws IOException, InterruptedException {
        if (process.isAlive()) {
            try {
                send("stop");
            } catch (IOException e) {
                // Already gone.
            }
        }
        if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
            Path dump = dumpThreads();
            process.destroyForcibly().waitFor();
            throw new IllegalStateException(
                    "The server did not stop within "
                            + timeout
                            + ". Log: "
                            + logFile
                            + (dump == null ? "" : ". Thread dump: " + dump));
        }
        reader.join(5000);
        return process.exitValue();
    }

    /**
     * Writes a thread dump of the still-running server next to its log, so a hang can be diagnosed
     * after the process is killed. Best effort: returns null when {@code jstack} is unavailable.
     */
    private Path dumpThreads() {
        try {
            String exe =
                    System.getProperty("os.name").startsWith("Windows") ? "jstack.exe" : "jstack";
            Path jstack = Path.of(System.getProperty("java.home"), "bin", exe);
            Path out = logFile.resolveSibling(logFile.getFileName() + ".threads.txt");
            Process dump =
                    new ProcessBuilder(jstack.toString(), Long.toString(process.pid()))
                            .redirectErrorStream(true)
                            .redirectOutput(out.toFile())
                            .start();
            if (!dump.waitFor(30, TimeUnit.SECONDS)) {
                dump.destroyForcibly();
            }
            return out;
        } catch (IOException | InterruptedException | RuntimeException e) {
            return null;
        }
    }

    /** The parsed log of this run. */
    public List<LogEntry> entries() {
        return LogParser.parse(lines());
    }

    @Override
    public void close() {
        if (process.isAlive()) {
            process.destroyForcibly();
        }
    }
}

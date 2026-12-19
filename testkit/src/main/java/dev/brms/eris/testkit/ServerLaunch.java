// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * What to start: a prepared server directory, how, and with which JVM arguments.
 *
 * @param directory the server directory (also the working directory of the child)
 * @param mode how to boot it
 * @param java the {@code java} executable
 * @param erisJar the distribution jar (used by the Eris modes)
 * @param jvmArgs JVM arguments placed before the main class or jar
 * @param serverArgs extra server arguments placed after {@code nogui}
 * @param logName base name of the captured log, written under {@code <directory>/test-logs}
 */
public record ServerLaunch(
        Path directory,
        LaunchMode mode,
        Path java,
        Path erisJar,
        List<String> jvmArgs,
        List<String> serverArgs,
        String logName) {

    public ServerLaunch {
        jvmArgs = List.copyOf(jvmArgs);
        serverArgs = List.copyOf(serverArgs);
    }

    /** The full command line. */
    public List<String> command() {
        List<String> command = new ArrayList<>();
        command.add(java.toString());
        command.addAll(jvmArgs);
        switch (mode) {
            case ERIS -> {
                command.add("-jar");
                command.add(erisJar.toString());
            }
            case ERIS_NO_PLATFORM -> {
                command.add("-jar");
                command.add(erisJar.toString());
                command.add("--eris-no-platform");
            }
            case OFFICIAL -> {
                command.add("@user_jvm_args.txt");
                command.add("@" + officialArgsFile());
            }
        }
        command.add("nogui");
        command.addAll(serverArgs);
        return command;
    }

    /** The installer-generated arguments file for this platform, relative to the directory. */
    private String officialArgsFile() {
        String name = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        String file = name.contains("win") ? "win_args.txt" : "unix_args.txt";
        Path versions = directory.resolve("libraries/net/neoforged/neoforge");
        try (Stream<Path> stream = Files.list(versions)) {
            Path version =
                    stream.filter(Files::isDirectory)
                            .findFirst()
                            .orElseThrow(() ->
                                    new IllegalStateException(
                                            "No NeoForge installed under " + versions));
            return "libraries/net/neoforged/neoforge/" + version.getFileName() + "/" + file;
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read " + versions, e);
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Compares two captured boot logs offline, for investigating a parity failure without booting
 * again: {@code ParityCli <official.log> <eris.log> [--no-platform]}.
 */
public final class ParityCli {

    private ParityCli() {}

    public static void main(String[] args) throws IOException {
        if (args.length < 2) {
            System.err.println("Usage: ParityCli <official.log> <eris.log> [--no-platform]");
            System.exit(2);
        }
        boolean platform = !(args.length > 2 && args[2].equals("--no-platform"));
        ParityComparison result =
                ParityComparison.compare(read(Path.of(args[0])), read(Path.of(args[1])), platform);
        System.out.println("platform lines seen: " + result.platformLinesSeen());
        System.out.println("explained: " + result.explained());
        System.out.println("new problems: " + result.newProblems());
        System.out.println("extra (eris only): " + result.extra());
        System.out.println("missing (official only): " + result.missing());
        System.exit(result.isClean() ? 0 : 1);
    }

    private static List<LogEntry> read(Path file) throws IOException {
        // Lines that are answers to commands typed by the harness exist in one run only.
        List<String> lines =
                Files.readAllLines(file, StandardCharsets.UTF_8).stream()
                        .filter(line -> !line.contains("Eris platform | plugins active"))
                        .toList();
        return LogParser.parse(lines);
    }
}

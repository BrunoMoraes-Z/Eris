// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.EvaluationResult;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Command-line entry point used by the {@code architectureCheck} Gradle task.
 *
 * <p>Usage: {@code ArchitectureCheck <profile> <report-file> <classes-dir>...}. Exits with status 1
 * when any rule is violated.
 */
public final class ArchitectureCheck {

    private ArchitectureCheck() {}

    /** Evaluates the rules of {@code profile} against the classes under {@code classesDirs}. */
    public static List<String> violations(ArchitectureProfile profile, List<Path> classesDirs) {
        JavaClasses classes = new ClassFileImporter().importPaths(classesDirs);
        List<String> violations = new ArrayList<>();
        for (ArchRule rule : ErisRules.forProfile(profile)) {
            EvaluationResult result = rule.evaluate(classes);
            if (result.hasViolation()) {
                violations.add(rule.getDescription());
                result.getFailureReport()
                        .getDetails()
                        .forEach(detail -> violations.add("  " + detail));
            }
        }
        return List.copyOf(violations);
    }

    public static void main(String[] args) {
        if (args.length < 3) {
            System.err.println("usage: ArchitectureCheck <profile> <report-file> <classes-dir>...");
            System.exit(2);
        }
        ArchitectureProfile profile = ArchitectureProfile.valueOf(args[0]);
        Path report = Path.of(args[1]);
        List<Path> dirs = new ArrayList<>();
        for (int i = 2; i < args.length; i++) {
            Path dir = Path.of(args[i]);
            if (Files.isDirectory(dir)) {
                dirs.add(dir);
            }
        }
        if (dirs.isEmpty()) {
            // A module with no compiled classes would pass every rule vacuously; treat it as a
            // misconfiguration instead of a silent success.
            System.err.println("Architecture check found no class directories to inspect.");
            System.exit(1);
        }
        List<String> violations = violations(profile, dirs);
        if (!violations.isEmpty()) {
            System.err.println("Architecture violations (" + profile + "):");
            violations.forEach(System.err::println);
            System.exit(1);
        }
        try {
            Files.createDirectories(report.getParent());
            Files.writeString(
                    report, "OK " + profile + System.lineSeparator(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

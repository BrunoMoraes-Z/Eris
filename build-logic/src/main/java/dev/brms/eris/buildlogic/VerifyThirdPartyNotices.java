// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.buildlogic;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

/** Fails when the distribution jar and its third-party notices disagree (see ThirdPartyNotices). */
public abstract class VerifyThirdPartyNotices extends DefaultTask {

    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getDistributionJar();

    /**
     * The repository, whose {@code build/classes} hold what Eris compiled. Not an input: the jar
     * changes whenever a packed class does.
     */
    @Internal
    public abstract DirectoryProperty getRepository();

    @OutputFile
    public abstract RegularFileProperty getMarker();

    @TaskAction
    public void verify() throws IOException {
        List<String> problems = ThirdPartyNotices.check(
                getDistributionJar().get().getAsFile().toPath(),
                compiledClasses(getRepository().get().getAsFile()));
        if (!problems.isEmpty()) {
            throw new GradleException("Third-party notices (distribution/src/notices):\n  " + String.join("\n  ", problems));
        }
        Files.writeString(getMarker().get().getAsFile().toPath(), "ok");
    }

    private static Set<String> compiledClasses(File repository) throws IOException {
        Pattern output = Pattern.compile(".*/build/classes/java/[^/]+/(.+\\.class)");
        Set<String> skipped = Set.of(".git", ".gradle", ".claude", "local", "node_modules", "build-logic");
        Set<String> classes = new HashSet<>();
        Path root = repository.toPath();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attributes) {
                return !dir.equals(root) && skipped.contains(dir.getFileName().toString())
                        ? FileVisitResult.SKIP_SUBTREE
                        : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                Matcher matcher = output.matcher(file.toString().replace('\\', '/'));
                if (matcher.matches()) {
                    classes.add(matcher.group(1));
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return classes;
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Proves the repository guard of the root {@code build.gradle}: only {@code :versions:*:platform}
 * may declare project-level repositories. The test copies the real root script into a throw-away
 * build with dummy projects, so editing the guard breaks it.
 */
class RepositoryGuardTest {

    @TempDir Path build;

    private void project(String path, String script) throws IOException {
        Path dir = build.resolve(path.replace(':', '/').substring(1));
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("build.gradle"), script);
    }

    private BuildResult run(String... includes) throws IOException {
        Files.copy(
                Path.of(System.getProperty("eris.root.build.script")),
                build.resolve("build.gradle"),
                StandardCopyOption.REPLACE_EXISTING);
        StringBuilder settings = new StringBuilder("rootProject.name = 'guard'\n");
        for (String include : includes) {
            settings.append("include '").append(include).append("'\n");
        }
        Files.writeString(build.resolve("settings.gradle"), settings.toString());
        return GradleRunner.create()
                .withProjectDir(build.toFile())
                .withArguments("help", "--offline", "--stacktrace")
                .forwardOutput()
                .buildAndFail();
    }

    private BuildResult runExpectingSuccess(String... includes) throws IOException {
        Files.copy(
                Path.of(System.getProperty("eris.root.build.script")),
                build.resolve("build.gradle"),
                StandardCopyOption.REPLACE_EXISTING);
        StringBuilder settings = new StringBuilder("rootProject.name = 'guard'\n");
        for (String include : includes) {
            settings.append("include '").append(include).append("'\n");
        }
        Files.writeString(build.resolve("settings.gradle"), settings.toString());
        return GradleRunner.create()
                .withProjectDir(build.toFile())
                .withArguments("help", "--offline")
                .build();
    }

    @Test
    void anotherModuleDeclaringARepositoryFailsTheBuild() throws IOException {
        project(":versions:mc-9:platform", "repositories { mavenCentral() }\n");
        project(":bridge-api", "repositories { mavenCentral() }\n");

        BuildResult result = run("versions:mc-9:platform", "bridge-api");

        assertThat(result.getOutput())
                .contains("Only :versions:*:platform and :versions:*:craftbukkit may declare")
                .contains(":bridge-api (MavenRepo)")
                .doesNotContain(":versions:mc-9:platform (");
    }

    @Test
    void aVersionedModuleThatIsNotThePlatformFailsTheBuild() throws IOException {
        project(":versions:mc-9:paper", "repositories { mavenCentral() }\n");

        BuildResult result = run("versions:mc-9:paper");

        assertThat(result.getOutput()).contains(":versions:mc-9:paper (");
    }

    @Test
    void thePlatformModulesMayDeclareRepositories() throws IOException {
        project(":versions:mc-9:platform", "repositories { mavenCentral() }\n");
        project(":bridge-api", "// declares nothing\n");

        BuildResult result = runExpectingSuccess("versions:mc-9:platform", "bridge-api");

        assertThat(result.getOutput()).contains("BUILD SUCCESSFUL");
    }

    @Test
    void theCraftBukkitFacadeMayDeclareRepositories() throws IOException {
        project(":versions:mc-9:craftbukkit", "repositories { mavenCentral() }\n");
        project(":bridge-api", "// declares nothing\n");

        BuildResult result = runExpectingSuccess("versions:mc-9:craftbukkit", "bridge-api");

        assertThat(result.getOutput()).contains("BUILD SUCCESSFUL");
    }
}

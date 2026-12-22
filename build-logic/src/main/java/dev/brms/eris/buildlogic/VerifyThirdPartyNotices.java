// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.buildlogic;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

/** Fails when the distribution jar and its third-party notices disagree (see ThirdPartyNotices). */
public abstract class VerifyThirdPartyNotices extends DefaultTask {

    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getDistributionJar();

    @OutputFile
    public abstract RegularFileProperty getMarker();

    @TaskAction
    public void verify() throws IOException {
        List<String> problems = ThirdPartyNotices.check(
                getDistributionJar().get().getAsFile().toPath());
        if (!problems.isEmpty()) {
            throw new GradleException("Third-party notices (distribution/src/notices):\n  " + String.join("\n  ", problems));
        }
        Files.writeString(getMarker().get().getAsFile().toPath(), "ok");
    }
}

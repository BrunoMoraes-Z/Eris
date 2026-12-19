// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.meta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class BannerTest {

    private static final BannerInfo INFO = new BannerInfo("1.21.1", "21.1.268", "21.0.5");

    @Test
    void artMatchesArchitectureDocument() throws IOException {
        List<String> documented = documentedBanner();
        // The documented block is: 5 art lines, a blank line, and the info line.
        String documentedArt = String.join("\n", documented.subList(0, 5));

        String rendered = Banner.render(new ErisVersion("0.1.0"), INFO);

        assertThat(rendered).startsWith(documentedArt + "\n\n Eris ");
    }

    @Test
    void infoLineFollowsTheDocumentedShape() throws IOException {
        List<String> documented = documentedBanner();
        String documentedInfo = documented.get(6);
        assertThat(documentedInfo)
                .matches(" Eris \\S+ \\| Minecraft \\S+ \\| NeoForge \\S+ \\| Java \\S+");

        String rendered = Banner.render(new ErisVersion("0.1.0"), INFO);

        assertThat(rendered.lines().toList().get(6))
                .isEqualTo(" Eris 0.1.0 | Minecraft 1.21.1 | NeoForge 21.1.268 | Java 21.0.5");
    }

    @Test
    void outputIsAsciiOnly() {
        String rendered = Banner.render(ErisVersion.current(), BannerInfo.of("1.21.1", "21.1.268"));

        assertThat(rendered.chars()).allMatch(c -> c == '\n' || (c >= 0x20 && c < 0x7f));
        assertThat(rendered).doesNotContain("\r");
    }

    @Test
    void javaDefaultsToTheRunningJvm() {
        assertThat(BannerInfo.of("1.21.1", "21.1.268").java())
                .startsWith(Runtime.version().feature() + ".");
    }

    @Test
    void nonAsciiInfoIsRejected() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new BannerInfo("1.21.1", "21.1.268", "21\u00e9"));
        assertThatIllegalArgumentException().isThrownBy(() -> new BannerInfo(" ", "x", "y"));
    }

    /** Lines of the first fenced code block in section 11 of the architecture document. */
    private static List<String> documentedBanner() throws IOException {
        String doc = System.getProperty("eris.architecture.doc");
        assertThat(doc).as("system property set by the build").isNotBlank();
        List<String> lines = Files.readAllLines(Path.of(doc));
        int heading = lines.indexOf("## 11. Banner");
        assertThat(heading).as("section 11 heading").isGreaterThanOrEqualTo(0);
        int open = heading + 1;
        while (!lines.get(open).startsWith("```")) {
            open++;
        }
        int close = open + 1;
        while (!lines.get(close).startsWith("```")) {
            close++;
        }
        return lines.subList(open + 1, close);
    }
}

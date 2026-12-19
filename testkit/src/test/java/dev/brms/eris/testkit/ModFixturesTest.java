// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import org.junit.jupiter.api.Test;

class ModFixturesTest {

    @Test
    void theCheckedInStressSetIsWellFormed() throws IOException {
        ModFixtures set = ModFixtures.stressSet();
        assertThat(set.mods()).hasSizeBetween(10, 30);
        assertThat(set.mods()).extracting(ModFixtures.Mod::project).doesNotHaveDuplicates();
        assertThat(set.mods()).extracting(ModFixtures.Mod::fileName).doesNotHaveDuplicates();
        assertThat(set.mods())
                .allSatisfy(mod -> {
                    assertThat(mod.url()).contains("/versions/" + mod.versionId() + "/");
                    assertThat(mod.size()).isPositive();
                });
    }

    @Test
    void filesFromOtherHostsAreRejected() {
        String json = row("x.jar", "https://evil.example/x.jar");
        assertThatThrownBy(() -> ModFixtures.parse(json))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void pathTraversalInFileNamesIsRejected() {
        String json = row("../x.jar", "https://cdn.modrinth.com/x.jar");
        assertThatThrownBy(() -> ModFixtures.parse(json))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static String row(String fileName, String url) {
        return String.join("\t", "x", "v", "1", fileName, url, "1", "a".repeat(128), "mod");
    }
}

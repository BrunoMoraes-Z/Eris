// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.brms.eris.mc1211.platform.compat.CompatMixinPlugin;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The optional per-mod Mixins (ADR-067) must never stop a boot: their config is not required, and
 * {@link CompatAudit#SITES} names exactly the listed Mixins, so each is gated on a mod and audited.
 */
class CompatMixinConfigTest {

    @Test
    void theConfigIsOptionalAndEveryMixinHasItsSite() throws IOException {
        JsonObject json;
        try (var reader =
                new InputStreamReader(
                        CompatMixinConfigTest.class
                                .getClassLoader()
                                .getResourceAsStream("eris-compat.mixins.json"),
                        StandardCharsets.UTF_8)) {
            json = new Gson().fromJson(reader, JsonObject.class);
        }
        assertThat(json.get("required").getAsBoolean()).isFalse();
        assertThat(json.getAsJsonObject("injectors").get("defaultRequire").getAsInt()).isZero();
        assertThat(json.get("plugin").getAsString()).isEqualTo(CompatMixinPlugin.class.getName());
        List<String> listed = new ArrayList<>();
        json.getAsJsonArray("mixins").forEach(name -> listed.add(name.getAsString()));
        assertThat(CompatAudit.SITES.stream().map(CompatAudit.Site::mixin).distinct().toList())
                .containsExactlyInAnyOrderElementsOf(listed);
    }
}

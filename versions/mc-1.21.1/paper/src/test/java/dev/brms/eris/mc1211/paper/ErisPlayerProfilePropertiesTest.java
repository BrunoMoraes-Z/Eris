// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import com.destroystokyo.paper.profile.ProfileProperty;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * {@code PlayerProfile#getProperties} is a live, mutable set, as in Paper build 133 (it returns the
 * profile's {@code PropertySet}). SkinsRestorer's Paper refresher removes the textures property
 * with {@code removeIf}, adds a new one and calls {@code setPlayerProfile}.
 */
class ErisPlayerProfilePropertiesTest {

    @Test
    void removeIfAndAddWriteThroughTheLiveSet() {
        ErisPlayerProfile profile = new ErisPlayerProfile(null, UUID.randomUUID(), "Skin");
        profile.setProperty(new ProfileProperty("textures", "old", "sig"));
        profile.setProperty(new ProfileProperty("other", "x"));

        boolean removed = profile.getProperties().removeIf(p -> "textures".equals(p.getName()));
        profile.getProperties().add(new ProfileProperty("textures", "new", "sig2"));

        assertThat(removed).isTrue();
        assertThat(profile.getProperties())
                .containsExactlyInAnyOrder(
                        new ProfileProperty("other", "x"),
                        new ProfileProperty("textures", "new", "sig2"));
        assertThat(profile.hasProperty("textures")).isTrue();
        profile.getProperties().clear();
        assertThat(profile.getProperties()).isEmpty();
    }
}

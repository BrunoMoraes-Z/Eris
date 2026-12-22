// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.NmsAccess;
import dev.brms.eris.plugin.loader.FacadeLoader;
import dev.brms.eris.plugin.loader.NmsGrants;
import java.util.List;
import org.junit.jupiter.api.Test;

/** ADR-036 item 5: the facade-only tier is never remapped, so no remap stage is built for it. */
class RemapAppliesTest {

    private static NmsAccess access(NmsGrants grants) throws Exception {
        ClassLoader loader = RemapAppliesTest.class.getClassLoader();
        return new NmsAccess(new FacadeLoader(List.of(), loader, loader), new Object(), grants);
    }

    @Test
    void onlyAFullGrantIsRemapped() throws Exception {
        assertThat(PaperBinding.remapApplies(null)).isFalse();
        assertThat(PaperBinding.remapApplies(access(NmsGrants.none()))).isFalse();
        assertThat(PaperBinding.remapApplies(access(NmsGrants.parse(List.of("skinsrestorer")))))
                .isTrue();
    }
}

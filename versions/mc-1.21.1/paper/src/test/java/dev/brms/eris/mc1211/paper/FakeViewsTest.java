// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.ArmorStandBridge;
import dev.brms.eris.bridge.ArmorStandBridge.Flag;
import dev.brms.eris.bridge.CreeperBridge;
import org.junit.jupiter.api.Test;

/** The fakes the binding of ADR-072 Amendment A is tested with. */
class FakeViewsTest {

    @Test
    void aViewKeepsWhatItIsTold() {
        FakeViews views = new FakeViews();
        assertThat(views.view(CreeperBridge.class)).isEmpty();
        CreeperBridge creeper = views.add(CreeperBridge.class);
        creeper.setFuse(12);
        creeper.explode();
        assertThat(views.view(CreeperBridge.class).orElseThrow().fuse()).isEqualTo(12);
        assertThat(views.calls).containsExactly("explode");
    }

    @Test
    void aMemberWithAKeyIsKeptPerKey() {
        FakeViews views = new FakeViews();
        ArmorStandBridge stand = views.add(ArmorStandBridge.class);
        stand.setFlag(Flag.SMALL, true);
        stand.setFlag(Flag.ARMS, false);
        assertThat(stand.flag(Flag.SMALL)).isTrue();
        assertThat(stand.flag(Flag.ARMS)).isFalse();
    }

    /** A wrapper that reads what the test did not give is seen, not answered. */
    @Test
    void aMissingValueFailsTheTest() {
        CreeperBridge creeper = new FakeViews().add(CreeperBridge.class);
        assertThatThrownBy(creeper::powered).isInstanceOf(AssertionError.class);
    }
}

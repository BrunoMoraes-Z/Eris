// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class ErisSettingsTest {

    @Test
    void defaultsEnableSpark() {
        assertThat(ErisSettings.defaults().sparkEnabled()).isTrue();
        assertThat(ErisSettings.parse("").sparkEnabled()).isTrue();
        assertThat(ErisSettings.parse("[plugins]\nenabled = false\n").sparkEnabled()).isTrue();
    }

    @Test
    void sparkCanBeSwitchedOff() {
        assertThat(ErisSettings.parse("# c\n[spark]\nenabled = false # off\n").sparkEnabled())
                .isFalse();
        assertThat(ErisSettings.parse("[spark]\r\nenabled=true\r\n").sparkEnabled()).isTrue();
    }

    @Test
    void onlyTheSparkTableCounts() {
        assertThat(ErisSettings.parse("[other]\nenabled = false\n").sparkEnabled()).isTrue();
    }

    @Test
    void aNonBooleanValueIsAUsageError() {
        assertThatThrownBy(() -> ErisSettings.parse("[spark]\nenabled = \"no\"\n"))
                .isInstanceOf(ErisException.UsageError.class)
                .hasMessageContaining("[spark] enabled");
    }
}

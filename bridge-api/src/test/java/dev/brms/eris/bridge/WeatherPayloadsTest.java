// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The payloads and default hook points of the weather and lightning contracts (ADR-050). */
class WeatherPayloadsTest {

    @Test
    void aVetoedStrikeStartsCancelled() {
        LightningStrike vetoed = new LightningStrike(null, LightningStrike.Cause.WEATHER, true);
        assertThat(vetoed.vetoed()).isTrue();
        assertThat(vetoed.cancelled()).isTrue();
        LightningStrike open = new LightningStrike(null, LightningStrike.Cause.UNKNOWN, false);
        assertThat(open.cancelled()).isFalse();
    }

    @Test
    void aWeatherChangeStartsAllowed() {
        WeatherChange change =
                new WeatherChange(
                        "minecraft:overworld",
                        WeatherChange.Kind.THUNDER,
                        true,
                        WeatherChange.Cause.SLEEP);
        assertThat(change.cancelled()).isFalse();
        change.cancelled(true);
        assertThat(change.cancelled()).isTrue();
    }

    @Test
    void olderImplementationsNeverFireTheNewHooks() {
        WorldHooks hooks =
                new WorldHooks() {
                    @Override
                    public HookPoint<WorldLoad> load() {
                        return HookPoint.none();
                    }

                    @Override
                    public HookPoint<WorldUnload> unload() {
                        return HookPoint.none();
                    }
                };
        assertThat(hooks.weather().hasSubscribers()).isFalse();
        assertThat(hooks.lightning().hasSubscribers()).isFalse();
    }
}

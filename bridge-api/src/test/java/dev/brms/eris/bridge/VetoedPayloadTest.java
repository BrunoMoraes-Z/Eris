// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The ADR-028 {@code vetoed} flag on the payloads that carry a cancel flag. */
class VetoedPayloadTest {

    @Test
    void oldConstructorMeansNotVetoed() {
        BlockBreak b = new BlockBreak(null, "w", 1, 2, 3, "stone", 0);
        assertThat(b.vetoed()).isFalse();
        assertThat(b.cancelled()).isFalse();
    }

    @Test
    void vetoedConstructorStartsCancelledAndStaysVetoedWhenAPluginUncancels() {
        BlockBreak b = new BlockBreak(null, "w", 1, 2, 3, "stone", 0, true);
        assertThat(b.vetoed()).isTrue();
        assertThat(b.cancelled()).isTrue();
        b.cancelled(false);
        assertThat(b.vetoed()).isTrue();
    }

    @Test
    void otherPayloadsFollowTheSameRule() {
        EntitySpawn spawn = new EntitySpawn(null, false);
        assertThat(spawn.vetoed()).isFalse();
        assertThat(spawn.cancelled()).isFalse();
        EntitySpawn vetoed = new EntitySpawn(null, false, true);
        assertThat(vetoed.vetoed()).isTrue();
        assertThat(vetoed.cancelled()).isTrue();

        PlayerChat chat = new PlayerChat(null, "hi", true);
        assertThat(chat.vetoed()).isTrue();
        assertThat(chat.cancelled()).isTrue();

        PistonMove piston =
                new PistonMove("w", new BlockCoord(0, 0, 0), BlockSide.UP, true, List.of(), true);
        assertThat(piston.vetoed()).isTrue();
        assertThat(piston.cancelled()).isTrue();
    }

    @Test
    void playerInteractCarriesTheVetoWithoutTouchingUseFlags() {
        PlayerInteract plain =
                new PlayerInteract(
                        null,
                        PlayerInteract.Kind.RIGHT_CLICK_AIR,
                        "w",
                        java.util.Optional.empty(),
                        java.util.Optional.empty(),
                        false,
                        null);
        assertThat(plain.vetoed()).isFalse();
        PlayerInteract vetoed =
                new PlayerInteract(
                        null,
                        PlayerInteract.Kind.RIGHT_CLICK_AIR,
                        "w",
                        java.util.Optional.empty(),
                        java.util.Optional.empty(),
                        false,
                        null,
                        true);
        assertThat(vetoed.vetoed()).isTrue();
        assertThat(vetoed.useBlock()).isTrue();
        assertThat(vetoed.useItem()).isTrue();
        assertThat(vetoed).isInstanceOf(Vetoable.class);
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Modifier;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The shape of the M4 gameplay payloads: final, strict about signs, no hidden state. */
class GameplayContractTest {

    @Test
    void everyEventPayloadIsFinal() {
        for (Class<?> type :
                List.of(
                        PlayerInteract.class,
                        EntityInteract.class,
                        EntityDamage.class,
                        ExplosionBlocks.class,
                        PistonMove.class,
                        SignEdit.class,
                        SignText.class,
                        BlockCoord.class)) {
            assertThat(Modifier.isFinal(type.getModifiers())).as(type.getSimpleName()).isTrue();
        }
    }

    @Test
    void aSignHasExactlyFourLines() {
        List<String> three = List.of("a", "b", "c");
        List<String> four = List.of("a", "b", "c", "d");

        assertThatThrownBy(() -> new SignText(three, four, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SignText(four, three, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SignEdit(null, "w", new BlockCoord(0, 0, 0), true, three))
                .isInstanceOf(IllegalArgumentException.class);
        SignEdit edit = new SignEdit(null, "w", new BlockCoord(0, 0, 0), true, four);
        assertThatThrownBy(() -> edit.linesJson(three))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(edit.linesJson()).isEmpty();
        edit.linesJson(four);
        assertThat(edit.linesJson()).contains(four);
    }

    @Test
    void anExplosionHasNoYieldSetter() {
        assertThat(
                        java.util.Arrays.stream(ExplosionBlocks.class.getMethods())
                                .filter(m -> m.getName().equals("yield"))
                                .filter(m -> m.getParameterCount() == 1))
                .isEmpty();
    }
}

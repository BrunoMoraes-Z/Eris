// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.Tri;
import org.junit.jupiter.api.Test;

class NodeAnswersTest {

    @Test
    void aValueEqualToTheDefaultIsSilence() {
        // FTB Ranks has no entry for spark.profiler and answers the default (false for a player).
        assertThat(NodeAnswers.explicit(false, false)).isEqualTo(Tri.UNDEFINED);
        assertThat(NodeAnswers.explicit(true, true)).isEqualTo(Tri.UNDEFINED);
    }

    @Test
    void aDifferentValueIsAnExplicitAnswer() {
        assertThat(NodeAnswers.explicit(true, false)).isEqualTo(Tri.TRUE);
        assertThat(NodeAnswers.explicit(false, true)).isEqualTo(Tri.FALSE);
    }

    @Test
    void noValueIsNoOpinion() {
        assertThat(NodeAnswers.explicit(null, false)).isEqualTo(Tri.UNDEFINED);
    }
}

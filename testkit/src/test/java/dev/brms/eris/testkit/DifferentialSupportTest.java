// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.testkit.DifferentialRun.Observation;
import dev.brms.eris.testkit.DifferentialRun.Observed;
import dev.brms.eris.testkit.DifferentialRun.Target;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

class DifferentialSupportTest {

    @Test
    void paperPinIsCompleteAndWellFormed() throws Exception {
        PaperReference paper = PaperReference.pinned();
        assertThat(paper.minecraftVersion()).isEqualTo("1.21.1");
        assertThat(paper.build()).isPositive();
        assertThat(paper.sha256()).matches("[0-9a-f]{64}");
    }

    @Test
    void consoleLinesOfBothServersYieldTheirMessage() {
        assertThat(ConsoleLine.message("[14:01:22 INFO]: Hello, CONSOLE!"))
                .contains("Hello, CONSOLE!");
        assertThat(ConsoleLine.message("\u001B[m[14:01:22 INFO]: hello: enabled\u001B[m"))
                .contains("hello: enabled");
        assertThat(
                        ConsoleLine.message(
                                "[14:01:22] [Server thread/INFO] [minecraft/DedicatedServer]: hello: enabled"))
                .contains("hello: enabled");
        assertThat(ConsoleLine.message("Starting minecraft server version 1.21.1")).isEmpty();
    }

    @Test
    void freePortIsNeverTheDefaultMinecraftPort() throws Exception {
        assertThat(TestEnvironment.freePort()).isNotEqualTo(25565).isPositive();
    }

    private static Observed observed(Target target, Observation... observations) {
        return new Observed(target, List.of(observations), 0);
    }

    private static DifferentialRun.Result result(Observed paper, Observed eris) {
        FixtureScript script = FixtureScript.named("unit").build();
        return new DifferentialRun.Result(
                script, paper, eris, DifferentialRun.compare(paper, eris));
    }

    @Test
    void differencesAreReportedPerStep() {
        Observed paper =
                observed(Target.PAPER, Observation.observed("a"), Observation.observed("b"));
        Observed same = observed(Target.ERIS, Observation.observed("a"), Observation.observed("b"));
        Observed other =
                observed(
                        Target.ERIS,
                        Observation.observed("a"),
                        Observation.observed("c"),
                        Observation.observed("d"));
        assertThat(DifferentialRun.compare(paper, same)).isEmpty();
        assertThat(DifferentialRun.compare(paper, other))
                .containsExactly(
                        "step 2: Paper 'b' vs Eris 'c'", "step 3: Paper '(none)' vs Eris 'd'");
        result(paper, same).requireMatch();
        assertThatThrownBy(() -> result(paper, other).requireMatch())
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void sameMissingChatOnBothSidesFailsInsteadOfMatching() {
        Observation missing = Observation.missing("chat ErisBot: Welcome, ErisBot!");
        DifferentialRun.Result result =
                result(observed(Target.PAPER, missing), observed(Target.ERIS, missing));
        assertThat(result.matches()).as("the two sides are equal").isTrue();
        assertThat(result.failures()).hasSize(2);
        assertThatThrownBy(result::requireMatch)
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("MISSING: chat ErisBot");
    }

    @Test
    void sameRefusedJoinOnBothSidesFailsInsteadOfMatching() {
        Observation refused = Observation.refused("join ErisBot: whitelisted");
        DifferentialRun.Result result =
                result(observed(Target.PAPER, refused), observed(Target.ERIS, refused));
        assertThat(result.matches()).isTrue();
        assertThatThrownBy(result::requireMatch)
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("REFUSED: join ErisBot");
    }

    @Test
    void nbtTextFlattensPlainStringsAndCompounds() throws Exception {
        ByteArrayOutputStream plain = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(plain);
        out.writeByte(8);
        out.writeUTF("Welcome, ErisBot!");
        assertThat(NbtText.read(new DataInputStream(new ByteArrayInputStream(plain.toByteArray()))))
                .isEqualTo("Welcome, ErisBot!");

        ByteArrayOutputStream compound = new ByteArrayOutputStream();
        out = new DataOutputStream(compound);
        out.writeByte(10);
        out.writeByte(8);
        out.writeUTF("text");
        out.writeUTF("Hello, ");
        out.writeByte(9); // extra: list of compounds
        out.writeUTF("extra");
        out.writeByte(10);
        out.writeInt(1);
        out.writeByte(8);
        out.writeUTF("text");
        out.writeUTF("world");
        out.writeByte(3); // an ignored int tag in the child
        out.writeUTF("color");
        out.writeInt(7);
        out.writeByte(0); // end of child
        out.writeByte(0); // end of root
        assertThat(
                        NbtText.read(
                                new DataInputStream(
                                        new ByteArrayInputStream(compound.toByteArray()))))
                .isEqualTo("Hello, world");
    }
}

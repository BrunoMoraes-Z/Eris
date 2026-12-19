// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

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

    @Test
    void differencesAreReportedPerStep() {
        Observed paper = new Observed(Target.PAPER, List.of("a", "b"), 0);
        Observed same = new Observed(Target.ERIS, List.of("a", "b"), 0);
        Observed other = new Observed(Target.ERIS, List.of("a", "c", "d"), 0);
        assertThat(DifferentialRun.compare(paper, same)).isEmpty();
        assertThat(DifferentialRun.compare(paper, other))
                .containsExactly(
                        "step 2: Paper 'b' vs Eris 'c'", "step 3: Paper '(none)' vs Eris 'd'");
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

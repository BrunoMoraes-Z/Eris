// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.LoggerFactory;

class MixinAuditWrapsTest {

    private static ClassNode node(String method, String callName) {
        ClassNode node = new ClassNode();
        MethodNode m =
                new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, method, "()V", null, null);
        m.instructions = new InsnList();
        m.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "x/Y", callName, "()V", false));
        node.methods.add(m);
        return node;
    }

    @Test
    void aScoreboardSendThatWasNotWrappedIsReported() {
        MixinAudit.watch(
                "net.minecraft.server.ServerScoreboard",
                "x.ServerScoreboardViewersMixin",
                node("onTeamAdded", "wrapWithCondition$zza000$eris$broadcast"));

        MixinAudit.WrapCheck check = MixinAudit.checkWraps(LoggerFactory.getLogger("eris-test"));

        assertThat(check.unapplied()).contains("ServerScoreboard sends");
        assertThat(MixinAudit.wrappedScoreboardSends()).isEqualTo(1);
    }

    @Test
    void aWrapThatDidNotApplyIsNamedAndOneThatDidIsNot() {
        String target = "net.neoforged.neoforge.event.EventHooks";
        MixinAudit.watch(target, "x.FinalVetoEventHooksMixin", node("onPistonMovePre", "post"));

        MixinAudit.WrapCheck missing = MixinAudit.checkWraps(LoggerFactory.getLogger("eris-test"));

        assertThat(missing.unapplied()).contains("EventHooks.onPistonMovePre");
        assertThat(missing.checked()).isGreaterThan(0);

        MixinAudit.watch(
                target,
                "x.FinalVetoEventHooksMixin",
                node("onPistonMovePre", "wrapOperation$zbg000$eris$finalCancel"));
        MixinAudit.WrapCheck applied = MixinAudit.checkWraps(LoggerFactory.getLogger("eris-test"));

        assertThat(applied.unapplied())
                .as("only the methods this node lacks are reported")
                .doesNotContain("EventHooks.onPistonMovePre");
    }
}

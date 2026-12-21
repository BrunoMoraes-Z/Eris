// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.loader.PluginClassTransformer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** ADR-012 Amendment M5 ruling, conditions 2 to 5: the rows, idempotence, failure and scope. */
class NmsShimRewriterTest {

    private static final String CONNECTION =
            "net/minecraft/server/network/ServerGamePacketListenerImpl";

    /** Records what the rewriter logged. */
    private static final class Log implements System.Logger {
        final List<String> errors = new ArrayList<>();

        @Override
        public String getName() {
            return "test";
        }

        @Override
        public boolean isLoggable(Level level) {
            return true;
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String msg, Throwable thrown) {
            if (level == Level.ERROR) {
                errors.add(msg);
            }
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String format, Object... params) {
            if (level == Level.ERROR) {
                errors.add(format);
            }
        }
    }

    /** {@code class T { void m(Connection c, Location l) { c.teleport(l); } }} */
    private static byte[] callerOf(String owner, boolean twice) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "T", null, "java/lang/Object", null);
        MethodVisitor m =
                writer.visitMethod(
                        Opcodes.ACC_PUBLIC,
                        "m",
                        "(L" + owner + ";Lorg/bukkit/Location;)V",
                        null,
                        null);
        m.visitCode();
        for (int i = 0; i < (twice ? 2 : 1); i++) {
            m.visitVarInsn(Opcodes.ALOAD, 1);
            m.visitVarInsn(Opcodes.ALOAD, 2);
            m.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, owner, "teleport", "(Lorg/bukkit/Location;)V", false);
        }
        m.visitInsn(Opcodes.RETURN);
        m.visitMaxs(2, 3);
        m.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static List<String> calls(byte[] bytes) {
        List<String> calls = new ArrayList<>();
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    int access,
                                    String name,
                                    String descriptor,
                                    String signature,
                                    String[] exceptions) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            int opcode,
                                            String owner,
                                            String n,
                                            String d,
                                            boolean itf) {
                                        calls.add(opcode + " " + owner + "." + n + d);
                                    }
                                };
                            }
                        },
                        0);
        return calls;
    }

    private static final class Loader extends ClassLoader {
        Class<?> define(byte[] bytes) {
            return defineClass("T", bytes, 0, bytes.length);
        }
    }

    @Test
    void anOwnerCallBecomesTheShimCallAndEveryCallIsRewrittenOnce() {
        NmsShimRewriter rewriter = new NmsShimRewriter("P", new Log());
        byte[] input = callerOf(CONNECTION, true);

        byte[] output = rewriter.transform("T", input);

        assertThat(output).isNotSameAs(input);
        String shim =
                Opcodes.INVOKESTATIC
                        + " "
                        + NmsShimRewriter.SHIMS
                        + ".teleport(L"
                        + CONNECTION
                        + ";Lorg/bukkit/Location;)V";
        assertThat(calls(output)).containsExactly(shim, shim);
    }

    @Test
    void aSecondPassReturnsTheSameArrayAndTheClassLoads() {
        NmsShimRewriter rewriter = new NmsShimRewriter("P", new Log());
        byte[] once = rewriter.transform("T", callerOf(CONNECTION, false));

        byte[] twice = rewriter.transform("T", once);

        assertThat(twice).isSameAs(once);
        assertThat(new Loader().define(twice).getName()).isEqualTo("T");
    }

    @Test
    void aClassWithNoOwnerIsReturnedAsTheSameArray() {
        byte[] input = callerOf("java/lang/StringBuilder", false);

        assertThat(new NmsShimRewriter("P", new Log()).transform("T", input)).isSameAs(input);
    }

    @Test
    void aClassThatMentionsTheOwnerButDoesNotCallTheRowIsUnchanged() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "T", null, "java/lang/Object", null);
        MethodVisitor m = writer.visitMethod(Opcodes.ACC_PUBLIC, "m", "()V", null, null);
        m.visitCode();
        m.visitInsn(Opcodes.ACONST_NULL);
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CONNECTION, "tick", "()V", false);
        m.visitInsn(Opcodes.RETURN);
        m.visitMaxs(1, 1);
        m.visitEnd();
        byte[] input = writer.toByteArray();

        assertThat(new NmsShimRewriter("P", new Log()).transform("T", input)).isSameAs(input);
    }

    @Test
    void aMalformedClassIsReturnedUnchangedWithOneError() {
        Log log = new Log();
        NmsShimRewriter rewriter = new NmsShimRewriter("P", log);
        byte[] junk = ("not a class " + CONNECTION).getBytes(StandardCharsets.US_ASCII);

        assertThat(rewriter.transform("T", junk)).isSameAs(junk);
        assertThat(rewriter.transform("T", junk)).isSameAs(junk);

        assertThat(log.errors).hasSize(1);
        assertThat(log.errors.get(0)).contains("T").contains("P");
    }

    @Test
    void theTableHasEveryRowOnce() {
        assertThat(NmsShimRewriter.ROWS.stream().map(NmsShimRewriter.Row::key).distinct())
                .hasSameSizeAs(NmsShimRewriter.ROWS);
    }

    @Test
    void anUngrantedPluginGetsNoTransformerAndAGrantedOneGetsTheRewriter() {
        assertThat(PluginTransformers.forPlugin("P", false, false, false, new Log()))
                .isSameAs(PluginClassTransformer.IDENTITY);

        PluginClassTransformer granted =
                PluginTransformers.forPlugin("P", false, false, true, new Log());

        assertThat(granted).isNotSameAs(PluginClassTransformer.IDENTITY);
        byte[] input = callerOf(CONNECTION, false);
        assertThat(granted.transform("T", input)).isNotSameAs(input);
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * The rewritten accessor calls against the real game classes and shim signatures: initialising the
 * class runs the verifier, which checks each receiver against the shim's parameter.
 */
class NmsShimAccessorLinkTest {

    private static final String SERVER_PLAYER = "net/minecraft/server/level/ServerPlayer";
    private static final String SERVER_LEVEL = "net/minecraft/server/level/ServerLevel";
    private static final String ARMOR_STAND = "net/minecraft/world/entity/decoration/ArmorStand";
    private static final String CRAFT = "org/bukkit/craftbukkit/";

    private static final class Loader extends ClassLoader {
        Loader() {
            super(NmsShimAccessorLinkTest.class.getClassLoader());
        }

        void define(String name, byte[] bytes) {
            defineClass(name, bytes, 0, bytes.length);
        }
    }

    /** {@code static R mN(owner o) { return o.name(); }} per triple. */
    private static byte[] caller(String[]... calls) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "T", null, "java/lang/Object", null);
        for (int i = 0; i < calls.length; i++) {
            String[] call = calls[i];
            String descriptor = "()L" + CRAFT + call[2] + ";";
            MethodVisitor m =
                    writer.visitMethod(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                            "m" + i,
                            "(L" + call[0] + ";)L" + CRAFT + call[2] + ";",
                            null,
                            null);
            m.visitCode();
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, call[0], call[1], descriptor, false);
            m.visitInsn(Opcodes.ARETURN);
            m.visitMaxs(1, 1);
            m.visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }

    @Test
    void theRewrittenCallsVerify(@TempDir Path directory) throws Exception {
        ClassWriter seat = new ClassWriter(0);
        seat.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "Seat", null, ARMOR_STAND, null);
        byte[] seatBytes = seat.toByteArray();
        Path jar = directory.resolve("plugin.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new ZipEntry("Seat.class"));
            zip.write(seatBytes);
        }
        byte[] rewritten =
                new NmsShimRewriter("P", new PluginClassShapes(jar), System.getLogger("test"))
                        .transform(
                                "T",
                                caller(
                                        new String[] {
                                            SERVER_PLAYER, "getBukkitEntity", "entity/CraftPlayer"
                                        },
                                        new String[] {
                                            SERVER_PLAYER,
                                            "getBukkitEntity",
                                            "entity/CraftHumanEntity"
                                        },
                                        new String[] {
                                            "Seat", "getBukkitEntity", "entity/CraftEntity"
                                        },
                                        new String[] {SERVER_LEVEL, "getWorld", "CraftWorld"},
                                        new String[] {
                                            SERVER_LEVEL, "getCraftServer", "CraftServer"
                                        }));
        List<String> calls = new ArrayList<>();
        new ClassReader(rewritten)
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
                                            String called,
                                            String type,
                                            boolean itf) {
                                        calls.add(opcode + " " + owner);
                                    }
                                };
                            }
                        },
                        0);
        assertThat(calls)
                .hasSize(5)
                .containsOnly(Opcodes.INVOKESTATIC + " " + NmsShimRewriter.SHIMS);
        Loader loader = new Loader();
        loader.define("Seat", seatBytes);
        loader.define("T", rewritten);

        assertThatCode(() -> Class.forName("T", true, loader)).doesNotThrowAnyException();
    }
}

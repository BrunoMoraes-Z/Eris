// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.compat;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.compat.CompatPolicy.ScanResult;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** The scan rules of ADR-036 item 4 on synthetic class files. */
class CompatScannerTest {

    @TempDir Path dir;

    private static byte[] clazz(String name, Consumer<MethodVisitor> body) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        MethodVisitor mv =
                cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "m", "()V", null, null);
        mv.visitCode();
        body.accept(mv);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(4, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static Consumer<MethodVisitor> call(String owner) {
        return mv -> mv.visitMethodInsn(Opcodes.INVOKESTATIC, owner, "x", "()V", false);
    }

    private static Consumer<MethodVisitor> forName(String literal) {
        return mv -> {
            mv.visitLdcInsn(literal);
            mv.visitMethodInsn(
                    Opcodes.INVOKESTATIC,
                    "java/lang/Class",
                    "forName",
                    "(Ljava/lang/String;)Ljava/lang/Class;",
                    false);
            mv.visitInsn(Opcodes.POP);
        };
    }

    private static ScanResult scan(byte[]... classes) throws IOException {
        Path jar = Files.createTempFile("scan", ".jar");
        try (OutputStream out = Files.newOutputStream(jar);
                ZipOutputStream zip = new ZipOutputStream(out)) {
            int i = 0;
            for (byte[] bytes : classes) {
                zip.putNextEntry(new ZipEntry("c/C" + i++ + ".class"));
                zip.write(bytes);
                zip.closeEntry();
            }
        }
        try {
            return CompatScanner.scanJar(jar);
        } finally {
            Files.deleteIfExists(jar);
        }
    }

    @Test
    void aLiveCraftBukkitOwnerGrants() throws IOException {
        ScanResult r = scan(clazz("p/A", call("org/bukkit/craftbukkit/v1_21_R1/CraftServer")));
        assertThat(r.grant()).isTrue();
        assertThat(r.signals()).containsExactly("org.bukkit.craftbukkit.v1_21_R1.CraftServer");
    }

    @Test
    void aMojangNamedOwnerAndAnAuthlibTypeGrant() throws IOException {
        assertThat(scan(clazz("p/A", call("net/minecraft/server/MinecraftServer"))).grant())
                .isTrue();
        assertThat(scan(clazz("p/A", call("com/mojang/authlib/GameProfile"))).grant()).isTrue();
    }

    @Test
    void aDescriptorTypeIsASignal() throws IOException {
        byte[] bytes =
                clazz(
                        "p/A",
                        mv ->
                                mv.visitMethodInsn(
                                        Opcodes.INVOKESTATIC,
                                        "p/B",
                                        "x",
                                        "(Lnet/minecraft/world/entity/Entity;)V",
                                        false));
        assertThat(scan(bytes).grant()).isTrue();
    }

    @Test
    void aDeadVersionAdapterDoesNotGrant() throws IOException {
        // an owner of another version, and a whole class that sits in another version's package
        assertThat(scan(clazz("p/A", call("org/bukkit/craftbukkit/v1_20_R3/CraftServer"))).grant())
                .isFalse();
        assertThat(
                        scan(clazz(
                                        "p/adapter/v1_20_R3/Adapter",
                                        call("net/minecraft/server/MinecraftServer")))
                                .grant())
                .isFalse();
        assertThat(
                        scan(clazz("p/A", call("net/minecraft/server/v1_16_R3/MinecraftServer")))
                                .grant())
                .isFalse();
    }

    @Test
    void theStubNamesAreNeverSignals() throws IOException {
        assertThat(scan(clazz("p/A", call("org/bukkit/craftbukkit/CraftServer"))).grant())
                .isFalse();
        assertThat(scan(clazz("p/A", forName("org.bukkit.craftbukkit.CraftServer"))).grant())
                .isFalse();
        assertThat(
                        scan(clazz("p/A", forName("io.papermc.paper.configuration.Configuration")))
                                .grant())
                .isFalse();
        assertThat(scan(clazz("p/A", forName("com.destroystokyo.paper.PaperConfig"))).grant())
                .isFalse();
    }

    @Test
    void aLiteralForNameOfAServedNameGrants() throws IOException {
        ScanResult r = scan(clazz("p/A", forName("net.minecraft.server.MinecraftServer")));
        assertThat(r.grant()).isTrue();
        assertThat(r.signals())
                .containsExactly("Class.forName(\"net.minecraft.server.MinecraftServer\")");
        assertThat(scan(clazz("p/A", forName("com.mojang.authlib.GameProfile"))).grant()).isTrue();
    }

    @Test
    void aBrigadierForNameIsNotASignal() throws IOException {
        assertThat(scan(clazz("p/A", forName("com.mojang.brigadier.CommandDispatcher"))).grant())
                .isFalse();
        assertThat(scan(clazz("p/A", call("com/mojang/brigadier/CommandDispatcher"))).grant())
                .isFalse();
    }

    @Test
    void aCraftBukkitOnlyLiteralIsTheUnbuiltFacadeTierAndGrantsNothing() throws IOException {
        ScanResult r =
                scan(clazz("p/A", forName("org.bukkit.craftbukkit.entity.CraftHumanEntity")));
        assertThat(r.grant()).isFalse();
        assertThat(r.signals())
                .singleElement()
                .asString()
                .contains("the facade-only tier comes from the database only");
    }

    @Test
    void aStringThatIsNotACallArgumentIsNotASignal() throws IOException {
        byte[] bytes =
                clazz(
                        "p/A",
                        mv -> {
                            mv.visitLdcInsn("net.minecraft.server.MinecraftServer");
                            mv.visitInsn(Opcodes.POP);
                        });
        assertThat(scan(bytes).grant()).isFalse();
        // a forName call whose argument is not a literal
        byte[] dynamic =
                clazz(
                        "p/B",
                        mv -> {
                            mv.visitVarInsn(Opcodes.ALOAD, 0);
                            mv.visitMethodInsn(
                                    Opcodes.INVOKESTATIC,
                                    "java/lang/Class",
                                    "forName",
                                    "(Ljava/lang/String;)Ljava/lang/Class;",
                                    false);
                            mv.visitInsn(Opcodes.POP);
                        });
        assertThat(scan(dynamic).grant()).isFalse();
    }

    @Test
    void aLiteralPrefixBuiltByConcatenationIsNotASignal() throws IOException {
        byte[] bytes =
                clazz(
                        "p/A",
                        mv -> {
                            mv.visitTypeInsn(Opcodes.NEW, "java/lang/StringBuilder");
                            mv.visitInsn(Opcodes.DUP);
                            mv.visitMethodInsn(
                                    Opcodes.INVOKESPECIAL,
                                    "java/lang/StringBuilder",
                                    "<init>",
                                    "()V",
                                    false);
                            mv.visitLdcInsn("net.minecraft.server.");
                            mv.visitMethodInsn(
                                    Opcodes.INVOKEVIRTUAL,
                                    "java/lang/StringBuilder",
                                    "append",
                                    "(Ljava/lang/String;)Ljava/lang/StringBuilder;",
                                    false);
                            mv.visitMethodInsn(
                                    Opcodes.INVOKEVIRTUAL,
                                    "java/lang/StringBuilder",
                                    "toString",
                                    "()Ljava/lang/String;",
                                    false);
                            mv.visitMethodInsn(
                                    Opcodes.INVOKESTATIC,
                                    "java/lang/Class",
                                    "forName",
                                    "(Ljava/lang/String;)Ljava/lang/Class;",
                                    false);
                            mv.visitInsn(Opcodes.POP);
                        });
        assertThat(scan(bytes).grant()).isFalse();
    }

    @Test
    void anUnrelatedJarGrantsNothing() throws IOException {
        assertThat(scan(clazz("p/A", call("org/bukkit/Bukkit"))).grant()).isFalse();
    }

    @Test
    void theVerdictIsCachedBySha256AndScannerVersionAndACorruptEntryIsRegenerated()
            throws IOException {
        Path jar = dir.resolve("p.jar");
        try (OutputStream out = Files.newOutputStream(jar);
                ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("c/A.class"));
            zip.write(clazz("p/A", call("net/minecraft/server/MinecraftServer")));
            zip.closeEntry();
        }
        Path cache = dir.resolve(".eris").resolve("compat");
        CompatScanner scanner = new CompatScanner(cache);
        assertThat(scanner.scan(jar, "abc").grant()).isTrue();
        Path file = cache.resolve("abc-" + CompatScanner.VERSION + ".properties");
        assertThat(file).exists();
        // the jar is gone: only the cache can answer
        Files.delete(jar);
        assertThat(scanner.scan(jar, "abc").grant()).isTrue();
        // another scanner version is another file
        assertThat(cache.resolve("abc-0.properties")).doesNotExist();
        Files.writeString(file, "garbage without keys");
        // regenerated from the jar, which is gone: nothing is granted
        assertThat(scanner.scan(jar, "abc").grant()).isFalse();
    }
}

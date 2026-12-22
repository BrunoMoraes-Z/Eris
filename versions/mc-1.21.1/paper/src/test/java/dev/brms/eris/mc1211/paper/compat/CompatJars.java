// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.compat;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Synthetic plugin jars and a recording logger for the compatibility tests. */
final class CompatJars {

    static final String MINECRAFT = "net/minecraft/server/MinecraftServer";

    private CompatJars() {}

    /** A class that calls a static method of {@code owner}, or nothing when it is null. */
    static byte[] clazz(String name, String owner) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_STATIC, "m", "()V", null, null);
        mv.visitCode();
        if (owner != null) {
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, owner, "x", "()V", false);
        }
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    static Path jar(
            Path file, String name, String main, String version, Map<String, byte[]> entries)
            throws IOException {
        Map<String, byte[]> all = new LinkedHashMap<>();
        all.put(
                "plugin.yml",
                ("name: " + name + "\nversion: '" + version + "'\nmain: " + main + "\n")
                        .getBytes(StandardCharsets.UTF_8));
        all.putAll(entries);
        return zip(file, all);
    }

    static Path zip(Path file, Map<String, byte[]> entries) throws IOException {
        Files.createDirectories(file.getParent());
        try (OutputStream out = Files.newOutputStream(file);
                ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        return file;
    }

    /** Records {@code LEVEL message} lines. */
    static final class Log implements System.Logger {
        final List<String> lines = new ArrayList<>();

        @Override
        public String getName() {
            return "t";
        }

        @Override
        public boolean isLoggable(Level level) {
            return true;
        }

        @Override
        public void log(Level level, java.util.ResourceBundle bundle, String msg, Throwable t) {
            lines.add(level + " " + msg);
        }

        @Override
        public void log(
                Level level, java.util.ResourceBundle bundle, String format, Object... params) {
            lines.add(level + " " + format);
        }

        List<String> at(String level) {
            return lines.stream().filter(l -> l.startsWith(level + " ")).toList();
        }
    }
}

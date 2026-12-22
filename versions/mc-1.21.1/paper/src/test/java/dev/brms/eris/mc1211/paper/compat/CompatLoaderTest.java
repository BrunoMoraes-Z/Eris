// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.compat;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.mc1211.paper.PaperPluginBinding;
import dev.brms.eris.plugin.compat.CompatDecisions;
import dev.brms.eris.plugin.compat.CompatSettings;
import dev.brms.eris.plugin.compat.PluginCompat;
import dev.brms.eris.plugin.loader.NmsGrants;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * The loader pass of ADR-036 end to end over real jars: lists, scan, cache and the no-plugin case.
 */
class CompatLoaderTest {

    @TempDir Path root;

    private static CompatSettings auto() {
        return new CompatSettings(
                true, NmsGrants.none(), NmsGrants.none(), true, NmsGrants.none(), NmsGrants.none());
    }

    private Path jar(String name, String owner) throws IOException {
        Path plugins = root.resolve("plugins");
        Files.createDirectories(plugins);
        Path jar = plugins.resolve(name + ".jar");
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "p/Main", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_STATIC, "m", "()V", null, null);
        mv.visitCode();
        if (owner != null) {
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, owner, "x", "()V", false);
        }
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        try (OutputStream out = Files.newOutputStream(jar);
                ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("plugin.yml"));
            zip.write(
                    ("name: " + name + "\nversion: '1'\nmain: p.Main\n")
                            .getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("p/Main.class"));
            zip.write(cw.toByteArray());
            zip.closeEntry();
        }
        return jar;
    }

    private CompatDecisions run(CompatSettings settings, List<String> logs) throws IOException {
        System.Logger log =
                new System.Logger() {
                    @Override
                    public String getName() {
                        return "t";
                    }

                    @Override
                    public boolean isLoggable(Level level) {
                        return true;
                    }

                    @Override
                    public void log(
                            Level level,
                            java.util.ResourceBundle bundle,
                            String message,
                            Throwable thrown) {
                        logs.add(level + " " + message);
                    }

                    @Override
                    public void log(
                            Level level,
                            java.util.ResourceBundle bundle,
                            String format,
                            Object... p) {
                        logs.add(level + " " + format);
                    }
                };
        return new PaperPluginBinding().compat(root.resolve("plugins"), settings, log);
    }

    @Test
    void aScanGrantIsCachedAndLogged() throws IOException {
        jar("Needy", "net/minecraft/server/MinecraftServer");
        jar("Plain", null);
        List<String> logs = new ArrayList<>();
        CompatDecisions d = run(auto(), logs);
        assertThat(d.nms("Needy")).isTrue();
        assertThat(d.nms("Plain")).isFalse();
        assertThat(d.identity("Needy")).isFalse();
        assertThat(logs)
                .anyMatch(l -> l.startsWith("INFO NMS grant for Needy: granted (source: scan;"))
                .anyMatch(l -> l.startsWith("DEBUG NMS grant for Plain: none (source: none)"));
        PluginCompat needy =
                d.all().stream().filter(c -> c.name().equals("Needy")).findFirst().get();
        assertThat(d.sha256(root.resolve("plugins").resolve("Needy.jar")))
                .isEqualTo(needy.sha256());
        assertThat(
                        root.resolve(".eris")
                                .resolve("compat")
                                .resolve(
                                        needy.sha256()
                                                + "-"
                                                + CompatScanner.VERSION
                                                + ".properties"))
                .exists();
    }

    @Test
    void noPluginsCreatesNothing() throws IOException {
        Files.createDirectories(root.resolve("plugins"));
        List<String> logs = new ArrayList<>();
        CompatDecisions d = run(auto(), logs);
        assertThat(d.all()).isEmpty();
        assertThat(d.anyNms()).isFalse();
        assertThat(logs).isEmpty();
        assertThat(root.resolve(".eris")).doesNotExist();
    }

    @Test
    void autoOffOpensNothingAndLogsNothingForAdminLists() throws IOException {
        jar("Needy", "net/minecraft/server/MinecraftServer");
        CompatSettings off =
                new CompatSettings(
                        false,
                        NmsGrants.parse(List.of("Needy")),
                        NmsGrants.none(),
                        false,
                        NmsGrants.none(),
                        NmsGrants.none());
        List<String> logs = new ArrayList<>();
        CompatDecisions d = run(off, logs);
        assertThat(d.nms("Needy")).isTrue();
        assertThat(logs).noneMatch(l -> l.contains("source: scan"));
        assertThat(root.resolve(".eris").resolve("compat")).doesNotExist();
    }
}

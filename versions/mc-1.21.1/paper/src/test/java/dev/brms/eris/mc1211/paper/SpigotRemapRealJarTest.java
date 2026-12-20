// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.brms.eris.plugin.remap.SpigotMappings;
import dev.brms.eris.plugin.remap.TinyMappings;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Opt-in check against real files, never run by default and never committed data: it needs the real
 * {@code reobf.tiny} (extracted from the pinned Paper jar), a jar with the game's Mojang-named
 * classes (that Paper jar), a Spigot-mapped plugin jar and, optionally, the jar Paper's own
 * remapper produced for it.
 *
 * <pre>
 * -Deris.remap.reobfTiny=...  -Deris.remap.gameJar=...  -Deris.remap.input=WorldEdit-7.3.9.jar
 * -Deris.remap.expected=.paper-remapped/WorldEdit-7.3.9.jar  [-Deris.remap.report=report.txt]
 * </pre>
 *
 * The comparison is by name, per class: the class set, the declared fields and methods, and every
 * class, field and method reference in the code. The diff count is printed and written to the
 * report file; this test asserts only that the class set matches and that no Spigot-mapped
 * reference of the file is left.
 */
class SpigotRemapRealJarTest {

    private static final String TINY = System.getProperty("eris.remap.reobfTiny");
    private static final String GAME = System.getProperty("eris.remap.gameJar");
    private static final String INPUT = System.getProperty("eris.remap.input");
    private static final String EXPECTED = System.getProperty("eris.remap.expected");
    private static final String REPORT = System.getProperty("eris.remap.report");

    @Test
    void remappedJarAgreesWithPapersByName() throws Exception {
        assumeTrue(TINY != null && GAME != null && INPUT != null, "opt-in: see the class Javadoc");
        long t0 = System.nanoTime();
        SpigotMappings mappings;
        try (InputStream in = Files.newInputStream(Path.of(TINY))) {
            mappings = SpigotMappings.of(TinyMappings.read(in));
        }
        long parsed = System.nanoTime();
        Map<String, byte[]> classes = new LinkedHashMap<>();
        try (ZipFile zip = new ZipFile(INPUT)) {
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                ZipEntry entry = e.nextElement();
                if (entry.getName().endsWith(".class")
                        && !entry.getName().endsWith("module-info.class")) {
                    classes.put(entry.getName(), zip.getInputStream(entry).readAllBytes());
                }
            }
        }
        Map<String, byte[]> remapped;
        try (URLClassLoader game =
                new URLClassLoader(new URL[] {Path.of(GAME).toUri().toURL()}, null)) {
            remapped =
                    new SpigotRemapper()
                            .remap(
                                    mappings,
                                    new GameClassHierarchy(
                                            new dev.brms.eris.plugin.remap.LoaderGameClassBytes(
                                                    game)),
                                    classes);
        }
        long done = System.nanoTime();
        StringBuilder report = new StringBuilder();
        report.append("tiny parse ms: ").append((parsed - t0) / 1_000_000).append('\n');
        report.append("remap ms: ").append((done - parsed) / 1_000_000).append('\n');
        report.append("classes: ").append(classes.size()).append('\n');

        // No reference left that the file would rename.
        int leftover = 0;
        for (Map.Entry<String, byte[]> e : remapped.entrySet()) {
            for (String ref : Shape.of(e.getValue()).refs) {
                String owner =
                        ref.substring(0, ref.indexOf('.') < 0 ? ref.length() : ref.indexOf('.'));
                if (owner.contains("v1_21_R1")) {
                    leftover++;
                }
            }
        }
        report.append("references still naming v1_21_R1: ").append(leftover).append('\n');

        int classDiff = 0;
        int memberDiff = 0;
        if (EXPECTED != null) {
            Map<String, byte[]> theirs = new TreeMap<>();
            try (ZipFile zip = new ZipFile(EXPECTED)) {
                for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                    ZipEntry entry = e.nextElement();
                    if (entry.getName().endsWith(".class")
                            && !entry.getName().endsWith("module-info.class")) {
                        theirs.put(entry.getName(), zip.getInputStream(entry).readAllBytes());
                    }
                }
            }
            TreeSet<String> ours = new TreeSet<>(remapped.keySet());
            TreeSet<String> onlyOurs = new TreeSet<>(ours);
            onlyOurs.removeAll(theirs.keySet());
            TreeSet<String> onlyTheirs = new TreeSet<>(theirs.keySet());
            onlyTheirs.removeAll(ours);
            classDiff = onlyOurs.size() + onlyTheirs.size();
            report.append("class entries only in ours: ").append(onlyOurs).append('\n');
            report.append("class entries only in Paper's: ").append(onlyTheirs).append('\n');
            List<String> lines = new ArrayList<>();
            for (String name : ours) {
                byte[] other = theirs.get(name);
                if (other == null) {
                    continue;
                }
                Shape a = Shape.of(remapped.get(name));
                Shape b = Shape.of(other);
                for (String x : diff(a.declared, b.declared)) {
                    lines.add(name + " declared " + x);
                }
                for (String x : diff(a.refs, b.refs)) {
                    lines.add(name + " reference " + x);
                }
            }
            memberDiff = lines.size();
            report.append("members/references that differ: ").append(memberDiff).append('\n');
            lines.stream().limit(200).forEach(l -> report.append("  ").append(l).append('\n'));
        }
        System.out.println(report);
        if (REPORT != null) {
            Files.writeString(Path.of(REPORT), report.toString());
        }
        assertThat(leftover).isZero();
        if (EXPECTED != null) {
            assertThat(classDiff).as("class entries that differ from Paper's").isZero();
        }
    }

    /** Symmetric difference of two multisets, as "+x" (ours only) and "-x" (Paper only). */
    private static List<String> diff(List<String> ours, List<String> theirs) {
        List<String> out = new ArrayList<>();
        Map<String, Integer> count = new TreeMap<>();
        for (String s : ours) {
            count.merge(s, 1, Integer::sum);
        }
        for (String s : theirs) {
            count.merge(s, -1, Integer::sum);
        }
        count.forEach((k, v) -> {
            if (v > 0) {
                out.add("+" + k + (v > 1 ? " x" + v : ""));
            } else if (v < 0) {
                out.add("-" + k + (v < -1 ? " x" + -v : ""));
            }
        });
        return out;
    }

    /** Names a class declares and refers to, for comparison. */
    private static final class Shape {
        final List<String> declared = new ArrayList<>();
        final List<String> refs = new ArrayList<>();

        static Shape of(byte[] bytes) {
            Shape s = new Shape();
            new ClassReader(bytes)
                    .accept(
                            new ClassVisitor(Opcodes.ASM9) {
                                @Override
                                public void visit(
                                        int v,
                                        int a,
                                        String n,
                                        String sig,
                                        String sup,
                                        String[] i) {
                                    s.declared.add("class " + n + " extends " + sup);
                                    if (i != null) {
                                        for (String x : i) {
                                            s.declared.add("implements " + x);
                                        }
                                    }
                                }

                                @Override
                                public FieldVisitor visitField(
                                        int a, String n, String d, String sig, Object v) {
                                    s.declared.add("field " + n + " " + d);
                                    return null;
                                }

                                @Override
                                public MethodVisitor visitMethod(
                                        int a, String n, String d, String sig, String[] ex) {
                                    s.declared.add("method " + n + d);
                                    return new MethodVisitor(Opcodes.ASM9) {
                                        @Override
                                        public void visitMethodInsn(
                                                int op,
                                                String o,
                                                String n2,
                                                String d2,
                                                boolean itf) {
                                            s.refs.add(o + "." + n2 + d2);
                                        }

                                        @Override
                                        public void visitFieldInsn(
                                                int op, String o, String n2, String d2) {
                                            s.refs.add(o + "." + n2 + " " + d2);
                                        }

                                        @Override
                                        public void visitTypeInsn(int op, String t) {
                                            s.refs.add("type " + t);
                                        }

                                        @Override
                                        public void visitInvokeDynamicInsn(
                                                String n2, String d2, Handle h, Object... args) {
                                            s.refs.add(
                                                    "indy "
                                                            + h.getOwner()
                                                            + "."
                                                            + h.getName()
                                                            + h.getDesc());
                                        }
                                    };
                                }
                            },
                            ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            Collections.sort(s.declared);
            return s;
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.loader.NmsGrants;
import dev.brms.eris.plugin.remap.ClassHierarchy;
import dev.brms.eris.plugin.remap.SpigotMappings;
import dev.brms.eris.plugin.remap.SpigotRemapStage;
import dev.brms.eris.plugin.remap.TinyMappings;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * The Spigot remap engine on synthetic Spigot-mapped classes, with a small fixture mapping file
 * (see {@code remap/fixture.tiny}): class, field, method, inherited member, the CraftBukkit
 * relocation, the reflection strings and an end-to-end run through {@link SpigotRemapStage}.
 */
class SpigotRemapperTest implements Opcodes {

    private static final String WORLD_SERVER = "net/minecraft/server/level/WorldServer";
    private static final String BLOCK = "net/minecraft/world/level/block/Block";
    private static final String CRAFT_WORLD = "org/bukkit/craftbukkit/v1_21_R1/CraftWorld";

    static final ClassHierarchy GAME =
            name ->
                    switch (name) {
                        case "net/minecraft/server/level/ServerLevel" ->
                                List.of("net/minecraft/world/level/Level");
                        case "net/minecraft/world/level/Level" -> List.of("java/lang/Object");
                        default -> null;
                    };

    @TempDir Path dir;

    static SpigotMappings mappings() throws IOException {
        try (var in = SpigotRemapperTest.class.getResourceAsStream("/remap/fixture.tiny")) {
            return SpigotMappings.of(TinyMappings.read(in));
        }
    }

    /** A plugin class written against Spigot names. */
    static byte[] plugin() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(V21, ACC_PUBLIC, "com/x/Plugin", null, "java/lang/Object", null);
        MethodVisitor m =
                cw.visitMethod(
                        ACC_PUBLIC | ACC_STATIC, "run", "(L" + WORLD_SERVER + ";)V", null, null);
        m.visitCode();
        // Inherited method: WorldServer.a(I) is declared on World, mapped getBlock.
        m.visitVarInsn(ALOAD, 0);
        m.visitInsn(ICONST_0);
        m.visitMethodInsn(INVOKEVIRTUAL, WORLD_SERVER, "a", "(I)L" + BLOCK + ";", false);
        m.visitInsn(POP);
        // Inherited field: WorldServer.b (I) is declared on World, mapped seaLevel.
        m.visitVarInsn(ALOAD, 0);
        m.visitFieldInsn(GETFIELD, WORLD_SERVER, "b", "I");
        m.visitInsn(POP);
        // Own method of the class: n() is tickServer.
        m.visitVarInsn(ALOAD, 0);
        m.visitMethodInsn(INVOKEVIRTUAL, WORLD_SERVER, "n", "()V", false);
        // The CraftBukkit relocation.
        m.visitTypeInsn(NEW, CRAFT_WORLD);
        m.visitInsn(POP);
        // Reflection with constants.
        m.visitLdcInsn("net.minecraft.world.level.World");
        m.visitMethodInsn(
                INVOKESTATIC,
                "java/lang/Class",
                "forName",
                "(Ljava/lang/String;)Ljava/lang/Class;",
                false);
        m.visitInsn(POP);
        m.visitLdcInsn("org.bukkit.craftbukkit.v1_21_R1.CraftWorld");
        m.visitMethodInsn(
                INVOKESTATIC,
                "java/lang/Class",
                "forName",
                "(Ljava/lang/String;)Ljava/lang/Class;",
                false);
        m.visitInsn(POP);
        m.visitLdcInsn("org.bukkit.craftbukkit.v1_21_R1.NotInTheFile");
        m.visitMethodInsn(
                INVOKESTATIC,
                "java/lang/Class",
                "forName",
                "(Ljava/lang/String;)Ljava/lang/Class;",
                false);
        m.visitInsn(POP);
        // World.class.getDeclaredMethod("a", int.class)
        m.visitLdcInsn(Type.getObjectType("net/minecraft/world/level/World"));
        m.visitLdcInsn("a");
        m.visitInsn(ICONST_1);
        m.visitTypeInsn(ANEWARRAY, "java/lang/Class");
        m.visitInsn(DUP);
        m.visitInsn(ICONST_0);
        m.visitFieldInsn(GETSTATIC, "java/lang/Integer", "TYPE", "Ljava/lang/Class;");
        m.visitInsn(AASTORE);
        m.visitMethodInsn(
                INVOKEVIRTUAL,
                "java/lang/Class",
                "getDeclaredMethod",
                "(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;",
                false);
        m.visitInsn(POP);
        // WorldServer.class.getField("n")? No: getMethod("n") walks to the class itself.
        m.visitLdcInsn(Type.getObjectType(WORLD_SERVER));
        m.visitLdcInsn("n");
        m.visitInsn(ICONST_0);
        m.visitTypeInsn(ANEWARRAY, "java/lang/Class");
        m.visitMethodInsn(
                INVOKEVIRTUAL,
                "java/lang/Class",
                "getMethod",
                "(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;",
                false);
        m.visitInsn(POP);
        m.visitInsn(RETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A plugin class that extends a game class, overrides n() and declares its own field b. */
    static byte[] subclass() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(V21, ACC_PUBLIC, "com/x/MyWorld", null, WORLD_SERVER, null);
        cw.visitField(ACC_PUBLIC, "b", "I", null, null).visitEnd();
        cw.visitField(ACC_PUBLIC, "c", "I", null, null).visitEnd();
        MethodVisitor m = cw.visitMethod(ACC_PUBLIC, "n", "()V", null, null);
        m.visitCode();
        m.visitVarInsn(ALOAD, 0);
        m.visitFieldInsn(GETFIELD, "com/x/MyWorld", "b", "I");
        m.visitInsn(POP);
        m.visitVarInsn(ALOAD, 0);
        m.visitMethodInsn(INVOKESPECIAL, WORLD_SERVER, "n", "()V", false);
        m.visitInsn(RETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** What a class refers to: "owner.name desc" for members, "ldc ..." for constants. */
    private static List<String> refs(byte[] bytes) {
        List<String> out = new ArrayList<>();
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(ASM9) {
                            @Override
                            public void visit(
                                    int v, int a, String name, String sig, String sup, String[] i) {
                                out.add("class " + name + " extends " + sup);
                            }

                            @Override
                            public FieldVisitor visitField(
                                    int a, String name, String desc, String sig, Object value) {
                                out.add("declares field " + name + " " + desc);
                                return null;
                            }

                            @Override
                            public MethodVisitor visitMethod(
                                    int a, String name, String desc, String sig, String[] ex) {
                                out.add("declares method " + name + desc);
                                return new MethodVisitor(ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            int op, String o, String n, String d, boolean itf) {
                                        out.add(o + "." + n + d);
                                    }

                                    @Override
                                    public void visitFieldInsn(
                                            int op, String o, String n, String d) {
                                        out.add(o + "." + n + " " + d);
                                    }

                                    @Override
                                    public void visitTypeInsn(int op, String t) {
                                        out.add("type " + t);
                                    }

                                    @Override
                                    public void visitLdcInsn(Object c) {
                                        out.add("ldc " + c);
                                    }
                                };
                            }
                        },
                        0);
        return out;
    }

    private Map<String, byte[]> remap(Map<String, byte[]> classes) throws IOException {
        return new SpigotRemapper().remap(mappings(), GAME, classes);
    }

    @Test
    void remapsReferencesInheritedMembersRelocation() throws IOException {
        Map<String, byte[]> out = remap(Map.of("com/x/Plugin.class", plugin()));
        List<String> refs = refs(out.get("com/x/Plugin.class"));
        String level = "net/minecraft/server/level/ServerLevel";
        assertThat(refs)
                .contains(
                        "declares method run(L" + level + ";)V",
                        level + ".getBlock(I)L" + BLOCK + ";", // inherited method, owner renamed
                        level + ".seaLevel I", // inherited field
                        level + ".tickServer()V",
                        "type org/bukkit/craftbukkit/CraftWorld"); // relocation: v1_21_R1 goes
        // Strings are the run-time proxy's business (ADR-017 Amendment C): the stage leaves them,
        // so a name is never mapped twice.
        assertThat(refs)
                .contains(
                        "ldc net.minecraft.world.level.World",
                        "ldc org.bukkit.craftbukkit.v1_21_R1.CraftWorld",
                        "ldc org.bukkit.craftbukkit.v1_21_R1.NotInTheFile",
                        "ldc a",
                        "ldc n");
        List<String> code = refs.stream().filter(r -> !r.startsWith("ldc ")).toList();
        assertThat(code).noneMatch(r -> r.contains("v1_21_R1"));
        assertThat(code).noneMatch(r -> r.contains("WorldServer"));
    }

    @Test
    void pluginClassExtendingAGameClassKeepsItsOwnFieldAndRenamesTheOverride() throws IOException {
        Map<String, byte[]> out = remap(Map.of("com/x/MyWorld.class", subclass()));
        List<String> refs = refs(out.get("com/x/MyWorld.class"));
        assertThat(refs)
                .contains(
                        "class com/x/MyWorld extends net/minecraft/server/level/ServerLevel",
                        "declares method tickServer()V", // overrides the mapped n()
                        "declares field b I", // shadows the game's field: not renamed
                        "com/x/MyWorld.b I",
                        "net/minecraft/server/level/ServerLevel.tickServer()V");
    }

    @Test
    void aRenamedClassGetsANewEntryNameUnderItsVersionRoot() throws IOException {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(V21, ACC_PUBLIC, CRAFT_WORLD, null, "java/lang/Object", null);
        cw.visitEnd();
        byte[] shaded = cw.toByteArray();
        Map<String, byte[]> in = new LinkedHashMap<>();
        in.put("org/bukkit/craftbukkit/v1_21_R1/CraftWorld.class", shaded);
        in.put("META-INF/versions/17/org/bukkit/craftbukkit/v1_21_R1/CraftWorld.class", shaded);
        assertThat(remap(in).keySet())
                .containsExactly(
                        "org/bukkit/craftbukkit/CraftWorld.class",
                        "META-INF/versions/17/org/bukkit/craftbukkit/CraftWorld.class");
    }

    @Test
    void endToEndThroughTheStageAndItsCache() throws IOException {
        Path tiny = dir.resolve("reobf.tiny");
        try (var in = SpigotRemapperTest.class.getResourceAsStream("/remap/fixture.tiny")) {
            Files.write(tiny, in.readAllBytes());
        }
        Path jar = dir.resolve("Plug.jar");
        try (OutputStream out = Files.newOutputStream(jar);
                ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("plugin.yml"));
            zip.write("name: Plug\n".getBytes());
            zip.putNextEntry(new ZipEntry("com/x/Plugin.class"));
            zip.write(plugin());
            zip.putNextEntry(new ZipEntry("com/x/MyWorld.class"));
            zip.write(subclass());
        }
        System.Logger quiet = new QuietLogger();
        SpigotRemapStage stage =
                new SpigotRemapStage(
                        true,
                        NmsGrants.parse(List.of("Plug")),
                        () -> Optional.of(tiny),
                        GAME,
                        new SpigotRemapper(),
                        dir.resolve("remapped"),
                        quiet);
        Path remapped = stage.prepare("Plug", jar);
        assertThat(remapped).isNotEqualTo(jar);
        try (ZipFile zip = new ZipFile(remapped.toFile())) {
            byte[] bytes = zip.getInputStream(zip.getEntry("com/x/Plugin.class")).readAllBytes();
            assertThat(refs(bytes)).contains("ldc net.minecraft.world.level.World");
            assertThat(zip.getEntry("plugin.yml")).isNotNull();
        }
        assertThat(stage.prepare("Plug", jar)).isEqualTo(remapped);
    }

    private static final class QuietLogger implements System.Logger {
        @Override
        public String getName() {
            return "quiet";
        }

        @Override
        public boolean isLoggable(Level level) {
            return false;
        }

        @Override
        public void log(Level l, java.util.ResourceBundle b, String m, Throwable t) {}

        @Override
        public void log(Level l, java.util.ResourceBundle b, String f, Object... p) {}
    }
}

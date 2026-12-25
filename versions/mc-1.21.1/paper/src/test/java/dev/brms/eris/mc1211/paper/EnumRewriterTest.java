// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.mc1211.paper.generator.EnumRewriter;
import java.io.InputStream;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LdcInsnNode;

/** ADR-057 decisions 2 and 5: the build-time rewrite itself. */
class EnumRewriterTest {

    private static byte[] original(String name) throws Exception {
        try (URLClassLoader originals = EnumFixtures.originals();
                InputStream in = originals.getResourceAsStream(name + ".class")) {
            return in.readAllBytes();
        }
    }

    @Test
    void theGeneratedDirectoryHoldsTheReplacedClassesAndNothingElse() throws Exception {
        Path dir = Path.of(System.getProperty("eris.enumsDir"));
        try (var files = Files.walk(dir)) {
            assertThat(
                            files.filter(Files::isRegularFile)
                                    .map(f -> dir.relativize(f).toString().replace('\\', '/'))
                                    .toList())
                    .containsExactlyInAnyOrder(
                            "org/bukkit/block/Biome.class",
                            "org/bukkit/entity/EntityType.class",
                            "io/papermc/paper/tag/EntityTags.class",
                            "org/bukkit/Material.class",
                            "com/destroystokyo/paper/MaterialSetTag.class");
        }
    }

    @Test
    void entityTagsWithOtherNamePatternsFailTheBuild() throws Exception {
        byte[] original = original(EnumRewriter.ENTITY_TAGS);
        ClassNode node = new ClassNode();
        new ClassReader(original).accept(node, 0);
        for (var method : node.methods) {
            for (var insn : method.instructions) {
                if (insn instanceof LdcInsnNode ldc && "HORSE".equals(ldc.cst)) {
                    ldc.cst = "PIG";
                }
            }
        }
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        assertThatThrownBy(
                        () -> EnumRewriter.rewrite(EnumRewriter.ENTITY_TAGS, writer.toByteArray()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PIG");
        // Rewritten already: the two name calls are gone.
        byte[] rewritten = EnumRewriter.rewrite(EnumRewriter.ENTITY_TAGS, original);
        assertThatThrownBy(() -> EnumRewriter.rewrite(EnumRewriter.ENTITY_TAGS, rewritten))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("by the names []");
    }

    @Test
    void entityTagsThatLockOtherSetsFailTheBuild() throws Exception {
        ClassNode node = node(original(EnumRewriter.ENTITY_TAGS));
        for (var method : node.methods) {
            for (var insn : method.instructions) {
                if (insn instanceof LdcInsnNode ldc && "HORSES".equals(ldc.cst)) {
                    ldc.cst = "OTHER_SET";
                }
            }
        }
        assertThatThrownBy(() -> EnumRewriter.rewrite(EnumRewriter.ENTITY_TAGS, write(node)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("locks [MINECARTS]");
    }

    @Test
    void anotherEntityClassGetterFailsTheBuild() throws Exception {
        ClassNode node = node(original(EnumRewriter.ENTITY_TYPE));
        for (var method : node.methods) {
            if (method.name.equals("getEntityClass")) {
                InsnList extra = new InsnList();
                extra.add(new InsnNode(Opcodes.ACONST_NULL));
                extra.add(new InsnNode(Opcodes.POP));
                method.instructions.insert(extra);
            }
        }
        assertThatThrownBy(() -> EnumRewriter.rewrite(EnumRewriter.ENTITY_TYPE, write(node)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("another getEntityClass()");
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static byte[] write(ClassNode node) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    @Test
    void aClassOfAnotherShapeFailsTheBuild() throws Exception {
        for (String name : List.of(EnumRewriter.ENTITY_TYPE, EnumRewriter.BIOME)) {
            byte[] original = original(name);
            ClassWriter writer = new ClassWriter(0);
            new ClassReader(original).accept(writer, 0);
            writer.visitField(Opcodes.ACC_PRIVATE, "another", "I", null, null).visitEnd();
            assertThatThrownBy(() -> EnumRewriter.rewrite(name, writer.toByteArray()))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("ADR-057")
                    .hasMessageContaining("instance fields");
            // A class that was already rewritten has one constructor too many.
            byte[] rewritten = EnumRewriter.rewrite(name, original);
            assertThatThrownBy(() -> EnumRewriter.rewrite(name, rewritten))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("constructors");
        }
    }

    @Test
    void aMaterialOfAnotherShapeFailsTheBuild() throws Exception {
        byte[] original = original(EnumRewriter.MATERIAL);
        ClassNode node = node(original);
        node.fields.removeIf(field -> field.name.equals("maxStack"));
        assertThatThrownBy(() -> EnumRewriter.rewrite(EnumRewriter.MATERIAL, write(node)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("instance fields");
        byte[] rewritten = EnumRewriter.rewrite(EnumRewriter.MATERIAL, original);
        assertThatThrownBy(() -> EnumRewriter.rewrite(EnumRewriter.MATERIAL, rewritten))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aMaterialSetTagThatListsValuesAnotherWayFailsTheBuild() throws Exception {
        byte[] original = original(EnumRewriter.MATERIAL_SET_TAG);
        byte[] rewritten = EnumRewriter.rewrite(EnumRewriter.MATERIAL_SET_TAG, original);
        assertThatThrownBy(() -> EnumRewriter.rewrite(EnumRewriter.MATERIAL_SET_TAG, rewritten))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("getAllPossibleValues");
    }
}

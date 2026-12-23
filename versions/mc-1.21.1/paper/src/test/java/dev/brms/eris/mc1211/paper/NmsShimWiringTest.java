// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.ChunkBridge;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.MappingsProvider;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.plugin.NmsAccess;
import dev.brms.eris.plugin.loader.FacadeLoader;
import dev.brms.eris.plugin.loader.NmsGrants;
import dev.brms.eris.plugin.loader.PluginClassTransformer;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** The NMS shims follow the grant, whether or not a Spigot remap stage exists. */
class NmsShimWiringTest {

    private static final String CONNECTION =
            "net/minecraft/server/network/ServerGamePacketListenerImpl";

    @TempDir Path root;

    /** A facade that only provides the server; found through {@code ServiceLoader}. */
    public static final class OnlyServer implements CraftFacade {
        @Override
        public ErisServer newServer(GameBridge bridge, Object serverHandle) {
            return new ErisServer(bridge);
        }

        @Override
        public Player newPlayer(ErisServer server, PlayerBridge player) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ErisWorld newWorld(ErisServer server, WorldBridge world) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ErisChunk newChunk(ErisServer server, ChunkBridge chunk) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Entity newEntity(ErisServer server, EntityBridge entity, EntityShape shape) {
            throw new UnsupportedOperationException();
        }

        @Override
        public LivingEntity newLivingEntity(
                ErisServer server, LivingEntityBridge entity, EntityShape shape) {
            throw new UnsupportedOperationException();
        }
    }

    private static byte[] teleportCaller() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "T", null, "java/lang/Object", null);
        MethodVisitor m = writer.visitMethod(Opcodes.ACC_STATIC, "m", "()V", null, null);
        m.visitCode();
        m.visitInsn(Opcodes.ACONST_NULL);
        m.visitInsn(Opcodes.ACONST_NULL);
        m.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, CONNECTION, "teleport", "(Lorg/bukkit/Location;)V", false);
        m.visitInsn(Opcodes.RETURN);
        m.visitMaxs(2, 0);
        m.visitEnd();
        return writer.toByteArray();
    }

    private void check(String erisToml, MappingsProvider provider) throws IOException {
        Path services = root.resolve("facade/META-INF/services");
        Files.createDirectories(services);
        Files.writeString(
                services.resolve(CraftFacade.class.getName()),
                OnlyServer.class.getName() + "\n",
                StandardCharsets.UTF_8);
        Files.writeString(root.resolve("eris.toml"), erisToml);
        ClassLoader layer = getClass().getClassLoader();
        try (FacadeLoader facade =
                new FacadeLoader(List.of(root.resolve("facade")), layer, layer)) {
            PaperBinding binding =
                    new PaperBinding(
                            new FakeBridge(),
                            layer,
                            root.resolve("plugins"),
                            System.getLogger("eris-test"),
                            new NmsAccess(
                                    facade, new Object(), NmsGrants.parse(List.of("Granted"))));
            try {
                binding.mappings(provider);
                byte[] input = teleportCaller();

                PluginClassTransformer granted = binding.host().transformers("Granted", "Granted");
                PluginClassTransformer other = binding.host().transformers("Other", "Other");

                assertThat(granted.transform("T", input)).isNotEqualTo(input);
                assertThat(other.transform("T", input)).isEqualTo(input);
                assertThat(binding.host().remapping()).isFalse();
            } finally {
                binding.close();
            }
        }
    }

    @Test
    void aGrantedPluginKeepsItsShimsWithTheRemapperOff() throws IOException {
        check("[plugins]\nremap-spigot = false\n", () -> Optional.empty());
    }

    @Test
    void aGrantedPluginKeepsItsShimsWithoutAMappingsProvider() throws IOException {
        check("", null);
    }

    // ---- ADR-012, amendment on reflective members (test 5) ------------------------------------

    /** A plugin whose main class has {@code static Object probe(Class)}, one reflective call. */
    private static void pluginJar(Path jar, String name, String main) throws IOException {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC,
                main,
                null,
                "org/bukkit/plugin/java/JavaPlugin",
                null);
        MethodVisitor init = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(
                Opcodes.INVOKESPECIAL, "org/bukkit/plugin/java/JavaPlugin", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(1, 1);
        init.visitEnd();
        MethodVisitor probe =
                writer.visitMethod(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                        "probe",
                        "(Ljava/lang/Class;)Ljava/lang/Object;",
                        null,
                        null);
        probe.visitCode();
        probe.visitVarInsn(Opcodes.ALOAD, 0);
        probe.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "java/lang/Class",
                "getDeclaredFields",
                "()[Ljava/lang/reflect/Field;",
                false);
        probe.visitInsn(Opcodes.ARETURN);
        probe.visitMaxs(1, 1);
        probe.visitEnd();
        writer.visitEnd();
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new ZipEntry("plugin.yml"));
            zip.write(
                    ("name: "
                                    + name
                                    + "\nversion: 5.3.0\nmain: "
                                    + main.replace('/', '.')
                                    + "\napi-version: '1.21'\n")
                            .getBytes(StandardCharsets.UTF_8));
            zip.putNextEntry(new ZipEntry(main + ".class"));
            zip.write(writer.toByteArray());
            // The test has no facade: a stand-in in the jar answers for the shim.
            zip.putNextEntry(new ZipEntry(NmsShimRewriter.SHIMS + ".class"));
            zip.write(shimStandIn());
        }
    }

    /** A stand-in for the facade's shim, which answers with a marker. */
    private static byte[] shimStandIn() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC,
                NmsShimRewriter.SHIMS,
                null,
                "java/lang/Object",
                null);
        MethodVisitor m =
                writer.visitMethod(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                        "getDeclaredFields",
                        "(Ljava/lang/Class;)[Ljava/lang/reflect/Field;",
                        null,
                        null);
        m.visitCode();
        m.visitInsn(Opcodes.ICONST_0);
        m.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/reflect/Field");
        m.visitInsn(Opcodes.ARETURN);
        m.visitMaxs(1, 1);
        m.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static Object probe(PaperBinding binding, String plugin, String main) throws Exception {
        return binding.runtime()
                .plugin(plugin)
                .orElseThrow()
                .classLoader()
                .loadClass(main)
                .getMethod("probe", Class.class)
                .invoke(null, NmsShimWiringTest.class);
    }

    @Test
    void theHostGivesTheReflectiveRowsByThePluginYmlName() throws Exception {
        Path services = root.resolve("facade/META-INF/services");
        Files.createDirectories(services);
        Files.writeString(
                services.resolve(CraftFacade.class.getName()), OnlyServer.class.getName() + "\n");
        Path plugins = Files.createDirectories(root.resolve("plugins"));
        pluginJar(plugins.resolve("a-jar-name.jar"), "ProtocolLib", "wiring/Plib");
        pluginJar(plugins.resolve("other.jar"), "Other", "wiring/Other");
        Files.writeString(root.resolve("eris.toml"), "");
        ClassLoader layer = getClass().getClassLoader();
        try (FacadeLoader facade =
                new FacadeLoader(List.of(root.resolve("facade")), layer, layer)) {
            PaperBinding binding =
                    new PaperBinding(
                            new FakeBridge(),
                            layer,
                            plugins,
                            System.getLogger("eris-test"),
                            new NmsAccess(
                                    facade,
                                    new Object(),
                                    NmsGrants.parse(List.of("ProtocolLib", "Other"))));
            try {
                binding.start();

                assertThat((Object[]) probe(binding, "ProtocolLib", "wiring.Plib")).isEmpty();
                assertThat((Object[]) probe(binding, "Other", "wiring.Other")).isNotEmpty();
            } finally {
                binding.close();
            }
        }
    }
}

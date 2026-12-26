// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.loader.PluginClassTransformer;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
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

    // ---- ADR-012, amendment on reflective members (tests 1 to 4 and 6) -------------------------

    private static final String CLASS = "java/lang/Class";
    private static final String LOOKUP = "java/lang/invoke/MethodHandles$Lookup";
    private static final String SPIGOT = "dev/brms/eris/mc1211/paper/SpigotReflection";
    private static final String HANDLE = "Ljava/lang/invoke/MethodHandle;";
    private static final String NAMED =
            "(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/Class;)" + HANDLE;
    private static final String NAMED_STATIC = "(L" + LOOKUP + ";" + NAMED.substring(1);

    /** One call, in a static method of its own whose parameters are what the call consumes. */
    private record Call(int opcode, String owner, String name, String descriptor) {

        String parameters() {
            String receiver = opcode == Opcodes.INVOKESTATIC ? "" : "L" + owner + ";";
            return "(" + receiver + descriptor.substring(1, descriptor.indexOf(')')) + ")V";
        }
    }

    private static final Call FIELDS =
            new Call(
                    Opcodes.INVOKEVIRTUAL,
                    CLASS,
                    "getDeclaredFields",
                    "()[Ljava/lang/reflect/Field;");
    private static final Call METHODS =
            new Call(
                    Opcodes.INVOKEVIRTUAL,
                    CLASS,
                    "getDeclaredMethods",
                    "()[Ljava/lang/reflect/Method;");
    private static final Call UNREFLECT =
            new Call(
                    Opcodes.INVOKEVIRTUAL,
                    LOOKUP,
                    "unreflect",
                    "(Ljava/lang/reflect/Method;)" + HANDLE);
    private static final Call GETTER = new Call(Opcodes.INVOKEVIRTUAL, LOOKUP, "findGetter", NAMED);
    private static final Call SETTER = new Call(Opcodes.INVOKEVIRTUAL, LOOKUP, "findSetter", NAMED);
    private static final Call MAPPED_GETTER =
            new Call(Opcodes.INVOKESTATIC, SPIGOT, "findGetter", NAMED_STATIC);
    private static final Call MAPPED_SETTER =
            new Call(Opcodes.INVOKESTATIC, SPIGOT, "findSetter", NAMED_STATIC);

    private static byte[] calling(Call... made) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "T", null, "java/lang/Object", null);
        for (int i = 0; i < made.length; i++) {
            Call call = made[i];
            MethodVisitor m =
                    writer.visitMethod(Opcodes.ACC_STATIC, "m" + i, call.parameters(), null, null);
            m.visitCode();
            int slot = 0;
            for (org.objectweb.asm.Type type :
                    org.objectweb.asm.Type.getArgumentTypes(call.parameters())) {
                m.visitVarInsn(Opcodes.ALOAD, slot++);
            }
            m.visitMethodInsn(call.opcode(), call.owner(), call.name(), call.descriptor(), false);
            m.visitInsn(Opcodes.POP);
            m.visitInsn(Opcodes.RETURN);
            m.visitMaxs(slot, slot);
            m.visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static String shim(String name, String descriptor) {
        return Opcodes.INVOKESTATIC + " " + NmsShimRewriter.SHIMS + "." + name + descriptor;
    }

    private static final String FIELDS_SHIM =
            shim("getDeclaredFields", "(Ljava/lang/Class;)[Ljava/lang/reflect/Field;");
    private static final String METHODS_SHIM =
            shim("getDeclaredMethods", "(Ljava/lang/Class;)[Ljava/lang/reflect/Method;");
    private static final String UNREFLECT_SHIM =
            shim("unreflect", "(L" + LOOKUP + ";Ljava/lang/reflect/Method;)" + HANDLE);

    @Test
    void eachOfTheSevenRowsBecomesItsShim() {
        byte[] input =
                calling(FIELDS, METHODS, UNREFLECT, GETTER, SETTER, MAPPED_GETTER, MAPPED_SETTER);

        byte[] output = new NmsShimRewriter("ProtocolLib", new Log()).transform("T", input);

        assertThat(calls(output))
                .containsExactly(
                        FIELDS_SHIM,
                        METHODS_SHIM,
                        UNREFLECT_SHIM,
                        shim("findGetter", NAMED_STATIC),
                        shim("findSetter", NAMED_STATIC),
                        shim("findGetterMapped", NAMED_STATIC),
                        shim("findSetterMapped", NAMED_STATIC));
    }

    @Test
    void theReflectionRedirectsRunFirstSoTheMappedShimsApply() {
        byte[] input = calling(FIELDS, METHODS, UNREFLECT, GETTER, SETTER);
        for (boolean reflection : new boolean[] {true, false}) {
            byte[] output =
                    PluginTransformers.forPlugin("ProtocolLib", false, reflection, true, new Log())
                            .transform("T", input);

            String suffix = reflection ? "Mapped" : "";
            assertThat(calls(output))
                    .as("reflection " + reflection)
                    .containsExactly(
                            FIELDS_SHIM,
                            METHODS_SHIM,
                            UNREFLECT_SHIM,
                            shim("findGetter" + suffix, NAMED_STATIC),
                            shim("findSetter" + suffix, NAMED_STATIC));
        }
    }

    @Test
    void aSecondPassOfAReflectiveRewriteReturnsTheSameArrayAndTheClassLoads() throws Exception {
        for (boolean reflection : new boolean[] {true, false}) {
            PluginClassTransformer transformer =
                    PluginTransformers.forPlugin("ProtocolLib", false, reflection, true, new Log());
            byte[] once =
                    transformer.transform("T", calling(FIELDS, METHODS, UNREFLECT, GETTER, SETTER));

            byte[] twice = new NmsShimRewriter("ProtocolLib", new Log()).transform("T", once);

            assertThat(twice).isSameAs(once);
            Loader loader = new Loader();
            loader.define(twice);
            // Initialising links the class, which runs the verifier.
            Class.forName("T", true, loader);
        }
    }

    @Test
    void withoutTheGrantOrTheNameNoReflectiveShimAppears() {
        byte[] input = calling(FIELDS, METHODS, UNREFLECT, GETTER, SETTER, MAPPED_GETTER);
        byte[] ungranted =
                PluginTransformers.forPlugin("ProtocolLib", false, true, false, new Log())
                        .transform("T", input);

        assertThat(calls(ungranted)).noneMatch(call -> call.contains(NmsShimRewriter.SHIMS));
        NmsShimRewriter other = new NmsShimRewriter("SkinsRestorer", new Log());
        assertThat(other.transform("T", input)).isSameAs(input);
        byte[] teleport = callerOf(CONNECTION, false);
        assertThat(calls(other.transform("T", teleport)))
                .anyMatch(call -> call.contains(NmsShimRewriter.SHIMS + ".teleport"));
    }

    @Test
    void theNeighbouringCallsAreUnchanged() {
        NmsShimRewriter rewriter = new NmsShimRewriter("ProtocolLib", new Log());
        byte[] input =
                calling(
                        new Call(
                                Opcodes.INVOKEVIRTUAL,
                                LOOKUP,
                                "unreflectConstructor",
                                "(Ljava/lang/reflect/Constructor;)" + HANDLE),
                        new Call(
                                Opcodes.INVOKEVIRTUAL,
                                CLASS,
                                "getFields",
                                "()[Ljava/lang/reflect/Field;"),
                        new Call(
                                Opcodes.INVOKEVIRTUAL,
                                "x/Other",
                                "getDeclaredFields",
                                "()[Ljava/lang/reflect/Field;"));

        assertThat(rewriter.transform("T", input)).isSameAs(input);
    }

    // ---- ADR-059, track A: the members WorldEdit's v1_21 adapter calls
    // ---------------------------

    private static final String LEVEL_CHUNK = "net/minecraft/world/level/chunk/LevelChunk";
    private static final String SERVER_LEVEL = "net/minecraft/server/level/ServerLevel";
    private static final String GAME_ENTITY = "net/minecraft/world/entity/Entity";
    private static final String BLOCK_STATE = "Lnet/minecraft/world/level/block/state/BlockState;";
    private static final String SET_BLOCK =
            "(Lnet/minecraft/core/BlockPos;" + BLOCK_STATE + "ZZ)" + BLOCK_STATE;
    private static final String SET_BIOME = "(IIILnet/minecraft/core/Holder;)V";
    private static final String ADD_ENTITY =
            "(L" + GAME_ENTITY + ";Lorg/bukkit/event/entity/CreatureSpawnEvent$SpawnReason;)V";
    private static final String WRAPPER = "()Lorg/bukkit/craftbukkit/entity/CraftEntity;";
    private static final String WORLD = "()Lorg/bukkit/craftbukkit/CraftWorld;";
    private static final String SERVER = "()Lorg/bukkit/craftbukkit/CraftServer;";

    private static void rewritesAlone(String owner, String name, String descriptor) {
        rewritesAlone(owner, name, descriptor, owner);
    }

    /** {@code parameter}: the receiver type the shim declares. */
    private static void rewritesAlone(
            String owner, String name, String descriptor, String parameter) {
        byte[] input = calling(new Call(Opcodes.INVOKEVIRTUAL, owner, name, descriptor));

        byte[] once = new NmsShimRewriter("WorldEdit", new Log()).transform("T", input);

        assertThat(calls(once))
                .containsExactly(shim(name, "(L" + parameter + ";" + descriptor.substring(1)));
        assertThat(new NmsShimRewriter("WorldEdit", new Log()).transform("T", once)).isSameAs(once);
    }

    @Test
    void setBlockStateWithDoPlaceBecomesItsShim() {
        rewritesAlone(LEVEL_CHUNK, "setBlockState", SET_BLOCK);
    }

    @Test
    void setBiomeOfAChunkBecomesItsShim() {
        rewritesAlone(LEVEL_CHUNK, "setBiome", SET_BIOME);
    }

    @Test
    void addFreshEntityWithPassengersAndAReasonBecomesItsShim() {
        rewritesAlone(SERVER_LEVEL, "addFreshEntityWithPassengers", ADD_ENTITY);
    }

    @Test
    void getBukkitEntityBecomesItsShim() {
        rewritesAlone(GAME_ENTITY, "getBukkitEntity", WRAPPER);
    }

    @Test
    void getWorldOfAServerLevelBecomesItsShim() {
        rewritesAlone(SERVER_LEVEL, "getWorld", WORLD, GAME_LEVEL);
    }

    @Test
    void getCraftServerBecomesItsShim() {
        rewritesAlone(SERVER_LEVEL, "getCraftServer", SERVER, GAME_LEVEL);
    }

    @Test
    void theVanillaNeighboursOfTheWorldEditRowsAreUnchanged() {
        byte[] input =
                calling(
                        new Call(
                                Opcodes.INVOKEVIRTUAL,
                                LEVEL_CHUNK,
                                "setBlockState",
                                "(Lnet/minecraft/core/BlockPos;"
                                        + BLOCK_STATE
                                        + "Z)"
                                        + BLOCK_STATE),
                        new Call(
                                Opcodes.INVOKEVIRTUAL,
                                "org/bukkit/Location",
                                "getWorld",
                                "()Lorg/bukkit/World;"));

        assertThat(new NmsShimRewriter("WorldEdit", new Log()).transform("T", input))
                .isSameAs(input);
    }

    // ---- the accessors through subclasses and covariant return types --------------------------

    private static final String GAME_LEVEL = "net/minecraft/world/level/Level";
    private static final String PLAYER = "net/minecraft/world/entity/player/Player";
    private static final String SERVER_PLAYER = "net/minecraft/server/level/ServerPlayer";
    private static final String ARMOR_STAND = "net/minecraft/world/entity/decoration/ArmorStand";
    private static final String HUMAN = "()Lorg/bukkit/craftbukkit/entity/CraftHumanEntity;";
    private static final String CRAFT_PLAYER = "()Lorg/bukkit/craftbukkit/entity/CraftPlayer;";

    private static String accessor(String shimName, String parameter, String descriptor) {
        return shim(shimName, "(L" + parameter + ";" + descriptor.substring(1));
    }

    private static List<String> rewritten(PluginClassTransformer rewriter, Call... made) {
        return calls(rewriter.transform("T", calling(made)));
    }

    private static Call virtual(String owner, String name, String descriptor) {
        return new Call(Opcodes.INVOKEVIRTUAL, owner, name, descriptor);
    }

    @Test
    void aCovariantAccessorOfAGameSubclassBecomesTheShimOfTheDeclaringClass() {
        NmsShimRewriter rewriter = new NmsShimRewriter("P", new Log());

        assertThat(
                        rewritten(
                                rewriter,
                                virtual(SERVER_PLAYER, "getBukkitEntity", CRAFT_PLAYER),
                                virtual(PLAYER, "getBukkitEntity", HUMAN),
                                virtual(ARMOR_STAND, "getBukkitEntity", WRAPPER),
                                virtual(SERVER_PLAYER, "getBukkitEntity", HUMAN),
                                virtual(GAME_LEVEL, "getWorld", WORLD),
                                virtual(GAME_LEVEL, "getCraftServer", SERVER)))
                .containsExactly(
                        accessor("getBukkitPlayer", SERVER_PLAYER, CRAFT_PLAYER),
                        accessor("getBukkitHumanEntity", PLAYER, HUMAN),
                        accessor("getBukkitEntity", GAME_ENTITY, WRAPPER),
                        accessor("getBukkitHumanEntity", PLAYER, HUMAN),
                        accessor("getWorld", GAME_LEVEL, WORLD),
                        accessor("getCraftServer", GAME_LEVEL, SERVER));
    }

    /** A class of the given superclass, declaring a method with each name and descriptor. */
    private static byte[] pluginClass(String name, String superName, String... declared) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, superName, null);
        for (int i = 0; i < declared.length; i += 2) {
            writer.visitMethod(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT,
                            declared[i],
                            declared[i + 1],
                            null,
                            null)
                    .visitEnd();
        }
        return writer.toByteArray();
    }

    private static Path jar(Path directory, Map<String, byte[]> classes) throws IOException {
        Path jar = directory.resolve("plugin.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            for (Map.Entry<String, byte[]> entry : classes.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey() + ".class"));
                zip.write(entry.getValue());
            }
        }
        return jar;
    }

    @Test
    void aPluginSubclassMatchesThroughItsSuperclassesInTheJar(@TempDir Path directory)
            throws IOException {
        Path jar =
                jar(
                        directory,
                        Map.of(
                                "p/Base", pluginClass("p/Base", ARMOR_STAND),
                                "p/Seat", pluginClass("p/Seat", "p/Base"),
                                "p/Own",
                                        pluginClass(
                                                "p/Own", ARMOR_STAND, "getBukkitEntity", WRAPPER),
                                "p/UnderOwn", pluginClass("p/UnderOwn", "p/Own"),
                                "p/Holder", pluginClass("p/Holder", "java/lang/Object"),
                                "p/Broken", new byte[] {1, 2, 3}));
        PluginClassTransformer rewriter =
                PluginTransformers.forPlugin("P", false, false, true, jar, new Log());

        assertThat(
                        rewritten(
                                rewriter,
                                virtual("p/Seat", "getBukkitEntity", WRAPPER),
                                new Call(
                                        Opcodes.INVOKESPECIAL,
                                        ARMOR_STAND,
                                        "getBukkitEntity",
                                        WRAPPER)))
                .containsOnly(accessor("getBukkitEntity", GAME_ENTITY, WRAPPER))
                .hasSize(2);
        // A declared accessor, a class outside the game, one not in the jar, one unreadable.
        for (String owner : List.of("p/Own", "p/UnderOwn", "p/Holder", "p/Absent", "p/Broken")) {
            byte[] input = calling(virtual(owner, "getBukkitEntity", WRAPPER));
            assertThat(rewriter.transform("T", input)).as(owner).isSameAs(input);
        }
        // The jar is not left open: Windows would refuse the delete.
        Files.delete(jar);
    }

    @Test
    void withoutAJarAPluginOwnerIsLeftAlone() {
        byte[] input = calling(virtual("p/Seat", "getBukkitEntity", WRAPPER));

        assertThat(new NmsShimRewriter("P", new Log()).transform("T", input)).isSameAs(input);
    }
}

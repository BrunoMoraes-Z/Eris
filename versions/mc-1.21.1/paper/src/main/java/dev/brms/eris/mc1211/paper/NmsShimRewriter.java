// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.plugin.loader.PluginClassTransformer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Reroutes the calls that a Spigot-mapped plugin makes to members CraftBukkit adds to Minecraft's
 * own classes (ADR-012, Amendment M5 and its ruling). The game classes on NeoForge are vanilla, so
 * such a member does not exist there; each row of {@link #ROWS} turns one call into a static call
 * of {@code org.bukkit.craftbukkit.util.NmsShims} in the facade, which does what the Paper member
 * does with vanilla calls.
 *
 * <p>Only plugins that hold the NMS grant get this transformer (see {@link PluginTransformers}).
 * The reflective rows (ADR-012, amendment on reflective members: {@code Level#world} and {@code
 * Level#getWorld()} found by reflection) are active only for the plugins of {@link
 * #REFLECTIVE_PLUGINS}; for any other plugin neither those rows nor their prefilter names are
 * consulted. A class file that contains no prefilter text of the active rows is returned as the
 * same array after one pass over its bytes. The rewrite keeps the operand stack (the receiver
 * becomes the first static argument), so it needs no frame computation. After a rewrite the call is
 * an {@code invokestatic} on the shim class, which no row matches, so a second pass changes nothing
 * and returns the same array. A class that cannot be parsed is defined unchanged with one ERROR.
 *
 * <p>The mapped {@code findGetter} and {@code findSetter} rows match what {@link
 * ReflectionRedirects} writes, so this transformer must run after it.
 *
 * <p>Not covered: {@code getFields} and {@code getMethods}, lookups by name on {@code Level}, field
 * reads of the reflective members, direct calls on an owner no row names (the accessor rows match
 * through any game class and through subclasses in the plugin's own jar, not through a class of
 * another plugin or of a library), method references to a rewritten method, and classes a plugin
 * defines at run time.
 */
final class NmsShimRewriter implements PluginClassTransformer {

    static final String SHIMS = "org/bukkit/craftbukkit/util/NmsShims";

    /** The plugins whose reflective lookups are rewritten, by the {@code name} of plugin.yml. */
    static final Set<String> REFLECTIVE_PLUGINS = Set.of("ProtocolLib");

    /**
     * One rewritten call: the instruction ({@code opcode}, {@code owner}, {@code name}, {@code
     * descriptor}) becomes {@code invokestatic} of {@link #SHIMS}{@code .shimName shimDescriptor}.
     *
     * @param hint the text a class file must contain to be worth parsing for this row
     * @param inherited whether {@code owner} is the game class that declares the member and the row
     *     matches the call through any owner that inherits it (see {@link #inherits})
     * @param reflective whether the row is limited to {@link #REFLECTIVE_PLUGINS}
     */
    record Row(
            int opcode,
            String owner,
            String name,
            String descriptor,
            String shimName,
            String shimDescriptor,
            String hint,
            boolean inherited,
            boolean reflective) {

        String key() {
            return inherited ? name + descriptor : opcode + owner + '.' + name + descriptor;
        }
    }

    private static final String CONNECTION =
            "net/minecraft/server/network/ServerGamePacketListenerImpl";
    private static final String LEVEL_CHUNK = "net/minecraft/world/level/chunk/LevelChunk";
    private static final String SERVER_LEVEL = "net/minecraft/server/level/ServerLevel";
    private static final String ENTITY = "net/minecraft/world/entity/Entity";
    private static final String PLAYER = "net/minecraft/world/entity/player/Player";
    private static final String SERVER_PLAYER = "net/minecraft/server/level/ServerPlayer";
    private static final String LEVEL = "net/minecraft/world/level/Level";
    private static final String GAME_PACKAGE = "net/minecraft/";
    private static final String BLOCK_STATE = "Lnet/minecraft/world/level/block/state/BlockState;";
    private static final String SET_BLOCK_ARGS =
            "Lnet/minecraft/core/BlockPos;" + BLOCK_STATE + "ZZ)" + BLOCK_STATE;
    private static final String BIOME_ARGS = "IIILnet/minecraft/core/Holder;)V";
    private static final String SPAWN_ARGS =
            "L" + ENTITY + ";Lorg/bukkit/event/entity/CreatureSpawnEvent$SpawnReason;)V";
    private static final String CRAFT_SERVER = "Lorg/bukkit/craftbukkit/CraftServer;";
    private static final String CRAFT_ENTITY = "Lorg/bukkit/craftbukkit/entity/CraftEntity;";
    private static final String CRAFT_HUMAN = "Lorg/bukkit/craftbukkit/entity/CraftHumanEntity;";
    private static final String CRAFT_PLAYER = "Lorg/bukkit/craftbukkit/entity/CraftPlayer;";
    private static final String CLASS = "java/lang/Class";
    private static final String LOOKUP = "java/lang/invoke/MethodHandles$Lookup";
    private static final String SPIGOT = "dev/brms/eris/mc1211/paper/SpigotReflection";
    private static final String LOOKUP_ARG = "L" + LOOKUP + ";";
    private static final String HANDLE = "Ljava/lang/invoke/MethodHandle;";
    private static final String FIELD_LOOKUP =
            "(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/Class;)" + HANDLE;
    private static final String FIELD_LOOKUP_STATIC =
            "(" + LOOKUP_ARG + "Ljava/lang/Class;Ljava/lang/String;Ljava/lang/Class;)" + HANDLE;

    /**
     * The table. {@code ServerGamePacketListenerImpl#teleport(Location)} (SkinsRestorer's {@code
     * Mapping1_21}); Paper's body, read with {@code javap -c} on build 133, calls {@code
     * internalTeleport(x, y, z, yaw, pitch, Set.of())}. The three rows after it are members
     * WorldEdit 7.3.9's {@code v1_21} adapter calls (ADR-059, track A). The five inherited rows are
     * the accessors: Paper build 133 ({@code javap}) declares {@code getBukkitEntity} on {@code
     * Entity}, again with a covariant return on {@code Player} and {@code ServerPlayer}, and {@code
     * getWorld} and {@code getCraftServer} on {@code Level}; a call names the static type of its
     * receiver as the owner, so they match through any subclass. The seven reflective rows are the
     * call sites ProtocolLib 5.3.0 uses to find {@code Level}'s CraftBukkit members ({@code
     * FuzzyReflection}, {@code ExactReflection}, {@code MethodHandleHelper}), in the form written
     * in the source and in the form {@link ReflectionRedirects} leaves.
     */
    static final List<Row> ROWS =
            List.of(
                    new Row(
                            Opcodes.INVOKEVIRTUAL,
                            CONNECTION,
                            "teleport",
                            "(Lorg/bukkit/Location;)V",
                            "teleport",
                            "(L" + CONNECTION + ";Lorg/bukkit/Location;)V",
                            CONNECTION,
                            false,
                            false),
                    direct(
                            LEVEL_CHUNK,
                            "setBlockState",
                            "(" + SET_BLOCK_ARGS,
                            "(L" + LEVEL_CHUNK + ";" + SET_BLOCK_ARGS,
                            "(" + SET_BLOCK_ARGS),
                    direct(
                            LEVEL_CHUNK,
                            "setBiome",
                            "(" + BIOME_ARGS,
                            "(L" + LEVEL_CHUNK + ";" + BIOME_ARGS,
                            "(" + BIOME_ARGS),
                    direct(
                            SERVER_LEVEL,
                            "addFreshEntityWithPassengers",
                            "(" + SPAWN_ARGS,
                            "(L" + SERVER_LEVEL + ";" + SPAWN_ARGS,
                            "addFreshEntityWithPassengers"),
                    accessor(ENTITY, "getBukkitEntity", CRAFT_ENTITY, "getBukkitEntity"),
                    accessor(PLAYER, "getBukkitEntity", CRAFT_HUMAN, "getBukkitHumanEntity"),
                    accessor(SERVER_PLAYER, "getBukkitEntity", CRAFT_PLAYER, "getBukkitPlayer"),
                    // The hint of getWorld is the return type: every plugin calls some getWorld.
                    accessor(LEVEL, "getWorld", "Lorg/bukkit/craftbukkit/CraftWorld;", "getWorld"),
                    accessor(LEVEL, "getCraftServer", CRAFT_SERVER, "getCraftServer"),
                    reflective(
                            Opcodes.INVOKEVIRTUAL,
                            CLASS,
                            "getDeclaredFields",
                            "()[Ljava/lang/reflect/Field;",
                            "getDeclaredFields",
                            "(Ljava/lang/Class;)[Ljava/lang/reflect/Field;"),
                    reflective(
                            Opcodes.INVOKEVIRTUAL,
                            CLASS,
                            "getDeclaredMethods",
                            "()[Ljava/lang/reflect/Method;",
                            "getDeclaredMethods",
                            "(Ljava/lang/Class;)[Ljava/lang/reflect/Method;"),
                    reflective(
                            Opcodes.INVOKEVIRTUAL,
                            LOOKUP,
                            "unreflect",
                            "(Ljava/lang/reflect/Method;)" + HANDLE,
                            "unreflect",
                            "(" + LOOKUP_ARG + "Ljava/lang/reflect/Method;)" + HANDLE),
                    reflective(
                            Opcodes.INVOKEVIRTUAL,
                            LOOKUP,
                            "findGetter",
                            FIELD_LOOKUP,
                            "findGetter",
                            FIELD_LOOKUP_STATIC),
                    reflective(
                            Opcodes.INVOKEVIRTUAL,
                            LOOKUP,
                            "findSetter",
                            FIELD_LOOKUP,
                            "findSetter",
                            FIELD_LOOKUP_STATIC),
                    reflective(
                            Opcodes.INVOKESTATIC,
                            SPIGOT,
                            "findGetter",
                            FIELD_LOOKUP_STATIC,
                            "findGetterMapped",
                            FIELD_LOOKUP_STATIC),
                    reflective(
                            Opcodes.INVOKESTATIC,
                            SPIGOT,
                            "findSetter",
                            FIELD_LOOKUP_STATIC,
                            "findSetterMapped",
                            FIELD_LOOKUP_STATIC));

    /** A call of an instance method, replaced for every granted plugin; same shim name. */
    private static Row direct(
            String owner, String name, String descriptor, String shimDescriptor, String hint) {
        return new Row(
                Opcodes.INVOKEVIRTUAL,
                owner,
                name,
                descriptor,
                name,
                shimDescriptor,
                hint,
                false,
                false);
    }

    /** A no-argument accessor that {@code owner} declares and its subclasses inherit. */
    private static Row accessor(String owner, String name, String type, String shimName) {
        String hint = name.equals("getWorld") ? "()" + type : name;
        return new Row(
                Opcodes.INVOKEVIRTUAL,
                owner,
                name,
                "()" + type,
                shimName,
                "(L" + owner + ";)" + type,
                hint,
                true,
                false);
    }

    private static Row reflective(
            int opcode,
            String owner,
            String name,
            String descriptor,
            String shimName,
            String shimDescriptor) {
        return new Row(
                opcode, owner, name, descriptor, shimName, shimDescriptor, name, false, true);
    }

    /** The rows a plugin gets, and the distinct prefilter texts of those rows as bytes. */
    private record Table(Map<String, Row> byKey, List<byte[]> hints) {

        static Table of(List<Row> rows) {
            return new Table(
                    rows.stream().collect(Collectors.toUnmodifiableMap(Row::key, row -> row)),
                    rows.stream()
                            .map(Row::hint)
                            .distinct()
                            .map(hint -> hint.getBytes(StandardCharsets.US_ASCII))
                            .toList());
        }
    }

    private static final Table DIRECT =
            Table.of(ROWS.stream().filter(row -> !row.reflective()).toList());
    private static final Table REFLECTIVE = Table.of(ROWS);

    private final Table table;
    private final Function<String, PluginClassShapes.Shape> shapes;
    private final String plugin;
    private final System.Logger log;
    private final Set<String> reported = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** A rewriter that knows no plugin class: the inherited rows match game owners only. */
    NmsShimRewriter(String plugin, System.Logger log) {
        this(plugin, name -> null, log);
    }

    /**
     * @param shapes the classes of the plugin, by internal name; null for any other class
     */
    NmsShimRewriter(
            String plugin, Function<String, PluginClassShapes.Shape> shapes, System.Logger log) {
        this.shapes = shapes;
        this.table = REFLECTIVE_PLUGINS.contains(plugin) ? REFLECTIVE : DIRECT;
        this.plugin = plugin;
        this.log = log;
    }

    @Override
    public byte[] transform(String className, byte[] bytes) {
        if (!mentionsAHint(bytes)) {
            return bytes;
        }
        try {
            ClassReader reader = new ClassReader(bytes);
            ClassWriter writer = new ClassWriter(reader, 0);
            Rewrite rewrite = new Rewrite(writer, table.byKey(), this::inherits);
            reader.accept(rewrite, 0);
            return rewrite.changed ? writer.toByteArray() : bytes;
        } catch (RuntimeException failed) {
            if (reported.add(className)) {
                log.log(
                        System.Logger.Level.ERROR,
                        "Failed to rewrite class "
                                + className
                                + " of plugin "
                                + plugin
                                + " for CraftBukkit-added NMS members; defining it unchanged",
                        failed);
            }
            return bytes;
        }
    }

    /**
     * Whether a call of the method through {@code owner} reaches the member CraftBukkit adds: the
     * owner is a game class (the compiler accepted the call against Paper, so it is a subclass of
     * the declaring class), or a plugin class whose superclass chain reaches a game class without
     * any class declaring the method itself. An owner that cannot be read is left alone.
     */
    private boolean inherits(String owner, String method) {
        String type = owner;
        for (int depth = 0; type != null && depth < 64; depth++) {
            if (type.startsWith(GAME_PACKAGE)) {
                return true;
            }
            PluginClassShapes.Shape shape = shapes.apply(type);
            if (shape == null || shape.methods().contains(method)) {
                return false;
            }
            type = shape.superName();
        }
        return false;
    }

    private boolean mentionsAHint(byte[] bytes) {
        for (byte[] hint : table.hints()) {
            if (contains(bytes, hint)) {
                return true;
            }
        }
        return false;
    }

    private static boolean contains(byte[] bytes, byte[] needle) {
        int last = bytes.length - needle.length;
        outer:
        for (int i = 0; i <= last; i++) {
            if (bytes[i] != needle[0]) {
                continue;
            }
            for (int j = 1; j < needle.length; j++) {
                if (bytes[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    private static final class Rewrite extends ClassVisitor {

        private final Map<String, Row> rows;
        private final BiPredicate<String, String> inherits;
        boolean changed;

        Rewrite(ClassVisitor next, Map<String, Row> rows, BiPredicate<String, String> inherits) {
            super(Opcodes.ASM9, next);
            this.rows = rows;
            this.inherits = inherits;
        }

        @Override
        public MethodVisitor visitMethod(
                int access, String name, String descriptor, String signature, String[] exceptions) {
            return new MethodVisitor(
                    Opcodes.ASM9,
                    super.visitMethod(access, name, descriptor, signature, exceptions)) {
                @Override
                public void visitMethodInsn(
                        int opcode,
                        String owner,
                        String methodName,
                        String methodDescriptor,
                        boolean isInterface) {
                    Row row = rows.get(opcode + owner + '.' + methodName + methodDescriptor);
                    // invokespecial is the super call of a plugin's subclass.
                    if (row == null
                            && (opcode == Opcodes.INVOKEVIRTUAL
                                    || opcode == Opcodes.INVOKESPECIAL)) {
                        Row accessor = rows.get(methodName + methodDescriptor);
                        if (accessor != null
                                && inherits.test(owner, methodName + methodDescriptor)) {
                            row = accessor;
                        }
                    }
                    if (row != null) {
                        changed = true;
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                SHIMS,
                                row.shimName(),
                                row.shimDescriptor(),
                                false);
                        return;
                    }
                    super.visitMethodInsn(opcode, owner, methodName, methodDescriptor, isInterface);
                }
            };
        }
    }
}

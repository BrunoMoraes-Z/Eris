// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.plugin.loader.PluginClassTransformer;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Rewrites the call sites of plugins compiled before an API class became an interface (ADR-024).
 *
 * <p>A class file that calls {@code InventoryView#getTopInventory} with {@code invokevirtual}
 * (every plugin built against Minecraft 1.20.6 or older) fails with {@link
 * IncompatibleClassChangeError} once the type is an interface, which it is in 1.21. For each owner
 * in the rule table this transformer changes {@code invokevirtual} to {@code invokeinterface} (and
 * the method handle kinds the same way, for method references), and, for {@code InventoryView},
 * also moves {@code extends InventoryView} and the {@code invokespecial} super calls to {@link
 * ErisAbstractInventoryView}.
 *
 * <p>The six enum-to-interface types of 1.21 ({@code Villager.Type}, {@code Villager.Profession},
 * {@code Frog.Variant}, {@code Cat.Type}, {@code MapCursor.Type}, {@code PatternType}) get the
 * instance-call half only. The static calls of the old enum ({@code values}, {@code valueOf}) are
 * not rerouted, so a plugin that uses them still fails on that call.
 *
 * <p>The transformer is stateless and thread safe. A class file that does not mention any owner of
 * the table is returned as the very same array after one pass over its bytes, so no plugin class
 * pays for ASM and no result needs a cache. The rewrite uses no frame computation: changing the
 * opcode does not change the stack, and {@code ClassWriter#getCommonSuperClass} would load classes
 * from inside {@code defineClass}.
 */
public final class LegacyApiRewriter implements PluginClassTransformer {

    /**
     * The strict rewriter: a class file ASM cannot read throws. Servers use {@link
     * #forPlugin(String, System.Logger)}, which keeps the original bytes as Paper does.
     */
    public static final LegacyApiRewriter INSTANCE = new LegacyApiRewriter();

    /**
     * Paper's switch for the whole old-API support, a system property ({@code
     * paper.disableOldApiSupport}, read in {@code CraftMagicNumbers} of build 133).
     */
    private static final String PAPER_SWITCH = "paper.disableOldApiSupport";

    /**
     * Whether the rewrite is on for a server: {@code [plugins] legacy-api-rewrite} in {@code
     * eris.toml} beside the plugins directory (default true; a missing file or key means on), and
     * the system property Paper uses ({@code -Dpaper.disableOldApiSupport=true} turns it off).
     */
    public static boolean enabled(java.nio.file.Path pluginsDirectory) {
        if (Boolean.getBoolean(PAPER_SWITCH)) {
            return false;
        }
        java.nio.file.Path root = pluginsDirectory.toAbsolutePath().getParent();
        if (root == null) {
            return true;
        }
        java.nio.file.Path file = root.resolve("eris.toml");
        if (!java.nio.file.Files.isRegularFile(file)) {
            return true;
        }
        try {
            String table = "";
            for (String raw : java.nio.file.Files.readAllLines(file)) {
                String line = raw.strip();
                int hash = line.indexOf('#');
                if (hash >= 0) {
                    line = line.substring(0, hash).strip();
                }
                if (line.startsWith("[")) {
                    table = line.replaceAll("^\\[+\\s*|\\s*\\]+$", "");
                } else if (table.equals("plugins") && line.startsWith("legacy-api-rewrite")) {
                    int eq = line.indexOf('=');
                    return eq < 0 || !line.substring(eq + 1).strip().equals("false");
                }
            }
        } catch (java.io.IOException | RuntimeException unreadable) {
            // An unreadable file is the default: on.
        }
        return true;
    }

    /**
     * The transformer of one plugin's loader, with Paper's failure policy ({@code
     * CraftMagicNumbers#processClass}): a class the rewrite cannot process is logged once at
     * SEVERE, naming the plugin and the class, and defined with its original bytes.
     */
    public static PluginClassTransformer forPlugin(String plugin, System.Logger log) {
        java.util.Set<String> reported = java.util.concurrent.ConcurrentHashMap.newKeySet();
        return (className, bytes) -> {
            try {
                return INSTANCE.transform(className, bytes);
            } catch (RuntimeException failed) {
                if (reported.add(className)) {
                    log.log(
                            System.Logger.Level.ERROR,
                            "Failed to rewrite class "
                                    + className
                                    + " of plugin "
                                    + plugin
                                    + " for the 1.21 API; defining it unchanged",
                            failed);
                }
                return bytes;
            }
        };
    }

    private static final String ERIS_VIEW = "dev/brms/eris/mc1211/paper/ErisAbstractInventoryView";

    /**
     * Internal names of the types that were classes and are interfaces now, with the superclass.
     */
    private static final Map<String, String> REPLACEMENT_CLASS =
            Map.of("org/bukkit/inventory/InventoryView", ERIS_VIEW);

    private static final java.util.Set<String> INTERFACE_NOW =
            java.util.Set.of(
                    "org/bukkit/inventory/InventoryView",
                    "org/bukkit/entity/Villager$Type",
                    "org/bukkit/entity/Villager$Profession",
                    "org/bukkit/entity/Frog$Variant",
                    "org/bukkit/entity/Cat$Type",
                    "org/bukkit/map/MapCursor$Type",
                    "org/bukkit/block/banner/PatternType");

    /** Every owner starts with this; the prefilter looks for it first. */
    private static final byte[] PREFIX = "org/bukkit/".getBytes(StandardCharsets.US_ASCII);

    /** The part after {@link #PREFIX} of each owner, as bytes. */
    private static final byte[][] SUFFIXES =
            INTERFACE_NOW.stream()
                    .map(name -> name.substring("org/bukkit/".length()))
                    .map(name -> name.getBytes(StandardCharsets.US_ASCII))
                    .toArray(byte[][]::new);

    private LegacyApiRewriter() {}

    @Override
    public byte[] transform(String className, byte[] classBytes) {
        if (!mentionsAnOwner(classBytes)) {
            return classBytes;
        }
        ClassReader reader = new ClassReader(classBytes);
        ClassWriter writer = new ClassWriter(reader, 0);
        Rewrite rewrite = new Rewrite(writer);
        reader.accept(rewrite, 0);
        return rewrite.changed ? writer.toByteArray() : classBytes;
    }

    /**
     * Whether the class file contains any owner name of the table: a conservative test on the raw
     * bytes (a name inside a descriptor counts too), cheaper than parsing the constant pool.
     */
    static boolean mentionsAnOwner(byte[] bytes) {
        int last = bytes.length - PREFIX.length;
        for (int i = 0; i <= last; i++) {
            if (bytes[i] != (byte) 'o' || !matches(bytes, i, PREFIX)) {
                continue;
            }
            int tail = i + PREFIX.length;
            for (byte[] suffix : SUFFIXES) {
                if (matches(bytes, tail, suffix)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean matches(byte[] bytes, int at, byte[] pattern) {
        if (at + pattern.length > bytes.length) {
            return false;
        }
        for (int i = 0; i < pattern.length; i++) {
            if (bytes[at + i] != pattern[i]) {
                return false;
            }
        }
        return true;
    }

    private static final class Rewrite extends ClassVisitor {

        boolean changed;

        Rewrite(ClassVisitor next) {
            super(Opcodes.ASM9, next);
        }

        @Override
        public void visit(
                int version,
                int access,
                String name,
                String signature,
                String superName,
                String[] interfaces) {
            String replacement = REPLACEMENT_CLASS.get(superName);
            if (replacement != null) {
                superName = replacement;
                changed = true;
            }
            super.visit(version, access, name, signature, superName, interfaces);
        }

        @Override
        public MethodVisitor visitMethod(
                int access, String name, String descriptor, String signature, String[] exceptions) {
            return new Calls(super.visitMethod(access, name, descriptor, signature, exceptions));
        }

        private final class Calls extends MethodVisitor {

            Calls(MethodVisitor next) {
                super(Opcodes.ASM9, next);
            }

            @Override
            public void visitMethodInsn(
                    int opcode, String owner, String name, String descriptor, boolean isInterface) {
                if (INTERFACE_NOW.contains(owner)) {
                    if (opcode == Opcodes.INVOKEVIRTUAL) {
                        opcode = Opcodes.INVOKEINTERFACE;
                        isInterface = true;
                        changed = true;
                    } else if (opcode == Opcodes.INVOKESPECIAL
                            && REPLACEMENT_CLASS.containsKey(owner)) {
                        // super(...) and super.method() of an InventoryView subclass resolve in
                        // the replacement superclass.
                        owner = REPLACEMENT_CLASS.get(owner);
                        isInterface = false;
                        changed = true;
                    }
                }
                super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
            }

            @Override
            public void visitInvokeDynamicInsn(
                    String name,
                    String descriptor,
                    Handle bootstrapMethodHandle,
                    Object... bootstrapMethodArguments) {
                Object[] arguments = bootstrapMethodArguments;
                for (int i = 0; i < arguments.length; i++) {
                    if (arguments[i] instanceof Handle handle) {
                        Handle rewritten = rewrite(handle);
                        if (rewritten != handle) {
                            if (arguments == bootstrapMethodArguments) {
                                arguments = arguments.clone();
                            }
                            arguments[i] = rewritten;
                            changed = true;
                        }
                    }
                }
                super.visitInvokeDynamicInsn(name, descriptor, bootstrapMethodHandle, arguments);
            }

            private Handle rewrite(Handle handle) {
                String owner = handle.getOwner();
                if (!INTERFACE_NOW.contains(owner)) {
                    return handle;
                }
                if (handle.getTag() == Opcodes.H_INVOKEVIRTUAL) {
                    return new Handle(
                            Opcodes.H_INVOKEINTERFACE,
                            owner,
                            handle.getName(),
                            handle.getDesc(),
                            true);
                }
                if (handle.getTag() == Opcodes.H_INVOKESPECIAL
                        && REPLACEMENT_CLASS.containsKey(owner)) {
                    return new Handle(
                            Opcodes.H_INVOKESPECIAL,
                            REPLACEMENT_CLASS.get(owner),
                            handle.getName(),
                            handle.getDesc(),
                            false);
                }
                return handle;
            }
        }
    }
}

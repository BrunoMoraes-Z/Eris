// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.plugin.loader.PluginClassTransformer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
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
 * <p>Only plugins that hold the NMS grant get this transformer (see {@link PluginTransformers}). A
 * class file that mentions no owner of the table is returned as the same array after one pass over
 * its bytes. The rewrite keeps the operand stack (receiver plus argument become the two static
 * arguments), so it needs no frame computation. After a rewrite the call is an {@code invokestatic}
 * on the shim class, which no row matches, so a second pass changes nothing and returns the same
 * array. A class that cannot be parsed is defined unchanged with one ERROR.
 *
 * <p>Not covered: reflection on such a member, and method references to one.
 */
final class NmsShimRewriter implements PluginClassTransformer {

    static final String SHIMS = "org/bukkit/craftbukkit/util/NmsShims";

    /**
     * One rewritten call: the instruction ({@code opcode}, {@code owner}, {@code name}, {@code
     * descriptor}) becomes {@code invokestatic} of {@link #SHIMS}{@code .shimName shimDescriptor}.
     */
    record Row(
            int opcode,
            String owner,
            String name,
            String descriptor,
            String shimName,
            String shimDescriptor) {

        String key() {
            return opcode + owner + '.' + name + descriptor;
        }
    }

    private static final String CONNECTION =
            "net/minecraft/server/network/ServerGamePacketListenerImpl";

    /**
     * The table. {@code ServerGamePacketListenerImpl#teleport(Location)} (SkinsRestorer's {@code
     * Mapping1_21}); Paper's body, read with {@code javap -c} on build 133, calls {@code
     * internalTeleport(x, y, z, yaw, pitch, Set.of())}.
     */
    static final List<Row> ROWS =
            List.of(
                    new Row(
                            Opcodes.INVOKEVIRTUAL,
                            CONNECTION,
                            "teleport",
                            "(Lorg/bukkit/Location;)V",
                            "teleport",
                            "(L" + CONNECTION + ";Lorg/bukkit/Location;)V"));

    private static final Map<String, Row> BY_KEY =
            ROWS.stream().collect(Collectors.toUnmodifiableMap(Row::key, row -> row));

    /** The distinct owners as bytes: the prefilter. */
    private static final List<byte[]> OWNERS =
            ROWS.stream()
                    .map(Row::owner)
                    .distinct()
                    .map(owner -> owner.getBytes(StandardCharsets.US_ASCII))
                    .toList();

    private final String plugin;
    private final System.Logger log;
    private final java.util.Set<String> reported =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    NmsShimRewriter(String plugin, System.Logger log) {
        this.plugin = plugin;
        this.log = log;
    }

    @Override
    public byte[] transform(String className, byte[] bytes) {
        if (!mentionsAnOwner(bytes)) {
            return bytes;
        }
        try {
            ClassReader reader = new ClassReader(bytes);
            ClassWriter writer = new ClassWriter(reader, 0);
            Rewrite rewrite = new Rewrite(writer);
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

    static boolean mentionsAnOwner(byte[] bytes) {
        for (byte[] owner : OWNERS) {
            if (contains(bytes, owner)) {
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

        boolean changed;

        Rewrite(ClassVisitor next) {
            super(Opcodes.ASM9, next);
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
                    Row row = BY_KEY.get(opcode + owner + '.' + methodName + methodDescriptor);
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

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.plugin.loader.PluginClassTransformer;
import java.nio.charset.StandardCharsets;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Reroutes the calls that a Spigot-mapped plugin makes to members CraftBukkit adds to Minecraft's
 * own classes (ADR-012 Amendment: shims for CraftBukkit-added NMS members). The game classes on
 * NeoForge are vanilla, so such a member does not exist there; each one becomes a static method of
 * {@code org.bukkit.craftbukkit.util.NmsShims} in the facade, which does what the CraftBukkit
 * member does with vanilla calls.
 *
 * <p>The table has one row today, found by running SkinsRestorer 15.12.7 (its {@code Mapping1_21}
 * refresher calls it): {@code ServerGamePacketListenerImpl#teleport(Location)}. Only plugins that
 * hold the NMS grant get this transformer (the others cannot see the game classes). A class file
 * that does not mention the owner is returned as the same array after one pass over its bytes.
 */
final class NmsShimRewriter implements PluginClassTransformer {

    static final String SHIMS = "org/bukkit/craftbukkit/util/NmsShims";

    private static final String CONNECTION =
            "net/minecraft/server/network/ServerGamePacketListenerImpl";
    private static final byte[] CONNECTION_BYTES = CONNECTION.getBytes(StandardCharsets.US_ASCII);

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
        if (!mentionsConnection(bytes)) {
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

    private static boolean mentionsConnection(byte[] bytes) {
        int last = bytes.length - CONNECTION_BYTES.length;
        outer:
        for (int i = 0; i <= last; i++) {
            if (bytes[i] != (byte) 'n') {
                continue;
            }
            for (int j = 1; j < CONNECTION_BYTES.length; j++) {
                if (bytes[i + j] != CONNECTION_BYTES[j]) {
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
                    if (opcode == Opcodes.INVOKEVIRTUAL
                            && owner.equals(CONNECTION)
                            && methodName.equals("teleport")
                            && methodDescriptor.equals("(Lorg/bukkit/Location;)V")) {
                        changed = true;
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                SHIMS,
                                "teleport",
                                "(L" + CONNECTION + ";Lorg/bukkit/Location;)V",
                                false);
                        return;
                    }
                    super.visitMethodInsn(opcode, owner, methodName, methodDescriptor, isInterface);
                }
            };
        }
    }
}

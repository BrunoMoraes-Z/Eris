// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.nettyspike;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import java.io.InputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodHandles.Lookup;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.Connection;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerConnectionListener;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;

/**
 * The T0 access spike of ADR-018: the access steps ProtocolLib 5.3.0 relies on, written from the
 * observed mechanism (a trusted lookup obtained through Unsafe, private-field reads, a write to a
 * final field, a class defined at run time), each reported on its own so one failure does not hide
 * the rest.
 */
final class NettySpikeProbe {

    private static final String PACKAGE_PATH = "dev/brms/eris/fixture/nettyspike/";

    private NettySpikeProbe() {}

    private interface Step {
        String run() throws Throwable;
    }

    static String report(Player player) {
        StringBuilder out = new StringBuilder();
        out.append("unsafe=").append(step(NettySpikeProbe::unsafeStep));
        out.append(" trusted=").append(step(NettySpikeProbe::trustedStep));
        out.append(" channel=").append(step(() -> channelStep(player)));
        out.append(" pipeline=").append(step(() -> pipelineStep(player)));
        out.append(" negotiation=").append(step(() -> negotiationStep(player)));
        out.append(" byId=").append(step(() -> byIdStep(player)));
        out.append(" channels=").append(step(NettySpikeProbe::channelsStep));
        out.append(" defineA=").append(step(() -> defineViaTrustedLookup("SpikeBufA")));
        out.append(" defineB=").append(step(() -> defineViaOwnLookup("SpikeBufB")));
        return out.toString();
    }

    private static String step(Step step) {
        try {
            return step.run();
        } catch (Throwable t) {
            StringBuilder out = new StringBuilder("ERR(").append(t.getClass().getName());
            for (Throwable c = t; c != null; c = c.getCause()) {
                out.append(c == t ? ": " : " <- ").append(c.getMessage());
            }
            return out.append(')').toString();
        }
    }

    // ---- Unsafe and the trusted lookup ---------------------------------------------------------

    private static sun.misc.Unsafe unsafe() throws Exception {
        Class<?> type = Class.forName("sun.misc.Unsafe");
        Field field = type.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (sun.misc.Unsafe) field.get(null);
    }

    @SuppressWarnings("deprecation")
    private static Lookup trusted() throws Exception {
        sun.misc.Unsafe unsafe = unsafe();
        Field field = Lookup.class.getDeclaredField("IMPL_LOOKUP");
        return (Lookup)
                unsafe.getObject(unsafe.staticFieldBase(field), unsafe.staticFieldOffset(field));
    }

    private static String unsafeStep() throws Exception {
        Class<?> type = Class.forName("sun.misc.Unsafe");
        sun.misc.Unsafe unsafe = unsafe();
        return "ok(module=" + type.getModule().getName() + ",loader=" + type.getClassLoader() + ")";
    }

    private static String trustedStep() throws Exception {
        Lookup trusted = trusted();
        return "ok(" + trusted + ")";
    }

    // ---- Connection.channel, the pipeline and IdDispatchCodec.byId -----------------------------

    /** Which route reached the connection and the channel: "public" or "setAccessible". */
    private static String path = "?";

    private static Connection connection(Player player) throws Exception {
        ServerPlayer handle = ((CraftPlayer) player).getHandle();
        try {
            Connection connection = handle.connection.getConnection();
            path = "public";
            return connection;
        } catch (Throwable t) {
            // fall through to the protected field
        }
        Class<?> owner = handle.connection.getClass();
        while (owner != null && !owner.getSimpleName().equals("ServerCommonPacketListenerImpl")) {
            owner = owner.getSuperclass();
        }
        Field field = owner.getDeclaredField("connection");
        field.setAccessible(true);
        path = "setAccessible";
        return (Connection) field.get(handle.connection);
    }

    private static Channel channelOf(Connection connection) throws Exception {
        try {
            Channel channel = connection.channel();
            path += "+public";
            return channel;
        } catch (Throwable t) {
            // fall through to the private field
        }
        Field field = Connection.class.getDeclaredField("channel");
        field.setAccessible(true);
        path += "+setAccessible";
        return (Channel) field.get(connection);
    }

    private static String channelStep(Player player) throws Exception {
        Connection connection = connection(player);
        Channel channel = channelOf(connection);
        Field field = Connection.class.getDeclaredField("channel");
        return "ok(path="
                + path
                + ","
                + channel.getClass().getSimpleName()
                + ",same="
                + (channel == channelOf(connection))
                + ",mods="
                + java.lang.reflect.Modifier.toString(field.getModifiers())
                + ")";
    }

    private static String pipelineStep(Player player) throws Exception {
        return String.valueOf(channelOf(connection(player)).pipeline().names());
    }

    /**
     * NeoForge's negotiation result of the connection, read from the two Netty attributes it sets
     * on the channel (public Netty API, no NeoForge type): the connection type and the channel ids
     * of the payload setup, per phase, sorted. {@code none} on a server without NeoForge.
     */
    private static String negotiationStep(Player player) throws Exception {
        Channel channel = channelOf(connection(player));
        io.netty.util.AttributeKey<Object> setupKey =
                io.netty.util.AttributeKey.valueOf("neoforge:payload_setup");
        io.netty.util.AttributeKey<Object> typeKey =
                io.netty.util.AttributeKey.valueOf("neoforge:connection_type");
        Object setup = channel.attr(setupKey).get();
        Object type = channel.attr(typeKey).get();
        if (setup == null) {
            return "none";
        }
        java.lang.reflect.Method channels = setup.getClass().getMethod("channels");
        java.util.Map<?, ?> byPhase = (java.util.Map<?, ?>) channels.invoke(setup);
        List<String> phases = new ArrayList<>();
        for (java.util.Map.Entry<?, ?> phase : byPhase.entrySet()) {
            List<String> ids = new ArrayList<>();
            for (Object id : ((java.util.Map<?, ?>) phase.getValue()).keySet()) {
                ids.add(String.valueOf(id));
            }
            java.util.Collections.sort(ids);
            phases.add(phase.getKey() + "=" + String.join(",", ids));
        }
        java.util.Collections.sort(phases);
        return "type=" + type + ";" + String.join(";", phases).replace(' ', '_');
    }

    private static String byIdStep(Player player) throws Exception {
        Channel channel = channelOf(connection(player));
        Object encoder = channel.pipeline().get("encoder");
        Field infoField = null;
        for (Field field : encoder.getClass().getDeclaredFields()) {
            if (ProtocolInfo.class.isAssignableFrom(field.getType())) {
                infoField = field;
            }
        }
        if (infoField == null) {
            return "ERR(no ProtocolInfo field on " + encoder.getClass().getName() + ")";
        }
        infoField.setAccessible(true);
        ProtocolInfo<?> info = (ProtocolInfo<?>) infoField.get(encoder);
        Object codec = info.codec();
        Class<?> type = codec.getClass();
        while (type != null && !type.getSimpleName().equals("IdDispatchCodec")) {
            type = type.getSuperclass();
        }
        if (type == null) {
            return "ERR(codec is " + codec.getClass().getName() + ", not an IdDispatchCodec)";
        }
        Field byId = type.getDeclaredField("byId");
        byId.setAccessible(true);
        Object value = byId.get(codec);
        int size = value instanceof List<?> list ? list.size() : -1;
        return "ok(" + byId.getType().getSimpleName() + ",size=" + size + ")";
    }

    // ---- ServerConnectionListener.channels (final) ---------------------------------------------

    @SuppressWarnings("unchecked")
    private static String channelsStep() throws Throwable {
        MinecraftServer server = ((CraftServer) Bukkit.getServer()).getServer();
        ServerConnectionListener listener = server.getConnection();
        Field field = ServerConnectionListener.class.getDeclaredField("channels");
        boolean isFinal = java.lang.reflect.Modifier.isFinal(field.getModifiers());
        field.setAccessible(true);
        List<Object> original = (List<Object>) field.get(listener);
        // The way ProtocolLib does it: a trusted lookup finds the setter, the list is swapped and
        // restored under the list's own monitor, like the original's accessors do.
        Lookup trusted = trusted();
        MethodHandle setter =
                trusted.findSetter(ServerConnectionListener.class, "channels", List.class);
        MethodHandle getter =
                trusted.findGetter(ServerConnectionListener.class, "channels", List.class);
        List<Object> replacement = new ArrayList<>();
        String viaHandle;
        synchronized (original) {
            try {
                setter.invoke(listener, replacement);
                viaHandle = getter.invoke(listener) == replacement ? "swapped" : "NOT-swapped";
            } finally {
                setter.invoke(listener, original);
            }
        }
        boolean restored = field.get(listener) == original;
        // Plain reflection after setAccessible also writes a final instance field.
        String viaReflection;
        synchronized (original) {
            try {
                field.set(listener, replacement);
                viaReflection = field.get(listener) == replacement ? "swapped" : "NOT-swapped";
            } catch (Throwable t) {
                viaReflection = "ERR(" + t.getClass().getName() + ": " + t.getMessage() + ")";
            } finally {
                setter.invoke(listener, original);
            }
        }
        boolean restoredAgain = field.get(listener) == original;
        return "ok(final="
                + isFinal
                + ",handle="
                + viaHandle
                + ",restored="
                + restored
                + ",reflection="
                + viaReflection
                + ",restored="
                + restoredAgain
                + ")";
    }

    // ---- A subclass of a game class, defined at run time ---------------------------------------

    private static byte[] classBytes(String name) throws Exception {
        try (InputStream in =
                NettySpikeProbe.class
                        .getClassLoader()
                        .getResourceAsStream(PACKAGE_PATH + name + ".bin")) {
            if (in == null) {
                throw new IllegalStateException("data file missing: " + name);
            }
            return in.readAllBytes();
        }
    }

    private static String exercise(Class<?> defined) throws Exception {
        Constructor<?> constructor = defined.getConstructor(ByteBuf.class);
        ByteBuf buffer = Unpooled.buffer();
        buffer.writeInt(7);
        Object instance = constructor.newInstance(buffer);
        Supplier<?> supplier = (Supplier<?>) instance;
        return "ok("
                + supplier.get()
                + ",super="
                + defined.getSuperclass().getName()
                + ",loader="
                + (defined.getClassLoader() == NettySpikeProbe.class.getClassLoader()
                        ? "plugin"
                        : String.valueOf(defined.getClassLoader()))
                + ")";
    }

    /** ByteBuddy's reflective injection ends in ClassLoader#defineClass on the target loader. */
    private static String defineViaTrustedLookup(String name) throws Throwable {
        byte[] bytes = classBytes(name);
        MethodHandle define =
                trusted()
                        .findVirtual(
                                ClassLoader.class,
                                "defineClass",
                                MethodType.methodType(
                                        Class.class,
                                        String.class,
                                        byte[].class,
                                        int.class,
                                        int.class));
        Class<?> defined =
                (Class<?>)
                        define.invoke(
                                NettySpikeProbe.class.getClassLoader(),
                                "dev.brms.eris.fixture.nettyspike." + name,
                                bytes,
                                0,
                                bytes.length);
        return exercise(defined);
    }

    /** The supported route: a lookup of a class in the same package and loader. */
    private static String defineViaOwnLookup(String name) throws Throwable {
        Class<?> defined = MethodHandles.lookup().defineClass(classBytes(name));
        return exercise(defined);
    }
}

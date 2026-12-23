// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.WorldBridge;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.craftbukkit.util.NmsShims;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

/**
 * The carrier of {@code Level#world} and {@code Level#getWorld()} and the reflective shims
 * (ADR-012, amendment on reflective members, tests 7 to 9, 11 and 12). The handles are looked up
 * with a trusted lookup, which is what ProtocolLib's {@code MethodHandleHelper} uses.
 */
@SuppressWarnings("deprecation") // Unsafe: the trusted lookup and instances without constructors
class LevelMembersTest {

    private static final Unsafe UNSAFE = unsafe();
    private static final Map<NamespacedKey, World> WORLDS = new HashMap<>();
    private static Object previousServer;

    private static Unsafe unsafe() {
        try {
            Field field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            return (Unsafe) field.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static MethodHandles.Lookup trusted() throws Exception {
        Field field = MethodHandles.Lookup.class.getDeclaredField("IMPL_LOOKUP");
        return (MethodHandles.Lookup)
                UNSAFE.getObject(UNSAFE.staticFieldBase(field), UNSAFE.staticFieldOffset(field));
    }

    private static Field serverField() throws Exception {
        Field field = Bukkit.class.getDeclaredField("server");
        field.setAccessible(true);
        return field;
    }

    @BeforeAll
    static void publishServer() throws Exception {
        // ServerLevel's static fields check the bootstrap flag; a full bootstrap needs FML.
        net.minecraft.SharedConstants.tryDetectVersion();
        Field bootstrapped =
                net.minecraft.server.Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true);
        bootstrapped.set(null, true);
        previousServer = serverField().get(null);
        serverField()
                .set(
                        null,
                        Proxy.newProxyInstance(
                                LevelMembersTest.class.getClassLoader(),
                                new Class<?>[] {Server.class},
                                (proxy, method, args) -> {
                                    if (method.getName().equals("getWorld")
                                            && args[0] instanceof NamespacedKey key) {
                                        return WORLDS.get(key);
                                    }
                                    throw new UnsupportedOperationException(method.getName());
                                }));
    }

    @AfterAll
    static void restoreServer() throws Exception {
        serverField().set(null, previousServer);
    }

    private static ServerLevel level(String key) throws Exception {
        ServerLevel level = (ServerLevel) UNSAFE.allocateInstance(ServerLevel.class);
        Field dimension = Level.class.getDeclaredField("dimension");
        UNSAFE.putObject(
                level,
                UNSAFE.objectFieldOffset(dimension),
                ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(key)));
        return level;
    }

    private static CraftWorld craftWorld(Object liveHandle) {
        WorldBridge bridge =
                (WorldBridge)
                        Proxy.newProxyInstance(
                                LevelMembersTest.class.getClassLoader(),
                                new Class<?>[] {WorldBridge.class},
                                (proxy, method, args) -> {
                                    if (method.getName().equals("nativeHandle")) {
                                        return liveHandle;
                                    }
                                    throw new UnsupportedOperationException(method.getName());
                                });
        return new CraftWorld(null, bridge);
    }

    // ---- test 7: enumeration --------------------------------------------------------------------

    @Test
    void levelReportsItsRealMembersAndTheCarrierLast() {
        Field[] fields = NmsShims.getDeclaredFields(Level.class);
        Method[] methods = NmsShims.getDeclaredMethods(Level.class);

        assertThat(Arrays.copyOf(fields, fields.length - 1))
                .containsExactly(Level.class.getDeclaredFields());
        assertThat(fields[fields.length - 1].getDeclaringClass()).isSameAs(LevelMembers.class);
        assertThat(fields[fields.length - 1].getName()).isEqualTo("world");
        assertThat(Arrays.copyOf(methods, methods.length - 1))
                .containsExactly(Level.class.getDeclaredMethods());
        assertThat(methods[methods.length - 1].getDeclaringClass()).isSameAs(LevelMembers.class);
        assertThat(methods[methods.length - 1].getName()).isEqualTo("getWorld");
    }

    @Test
    void otherClassesAreUntouched() {
        for (Class<?> type : new Class<?>[] {ServerLevel.class, String.class}) {
            assertThat(NmsShims.getDeclaredFields(type)).containsExactly(type.getDeclaredFields());
            assertThat(NmsShims.getDeclaredMethods(type))
                    .containsExactly(type.getDeclaredMethods());
        }
    }

    // ---- test 8: fresh member objects -----------------------------------------------------------

    @Test
    void everyCallReturnsItsOwnMemberObjects() {
        Field[] first = NmsShims.getDeclaredFields(Level.class);
        Field[] second = NmsShims.getDeclaredFields(Level.class);
        Field one = first[first.length - 1];
        Field two = second[second.length - 1];

        one.setAccessible(true);

        assertThat(one).isNotSameAs(two);
        assertThat(two.canAccess(craftCarrier())).isFalse();
        Method[] before = NmsShims.getDeclaredMethods(Level.class);
        Method[] after = NmsShims.getDeclaredMethods(Level.class);
        assertThat(before[before.length - 1]).isNotSameAs(after[after.length - 1]);
    }

    private static Object craftCarrier() {
        try {
            return UNSAFE.allocateInstance(LevelMembers.class);
        } catch (InstantiationException e) {
            throw new AssertionError(e);
        }
    }

    // ---- test 9: handles ------------------------------------------------------------------------

    @Test
    void theHandlesHaveTheShapesProtocolLibUses() throws Throwable {
        MethodHandles.Lookup lookup = trusted();
        MethodHandle getter =
                NmsShims.findGetter(lookup, LevelMembers.class, "world", CraftWorld.class);
        MethodHandle setter =
                NmsShims.findSetter(lookup, LevelMembers.class, "world", CraftWorld.class);
        MethodHandle method =
                NmsShims.unreflect(lookup, LevelMembers.class.getDeclaredMethod("getWorld"));

        MethodType getterType = MethodType.methodType(CraftWorld.class, Level.class);
        assertThat(getter.type()).isEqualTo(getterType);
        assertThat(method.type()).isEqualTo(getterType);
        assertThat(setter.type())
                .isEqualTo(MethodType.methodType(void.class, Level.class, CraftWorld.class));
        Object read =
                getter.asType(MethodType.methodType(Object.class, Object.class))
                        .invokeExact((Object) null);
        assertThat(read).isNull();
        MethodHandle spread =
                method.asSpreader(Object[].class, 0)
                        .asType(MethodType.methodType(Object.class, Object.class, Object[].class));
        assertThat((Object) spread.invokeExact((Object) null, new Object[0])).isNull();
        MethodHandle write =
                setter.asType(MethodType.methodType(void.class, Object.class, Object.class));
        assertThatThrownBy(
                        () -> {
                            write.invokeExact((Object) null, (Object) null);
                        })
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void aLookupWithoutAccessToTheCarrierIsRefused() {
        assertThatThrownBy(() ->
                        NmsShims.findGetter(
                                MethodHandles.lookup(),
                                LevelMembers.class,
                                "world",
                                CraftWorld.class))
                .isInstanceOf(IllegalAccessException.class);
        assertThatThrownBy(() ->
                        NmsShims.findSetterMapped(
                                MethodHandles.lookup(),
                                LevelMembers.class,
                                "world",
                                CraftWorld.class))
                .isInstanceOf(IllegalAccessException.class);
    }

    // ---- test 11: worldOf -----------------------------------------------------------------------

    @Test
    void worldOfAnswersOnlyForTheLiveLevelOfAKnownWorld() throws Exception {
        WORLDS.clear();
        ServerLevel level = level("eris:one");
        CraftWorld world = craftWorld(level);
        WORLDS.put(NamespacedKey.fromString("eris:one"), world);
        WORLDS.put(NamespacedKey.fromString("eris:stale"), craftWorld(level("eris:stale")));
        WORLDS.put(NamespacedKey.fromString("eris:gone"), craftWorld(null));

        assertThat(LevelMembers.worldOf(level)).isSameAs(world);
        assertThat(LevelMembers.worldOf(null)).isNull();
        assertThat(LevelMembers.worldOf(otherLevel())).isNull();
        assertThat(LevelMembers.worldOf(level("eris:unknown"))).isNull();
        assertThat(LevelMembers.worldOf(level("eris:stale"))).isNull();
        assertThat(LevelMembers.worldOf(level("eris:gone"))).isNull();
    }

    /** A mod's wrapper level: a {@code Level} that is not a {@code ServerLevel}. */
    private static Level otherLevel() throws Exception {
        org.objectweb.asm.ClassWriter writer = new org.objectweb.asm.ClassWriter(0);
        writer.visit(
                org.objectweb.asm.Opcodes.V21,
                org.objectweb.asm.Opcodes.ACC_PUBLIC,
                "org/bukkit/craftbukkit/OtherLevel",
                null,
                "net/minecraft/world/level/Level",
                null);
        writer.visitEnd();
        Class<?> type = MethodHandles.lookup().defineClass(writer.toByteArray());
        return (Level) UNSAFE.allocateInstance(type);
    }

    // ---- test 12: drift guard -------------------------------------------------------------------

    @Test
    void theCarrierDeclaresPapersTwoMembers() throws Exception {
        Field[] fields = LevelMembers.class.getDeclaredFields();
        Method[] methods =
                Arrays.stream(LevelMembers.class.getDeclaredMethods())
                        .filter(method -> !Modifier.isStatic(method.getModifiers()))
                        .toArray(Method[]::new);

        assertThat(fields).hasSize(1);
        assertThat(fields[0].getName()).isEqualTo("world");
        assertThat(fields[0].getType()).isEqualTo(CraftWorld.class);
        assertThat(fields[0].getModifiers()).isEqualTo(Modifier.PRIVATE | Modifier.FINAL);
        assertThat(methods).hasSize(1);
        assertThat(methods[0].getName()).isEqualTo("getWorld");
        assertThat(methods[0].getReturnType()).isEqualTo(CraftWorld.class);
        assertThat(methods[0].getParameterCount()).isZero();
        assertThat(methods[0].getModifiers()).isEqualTo(Modifier.PUBLIC);
        assertThat(Arrays.stream(LevelMembers.class.getDeclaredMethods()))
                .filteredOn(method -> method.getName().equals("getWorld"))
                .hasSize(1);
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.management.ThreadMXBean;
import dev.brms.eris.plugin.remap.ReflectionIndex;
import dev.brms.eris.plugin.remap.ReflectionIndexHolder;
import dev.brms.eris.plugin.remap.ReflectionIndexTesting;
import dev.brms.eris.plugin.remap.TinyMappings;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The run-time proxy over an index whose "game" classes are this test's own nested types (ADR-017
 * Amendment C): class names including arrays and the CraftBukkit version segment, the lookup order
 * and key of members, no double mapping, a name built at run time, and the no-index behaviour.
 */
class SpigotReflectionTest {

    public interface Marker {
        void marked();
    }

    public static class Base implements Marker {
        public int baseField;
        public int y; // Mojang name of Spigot "x" and Spigot name of the field "z" below
        public int z;

        public void baseMethod(int a) {}

        public void baseMethod(String a) {}

        @Override
        public void marked() {}

        public int overloaded() {
            return 0;
        }
    }

    public static class Leaf extends Base {
        public int leafField;

        public void leafMethod() {}
    }

    private static String internal(Class<?> type) {
        return type.getName().replace('.', '/');
    }

    /** Spigot names: spigot/Base, f, m, x. */
    static ReflectionIndex index() throws IOException {
        String text =
                "tiny\t2\t0\tmojang+yarn\tspigot\n"
                        + "c\t"
                        + internal(Base.class)
                        + "\tnet/minecraft/spigot/Base\n"
                        + "\tf\tI\tbaseField\tf\n"
                        + "\tf\tI\ty\tx\n" // Spigot x is Mojang y ...
                        + "\tf\tI\tz\ty\n" // ... and Spigot y is Mojang z: mapping twice would give
                        // z
                        + "\tm\t(I)V\tbaseMethod\tm\n"
                        + "\tm\t(Ljava/lang/String;)V\tbaseMethod\tm2\n"
                        + "\tm\t()V\tmarked\tmk\n"
                        + "c\t"
                        + internal(Leaf.class)
                        + "\torg/bukkit/craftbukkit/v1_21_R1/Leaf\n"
                        + "\tf\tI\tleafField\tlf\n"
                        + "\tm\t()V\tleafMethod\tlm\n"
                        + "c\t"
                        + internal(Marker.class)
                        + "\t"
                        + internal(Marker.class)
                        + "\n"
                        + "\tm\t()V\tmarked\tmk\n";
        return ReflectionIndex.of(
                TinyMappings.read(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8))));
    }

    @AfterEach
    void clear() {
        ReflectionIndexTesting.clear();
    }

    // ---- class names -----------------------------------------------------------------------

    @Test
    void aNameOutsideTheGamePackagesIsReturnedAsIsWithoutAnIndexOrWith() throws IOException {
        String name = new String("com.example.Thing");
        assertThat(SpigotReflection.mapClassName(name)).isSameAs(name);
        ReflectionIndexTesting.publish(index());
        assertThat(SpigotReflection.mapClassName(name)).isSameAs(name);
        assertThat(SpigotReflection.mapClassName(null)).isNull();
    }

    @Test
    void anIndexEntryWinsAndTheCraftBukkitVersionIsData() throws IOException {
        ReflectionIndexTesting.publish(index());
        assertThat(SpigotReflection.mapClassName("net.minecraft.spigot.Base"))
                .isEqualTo(Base.class.getName());
        assertThat(SpigotReflection.mapClassName("org.bukkit.craftbukkit.v1_21_R1.Leaf"))
                .isEqualTo(Leaf.class.getName());
        // Not in the file: the version segment is stripped (Paper's own no-mappings branch).
        assertThat(SpigotReflection.mapClassName("org.bukkit.craftbukkit.v1_21_R1.NotThere"))
                .isEqualTo("org.bukkit.craftbukkit.NotThere");
        // An already unversioned or Mojang name is untouched.
        assertThat(SpigotReflection.mapClassName("org.bukkit.craftbukkit.CraftServer"))
                .isEqualTo("org.bukkit.craftbukkit.CraftServer");
        assertThat(SpigotReflection.mapClassName("net.minecraft.world.level.Level"))
                .isEqualTo("net.minecraft.world.level.Level");
    }

    @Test
    void anInnerClassAbsentFromTheFileIsNotDerivedFromItsOuterClass() throws IOException {
        ReflectionIndexTesting.publish(index());
        // Paper's run-time map has no outer-class fallback; the static stage does, the proxy must
        // not.
        assertThat(SpigotReflection.mapClassName("net.minecraft.spigot.Base$Inner"))
                .isEqualTo("net.minecraft.spigot.Base$Inner");
        assertThat(SpigotReflection.mapClassName("org.bukkit.craftbukkit.v1_21_R1.Leaf$Inner"))
                .isEqualTo("org.bukkit.craftbukkit.Leaf$Inner"); // only the version strip applies
    }

    @Test
    void thePublicSurfaceIsTheRedirectTargetsAndNothingElse() {
        java.util.TreeSet<String> surface = new java.util.TreeSet<>();
        for (Method m : SpigotReflection.class.getDeclaredMethods()) {
            int mods = m.getModifiers();
            if (java.lang.reflect.Modifier.isPublic(mods)
                    || java.lang.reflect.Modifier.isProtected(mods)) {
                surface.add(
                        m.getName()
                                + java.util.Arrays.stream(m.getParameterTypes())
                                        .map(Class::getSimpleName)
                                        .toList());
            }
        }
        assertThat(surface)
                .containsExactlyInAnyOrder(
                        "altMetafactory[Lookup, String, MethodType, Object[]]",
                        "bind[Lookup, Object, String, MethodType]",
                        "definedBytes[ByteBuffer]",
                        "definedBytes[byte[], int, int]",
                        "fieldVarHandle[Lookup, String, Class, Class, Class]",
                        "findClass[Lookup, String]",
                        "findGetter[Lookup, Class, String, Class]",
                        "findSetter[Lookup, Class, String, Class]",
                        "findSpecial[Lookup, Class, String, MethodType, Class]",
                        "findStatic[Lookup, Class, String, MethodType]",
                        "findStaticGetter[Lookup, Class, String, Class]",
                        "findStaticSetter[Lookup, Class, String, Class]",
                        "findStaticVarHandle[Lookup, Class, String, Class]",
                        "findVarHandle[Lookup, Class, String, Class]",
                        "findVirtual[Lookup, Class, String, MethodType]",
                        "forName[String, Class]",
                        "forName[String, boolean, ClassLoader]",
                        "fromMethodDescriptorString[String, ClassLoader]",
                        "getDeclaredField[Class, String]",
                        "getDeclaredMethod[Class, String, Class[]]",
                        "getField[Class, String]",
                        "getMethod[Class, String, Class[]]",
                        "getStaticFinal[Lookup, String, Class, Class]",
                        "getStaticFinal[Lookup, String, Class]",
                        "loadClass[ClassLoader, String]",
                        "metafactory[Lookup, String, MethodType, MethodType, MethodHandle, MethodType]",
                        "staticFieldVarHandle[Lookup, String, Class, Class, Class]");
        // Amendment F: nothing public can publish, replace or clear shared state.
        assertThat(surface)
                .noneMatch(
                        n -> n.matches("(?i)(publish|clear|reset|set|replace|install)\\w*\\[.*"));
        assertThat(SpigotReflection.class.getDeclaredFields())
                .noneMatch(f -> java.lang.reflect.Modifier.isPublic(f.getModifiers()));
        assertThat(SpigotReflection.class.getDeclaredConstructors())
                .allMatch(c -> java.lang.reflect.Modifier.isPrivate(c.getModifiers()));
    }

    @Test
    void withoutAnIndexOnlyTheVersionSegmentIsStripped() {
        assertThat(ReflectionIndexHolder.current()).isNull();
        assertThat(SpigotReflection.mapClassName("org.bukkit.craftbukkit.v1_21_R1.CraftWorld"))
                .isEqualTo("org.bukkit.craftbukkit.CraftWorld");
        assertThat(SpigotReflection.mapClassName("net.minecraft.spigot.Base"))
                .isEqualTo("net.minecraft.spigot.Base");
        assertThat(SpigotReflection.mapClassName("org.bukkit.craftbukkit.v1_20_R3.CraftWorld"))
                .isEqualTo("org.bukkit.craftbukkit.v1_20_R3.CraftWorld");
    }

    @Test
    void arrayNamesAreUnwrapped() throws IOException {
        ReflectionIndexTesting.publish(index());
        assertThat(SpigotReflection.mapClassName("[Lnet.minecraft.spigot.Base;"))
                .isEqualTo("[L" + Base.class.getName() + ";");
        assertThat(SpigotReflection.mapClassName("[[Lorg.bukkit.craftbukkit.v1_21_R1.Leaf;"))
                .isEqualTo("[[L" + Leaf.class.getName() + ";");
        assertThat(SpigotReflection.mapClassName("[I")).isEqualTo("[I");
        assertThat(SpigotReflection.mapClassName("[Ljava.lang.String;"))
                .isEqualTo("[Ljava.lang.String;");
    }

    @Test
    void aNameBuiltAtRunTimeIsMappedAtTheCall() throws Exception {
        ReflectionIndexTesting.publish(index());
        // No literal "net.minecraft" or "craftbukkit" in the constant pool of a caller that does
        // this; the proxy sees only the final string.
        StringBuilder built = new StringBuilder();
        for (String part : new String[] {"net", "minecraft", "spigot", "Base"}) {
            built.append(built.length() == 0 ? "" : ".").append(part);
        }
        assertThat(SpigotReflection.forName(built.toString(), SpigotReflectionTest.class))
                .isSameAs(Base.class);
        assertThat(
                        SpigotReflection.forName(
                                "org.bukkit.craftbukkit." + "v1_21_R1" + ".Leaf",
                                true,
                                getClass().getClassLoader()))
                .isSameAs(Leaf.class);
        assertThat(
                        SpigotReflection.loadClass(
                                getClass().getClassLoader(), "net.minecraft.spigot.Base"))
                .isSameAs(Base.class);
    }

    @Test
    void theMappedNameIsTheOneReportedWhenTheLoadFails() throws IOException {
        ReflectionIndexTesting.publish(index());
        ClassLoader refusing =
                new ClassLoader(null) {
                    @Override
                    protected Class<?> findClass(String name) throws ClassNotFoundException {
                        throw new ClassNotFoundException(name);
                    }
                };
        assertThatThrownBy(
                        () -> SpigotReflection.forName("net.minecraft.spigot.Base", true, refusing))
                .isInstanceOf(ClassNotFoundException.class)
                .hasMessage(Base.class.getName());
        assertThatThrownBy(() -> SpigotReflection.loadClass(refusing, "net.minecraft.spigot.Base"))
                .hasMessage(Base.class.getName());
    }

    @Test
    void theSupersetsLoadANameThatExistsAsWritten() throws Exception {
        ReflectionIndexTesting.publish(index());
        // The Spigot name of one class is also the name of another, as ParticleType's is.
        ClassLoader both =
                new ClassLoader(null) {
                    @Override
                    protected Class<?> findClass(String name) throws ClassNotFoundException {
                        if (name.equals("net.minecraft.spigot.Base")) {
                            return defineClass(name, emptyClass(name), 0, emptyClass(name).length);
                        }
                        throw new ClassNotFoundException(name);
                    }
                };
        assertThat(SpigotReflection.loadClass(both, "net.minecraft.spigot.Base").getName())
                .isEqualTo("net.minecraft.spigot.Base");
        assertThat(SpigotReflection.forName("net.minecraft.spigot.Base", false, both).getName())
                .isEqualTo("net.minecraft.spigot.Base");
    }

    private static byte[] emptyClass(String name) {
        org.objectweb.asm.ClassWriter writer = new org.objectweb.asm.ClassWriter(0);
        writer.visit(
                org.objectweb.asm.Opcodes.V21,
                org.objectweb.asm.Opcodes.ACC_PUBLIC,
                name.replace('.', '/'),
                null,
                "java/lang/Object",
                null);
        writer.visitEnd();
        return writer.toByteArray();
    }

    // ---- members ---------------------------------------------------------------------------

    @Test
    void getDeclaredStyleUsesTheExactClassAndGetStyleWalks() throws Exception {
        ReflectionIndexTesting.publish(index());
        Field own = SpigotReflection.getDeclaredField(Leaf.class, "lf");
        assertThat(own.getName()).isEqualTo("leafField");
        // Declared one class up: getField walks, getDeclaredField does not.
        assertThat(SpigotReflection.getField(Leaf.class, "f").getName()).isEqualTo("baseField");
        assertThatThrownBy(() -> SpigotReflection.getDeclaredField(Leaf.class, "f"))
                .isInstanceOf(NoSuchFieldException.class);
        assertThat(SpigotReflection.getDeclaredField(Base.class, "f").getName())
                .isEqualTo("baseField");
        Method viaWalk = SpigotReflection.getMethod(Leaf.class, "m", int.class);
        assertThat(viaWalk.getName()).isEqualTo("baseMethod");
        assertThatThrownBy(() -> SpigotReflection.getDeclaredMethod(Leaf.class, "m", int.class))
                .isInstanceOf(NoSuchMethodException.class);
        assertThat(SpigotReflection.getDeclaredMethod(Leaf.class, "lm").getName())
                .isEqualTo("leafMethod");
    }

    @Test
    void aMethodDeclaredOnAnInterfaceIsFoundThroughTheWalk() throws Exception {
        ReflectionIndexTesting.publish(index());
        assertThat(SpigotReflection.getMethod(Leaf.class, "mk").getName()).isEqualTo("marked");
    }

    @Test
    void overloadsAreToldApartByTheirParameters() throws Exception {
        ReflectionIndexTesting.publish(index());
        assertThat(SpigotReflection.getMethod(Base.class, "m", int.class).getParameterTypes())
                .containsExactly(int.class);
        assertThat(SpigotReflection.getMethod(Base.class, "m2", String.class).getParameterTypes())
                .containsExactly(String.class);
        // "m" with the String parameter is not an entry: it stays "m" and does not exist.
        assertThatThrownBy(() -> SpigotReflection.getMethod(Base.class, "m", String.class))
                .isInstanceOf(NoSuchMethodException.class)
                .hasMessageContaining("m(");
    }

    @Test
    void aNameIsMappedOnceNotTwice() throws Exception {
        ReflectionIndexTesting.publish(index());
        // Spigot x is Mojang y; Spigot y is Mojang z. Asking for x must give y and stop there.
        assertThat(SpigotReflection.getField(Base.class, "x").getName()).isEqualTo("y");
        assertThat(SpigotReflection.getField(Base.class, "y").getName()).isEqualTo("z");
    }

    @Test
    void unknownNamesAndGameFreeReceiversPassThroughAndKeepTheJdkErrors() throws Exception {
        ReflectionIndexTesting.publish(index());
        assertThat(SpigotReflection.getMethod(String.class, "length").getName())
                .isEqualTo("length");
        assertThat(SpigotReflection.getDeclaredField(Base.class, "baseField").getName())
                .isEqualTo("baseField"); // a Mojang name a mod would use is not renamed
        assertThatThrownBy(() -> SpigotReflection.getField(Leaf.class, "missing"))
                .isInstanceOf(NoSuchFieldException.class)
                .hasMessage("missing");
        assertThatThrownBy(() -> SpigotReflection.getMethod(Leaf.class, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void withoutAnIndexMemberNamesAreNotMapped() {
        assertThatThrownBy(() -> SpigotReflection.getField(Leaf.class, "f"))
                .isInstanceOf(NoSuchFieldException.class);
        assertThat(SpigotReflection.fieldName(Leaf.class, "f")).isEqualTo("f");
    }

    // ---- cost ------------------------------------------------------------------------------

    private static long allocated(Supplier<Object> call, int rounds) {
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        for (int i = 0; i < 200_000; i++) {
            call.get();
        }
        long id = Thread.currentThread().threadId();
        long best = Long.MAX_VALUE;
        for (int round = 0; round < 5; round++) {
            long before = bean.getThreadAllocatedBytes(id);
            for (int i = 0; i < rounds; i++) {
                call.get();
            }
            best = Math.min(best, bean.getThreadAllocatedBytes(id) - before);
        }
        return best / rounds;
    }

    @Test
    void passThroughAllocatesNothingAndAKnownMethodNameDoes() throws IOException {
        ReflectionIndexTesting.publish(index());
        Class<?>[] none = new Class<?>[0];
        Class<?>[] one = {int.class};
        // The name steps are measured, not Class#getMethod, which copies its result on every call.
        assertThat(allocated(() -> SpigotReflection.mapClassName("java.lang.String"), 100_000))
                .as("class name, not a game name")
                .isZero();
        assertThat(
                        allocated(
                                () -> SpigotReflection.methodName(String.class, "length", none),
                                100_000))
                .as("method on a receiver with no game supertype")
                .isZero();
        assertThat(
                        allocated(
                                () -> SpigotReflection.methodName(Base.class, "unknown", one),
                                100_000))
                .as("unknown method name on a game receiver")
                .isZero();
        assertThat(allocated(() -> SpigotReflection.fieldName(Leaf.class, "unknown"), 100_000))
                .as("unknown field name")
                .isZero();
        assertThat(allocated(() -> SpigotReflection.fieldName(Leaf.class, "f"), 100_000))
                .as("known field name: a ClassValue hit and a hash read")
                .isZero();
        java.lang.invoke.MethodType oneInt =
                java.lang.invoke.MethodType.methodType(void.class, int.class);
        assertThat(
                        allocated(
                                () -> SpigotReflection.methodName(Base.class, "unknown", oneInt),
                                100_000))
                .as("unknown method name through a MethodType: no parameterArray copy")
                .isZero();
        String jdkOnly = "(Ljava/lang/String;I[Ljava/lang/Object;)V";
        assertThat(SpigotReflection.mapDescriptor(jdkOnly)).isSameAs(jdkOnly);
        assertThat(allocated(() -> SpigotReflection.mapDescriptor(jdkOnly), 100_000))
                .as("descriptor with no game class")
                .isZero();
        String unknownGame = "(Lnet/minecraft/unknown/Thing;)V";
        assertThat(SpigotReflection.mapDescriptor(unknownGame)).isSameAs(unknownGame);
        // Negative control: a known method name builds its key.
        assertThat(allocated(() -> SpigotReflection.methodName(Base.class, "m", one), 100_000))
                .as("control: known method name")
                .isGreaterThan(0);
    }
}

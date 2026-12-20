// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.remap;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The index over a hand-written tiny file whose "game" classes are this test's own nested types, so
 * the receivers are real {@code Class} objects with a real supertype chain (ADR-017 Amendment C,
 * unit groups inherited members, keys, no double mapping, zero cost).
 */
class ReflectionIndexTest {

    interface Named {}

    static class Root implements Named {}

    static class Mid extends Root {}

    static class Leaf extends Mid {}

    static class Other extends Root {}

    static class Sub extends Leaf {}

    private static String internal(Class<?> type) {
        return type.getName().replace('.', '/');
    }

    /** Spigot names: f, m, s, r, g. Mojang names are the long ones. */
    static ReflectionIndex index() throws IOException {
        String text =
                "tiny\t2\t0\tmojang+yarn\tspigot\n"
                        + "c\t"
                        + internal(Named.class)
                        + "\t"
                        + internal(Named.class)
                        + "\n"
                        + "\tm\t()V\tsharedName\ts\n"
                        + "c\t"
                        + internal(Root.class)
                        + "\tspigot/RootX\n"
                        + "\tf\tI\trootF\tf\n"
                        + "\tm\t(I)V\trootM\tm\n"
                        + "\tm\t(Ljava/lang/String;[I)V\trootMArray\tm\n"
                        + "\tm\t()I\tretOne\tr\n"
                        + "\tm\t()J\tretTwo\tr\n"
                        + "\tm\t()V\tsame\tsame\n"
                        + "c\t"
                        + internal(Leaf.class)
                        + "\t"
                        + internal(Leaf.class)
                        + "\n"
                        + "\tf\tI\tf\tf\n" // identity: shadows the ancestor's rename
                        + "c\t"
                        + internal(Other.class)
                        + "\t"
                        + internal(Other.class)
                        + "\n"
                        + "\tf\tI\totherG\tg\n"
                        + "\tm\t(I)V\totherM\tm\n";
        return ReflectionIndex.of(
                TinyMappings.read(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8))));
    }

    @AfterEach
    void clear() {
        ReflectionIndexHolder.clear();
    }

    @Test
    void classNamesMapFromTheDottedSpigotNameAndOnlyOnExactEntries() throws IOException {
        ReflectionIndex index = index();
        assertThat(index.mojangClassName("spigot.RootX")).isEqualTo(Root.class.getName());
        assertThat(index.mojangClassName(Root.class.getName())).isNull(); // not a Spigot name
        assertThat(index.mojangClassName("spigot.RootX$Inner")).isNull(); // no outer-class guess
        assertThat(index.renamedClassCount()).isEqualTo(1);
    }

    @Test
    void getDeclaredStyleAsksTheExactClassOnly() throws IOException {
        ReflectionIndex index = index();
        assertThat(index.view(Root.class).declaredField("f")).isEqualTo("rootF");
        assertThat(index.view(Mid.class).declaredField("f")).isEqualTo("f"); // no walk
        assertThat(index.view(Mid.class).declaredMethod("m", new Class<?>[] {int.class}))
                .isEqualTo("m");
        assertThat(index.view(Root.class).declaredMethod("m", new Class<?>[] {int.class}))
                .isEqualTo("rootM");
    }

    @Test
    void getStyleWalksSuperclassesThenInterfaces() throws IOException {
        ReflectionIndex index = index();
        // Declared two classes up.
        assertThat(index.view(Sub.class).method("m", new Class<?>[] {int.class}))
                .isEqualTo("rootM");
        assertThat(index.view(Mid.class).field("f")).isEqualTo("rootF");
        // Declared on an interface.
        assertThat(index.view(Mid.class).method("s", new Class<?>[0])).isEqualTo("sharedName");
        assertThat(index.view(Named.class).method("s", new Class<?>[0])).isEqualTo("sharedName");
        assertThat(index.view(Mid.class).declaredMethod("s", new Class<?>[0])).isEqualTo("s");
    }

    @Test
    void anIdentityEntryOfASubclassStillStopsTheWalk() throws IOException {
        ReflectionIndex index = index();
        // Leaf lists f with the same name in both namespaces; Paper's first hit wins, so the
        // renamed ancestor entry is not reached.
        assertThat(index.view(Leaf.class).field("f")).isEqualTo("f");
        assertThat(index.view(Sub.class).field("f")).isEqualTo("f");
        assertThat(index.view(Mid.class).field("f")).isEqualTo("rootF");
        assertThat(index.view(Other.class).field("f")).isEqualTo("rootF");
    }

    @Test
    void theNearestTableWinsOverAnAncestorWithTheSameKey() throws IOException {
        ReflectionIndex index = index();
        assertThat(index.view(Other.class).method("m", new Class<?>[] {int.class}))
                .isEqualTo("otherM");
        assertThat(index.view(Root.class).method("m", new Class<?>[] {int.class}))
                .isEqualTo("rootM");
        assertThat(index.view(Other.class).field("g")).isEqualTo("otherG");
    }

    @Test
    void methodKeyIsTheNameAndTheParameterDescriptorsWithoutTheReturnType() throws IOException {
        ReflectionIndex.MemberView root = index().view(Root.class);
        assertThat(root.method("m", new Class<?>[] {int.class})).isEqualTo("rootM");
        assertThat(root.method("m", new Class<?>[] {String.class, int[].class}))
                .isEqualTo("rootMArray");
        // The same name with other parameters is not renamed.
        assertThat(root.method("m", new Class<?>[] {long.class})).isEqualTo("m");
        assertThat(root.method("m", new Class<?>[0])).isEqualTo("m");
        // Two methods that differ only in the return type share the key: the later entry wins.
        assertThat(root.method("r", new Class<?>[0])).isEqualTo("retTwo");
    }

    @Test
    void aMethodTypeGivesTheSameAnswerAsTheParameterArray() throws IOException {
        ReflectionIndex.MemberView sub = index().view(Sub.class);
        java.lang.invoke.MethodType oneInt =
                java.lang.invoke.MethodType.methodType(void.class, int.class);
        assertThat(sub.methodByType("m", oneInt))
                .isEqualTo(sub.method("m", new Class<?>[] {int.class}));
        String name = new String("nobody");
        assertThat(sub.methodByType(name, oneInt)).isSameAs(name);
        assertThat(sub.methodByType("m", null)).isEqualTo("m");
        assertThat(sub.methodByType("m", java.lang.invoke.MethodType.methodType(void.class)))
                .isEqualTo(sub.method("m", new Class<?>[0]));
    }

    @Test
    void unknownNamesAndNullArgumentsPassThroughUnchanged() throws IOException {
        ReflectionIndex.MemberView root = index().view(Root.class);
        String name = new String("nobody");
        assertThat(root.field(name)).isSameAs(name);
        assertThat(root.declaredField(name)).isSameAs(name);
        assertThat(root.method(name, new Class<?>[0])).isSameAs(name);
        assertThat(root.method("m", null)).isEqualTo("m"); // null means no parameters
        assertThat(root.method("m", new Class<?>[] {null})).isEqualTo("m"); // the JDK throws later
        // A member whose names are equal is not in the view and is returned as asked.
        assertThat(root.method("same", new Class<?>[0])).isEqualTo("same");
    }

    @Test
    void aReceiverWithNoGameSupertypeSharesTheEmptyView() throws IOException {
        ReflectionIndex index = index();
        ReflectionIndex.MemberView a = index.view(String.class);
        assertThat(index.view(java.util.ArrayList.class)).isSameAs(a);
        assertThat(index.view(int[].class)).isSameAs(a);
        assertThat(a.method("m", new Class<?>[] {int.class})).isEqualTo("m");
    }

    @Test
    void aViewIsComputedOncePerClassAndBelongsToItsIndex() throws IOException {
        ReflectionIndex first = index();
        ReflectionIndex second = index();
        assertThat(first.view(Root.class)).isSameAs(first.view(Root.class));
        assertThat(first.view(Root.class)).isNotSameAs(second.view(Root.class));
    }

    @Test
    void sizesCountTablesAndEntries() throws IOException {
        ReflectionIndex index = index();
        assertThat(index.tableCount()).isEqualTo(4);
        assertThat(index.fieldEntryCount()).isEqualTo(3);
        assertThat(index.methodEntryCount()).isEqualTo(6);
    }

    @Test
    void theSameReceiverFromEightThreadsGivesEqualResults() throws Exception {
        ReflectionIndex index = index();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<String>> results = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                Callable<String> task =
                        () -> {
                            StringBuilder out = new StringBuilder();
                            for (int n = 0; n < 2000; n++) {
                                ReflectionIndex.MemberView v = index.view(Sub.class);
                                out.setLength(0);
                                out.append(v.field("f"))
                                        .append(v.method("m", new Class<?>[] {int.class}))
                                        .append(v.method("s", new Class<?>[0]));
                            }
                            return out.toString();
                        };
                results.add(pool.submit(task));
            }
            for (Future<String> r : results) {
                assertThat(r.get()).isEqualTo("frootMsharedName");
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void twoEntriesWithTheSameKeyLeaveTheLaterOne() throws IOException {
        String text =
                "tiny\t2\t0\tmojang+yarn\tspigot\n"
                        + "c\t"
                        + internal(Root.class)
                        + "\t"
                        + internal(Root.class)
                        + "\n"
                        + "\tf\tI\tfirstF\tf\n"
                        + "\tf\tI\tlaterF\tf\n"
                        + "\tm\t(I)V\tfirstM\tm\n"
                        + "\tm\t(I)V\tlaterM\tm\n";
        ReflectionIndex index =
                ReflectionIndex.of(
                        TinyMappings.read(
                                new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8))));
        assertThat(index.view(Root.class).field("f")).isEqualTo("laterF");
        assertThat(index.view(Root.class).declaredField("f")).isEqualTo("laterF");
        assertThat(index.view(Root.class).method("m", new Class<?>[] {int.class}))
                .isEqualTo("laterM");
    }

    @Test
    void anInnerClassAbsentFromTheFileIsNotDerivedFromItsOuterClass() throws IOException {
        ReflectionIndex index = index();
        assertThat(index.mojangClassName("spigot.RootX$Inner")).isNull();
        assertThat(index.mojangClassName("spigot.RootX$1")).isNull();
    }

    @Test
    void theHolderPublishesAndClears() throws IOException {
        assertThat(ReflectionIndexHolder.current()).isNull();
        ReflectionIndex index = index();
        ReflectionIndexHolder.publish(index);
        assertThat(ReflectionIndexHolder.current()).isSameAs(index);
        ReflectionIndexHolder.clear();
        assertThat(ReflectionIndexHolder.current()).isNull();
    }
}

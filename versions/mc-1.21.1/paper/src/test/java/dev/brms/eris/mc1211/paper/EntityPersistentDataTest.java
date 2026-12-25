// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.LocationRecord;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataAdapterContext;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The persistent data container of entities and players over the bridge (ADR-019). */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings("deprecation") // TAG_CONTAINER_ARRAY
class EntityPersistentDataTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private FakeWorlds.FakeEntity fake;
    private Entity entity;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    @BeforeEach
    void panda() {
        fake =
                new FakeWorlds.FakeLiving(
                        bridge,
                        "minecraft:panda",
                        new LocationRecord("minecraft:overworld", 0, 70, 0, 0, 0));
        entity = ((ErisServer) Bukkit.getServer()).objects().entity(fake);
    }

    private static NamespacedKey key(String name) {
        return new NamespacedKey("test", name);
    }

    private PersistentDataContainer data() {
        return entity.getPersistentDataContainer();
    }

    private static <T> T offThread(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        new Thread(task).start();
        return task.get();
    }

    private static void offThread(Runnable work) throws Exception {
        offThread(() -> {
            work.run();
            return null;
        });
    }

    @Test
    void everyTypeRoundTripsThroughTheEntity() {
        PersistentDataContainer pdc = data();
        pdc.set(key("byte"), PersistentDataType.BYTE, (byte) 1);
        pdc.set(key("bool"), PersistentDataType.BOOLEAN, true);
        pdc.set(key("short"), PersistentDataType.SHORT, (short) 2);
        pdc.set(key("int"), PersistentDataType.INTEGER, 3);
        pdc.set(key("long"), PersistentDataType.LONG, 4L);
        pdc.set(key("float"), PersistentDataType.FLOAT, 5f);
        pdc.set(key("double"), PersistentDataType.DOUBLE, Double.NaN);
        pdc.set(key("string"), PersistentDataType.STRING, "six");
        pdc.set(key("bytes"), PersistentDataType.BYTE_ARRAY, new byte[] {7});
        pdc.set(key("ints"), PersistentDataType.INTEGER_ARRAY, new int[] {8});
        pdc.set(key("longs"), PersistentDataType.LONG_ARRAY, new long[] {9});
        PersistentDataContainer nested = pdc.getAdapterContext().newPersistentDataContainer();
        nested.set(key("inner"), PersistentDataType.STRING, "ten");
        pdc.set(key("nested"), PersistentDataType.TAG_CONTAINER, nested);
        pdc.set(
                key("containers"),
                PersistentDataType.TAG_CONTAINER_ARRAY,
                new PersistentDataContainer[] {nested});
        pdc.set(key("list"), PersistentDataType.LIST.strings(), List.of("a", "b"));
        pdc.set(key("lists"), PersistentDataType.LIST.dataContainers(), List.of(nested));

        assertThat(fake.persistentData).isNotEmpty();
        assertThat(pdc.get(key("byte"), PersistentDataType.BYTE)).isEqualTo((byte) 1);
        assertThat(pdc.get(key("bool"), PersistentDataType.BOOLEAN)).isTrue();
        assertThat(pdc.get(key("short"), PersistentDataType.SHORT)).isEqualTo((short) 2);
        assertThat(pdc.get(key("int"), PersistentDataType.INTEGER)).isEqualTo(3);
        assertThat(pdc.get(key("long"), PersistentDataType.LONG)).isEqualTo(4L);
        assertThat(pdc.get(key("float"), PersistentDataType.FLOAT)).isEqualTo(5f);
        assertThat(pdc.get(key("double"), PersistentDataType.DOUBLE)).isNaN();
        assertThat(pdc.get(key("string"), PersistentDataType.STRING)).isEqualTo("six");
        assertThat(pdc.get(key("bytes"), PersistentDataType.BYTE_ARRAY)).containsExactly(7);
        assertThat(pdc.get(key("ints"), PersistentDataType.INTEGER_ARRAY)).containsExactly(8);
        assertThat(pdc.get(key("longs"), PersistentDataType.LONG_ARRAY)).containsExactly(9);
        assertThat(pdc.get(key("nested"), PersistentDataType.TAG_CONTAINER)).isEqualTo(nested);
        assertThat(pdc.get(key("containers"), PersistentDataType.TAG_CONTAINER_ARRAY))
                .containsExactly(nested);
        assertThat(pdc.get(key("list"), PersistentDataType.LIST.strings()))
                .containsExactly("a", "b");
        assertThat(pdc.get(key("lists"), PersistentDataType.LIST.dataContainers()))
                .containsExactly(nested);

        for (NamespacedKey each : pdc.getKeys()) {
            pdc.remove(each);
        }
        assertThat(pdc.isEmpty()).isTrue();
        assertThat(fake.persistentData).isEmpty();
    }

    @Test
    void copyReadAndEqualityIgnoreKeyOrderAndCompareArraysByContent() throws IOException {
        PersistentDataContainer first = data().getAdapterContext().newPersistentDataContainer();
        first.set(key("a"), PersistentDataType.INTEGER_ARRAY, new int[] {1, 2});
        first.set(key("b"), PersistentDataType.BYTE_ARRAY, new byte[] {3});
        PersistentDataContainer second = data().getAdapterContext().newPersistentDataContainer();
        second.set(key("b"), PersistentDataType.BYTE_ARRAY, new byte[] {3});
        second.set(key("a"), PersistentDataType.INTEGER_ARRAY, new int[] {1, 2});

        first.copyTo(data(), true);
        assertThat(data()).isEqualTo(second).hasSameHashCodeAs(second);

        second.set(key("b"), PersistentDataType.BYTE_ARRAY, new byte[] {4});
        assertThat(data()).isNotEqualTo(second);
        second.copyTo(data(), false);
        assertThat(data().get(key("b"), PersistentDataType.BYTE_ARRAY)).containsExactly(3);

        data().readFromBytes(second.serializeToBytes(), false);
        assertThat(data()).isEqualTo(second);
        data().readFromBytes(
                        data().getAdapterContext().newPersistentDataContainer().serializeToBytes(),
                        true);
        assertThat(data().isEmpty()).isTrue();
    }

    @Test
    void asyncWritesAreQueuedAsWholeOperations() throws Exception {
        data().set(key("old"), PersistentDataType.INTEGER, 0);
        offThread(() -> data().set(key("one"), PersistentDataType.INTEGER, 1));
        offThread(() -> data().set(key("two"), PersistentDataType.INTEGER, 2));
        offThread(() -> data().remove(key("old")));
        data().set(key("server"), PersistentDataType.INTEGER, 3);
        assertThat(data().getKeys()).containsExactly(key("old"), key("server"));

        bridge.tick(1);

        assertThat(data().getKeys())
                .containsExactlyInAnyOrder(key("one"), key("two"), key("server"));
    }

    @Test
    void theDataTypeAndAnUnstorableValueFailOnTheCallingThread() {
        PersistentDataType<String, String> broken =
                new PersistentDataType<>() {
                    @Override
                    public Class<String> getPrimitiveType() {
                        return String.class;
                    }

                    @Override
                    public Class<String> getComplexType() {
                        return String.class;
                    }

                    @Override
                    public String toPrimitive(String value, PersistentDataAdapterContext context) {
                        throw new IllegalStateException("broken type");
                    }

                    @Override
                    public String fromPrimitive(
                            String value, PersistentDataAdapterContext context) {
                        return value;
                    }
                };
        assertThatThrownBy(() -> offThread(() -> data().set(key("a"), broken, "x")))
                .hasRootCauseMessage("broken type");
        String tooLong = "x".repeat(70_000);
        assertThatThrownBy(() ->
                        offThread(() -> data().set(key("a"), PersistentDataType.STRING, tooLong)))
                .hasCauseInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> data().set(key("a"), PersistentDataType.STRING, tooLong))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(data().isEmpty()).isTrue();
    }

    @Test
    void nestingIsCappedForEveryWayIn() throws IOException {
        // The stored container is level one, so it takes 127 more below it.
        PersistentDataContainer deepest = nest(126);
        data().set(key("a"), PersistentDataType.TAG_CONTAINER, deepest);
        byte[] stored = fake.persistentData.clone();

        PersistentDataContainer tooDeep = nest(127);
        assertThatThrownBy(() -> data().set(key("b"), PersistentDataType.TAG_CONTAINER, tooDeep))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("test:b")
                .hasMessageContaining("128");
        assertThatThrownBy(() ->
                        data().set(
                                        key("b"),
                                        PersistentDataType.LIST.dataContainers(),
                                        List.of(deepest)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        data().set(
                                        key("b"),
                                        PersistentDataType.TAG_CONTAINER_ARRAY,
                                        new PersistentDataContainer[] {deepest}))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(fake.persistentData).isEqualTo(stored);

        Map<String, Object> raw = Map.of("test:b", compounds(128), "test:c", 1);
        assertThatThrownBy(() -> data().readFromBytes(NbtBytes.write(raw), true))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("test:b");
        assertThat(fake.persistentData).isEqualTo(stored);
        data().readFromBytes(NbtBytes.write(Map.of("test:b", compounds(127))), false);

        // Data already stored deeper than the limit is still read and edited.
        fake.persistentData = NbtBytes.write(Map.of("test:old", compounds(200)));
        data().set(key("new"), PersistentDataType.INTEGER, 1);
        assertThat(data().getKeys()).containsExactlyInAnyOrder(key("old"), key("new"));
        assertThatThrownBy(() -> data().copyTo(nest(0), true))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /** A container with {@code below} containers nested inside it. */
    private PersistentDataContainer nest(int below) {
        PersistentDataContainer container = data().getAdapterContext().newPersistentDataContainer();
        for (int i = 0; i < below; i++) {
            PersistentDataContainer outer = data().getAdapterContext().newPersistentDataContainer();
            outer.set(key("in"), PersistentDataType.TAG_CONTAINER, container);
            container = outer;
        }
        return container;
    }

    private static Map<String, Object> compounds(int levels) {
        Map<String, Object> tag = Map.of();
        for (int i = 1; i < levels; i++) {
            tag = Map.of("in", tag);
        }
        return tag;
    }

    @Test
    void aPlayerKeepsItsDataThroughTheSameContainer() {
        FakeBridge.FakePlayer joined = bridge.connect("Alice");
        Player player = Bukkit.getPlayer(joined.uuid());
        player.getPersistentDataContainer().set(key("a"), PersistentDataType.STRING, "kept");

        assertThat(joined.persistentData).isNotEmpty();
        assertThat(player.getPersistentDataContainer().get(key("a"), PersistentDataType.STRING))
                .isEqualTo("kept");
    }
}

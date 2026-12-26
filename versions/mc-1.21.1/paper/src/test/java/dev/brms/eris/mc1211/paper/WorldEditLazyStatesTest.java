// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.plugin.loader.PluginClassTransformer;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;

/**
 * {@link WorldEditLazyStates} against the classes of the pinned WorldEdit jar, with a fake
 * WorldEdit platform in place of the Bukkit one (ADR-029 Amendment A, track 5).
 */
class WorldEditLazyStatesTest {

    @TempDir Path root;

    private final List<String> warnings = new CopyOnWriteArrayList<>();
    private final System.Logger log = recording(warnings);
    private Fake fake;

    @AfterEach
    void close() throws IOException {
        if (fake != null) {
            fake.loader.close();
        }
    }

    private static Path pinned() {
        Path jar =
                Path.of(System.getProperty("eris.servicePluginCache"))
                        .resolve("WorldEdit-7.3.9.jar");
        if (!Files.isRegularFile(jar)) {
            assertThat(Boolean.getBoolean("eris.requireServicePlugins"))
                    .as("WorldEdit-7.3.9.jar is not in local/cache/service-plugins")
                    .isFalse();
            Assumptions.abort("WorldEdit-7.3.9.jar is not cached");
        }
        return jar;
    }

    private Fake lazy() throws Exception {
        PluginClassTransformer transformer = WorldEditLazyStates.forPlugin(pinned(), false, log);
        assertThat(warnings).isEmpty();
        fake = new Fake(pinned(), root, transformer);
        return fake;
    }

    @Test
    void theJarAsShippedBuildsEveryStateAtStart() throws Exception {
        fake = new Fake(pinned(), root, PluginClassTransformer.IDENTITY);
        fake.block("minecraft:a", 2, 3);
        fake.block("minecraft:b", 4);
        fake.start();

        assertThat(fake.built).hasSize(10);
    }

    @Test
    void noStateExistsAfterStartAndABlockBuildsOnlyItsOwn() throws Exception {
        lazy();
        Object a = fake.block("minecraft:a", 2, 3);
        Object b = fake.block("minecraft:b", 4);
        fake.start();
        assertThat(fake.built).isEmpty();

        Object state = fake.call(b, "getDefaultState");

        assertThat(fake.built).hasSize(4).allMatch(s -> s.startsWith("minecraft:b"));
        assertThat(fake.id(state)).isEqualTo(fake.gameId(state));
        assertThat(fake.byId(fake.id(state))).isSameAs(state);
        for (Object each : fake.states(a)) {
            assertThat(fake.id(each)).isEqualTo(fake.gameId(each));
            assertThat(fake.byId(fake.gameId(each))).isSameAs(each);
        }
        assertThat(fake.built).hasSize(10);
    }

    @Test
    void manyThreadsBuildEachStateOnceWithItsGameId() throws Exception {
        lazy();
        List<Object> blocks = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            blocks.add(fake.block("minecraft:p" + i, 3, 4, 5));
        }
        fake.start();

        try (var pool = Executors.newFixedThreadPool(8)) {
            List<Future<?>> runs = new ArrayList<>();
            for (int thread = 0; thread < 8; thread++) {
                int offset = thread * 7;
                runs.add(
                        pool.submit(() -> {
                            for (int i = 0; i < blocks.size(); i++) {
                                Object block = blocks.get((i + offset) % blocks.size());
                                for (Object state : fake.states(block)) {
                                    assertThat(fake.id(state)).isEqualTo(fake.gameId(state));
                                    assertThat(fake.byId(fake.id(state))).isSameAs(state);
                                }
                            }
                            return null;
                        }));
            }
            for (Future<?> run : runs) {
                run.get();
            }
        }
        assertThat(fake.built).hasSize(3600);
        assertThat(new LinkedHashSet<>(fake.built)).hasSize(3600);
    }

    @Test
    void anUnsupportedPropertyFailsOnlyItsBlock() throws Exception {
        lazy();
        Object good = fake.block("minecraft:good", 2);
        Object bad = fake.block("minecraft:bad", 2);
        fake.unsupported.add("minecraft:bad");
        fake.start();

        assertThatThrownBy(() -> fake.states(bad)).hasStackTraceContaining("unsupported property");
        assertThat(fake.states(good)).hasSize(2);
        assertThatThrownBy(() -> fake.states(bad)).hasStackTraceContaining("unsupported property");
        assertThat(fake.built).hasSize(2);
    }

    @Test
    void theJarAsShippedEmptiesTheTableOnAPlatformUnload() throws Exception {
        fake = new Fake(pinned(), root, PluginClassTransformer.IDENTITY);
        Object block = fake.block("minecraft:a", 3);
        fake.start();
        Object state = fake.call(block, "getDefaultState");
        int id = fake.id(state);
        assertThat(fake.byId(id)).isSameAs(state);

        fake.unload();

        assertThat(fake.byId(id)).isNull();
    }

    @Test
    void theTableOutlivesAPlatformUnload() throws Exception {
        lazy();
        Object block = fake.block("minecraft:a", 3);
        fake.start();
        Object state = fake.call(block, "getDefaultState");

        fake.unload();
        fake.start();

        assertThat(fake.id(state)).isEqualTo(fake.gameId(state));
        assertThat(fake.byId(fake.id(state))).isSameAs(state);
    }

    @Test
    void aStateTheGameHasNoIdForGetsOneFarAboveTheGames() throws Exception {
        lazy();
        Object unknown = fake.block("minecraft:unknown", 2);
        Object known = fake.block("minecraft:a", 2);
        fake.noGameId.add("minecraft:unknown");
        fake.start();

        for (Object state : fake.states(unknown)) {
            assertThat(fake.id(state))
                    .isGreaterThanOrEqualTo(WorldEditLazyStates.FIRST_INVENTED_ID);
        }
        for (Object state : fake.states(known)) {
            assertThat(fake.id(state)).isEqualTo(fake.gameId(state));
        }
    }

    @Test
    void aTagPatternAboveTheLimitIsRefusedBeforeAnyStateIsBuilt() throws Exception {
        lazy();
        List<Object> atLimit = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            atLimit.add(fake.block("minecraft:w" + i, 10, 10, 10, 10));
        }
        List<Object> above = new ArrayList<>(atLimit);
        above.add(fake.block("minecraft:one"));
        fake.tag("minecraft:at_limit", atLimit);
        fake.tag("minecraft:above", above);
        fake.start();

        for (String input : List.of("##minecraft:above", "##*minecraft:above")) {
            assertThat(fake.refusal(input))
                    .contains("50001 block states")
                    .contains("the limit on this server is 50000");
        }
        assertThat(fake.built).isEmpty();

        assertThat(fake.parsePattern("##minecraft:at_limit")).isNotNull();
        assertThat(fake.built).hasSize(50_000);
    }

    @Test
    void theNumericIdFileIsReadOnTheFirstLookup() throws Exception {
        lazy();
        Object stone = fake.block("minecraft:stone");
        fake.block("minecraft:air");
        fake.start();
        Class<?> mapperType = fake.type("world.registry.LegacyMapper");
        Object mapper = mapperType.getMethod("getInstance").invoke(null);
        var byName = mapperType.getDeclaredField("stringToBlockMap");
        byName.setAccessible(true);

        assertThat((Map<?, ?>) byName.get(mapper)).isEmpty();
        assertThat(fake.built).isEmpty();

        Object state =
                mapperType
                        .getMethod("getBlockFromLegacy", int.class, int.class)
                        .invoke(mapper, 1, 0);

        assertThat(state).isSameAs(fake.call(stone, "getDefaultState"));
        assertThat(((Map<?, ?>) byName.get(mapper)).keySet()).anyMatch("1:0"::equals);
    }

    @Test
    void aChangedClassWithholdsTheAdapterAndAppliesNothing() throws Exception {
        Path jar = withChangedIdAccess();

        PluginClassTransformer transformer = WorldEditLazyStates.forPlugin(jar, false, log);

        assertThat(warnings)
                .singleElement()
                .asString()
                .contains("BlockStateIdAccess")
                .contains("does not get its Minecraft adapter");
        String capability = "com.sk89q.worldedit.extension.platform.Capability$4";
        byte[] original = bytes(jar, capability);
        assertThat(transformer.transform(capability, original)).isSameAs(original);
        String adapter = "com.sk89q.worldedit.bukkit.adapter.impl.v1_21.PaperweightAdapter";
        fake = new Fake(jar, root, transformer);
        Class<?> withheld = Class.forName(adapter, false, fake.loader);
        assertThat(withheld.isSynthetic()).isTrue();
        assertThat(fake.type("bukkit.adapter.BukkitImplAdapter").isAssignableFrom(withheld))
                .isFalse();
    }

    @Test
    void anAdminGrantKeepsTheAdapterWhenAClassChanged() throws Exception {
        PluginClassTransformer transformer =
                WorldEditLazyStates.forPlugin(withChangedIdAccess(), true, log);

        assertThat(transformer).isSameAs(PluginClassTransformer.IDENTITY);
        assertThat(warnings).singleElement().asString().contains("keeps its adapter");
    }

    /** The pinned jar with one edited method renamed, as another WorldEdit version might. */
    private Path withChangedIdAccess() throws IOException {
        Path changed = root.resolve("changed.jar");
        try (ZipFile zip = new ZipFile(pinned().toFile());
                var out = new ZipOutputStream(Files.newOutputStream(changed))) {
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                ZipEntry entry = e.nextElement();
                byte[] bytes;
                try (InputStream in = zip.getInputStream(entry)) {
                    bytes = in.readAllBytes();
                }
                if (entry.getName().endsWith("internal/block/BlockStateIdAccess.class")) {
                    ClassNode node = new ClassNode(Opcodes.ASM9);
                    new ClassReader(bytes).accept(node, 0);
                    node.methods.stream()
                            .filter(m -> m.name.equals("clear"))
                            .forEach(m -> m.name = "reset");
                    ClassWriter writer = new ClassWriter(0);
                    node.accept(writer);
                    bytes = writer.toByteArray();
                }
                out.putNextEntry(new ZipEntry(entry.getName()));
                out.write(bytes);
            }
        }
        return changed;
    }

    private static byte[] bytes(Path jar, String className) throws IOException {
        try (ZipFile zip = new ZipFile(jar.toFile());
                InputStream in =
                        zip.getInputStream(zip.getEntry(className.replace('.', '/') + ".class"))) {
            return in.readAllBytes();
        }
    }

    private static System.Logger recording(List<String> into) {
        return new System.Logger() {
            @Override
            public String getName() {
                return "test";
            }

            @Override
            public boolean isLoggable(Level level) {
                return true;
            }

            @Override
            public void log(
                    Level level, java.util.ResourceBundle bundle, String msg, Throwable thrown) {
                into.add(msg);
            }

            @Override
            public void log(
                    Level level, java.util.ResourceBundle bundle, String format, Object... params) {
                into.add(format);
            }
        };
    }

    private static final class Loader extends URLClassLoader {

        private final PluginClassTransformer transformer;

        Loader(Path jar, PluginClassTransformer transformer) throws IOException {
            super(new URL[] {jar.toUri().toURL()}, Loader.class.getClassLoader());
            this.transformer = transformer;
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            URL resource = findResource(name.replace('.', '/') + ".class");
            if (resource == null) {
                throw new ClassNotFoundException(name);
            }
            try {
                var connection = resource.openConnection();
                connection.setUseCaches(false);
                try (InputStream in = connection.getInputStream()) {
                    byte[] bytes = transformer.transform(name, in.readAllBytes());
                    return defineClass(name, bytes, 0, bytes.length);
                }
            } catch (IOException e) {
                throw new ClassNotFoundException(name, e);
            }
        }
    }

    /** A WorldEdit platform of made-up blocks whose game state ids are known. */
    private static final class Fake {

        final Loader loader;
        final List<String> built = new CopyOnWriteArrayList<>();
        final Set<String> unsupported = ConcurrentHashMap.newKeySet();
        final Set<String> noGameId = ConcurrentHashMap.newKeySet();
        private final Map<String, int[]> sizes = new ConcurrentHashMap<>();
        private final Map<String, Integer> bases = new ConcurrentHashMap<>();
        private final Map<String, Set<Object>> tags = new ConcurrentHashMap<>();
        private int nextBase = 1;
        private Object platform;
        private final Path root;

        Fake(Path jar, Path root, PluginClassTransformer transformer) throws IOException {
            this.root = root;
            this.loader = new Loader(jar, transformer);
        }

        Class<?> type(String name) throws ClassNotFoundException {
            return Class.forName("com.sk89q.worldedit." + name, true, loader);
        }

        Object call(Object target, String method) throws Exception {
            return target.getClass().getMethod(method).invoke(target);
        }

        List<?> states(Object block) throws Exception {
            return (List<?>) call(block, "getAllStates");
        }

        int id(Object state) throws Exception {
            return (int)
                    type("internal.block.BlockStateIdAccess")
                            .getMethod("getBlockStateId", type("world.block.BlockState"))
                            .invoke(null, state);
        }

        Object byId(int id) throws Exception {
            return type("internal.block.BlockStateIdAccess")
                    .getMethod("getBlockStateById", int.class)
                    .invoke(null, id);
        }

        /** The id the fake game gives a state: the block's base plus its mixed-radix index. */
        int gameId(Object state) throws Exception {
            String block = (String) call(call(state, "getBlockType"), "id");
            int[] radix = sizes.get(block);
            Map<?, ?> values = (Map<?, ?>) call(state, "getStates");
            Map<String, Integer> byName = new java.util.TreeMap<>();
            for (var entry : values.entrySet()) {
                Object value = entry.getValue();
                byName.put((String) call(entry.getKey(), "getName"), (Integer) value);
            }
            int index = 0;
            for (int i = 0; i < radix.length; i++) {
                index = index * radix[i] + byName.get("p" + i);
            }
            return bases.get(block) + index;
        }

        Object block(String id, int... radix) throws Exception {
            sizes.put(id, radix);
            bases.put(id, nextBase);
            nextBase += IntStream.of(radix).reduce(1, (a, b) -> a * b);
            Class<?> blockType = type("world.block.BlockType");
            Object block = blockType.getConstructor(String.class).newInstance(id);
            Object registry = blockType.getField("REGISTRY").get(null);
            registry.getClass()
                    .getMethod("register", String.class, type("registry.Keyed"))
                    .invoke(registry, id, block);
            return block;
        }

        void tag(String id, List<Object> blocks) throws Exception {
            Class<?> category = type("world.block.BlockCategory");
            Object made = category.getConstructor(String.class).newInstance(id);
            tags.put(id, new LinkedHashSet<>(blocks));
            Object registry = category.getField("REGISTRY").get(null);
            registry.getClass()
                    .getMethod("register", String.class, type("registry.Keyed"))
                    .invoke(registry, id, made);
        }

        Object parsePattern(String input) throws Exception {
            Class<?> worldEdit = type("WorldEdit");
            Object parser =
                    type("extension.factory.parser.pattern.BlockCategoryPatternParser")
                            .getConstructor(worldEdit)
                            .newInstance(worldEdit.getMethod("getInstance").invoke(null));
            Class<?> context = type("extension.input.ParserContext");
            return parser.getClass()
                    .getMethod("parseFromInput", String.class, context)
                    .invoke(parser, input, context.getConstructor().newInstance());
        }

        /** The text of the {@code InputParseException} the pattern parser answers with. */
        String refusal(String input) throws Exception {
            try {
                parsePattern(input);
            } catch (java.lang.reflect.InvocationTargetException e) {
                Throwable thrown = e.getCause();
                assertThat(thrown.getClass().getSimpleName())
                        .as(java.util.Arrays.toString(thrown.getStackTrace()) + thrown)
                        .isEqualTo("InputParseException");
                Object text = call(thrown, "getRichMessage");
                return (String)
                        type("util.formatting.text.TextComponent")
                                .getMethod("content")
                                .invoke(text);
            }
            throw new AssertionError("not refused: " + input);
        }

        private Object manager() throws Exception {
            Class<?> worldEdit = type("WorldEdit");
            Object instance = worldEdit.getMethod("getInstance").invoke(null);
            return call(instance, "getPlatformManager");
        }

        private void post(String event, Class<?>[] types, Object... arguments) throws Exception {
            Class<?> worldEdit = type("WorldEdit");
            Object instance = worldEdit.getMethod("getInstance").invoke(null);
            Object bus = call(instance, "getEventBus");
            bus.getClass()
                    .getMethod("post", Object.class)
                    .invoke(bus, type(event).getConstructor(types).newInstance(arguments));
        }

        void start() throws Exception {
            platform = platform();
            Object manager = manager();
            manager.getClass()
                    .getMethod("register", type("extension.platform.Platform"))
                    .invoke(manager, platform);
            post("event.platform.PlatformsRegisteredEvent", new Class<?>[0]);
            post(
                    "event.platform.PlatformReadyEvent",
                    new Class<?>[] {type("extension.platform.Platform")},
                    platform);
        }

        /** What {@code WorldEditPlugin#onDisable} does. */
        void unload() throws Exception {
            post(
                    "event.platform.PlatformUnreadyEvent",
                    new Class<?>[] {type("extension.platform.Platform")},
                    platform);
            Object manager = manager();
            manager.getClass()
                    .getMethod("unregister", type("extension.platform.Platform"))
                    .invoke(manager, platform);
        }

        private Object platform() throws Exception {
            Object blockRegistry =
                    proxy(
                            "world.registry.BlockRegistry",
                            Map.of(
                                    "getProperties", args -> properties(args[0]),
                                    "getInternalBlockStateId", args -> internalId(args[0])));
            Object categories =
                    proxy(
                            "world.registry.BlockCategoryRegistry",
                            Map.of("getCategorisedByName", args -> tags.get((String) args[0])));
            Object registries =
                    proxy(
                            "world.registry.Registries",
                            Map.of(
                                    "getBlockRegistry", args -> blockRegistry,
                                    "getBlockCategoryRegistry", args -> categories));
            Object resources =
                    proxy(
                            "util.io.ResourceLoader",
                            Map.of(
                                    "getResource",
                                    args -> ((Class<?>) args[0]).getResource((String) args[1]),
                                    "getLocalResource",
                                    args -> root.resolve("no-such-resource")));
            // InputParseException renders its message through the platform's translations.
            Path unpacked = Files.createTempDirectory(root, "lang");
            Object unpacker =
                    type("util.io.file.ArchiveUnpacker")
                            .getConstructor(Path.class)
                            .newInstance(unpacked);
            Object translations =
                    type("util.translation.TranslationManager")
                            .getConstructor(
                                    type("util.io.file.ArchiveUnpacker"),
                                    type("util.io.ResourceLoader"))
                            .newInstance(unpacker, resources);
            Class<?> capability = type("extension.platform.Capability");
            Class<?> preference = type("extension.platform.Preference");
            Map<Object, Object> capabilities = new LinkedHashMap<>();
            for (String name : List.of("WORLD_EDITING", "GAME_HOOKS", "CONFIGURATION")) {
                capabilities.put(
                        capability.getField(name).get(null),
                        preference.getField("PREFERRED").get(null));
            }
            Object configuration =
                    type("util.YAMLConfiguration")
                            .getConstructor(
                                    Class.forName(
                                            "com.sk89q.util.yaml.YAMLProcessor", true, loader),
                                    org.apache.logging.log4j.Logger.class)
                            .newInstance(null, null);
            return proxy(
                    "extension.platform.Platform",
                    Map.of(
                            "getRegistries", args -> registries,
                            "getCapabilities", args -> capabilities,
                            "getResourceLoader", args -> resources,
                            "getConfiguration", args -> configuration,
                            "getVersion", args -> "test",
                            "getTranslationManager", args -> translations,
                            "getPlatformName", args -> "test",
                            "getWatchdog", args -> null,
                            "getDataFixer", args -> null));
        }

        private Object properties(Object block) throws Exception {
            String id = (String) call(block, "id");
            if (unsupported.contains(id)) {
                throw new IllegalArgumentException("unsupported property");
            }
            int[] radix = sizes.get(id);
            Map<String, Object> properties = new java.util.TreeMap<>();
            for (int i = 0; i < radix.length; i++) {
                properties.put(
                        "p" + i,
                        type("registry.state.IntegerProperty")
                                .getConstructor(String.class, List.class)
                                .newInstance(
                                        "p" + i, IntStream.range(0, radix[i]).boxed().toList()));
            }
            return properties;
        }

        private OptionalInt internalId(Object state) throws Exception {
            String block = (String) call(call(state, "getBlockType"), "id");
            built.add(block + call(state, "getStates"));
            return noGameId.contains(block) ? OptionalInt.empty() : OptionalInt.of(gameId(state));
        }

        private interface Answer {
            Object to(Object[] arguments) throws Exception;
        }

        private Object proxy(String name, Map<String, Answer> answers) throws Exception {
            Class<?> face = type(name);
            InvocationHandler handler =
                    (self, method, arguments) -> {
                        if (method.getDeclaringClass() == Object.class) {
                            return switch (method.getName()) {
                                case "equals" -> self == arguments[0];
                                case "hashCode" -> System.identityHashCode(self);
                                default -> name;
                            };
                        }
                        Answer answer = answers.get(method.getName());
                        if (answer != null) {
                            return answer.to(arguments);
                        }
                        if (method.getReturnType() == void.class) {
                            return null;
                        }
                        if (method.isDefault()) {
                            return InvocationHandler.invokeDefault(self, method, arguments);
                        }
                        throw new UnsupportedOperationException(method.toString());
                    };
            return Proxy.newProxyInstance(loader, new Class<?>[] {face}, handler);
        }
    }
}

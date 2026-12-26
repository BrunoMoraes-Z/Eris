// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.PermissionDefault;
import dev.brms.eris.bridge.PermissionNodeSpec;
import dev.brms.eris.bridge.PermissionProvider;
import dev.brms.eris.bridge.ProviderKind;
import dev.brms.eris.bridge.Tri;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permissible;
import org.bukkit.permissions.PermissibleBase;
import org.bukkit.permissions.Permission;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.SimplePluginManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;

/** ADR-014 Amendment D: the live registry, the expanded defaults and a replaced permissible. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@SuppressWarnings({"deprecation", "removal"})
class PermissionRegistryTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private Plugin hello;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        bridge.tick(1);
        hello = Bukkit.getPluginManager().getPlugin("Hello");
    }

    @AfterAll
    void stop() {
        if (binding != null) {
            binding.close();
        }
    }

    @AfterEach
    void forgetModAnswers() {
        bridge.permissions.mod.clear();
    }

    /**
     * EssentialsX registers one permission per material, one by one, and then their parent. None of
     * them is a default, so the expanded defaults, which take a while to build, stay as they are.
     */
    @Test
    @Order(Integer.MAX_VALUE)
    void registeringAPermissionPerMaterialDoesNotRebuildTheDefaults() {
        var permissions = ((ErisServer) Bukkit.getServer()).permissions();
        long before = permissions.defaultsVersion();
        Map<String, Boolean> all = new java.util.LinkedHashMap<>();
        org.junit.jupiter.api.Assertions.assertTimeout(
                java.time.Duration.ofSeconds(30),
                () -> {
                    for (int i = 0; i < 40_000; i++) {
                        String name = "essentials.hat.prevent-type.mod_thing_" + i;
                        declare(name, org.bukkit.permissions.PermissionDefault.FALSE);
                        all.put(name, true);
                    }
                    declare(
                            "essentials.hat.prevent-type.*",
                            org.bukkit.permissions.PermissionDefault.FALSE,
                            all);
                });

        assertThat(permissions.defaultsVersion()).isEqualTo(before);
        assertThat(nodeDefault("essentials.hat.prevent-type.mod_thing_39999"))
                .isEqualTo(PermissionDefault.FALSE);
        assertThat(nodeDefault("essentials.hat.prevent-type.*")).isEqualTo(PermissionDefault.FALSE);
    }

    @Test
    void aPermissionThatCanChangeTheDefaultsRebuildsThem() {
        var permissions = ((ErisServer) Bukkit.getServer()).permissions();
        ErisPlayer player = connect("Rebuild");
        declare(
                "rebuild.root",
                org.bukkit.permissions.PermissionDefault.TRUE,
                Map.of("rebuild.middle", true));
        long version = permissions.defaultsVersion();

        // Not a default itself, but a default reaches it: its children now count.
        declare(
                "rebuild.middle",
                org.bukkit.permissions.PermissionDefault.FALSE,
                Map.of("rebuild.leaf", true));

        assertThat(permissions.defaultsVersion()).isGreaterThan(version);
        assertThat(player.hasPermission("rebuild.leaf")).isTrue();
        assertThat(nodeDefault("rebuild.leaf")).isEqualTo(PermissionDefault.TRUE);

        // A parent that no default reaches gives nothing and rebuilds nothing.
        version = permissions.defaultsVersion();
        declare(
                "rebuild.apart",
                org.bukkit.permissions.PermissionDefault.FALSE,
                Map.of("rebuild.other", true));
        assertThat(permissions.defaultsVersion()).isEqualTo(version);
        assertThat(player.hasPermission("rebuild.other")).isFalse();

        declare("rebuild.default", org.bukkit.permissions.PermissionDefault.TRUE);
        assertThat(permissions.defaultsVersion()).isGreaterThan(version);
        assertThat(player.hasPermission("rebuild.default")).isTrue();
    }

    // --- Helpers --------------------------------------------------------------------------

    private static SimplePluginManager manager() {
        return (SimplePluginManager) Bukkit.getPluginManager();
    }

    private static Permission declare(String name, org.bukkit.permissions.PermissionDefault value) {
        return declare(name, value, Map.of());
    }

    private static Permission declare(
            String name,
            org.bukkit.permissions.PermissionDefault value,
            Map<String, Boolean> children) {
        Permission permission =
                new Permission(name, "", value, new java.util.LinkedHashMap<>(children));
        manager().addPermission(permission);
        return permission;
    }

    private ErisPlayer connect(String name) {
        bridge.connect(name);
        return (ErisPlayer) Bukkit.getPlayer(name);
    }

    private PermissionDefault nodeDefault(String node) {
        return bridge.permissions.node(node).orElseThrow().defaultValue();
    }

    /** A replacement whose class a plugin's class loader (a child of it) defines. */
    private PermissibleBase replacement(
            Player player, Map<String, Boolean> set, List<String> calls) {
        String name = ReplacedPermissible.class.getName();
        ClassLoader loader =
                new ClassLoader(hello.getClass().getClassLoader()) {
                    @Override
                    protected Class<?> loadClass(String wanted, boolean resolve)
                            throws ClassNotFoundException {
                        if (!wanted.equals(name)) {
                            return super.loadClass(wanted, resolve);
                        }
                        String resource = wanted.replace('.', '/') + ".class";
                        try (InputStream in =
                                PermissionRegistryTest.class
                                        .getClassLoader()
                                        .getResourceAsStream(resource)) {
                            byte[] bytes = in.readAllBytes();
                            return defineClass(wanted, bytes, 0, bytes.length);
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    }
                };
        try {
            return (PermissibleBase)
                    loader.loadClass(name)
                            .getConstructor(
                                    org.bukkit.permissions.ServerOperator.class,
                                    Map.class,
                                    List.class)
                            .newInstance(player, set, calls);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void setField(String name, Object value) {
        try {
            Field field = SimplePluginManager.class.getField(name);
            field.setAccessible(true);
            field.set(manager(), value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    // --- The live registry ----------------------------------------------------------------

    /**
     * A map that records its calls, refuses every call shape LuckPerms' replacements refuse, and
     * fails when it is called under its own monitor.
     */
    private static final class Strict<K, V> extends HashMap<K, V> {
        private static final long serialVersionUID = 1L;
        private final transient Set<String> allowed;
        final transient List<String> calls = new CopyOnWriteArrayList<>();

        /** The content, read without going through the recorded calls. */
        Map<K, V> entryCopy() {
            Map<K, V> copy = new HashMap<>();
            for (Map.Entry<K, V> entry : super.entrySet()) {
                copy.put(entry.getKey(), entry.getValue());
            }
            return copy;
        }

        Strict(Map<K, V> content, String... allowed) {
            super(content);
            this.allowed = Set.of(allowed);
        }

        private void call(String shape) {
            assertThat(Thread.holdsLock(this)).as("no Eris lock around " + shape).isFalse();
            if (!allowed.contains(shape)) {
                throw new UnsupportedOperationException(shape);
            }
            calls.add(shape);
        }

        @Override
        public V get(Object key) {
            call("get");
            return super.get(key);
        }

        @Override
        public boolean containsKey(Object key) {
            call("containsKey");
            return super.containsKey(key);
        }

        @Override
        public V put(K key, V value) {
            call("put");
            return super.put(key, value);
        }

        @Override
        public V putIfAbsent(K key, V value) {
            call("putIfAbsent");
            return super.putIfAbsent(key, value);
        }

        @Override
        public V remove(Object key) {
            call("remove");
            return super.remove(key);
        }

        @Override
        public boolean remove(Object key, Object value) {
            call("remove2");
            return super.remove(key, value);
        }

        /** Replaces what a caller's mapping would create, as LuckPerms' maps do. */
        transient java.util.function.Supplier<V> inner;

        @Override
        public V computeIfAbsent(K key, Function<? super K, ? extends V> mapping) {
            call("computeIfAbsent");
            return super.computeIfAbsent(key, inner == null ? mapping : k -> inner.get());
        }

        @Override
        public V compute(K key, BiFunction<? super K, ? super V, ? extends V> mapping) {
            call("compute");
            return super.compute(key, mapping);
        }

        @Override
        public void clear() {
            call("clear");
            super.clear();
        }

        @Override
        public boolean isEmpty() {
            call("isEmpty");
            return super.isEmpty();
        }

        @Override
        public java.util.Collection<V> values() {
            call("values");
            return super.values();
        }

        @Override
        public Set<K> keySet() {
            call("keySet");
            return super.keySet();
        }

        @Override
        public Set<Map.Entry<K, V>> entrySet() {
            call("entrySet");
            return super.entrySet();
        }
    }

    /** An inner subscriber map that, like LuckPerms', never reports itself empty. */
    private static final class NeverEmpty extends WeakHashMap<Permissible, Boolean> {
        @Override
        public boolean isEmpty() {
            return false;
        }
    }

    @Test
    @Order(1)
    void everyOperationGoesThroughReplacedFieldsWithOnlyPapersCallShapes() {
        var simple = manager();
        Strict<String, Permission> permissions =
                new Strict<>(
                        simple.permissions,
                        "get",
                        "containsKey",
                        "put",
                        "remove",
                        "clear",
                        "values");
        Strict<Boolean, Set<Permission>> defaults = new Strict<>(simple.defaultPerms, "get");
        Map<String, Map<Permissible, Boolean>> subscriptions = new HashMap<>();
        simple.permSubs.forEach((k, v) -> subscriptions.put(k, new NeverEmpty()));
        Strict<String, Map<Permissible, Boolean>> permSubs =
                new Strict<>(subscriptions, "get", "computeIfAbsent");
        permSubs.inner = () -> new NeverEmpty(); // as LuckPerms, whatever Eris offers to create
        Strict<Boolean, Map<Permissible, Boolean>> defSubs =
                new Strict<>(simple.defSubs, "get", "computeIfAbsent", "remove");
        setField("permissions", permissions);
        setField("defaultPerms", defaults);
        setField("permSubs", permSubs);
        setField("defSubs", defSubs);
        try {
            Player player = connect("Strict");
            Permission added =
                    declare("strict.node", org.bukkit.permissions.PermissionDefault.TRUE);
            assertThat(manager().getPermission("strict.node")).isSameAs(added);
            assertThat(manager().getDefaultPermissions(false)).contains(added);
            assertThat(manager().getPermissions()).contains(added);
            assertThat(player.hasPermission("strict.node")).isTrue();
            added.setDefault(org.bukkit.permissions.PermissionDefault.FALSE);
            assertThat(manager().getDefaultPermissions(false)).doesNotContain(added);
            manager().subscribeToPermission("strict.sub", player);
            assertThat(manager().getPermissionSubscriptions("strict.sub")).isNotNull();
            manager().unsubscribeFromPermission("strict.nobody", player);
            manager().subscribeToDefaultPerms(true, player);
            assertThat(manager().getDefaultPermSubscriptions(true)).isNotEmpty();
            manager().unsubscribeFromDefaultPerms(true, player);
            manager().removePermission("strict.node");
            assertThat(manager().getPermission("strict.node")).isNull();
            assertThat(permissions.calls).contains("put", "get", "remove", "containsKey", "values");
            assertThat(permSubs.calls).contains("get", "computeIfAbsent");
            assertThat(defaults.calls).contains("get");
            assertThat(defSubs.calls).contains("get", "computeIfAbsent");
        } finally {
            // LuckPerms writes plain HashMaps back when it is disabled.
            setField("permissions", new HashMap<>(permissions.entryCopy()));
            setField("defaultPerms", new HashMap<>(defaults.entryCopy()));
            setField("permSubs", new HashMap<String, Map<Permissible, Boolean>>());
            setField("defSubs", new HashMap<Boolean, Map<Permissible, Boolean>>());
        }
    }

    @Test
    @Order(2)
    void plainMapsWrittenBackKeepWorking() {
        Player player = connect("Plain");
        declare("plain.node", org.bukkit.permissions.PermissionDefault.TRUE);
        assertThat(player.hasPermission("plain.node")).isTrue();
        assertThat(nodeDefault("plain.node")).isEqualTo(PermissionDefault.TRUE);
        assertThat(manager().getPermissionSubscriptions("plain.node")).isNotEmpty();
    }

    @Test
    @Order(3)
    void registrationAttachmentsAndChecksRunConcurrently() throws Exception {
        Player player = connect("Busy");
        List<Throwable> failures = new CopyOnWriteArrayList<>();
        List<Thread> threads = new ArrayList<>();
        for (int t = 0; t < 4; t++) {
            int id = t;
            threads.add(
                    new Thread(() -> {
                        try {
                            for (int i = 0; i < 100; i++) {
                                String node = "busy." + id + "." + i;
                                declare(node, org.bukkit.permissions.PermissionDefault.TRUE);
                                player.hasPermission(node);
                                manager().getDefaultPermissions(false);
                                manager().getPermissionSubscriptions(node);
                            }
                        } catch (Throwable failure) {
                            failures.add(failure);
                        }
                    }));
        }
        threads.forEach(Thread::start);
        for (Thread thread : threads) {
            thread.join();
        }
        bridge.tick(1);

        assertThat(failures).isEmpty();
        for (int t = 0; t < 4; t++) {
            assertThat(player.hasPermission("busy." + t + ".99")).isTrue();
            assertThat(nodeDefault("busy." + t + ".99")).isEqualTo(PermissionDefault.TRUE);
        }
    }

    // --- Expanded defaults ----------------------------------------------------------------

    @Test
    @Order(10)
    void defaultChildrenAreExpandedAsBukkitDoesIt() {
        declare("kid.no", org.bukkit.permissions.PermissionDefault.TRUE);
        declare("kid.yes", org.bukkit.permissions.PermissionDefault.FALSE);
        declare(
                "kid.mid",
                org.bukkit.permissions.PermissionDefault.FALSE,
                Map.of("kid.deep", true));
        var children = new java.util.LinkedHashMap<String, Boolean>();
        children.put("kid.yes", true);
        children.put("kid.no", false);
        children.put("Kid.Undeclared", true);
        children.put("kid.undeclaredno", false);
        children.put("kid.mid", false);
        Permission root =
                declare("kid.root", org.bukkit.permissions.PermissionDefault.TRUE, children);

        Player player = connect("Kid");
        PermissibleBase bukkit = new PermissibleBase(player);
        for (String node :
                List.of(
                        "kid.root",
                        "kid.yes",
                        "kid.no",
                        "kid.undeclared",
                        "kid.undeclaredno",
                        "kid.mid",
                        "kid.deep")) {
            assertThat(player.hasPermission(node)).as(node).isEqualTo(bukkit.hasPermission(node));
            assertThat(player.hasPermission(new Permission(node)))
                    .as(node + " as an object")
                    .isEqualTo(bukkit.hasPermission(node));
        }
        // kid.mid is false here, so its child is inverted.
        assertThat(player.hasPermission("kid.deep")).isFalse();
        assertThat(nodeDefault("kid.no")).isEqualTo(PermissionDefault.FALSE);
        assertThat(nodeDefault("kid.yes")).isEqualTo(PermissionDefault.TRUE);
        assertThat(nodeDefault("kid.undeclared")).isEqualTo(PermissionDefault.TRUE);
        assertThat(nodeDefault("kid.undeclaredno")).isEqualTo(PermissionDefault.FALSE);

        // Two default parents that disagree: both values are reachable.
        declare(
                "kid.other",
                org.bukkit.permissions.PermissionDefault.TRUE,
                Map.of("kid.undeclared", false));
        ExpandedDefaults expanded = ExpandedDefaults.of(1, manager());
        assertThat(expanded.canGive(false, "kid.undeclared", true)).isTrue();
        assertThat(expanded.canGive(false, "kid.undeclared", false)).isTrue();

        // A cycle ends the walk (Bukkit itself recurses without end, so no player sees it).
        root.getChildren().put("kid.root", true);
        assertThat(ExpandedDefaults.of(2, manager()).canGive(false, "kid.root", true)).isTrue();
        root.getChildren().remove("kid.root");

        // Removal of the parents' registry entries leaves them defaults, as on Paper.
        manager().removePermission("kid.root");
        manager().removePermission("kid.other");
        assertThat(nodeDefault("kid.undeclaredno")).isEqualTo(PermissionDefault.FALSE);
        assertThat(nodeDefault("kid.root")).isEqualTo(PermissionDefault.TRUE);
        // An implied node goes when nothing reaches it any more.
        manager().clearPermissions();
        assertThat(bridge.permissions.node("kid.undeclared")).isEmpty();
        assertThat(bridge.permissions.node("kid.root")).isEmpty();
    }

    @Test
    @Order(11)
    void noImpliedSpecIsMadeUnderTheCommandPrefixes() {
        declare(
                "cmd.parent",
                org.bukkit.permissions.PermissionDefault.TRUE,
                Map.of("command.gamemode", true, "minecraft.command.tp", true, "cmd.child", true));

        assertThat(bridge.permissions.node("cmd.child")).isPresent();
        assertThat(bridge.permissions.node("command.gamemode")).isEmpty();
        assertThat(bridge.permissions.node("minecraft.command.tp")).isEmpty();
    }

    // --- A replaced permissible -----------------------------------------------------------

    /** The player's permissible swapped for a scripted one, as LuckPerms swaps its own. */
    private final class Swapped {
        final ErisPlayer player;
        final Map<String, Boolean> set = new ConcurrentHashMap<>();
        final List<String> calls = new CopyOnWriteArrayList<>();
        final PermissibleBase permissible;

        Swapped(String name) {
            player = connect(name);
            permissible = replacement(player, set, calls);
            player.permissibleSource(() -> permissible);
            calls.clear();
        }

        boolean has(String node) {
            return player.replacedHasPermission(permissible, node);
        }

        /** What a mod asking the bridge is told. */
        Tri bridged(String node) {
            return bridge.permissions.check(player.getUniqueId(), node);
        }
    }

    @Test
    @Order(20)
    void aDefaultOfTheReplacementIsNotAnExplicitAnswer() {
        declare("rep.true", org.bukkit.permissions.PermissionDefault.TRUE);
        declare("rep.false", org.bukkit.permissions.PermissionDefault.FALSE);
        declare("rep.op", org.bukkit.permissions.PermissionDefault.OP);
        Swapped swapped = new Swapped("Rex");

        // Non-operator: the replacement reports the default permission as set.
        swapped.set.put("rep.true", true);
        bridge.permissions.mod.put("rep.true", Tri.FALSE);
        assertThat(swapped.has("rep.true")).as("default, so the mod wins").isFalse();
        assertThat(swapped.bridged("rep.true")).isEqualTo(Tri.FALSE);
        // An explicit deny of a default-false node survives a mod grant.
        swapped.set.put("rep.false", false);
        bridge.permissions.mod.put("rep.false", Tri.TRUE);
        assertThat(swapped.has("rep.false")).isFalse();
        assertThat(swapped.bridged("rep.false")).isEqualTo(Tri.FALSE);
        // The documented limit: an explicit answer equal to the default is taken for the default.
        swapped.set.put("rep.true", true);
        assertThat(swapped.has("rep.true")).isFalse();

        // Operator: rep.op is a default now, rep.false still is not.
        swapped.player.setOp(true);
        swapped.set.put("rep.op", true);
        bridge.permissions.mod.put("rep.op", Tri.FALSE);
        assertThat(swapped.has("rep.op")).isFalse();
        swapped.set.put("rep.op", false);
        assertThat(swapped.has("rep.op")).as("an explicit deny of an op default").isFalse();
        bridge.permissions.mod.put("rep.op", Tri.TRUE);
        assertThat(swapped.has("rep.op")).isFalse();
        swapped.player.setOp(false);
    }

    @Test
    @Order(21)
    void thePluginGovernsThenTheModThenTheDefaultThenOp() {
        declare("row.plugin", org.bukkit.permissions.PermissionDefault.FALSE);
        bridge.permissions.registerNode(
                new PermissionNodeSpec("row.mod", "", PermissionDefault.FALSE, ProviderKind.MOD));
        bridge.permissions.registerNode(
                new PermissionNodeSpec("command.row", "", PermissionDefault.OP, ProviderKind.MOD));
        Swapped swapped = new Swapped("Rowan");

        for (String node : List.of("row.plugin", "row.mod", "command.row")) {
            // 1: an explicit plugin answer beats a mod that says the opposite.
            boolean explicit = true;
            swapped.set.put(node, explicit);
            bridge.permissions.mod.put(node, Tri.FALSE);
            assertThat(swapped.has(node)).as(node + " plugin over mod").isTrue();
            assertThat(swapped.bridged(node)).isEqualTo(Tri.TRUE);
            // 2: the mod, when the plugin says nothing.
            swapped.set.remove(node);
            bridge.permissions.mod.put(node, Tri.TRUE);
            assertThat(swapped.has(node)).as(node + " mod").isTrue();
            assertThat(swapped.bridged(node)).isEqualTo(Tri.TRUE);
            // 3: the default, when nobody says anything.
            bridge.permissions.mod.remove(node);
            assertThat(swapped.bridged(node)).as(node + " default").isEqualTo(Tri.FALSE);
        }
        // 4: an unregistered node follows operator status, and an explicit FALSE beats it.
        swapped.player.setOp(true);
        assertThat(swapped.bridged("row.unknown")).isEqualTo(Tri.TRUE);
        swapped.set.put("row.unknown", false);
        assertThat(swapped.bridged("row.unknown")).isEqualTo(Tri.FALSE);
        swapped.player.setOp(false);
    }

    @Test
    @Order(22)
    void aPluginWithNoOpinionNeverDecidesAModNode() {
        bridge.permissions.registerNode(
                new PermissionNodeSpec("quiet.mod", "", PermissionDefault.FALSE, ProviderKind.MOD));
        Swapped swapped = new Swapped("Quinn");

        for (boolean op : new boolean[] {false, true}) {
            swapped.player.setOp(op);
            // The replacement answers its operator shortcut for a node it says is not set.
            assertThat(swapped.permissible.hasPermission("quiet.mod")).isEqualTo(op);
            assertThat(
                            bridge.permissions.checkKind(
                                    ProviderKind.PLUGIN, swapped.player.getUniqueId(), "quiet.mod"))
                    .as("op " + op)
                    .isEqualTo(Tri.UNDEFINED);
            bridge.permissions.mod.put("quiet.mod", Tri.of(!op));
            assertThat(swapped.has("quiet.mod")).as("the mod decides, op " + op).isEqualTo(!op);
            assertThat(swapped.bridged("quiet.mod")).isEqualTo(Tri.of(!op));
            bridge.permissions.mod.clear();
            assertThat(swapped.bridged("quiet.mod")).as("the node default").isEqualTo(Tri.FALSE);
            // The same through the player's own check: the node default, not the replacement's
            // operator shortcut.
            assertThat(swapped.has("quiet.mod")).as("silent mod, op " + op).isFalse();
        }
        swapped.player.setOp(false);
    }

    @Test
    @Order(23)
    void aPermissionServiceOfAPluginIsAnExplicitPluginAnswer() {
        bridge.permissions.registerNode(
                new PermissionNodeSpec("svc.mod", "", PermissionDefault.FALSE, ProviderKind.MOD));
        Swapped swapped = new Swapped("Sven");
        PermissionProvider service =
                (subject, node) -> node.equals("svc.mod") ? Tri.TRUE : Tri.UNDEFINED;
        Bukkit.getServicesManager()
                .register(PermissionProvider.class, service, hello, ServicePriority.Normal);
        try {
            bridge.permissions.mod.put("svc.mod", Tri.FALSE);
            assertThat(swapped.has("svc.mod")).isTrue();
            assertThat(swapped.player.replacedIsPermissionSet(swapped.permissible, "svc.mod"))
                    .isTrue();
        } finally {
            Bukkit.getServicesManager().unregister(PermissionProvider.class, service);
        }
    }

    @Test
    @Order(24)
    void withASilentModTheReplacementIsAskedOnceThroughTheCallersOverload() {
        Swapped swapped = new Swapped("Once");
        swapped.set.put("once.node", true);
        Permission object = new Permission("Once.Node");

        assertThat(swapped.player.replacedHasPermission(swapped.permissible, "Once.Node")).isTrue();
        assertThat(swapped.calls).containsExactly("string Once.Node");
        swapped.calls.clear();
        assertThat(swapped.player.replacedHasPermission(swapped.permissible, object)).isTrue();
        assertThat(swapped.calls).containsExactly("object Once.Node");

        assertThat(swapped.player.replacedIsPermissionSet(swapped.permissible, "once.node"))
                .isTrue();
        assertThat(swapped.player.replacedIsPermissionSet(swapped.permissible, "once.other"))
                .isFalse();
        bridge.permissions.mod.put("once.other", Tri.FALSE);
        assertThat(swapped.player.replacedIsPermissionSet(swapped.permissible, "once.other"))
                .isTrue();
    }

    @Test
    @Order(25)
    void operatorChangesRecalculateTheReplacement() {
        declare("opc.op", org.bukkit.permissions.PermissionDefault.OP);
        Swapped swapped = new Swapped("Olga");
        UUID uuid = swapped.player.getUniqueId();

        swapped.player.setOp(true);
        assertThat(swapped.calls).containsExactly("recalculate");
        bridge.tick(1);
        assertThat(swapped.calls).as("not recalculated twice").containsExactly("recalculate");
        // The operator default it now reports is not a grant.
        swapped.set.put("opc.op", true);
        bridge.permissions.mod.put("opc.op", Tri.FALSE);
        assertThat(swapped.has("opc.op")).isFalse();

        // /deop and /op do not come through the plugin API: the next tick notices.
        swapped.calls.clear();
        bridge.permissions.setOp(uuid, false);
        bridge.tick(1);
        assertThat(swapped.calls).containsExactly("recalculate");
        bridge.permissions.setOp(uuid, true);
        bridge.tick(1);
        assertThat(swapped.calls).containsExactly("recalculate", "recalculate");

        bridge.quit.fire(new dev.brms.eris.bridge.PlayerQuit(bridge.player(uuid).orElseThrow()));
        swapped.calls.clear();
        bridge.permissions.setOp(uuid, false);
        bridge.tick(1);
        assertThat(swapped.calls).as("a player who left").isEmpty();
    }

    @Test
    @Order(90)
    void aDisabledPluginsPermissibleIsNotCalledByTheBridge() {
        Swapped swapped = new Swapped("Dana");
        swapped.set.put("gone.node", true);
        assertThat(swapped.bridged("gone.node")).isEqualTo(Tri.TRUE);

        manager().disablePlugin(hello);
        swapped.calls.clear();

        assertThat(swapped.bridged("gone.node")).isEqualTo(Tri.FALSE);
        bridge.permissions.setOp(swapped.player.getUniqueId(), true);
        bridge.tick(1);
        assertThat(swapped.calls).isEmpty();
        // Player#hasPermission still calls what is installed, as CraftBukkit does.
        assertThat(swapped.has("gone.node")).isTrue();
        assertThat(swapped.calls).containsExactly("string gone.node");
    }
}

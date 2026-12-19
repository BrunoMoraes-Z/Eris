// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.boot;

import java.lang.instrument.Instrumentation;
import java.lang.module.Configuration;
import java.lang.module.ModuleFinder;
import java.lang.module.ModuleReference;
import java.lang.module.ResolvedModule;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Adds the NeoForge bootstrap modules (BootstrapLauncher, securejarhandler, ASM, JarJarFileSystems)
 * to {@link ModuleLayer#boot()} of the running JVM.
 *
 * <p><strong>This is the only class in Eris allowed to touch JDK internals</strong> (ADR-002). It
 * is needed because {@code BootstrapLauncher} resolves the game layer against {@code
 * ModuleLayer.boot()} and expects its own dependencies to be modules of that layer, which the JVM
 * only provides when they are on the command-line module path. A {@code java -jar} start cannot
 * have one, and no public API changes the boot layer (see ADR-002, "F1 spike findings").
 *
 * <p>JDK internals touched, all behind {@link Instrumentation#redefineModule} opens of {@code
 * java.base} to this class's module:
 *
 * <ul>
 *   <li>{@code jdk.internal.loader.BuiltinClassLoader#loadModule(ModuleReference)}, invoked on the
 *       application class loader so it serves the classes of the grafted modules (the JVM does the
 *       same for command-line module-path modules);
 *   <li>the final fields {@code cf} and {@code nameToModule} of the boot {@link ModuleLayer}, and
 *       its lazily filled caches {@code allLayers}, {@code modules} and {@code servicesCatalog}.
 * </ul>
 *
 * <p>Nothing else is reflected on. {@code Module} objects, readability and service registration
 * come from the public {@link ModuleLayer#defineModules} on an auxiliary layer. A canary test per
 * JDK must run {@link #graft} on every supported JDK; the field names are those of JDK 21.
 */
final class BootLayerGraft {

    private BootLayerGraft() {}

    /**
     * Grafts the modules found in {@code jars} into the boot layer.
     *
     * @return the grafted modules
     * @throws IllegalStateException if the JDK does not look like the supported ones
     */
    static Set<Module> graft(Instrumentation inst, List<Path> jars) {
        openJdkInternals(inst);
        ModuleLayer boot = ModuleLayer.boot();
        ClassLoader appLoader = ClassLoader.getSystemClassLoader();

        ModuleFinder grafted = ModuleFinder.of(jars.toArray(Path[]::new));
        Set<String> graftedNames = new HashSet<>();
        grafted.findAll().forEach(ref -> graftedNames.add(ref.descriptor().name()));
        for (String name : graftedNames) {
            if (boot.findModule(name).isPresent()) {
                throw new IllegalStateException("Module already in the boot layer: " + name);
            }
        }

        // 1. Public API: resolve against the boot configuration and define the Module objects in
        // an auxiliary layer whose modules belong to the application class loader.
        Configuration childConfiguration =
                boot.configuration().resolve(grafted, ModuleFinder.of(), graftedNames);
        registerWithAppLoader(appLoader, childConfiguration);
        ModuleLayer auxiliary =
                ModuleLayer.defineModules(childConfiguration, List.of(boot), name -> appLoader)
                        .layer();

        // 2. Make the boot layer itself contain them: one flat configuration with every boot module
        // plus the grafted ones, and a name-to-module map extended with the new Module objects.
        Configuration merged = mergedConfiguration(boot.configuration(), grafted, graftedNames);
        Map<String, Module> nameToModule = new HashMap<>();
        boot.modules().forEach(m -> nameToModule.put(m.getName(), m));
        Set<Module> result = new HashSet<>();
        for (String name : graftedNames) {
            Module module = auxiliary.findModule(name).orElseThrow();
            nameToModule.put(name, module);
            result.add(module);
        }
        replaceBootLayerState(boot, merged, Map.copyOf(nameToModule));
        return Set.copyOf(result);
    }

    private static void openJdkInternals(Instrumentation inst) {
        Module self = BootLayerGraft.class.getModule();
        Module javaBase = Object.class.getModule();
        inst.redefineModule(
                javaBase,
                Set.of(),
                Map.of(),
                Map.of("java.lang", Set.of(self), "jdk.internal.loader", Set.of(self)),
                Set.of(),
                Map.of());
    }

    private static void registerWithAppLoader(ClassLoader appLoader, Configuration configuration) {
        try {
            Class<?> builtin = Class.forName("jdk.internal.loader.BuiltinClassLoader");
            Method loadModule = builtin.getMethod("loadModule", ModuleReference.class);
            for (ResolvedModule module : configuration.modules()) {
                loadModule.invoke(appLoader, module.reference());
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException(
                    "Cannot register grafted modules with the application class loader; "
                            + "unsupported JDK "
                            + Runtime.version(),
                    e);
        }
    }

    /** One configuration, no parents, holding the existing boot modules and the grafted ones. */
    private static Configuration mergedConfiguration(
            Configuration bootConfiguration, ModuleFinder grafted, Set<String> graftedNames) {
        ModuleFinder bootModules =
                new ModuleFinder() {
                    @Override
                    public Optional<ModuleReference> find(String name) {
                        return bootConfiguration.findModule(name).map(ResolvedModule::reference);
                    }

                    @Override
                    public Set<ModuleReference> findAll() {
                        Set<ModuleReference> all = new HashSet<>();
                        bootConfiguration.modules().forEach(m -> all.add(m.reference()));
                        return all;
                    }
                };
        Set<String> roots = new HashSet<>(graftedNames);
        bootConfiguration.modules().forEach(m -> roots.add(m.name()));
        return Configuration.empty()
                .resolve(ModuleFinder.compose(bootModules, grafted), ModuleFinder.of(), roots);
    }

    private static void replaceBootLayerState(
            ModuleLayer boot, Configuration configuration, Map<String, Module> nameToModule) {
        try {
            set(boot, "cf", configuration);
            set(boot, "nameToModule", nameToModule);
            // Caches filled lazily from the two fields above; drop them so they are rebuilt.
            set(boot, "allLayers", null);
            set(boot, "modules", null);
            set(boot, "servicesCatalog", null);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException(
                    "Cannot update the boot layer; unsupported JDK " + Runtime.version(), e);
        }
    }

    private static void set(ModuleLayer layer, String field, Object value)
            throws ReflectiveOperationException {
        Field f = ModuleLayer.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(layer, value);
    }
}

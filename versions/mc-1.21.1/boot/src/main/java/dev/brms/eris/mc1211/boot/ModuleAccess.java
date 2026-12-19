// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.boot;

import dev.brms.eris.mc1211.boot.ArgsFile.ModuleDirective;
import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Applies {@code --add-opens} and {@code --add-exports} with {@code redefineModule}. */
final class ModuleAccess {

    private ModuleAccess() {}

    /**
     * Applies the directives to the modules of {@code layer}. Unknown source or target modules are
     * skipped, as the JVM does (it only warns).
     *
     * @return notes about skipped directives, empty when everything applied
     */
    static List<String> apply(
            Instrumentation inst,
            ModuleLayer layer,
            List<ModuleDirective> opens,
            List<ModuleDirective> exports) {
        List<String> notes = new ArrayList<>();
        Map<Module, Map<String, Set<Module>>> openMap = group(layer, opens, notes);
        Map<Module, Map<String, Set<Module>>> exportMap = group(layer, exports, notes);
        Set<Module> sources = new HashSet<>(openMap.keySet());
        sources.addAll(exportMap.keySet());
        for (Module source : sources) {
            inst.redefineModule(
                    source,
                    Set.of(),
                    exportMap.getOrDefault(source, Map.of()),
                    openMap.getOrDefault(source, Map.of()),
                    Set.of(),
                    Map.of());
        }
        return notes;
    }

    private static Map<Module, Map<String, Set<Module>>> group(
            ModuleLayer layer, List<ModuleDirective> directives, List<String> notes) {
        Map<Module, Map<String, Set<Module>>> result = new HashMap<>();
        for (ModuleDirective directive : directives) {
            Optional<Module> source = layer.findModule(directive.sourceModule());
            if (source.isEmpty()) {
                notes.add("source module not present: " + directive.sourceModule());
                continue;
            }
            Set<Module> targets = new HashSet<>();
            for (String target : directive.targets()) {
                if (target.equals("ALL-UNNAMED")) {
                    targets.add(ClassLoader.getSystemClassLoader().getUnnamedModule());
                    continue;
                }
                layer.findModule(target)
                        .ifPresentOrElse(
                                targets::add,
                                () -> notes.add("target module not present: " + target));
            }
            if (!targets.isEmpty()) {
                result.computeIfAbsent(source.get(), k -> new HashMap<>())
                        .computeIfAbsent(directive.packageName(), k -> new HashSet<>())
                        .addAll(targets);
            }
        }
        return result;
    }
}

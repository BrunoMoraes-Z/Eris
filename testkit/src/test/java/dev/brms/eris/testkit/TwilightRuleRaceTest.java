// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

class TwilightRuleRaceTest {

    /** Copied from a boot of the test pack. */
    private static final List<String> RACE =
            List.of(
                    "[03:32:46] [Worker-Main-2/ERROR] [minecraft/Util]: Caught exception in thread Thread[#108,Worker-Main-2,4,main]",
                    "java.lang.NullPointerException: Cannot read field \"left\" because \"r\" is null",
                    "\tat java.base/java.util.TreeMap.rotateLeft(TreeMap.java:2578) ~[?:?] {}",
                    "\tat java.base/java.util.TreeMap.fixAfterInsertion(TreeMap.java:2645) ~[?:?] {}",
                    "\tat java.base/java.util.TreeMap.addEntry(TreeMap.java:805) ~[?:?] {}",
                    "\tat java.base/java.util.TreeMap.put(TreeMap.java:863) ~[?:?] {}",
                    "\tat java.base/java.util.TreeMap.put(TreeMap.java:569) ~[?:?] {}",
                    "\tat TRANSFORMER/minecraft@1.21.1/net.minecraft.world.level.GameRules.register(GameRules.java:63) ~[server-1.21.1-20240808.144430-srg.jar%23193!/:?] {re:mixin,pl:accesstransformer:B,re:classloading,pl:accesstransformer:B}",
                    "\tat TRANSFORMER/twilightforest@4.8.3345/twilightforest.init.TFGameRules.lambda$register$1(TFGameRules.java:36) ~[twilightforest-1.21.1-4.8.3345-universal.jar%23266!/:4.8.3345] {re:classloading}",
                    "\tat MC-BOOTSTRAP/com.google.common@32.1.2-jre/com.google.common.base.Suppliers$NonSerializableMemoizingSupplier.get(Suppliers.java:181) ~[guava-32.1.2-jre.jar%2382!/:?] {}",
                    "\tat java.base/java.util.concurrent.ForkJoinTask$RunnableExecuteAction.exec(ForkJoinTask.java:1423) [?:?] {}");

    private static LogEntry race() {
        return LogParser.parse(RACE).get(0);
    }

    private static LogEntry changed(String from, String to) {
        List<String> lines = new ArrayList<>(RACE);
        lines.replaceAll(line -> line.replace(from, to));
        assertThat(lines).as("the change applies: " + from).isNotEqualTo(RACE);
        return LogParser.parse(lines).get(0);
    }

    private static LogEntry trace(UnaryOperator<List<String>> edit) {
        return LogParser.parse(edit.apply(new ArrayList<>(RACE))).get(0);
    }

    @Test
    void theRaceIsRecognisedAndOnlyTheModpackProfileMasksIt() {
        assertThat(TwilightRuleRace.isRaceError(race())).isTrue();
        assertThat(TwilightRuleRace.isRaceError(changed("rotateLeft", "rotateRight"))).isTrue();
        assertThat(LogNormalizer.key(race(), LogNormalizer.Profile.MODPACK)).isEmpty();
        assertThat(LogNormalizer.key(race())).isNotEmpty();
    }

    @Test
    void nearMissesStayFailures() {
        List<LogEntry> misses =
                List.of(
                        changed("/ERROR]", "/FATAL]"),
                        changed("[minecraft/Util]", "[minecraft/MinecraftServer]"),
                        changed("[Worker-Main-2/", "[Server thread/"),
                        changed("Caught exception in thread", "Uncaught exception in thread"),
                        changed("NullPointerException", "ConcurrentModificationException"),
                        changed("TreeMap.rotateLeft", "TreeMap.getEntry"),
                        changed("GameRules.register", "GameRules.visit"),
                        changed("twilightforest.init.TFGameRules", "twilightforest.init.TFBlocks"),
                        changed(
                                "TRANSFORMER/twilightforest@4.8.3345/twilightforest.init.TFGameRules",
                                "TRANSFORMER/othermod@1.0/othermod.Rules"),
                        // Another caller between the game rules and Twilight Forest.
                        trace(lines -> {
                            lines.add(
                                    8,
                                    "\tat TRANSFORMER/othermod@1.0/othermod.Hook.run(Hook.java:1)");
                            return lines;
                        }),
                        trace(lines -> {
                            lines.add("\tat dev.brms.eris.platform.Hook.run(Hook.java:1)");
                            return lines;
                        }),
                        trace(lines -> {
                            lines.add("Caused by: java.lang.IllegalStateException");
                            return lines;
                        }),
                        trace(lines -> new ArrayList<>(lines.subList(0, 8))),
                        trace(lines -> new ArrayList<>(lines.subList(0, 1))));
        assertThat(misses)
                .allSatisfy(entry -> {
                    assertThat(TwilightRuleRace.isRaceError(entry)).as(entry.text()).isFalse();
                    assertThat(LogNormalizer.key(entry, LogNormalizer.Profile.MODPACK))
                            .as(entry.text())
                            .isNotEmpty();
                });
    }

    // These outputs are made up: no saved log shows an OutOfMemoryError together with the race.
    @Test
    void anOutOfMemoryBootNamesTheRaceOnlyWithEvidence() {
        String oom = "java.lang.OutOfMemoryError: Java heap space";
        List<String> both = new ArrayList<>(RACE);
        both.add("[03:33:00] [main/ERROR] [x/]: boot failed");
        both.add(oom);
        assertThat(TwilightRuleRace.outOfMemoryDiagnosis(both))
                .hasValueSatisfying(text -> assertThat(text).contains("TFGameRules"));
        assertThat(
                        TwilightRuleRace.outOfMemoryDiagnosis(
                                List.of(
                                        "[03:33:00] [Worker-Main-1/ERROR] [minecraft/Util]: died",
                                        oom,
                                        "\tat TRANSFORMER/twilightforest@4.8.3345/twilightforest.init.TFGameRules.lambda$register$1(TFGameRules.java:36)")))
                .as("the OOM's own stack")
                .isPresent();
        assertThat(TwilightRuleRace.outOfMemoryDiagnosis(RACE)).as("race without OOM").isEmpty();
        assertThat(
                        TwilightRuleRace.outOfMemoryDiagnosis(
                                List.of("[03:33:00] [main/ERROR] [x/]: boot failed", oom)))
                .as("OOM without the race")
                .isEmpty();
    }
}

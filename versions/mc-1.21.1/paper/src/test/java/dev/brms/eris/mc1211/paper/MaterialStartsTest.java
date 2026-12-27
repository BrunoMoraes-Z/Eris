// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** ADR-029 Amendment A track 2, over whole server starts that share a server directory. */
class MaterialStartsTest {

    private static final Class<?>[] START = {String.class, Path.class, String.class, String.class};
    private static final Class<?>[] SETS = {Path.class, List.class};

    private static void start(String mode, Path server, String in, String out) throws Exception {
        FreshLoader.call(MaterialStarts.class, "start", START, mode, server, in, out);
    }

    @SuppressWarnings("unchecked")
    private static List<String> sets(Path server, List<String> modKeys) throws Exception {
        return (List<String>)
                FreshLoader.call(MaterialStarts.class, "tagSets", SETS, server, modKeys);
    }

    private static String fact(List<String> facts, String prefix) {
        return facts.stream()
                .filter(line -> line.startsWith(prefix))
                .map(line -> line.substring(prefix.length()))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void savedItemsSurviveTheirModGoingAndComingBack(@TempDir Path server) throws Exception {
        start(MaterialStarts.BOTH, server, null, "kit.yml");
        Path table = server.resolve(".eris/material-names.tsv");
        String names = Files.readString(table);
        assertThat(Files.readString(server.resolve("plugins/kit.yml")))
                .contains("type: ALPHA_WRENCH", "type: BETA_GEAR");

        // One mod removed, then all of them, then the registries or the enum failing: every start
        // saves again what it loaded.
        String last = "kit.yml";
        for (String mode :
                List.of(
                        MaterialStarts.ONE,
                        MaterialStarts.NONE,
                        MaterialStarts.UNREADABLE_REGISTRY,
                        MaterialStarts.TOO_EARLY,
                        MaterialStarts.BOTH)) {
            String out = mode + ".yml";
            start(mode, server, last, out);
            // Also from what the previous start wrote before this one.
            start(mode, server, "kit.yml", mode + "-first.yml");
            last = out;
        }
        assertThat(Files.readString(table)).isEqualTo(names);
        assertThat(Files.readString(server.resolve("plugins/both.yml")))
                .contains("type: ALPHA_WRENCH", "type: BETA_GEAR");
    }

    @Test
    void modNamesNeverEnterPapersSetsAndTheDataTagsDecide(
            @TempDir Path vanillaServer, @TempDir Path modServer) throws Exception {
        List<String> vanilla = sets(vanillaServer, List.of());
        List<String> mods =
                sets(
                        modServer,
                        List.of(
                                "farmersdelight:wild_potatoes",
                                "somemod:copper_arrow",
                                "somemod:iron_pickaxe",
                                "modx:shulker_box",
                                "modx:post_sign",
                                "wood:door",
                                "examplemod:maple_planks",
                                "othermod:pine_planks"));

        List<String> expected = vanilla.stream().filter(line -> line.contains("=[")).toList();
        assertThat(mods).containsSubsequence(expected.toArray(String[]::new));
        assertThat(expected).hasSizeGreaterThan(90);
        assertThat(mods)
                .contains(
                        "errors=[]",
                        "predicate-sees-mods=true",
                        "pattern-sees-mods=false",
                        "planks=[EXAMPLEMOD_MAPLE_PLANKS, OAK_PLANKS]",
                        "registry=true",
                        "isItem=true",
                        "isBlock=false",
                        "shulker-inventory=CHEST",
                        "sign-state=modx:post_sign",
                        "legacy=AIR");
        assertThat(mods)
                .contains(
                        "ore: block=true item=true data=modb:ore placed=true registry=true",
                        "goo: block=true item=false data=modb:goo placed=true registry=true");
        String water = fact(mods, "water-stack=");
        assertThat(fact(mods, "goo-stack=")).isEqualTo(water);
        assertThat(vanillaServer.resolve(".eris")).doesNotExist();
    }

    @Test
    void fiftyThousandEntriesInitialise(@TempDir Path server) throws Exception {
        Object length =
                FreshLoader.call(
                        MaterialStarts.class,
                        "large",
                        new Class<?>[] {Path.class, int.class},
                        server,
                        50_000);

        assertThat((int) length).isGreaterThan(51_900);
    }
}

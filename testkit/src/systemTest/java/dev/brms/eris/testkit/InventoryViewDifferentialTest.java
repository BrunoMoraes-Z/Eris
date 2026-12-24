// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;

/**
 * ADR-049: what a plugin reads after it saved, swapped, moved or wrote through stacks it did not
 * clone, on Paper build 133 and on Eris with the same fixture jar. Every case has one exact line;
 * both servers must print it, except where ADR-049 lists a known difference.
 */
class InventoryViewDifferentialTest {

    /** A kind of inventory, its size and the three slots the fixture uses in it. */
    private record Kind(String name, int size, int a, int b, int c) {}

    private static final List<Kind> KINDS =
            List.of(
                    new Kind("player", 41, 0, 1, 4),
                    new Kind("plugin", 54, 0, 1, 4),
                    new Kind("chest", 27, 0, 1, 4),
                    new Kind("double", 54, 0, 28, 31));

    private record Variant(String name, String first, String second) {}

    private static final List<Variant> VARIANTS =
            List.of(
                    new Variant("plain", "DIAMONDx5", "IRON_INGOTx16"),
                    new Variant("named", "DIAMONDx5\"Gem\"", "IRON_INGOTx16\"Bar\""),
                    new Variant("damaged", "IRON_SWORDx1#7", "DIAMOND_PICKAXEx1#100"));

    private static final String CARRIED =
            "{0:DIAMONDx5 1:IRON_INGOTx16\"Bar\" 2:IRON_SWORDx1#7 9:GOLD_INGOTx3 36:IRON_BOOTSx1"
                    + " 40:OAK_LOGx7}";

    private static String at(int slot, String stack) {
        return "{" + slot + ":" + stack + "}";
    }

    private static String at(int first, String one, int second, String two) {
        return "{" + first + ":" + one + " " + second + ":" + two + "}";
    }

    private static String read(String slot, String view) {
        return "slot=" + slot + " view=" + view;
    }

    /**
     * The exact line of every case, as Paper's stacks behave (ADR-049, Facts). Only the hopper
     * cases differ between the servers (ADR-049, Known differences).
     */
    private static List<String> expected(DifferentialRun.Target target) {
        List<String> lines = new ArrayList<>();
        for (Variant variant : VARIANTS) {
            String x = variant.first();
            String y = variant.second();
            for (Kind kind : KINDS) {
                String id = kind.name() + "/" + variant.name() + ": ";
                String both = at(kind.a(), x, kind.b(), y);
                lines.add(
                        "restore/"
                                + id
                                + "size="
                                + kind.size()
                                + " cleared={} saved="
                                + both
                                + " after="
                                + both
                                + " views="
                                + both);
                lines.add(
                        "swap/"
                                + id
                                + "after="
                                + at(kind.a(), y, kind.b(), x)
                                + " views="
                                + x
                                + ","
                                + y);
                lines.add("move/" + id + "after=" + at(kind.b(), y, kind.c(), x) + " views=" + x);
            }
        }
        for (Kind kind : KINDS) {
            String name = "/" + kind.name() + ": ";
            int a = kind.a();
            String sorted = "{0:DIAMONDx5 1:IRON_INGOTx16 2:STONEx3}";
            lines.add("sort" + name + "after=" + sorted + " views=" + sorted);
            lines.add(
                    "write"
                            + name
                            + "amount "
                            + read("DIAMONDx3", "DIAMONDx3")
                            + " meta "
                            + read("DIAMONDx3\"One\"", "DIAMONDx3\"One\"")
                            + " edit "
                            + read("DIAMONDx3\"Two\"", "DIAMONDx3\"Two\"")
                            + " all="
                            + at(a, "DIAMONDx3\"Two\""));
            lines.add(
                    "two-views"
                            + name
                            + "amount slot=DIAMONDx3 other=DIAMONDx3 edit"
                            + " slot=DIAMONDx3\"Two\" other=DIAMONDx3\"Two\""
                            + " all="
                            + at(a, "DIAMONDx3\"Two\""));
            lines.add(
                    "replaced"
                            + name
                            + read("STONEx2", "DIAMONDx1\"Old\"")
                            + " all="
                            + at(a, "STONEx2"));
            lines.add(
                    "partial-add"
                            + name
                            + "left=0 added "
                            + read("DIAMONDx8", "DIAMONDx8")
                            + " written "
                            + read("DIAMONDx8", "DIAMONDx2")
                            + " all="
                            + at(a, "DIAMONDx8"));
            lines.add(
                    "partial-remove"
                            + name
                            + "left=0 removed "
                            + read("DIAMONDx3", "DIAMONDx3")
                            + " written "
                            + read("DIAMONDx3", "DIAMONDx1")
                            + " all="
                            + at(a, "DIAMONDx3"));
            lines.add(
                    "zero"
                            + name
                            + "zero "
                            + read("null", "AIRx0")
                            + " all={} back "
                            + read("DIAMONDx5\"Gem\"", "DIAMONDx5\"Gem\"")
                            + " all="
                            + at(a, "DIAMONDx5\"Gem\""));
            lines.add(
                    "type-stone"
                            + name
                            + read("STONEx5\"Gem\"", "STONEx5\"Gem\"")
                            + " all="
                            + at(a, "STONEx5\"Gem\""));
            lines.add(
                    "type-air"
                            + name
                            + read("DIAMONDx5\"Gem\"", "AIRx0")
                            + " all="
                            + at(a, "DIAMONDx5\"Gem\""));
            String both = at(a, "DIAMONDx5", kind.b(), "IRON_INGOTx16");
            String twice = at(a, "DIAMONDx5", kind.b(), "DIAMONDx5");
            lines.add(
                    "itself"
                            + name
                            + "same="
                            + both
                            + " contents="
                            + both
                            + " copied="
                            + twice
                            + " written="
                            + twice
                            + " view=DIAMONDx2");
        }
        lines.add(
                "empty-hand/player: empty "
                        + read("null", "AIRx0")
                        + " stone "
                        + read("null", "STONEx3")
                        + " air "
                        + read("null", "AIRx0")
                        + " all={}");
        // Paper's hopper puts a reduced copy into the slot (hopperPull), so an older view keeps the
        // stack. NeoForge's splits the slot's own object (InvWrapper, Container#removeItem), so on
        // Eris the view of the drained slot is empty.
        String drained = target == DifferentialRun.Target.PAPER ? "DIAMONDx5" : "AIRx0";
        lines.add("hopper/chest: moved=true chest={} hopper={0:DIAMONDx5} view=" + drained);
        lines.add("hopper/double: moved=true chest={} hopper={0:DIAMONDx5} view=" + drained);
        for (Kind kind : KINDS) {
            lines.add(
                    "off-thread/"
                            + kind.name()
                            + ": primary=false reads="
                            + at(kind.a(), "DIAMONDx5\"Gem\"", kind.b(), "IRON_INGOTx16\"Bar\""));
        }
        lines.add("arena/kit: saved=" + CARRIED + " inventory={0:OAK_PLANKSx8 1:IRON_INGOTx2}");
        lines.add(
                "arena/round: inventory={0:OAK_PLANKSx7 1:IRON_INGOTx5 9:DIAMONDx2}"
                        + " placed=OAK_PLANKS saved="
                        + CARRIED);
        lines.add("arena/restored: inventory=" + CARRIED + " saved=" + CARRIED);
        lines.add("staff/saved: saved=" + CARRIED + " inventory={}");
        lines.add(
                "staff/restored: newPlayerObject=true before={} saved="
                        + CARRIED
                        + " inventory="
                        + CARRIED
                        + " views="
                        + CARRIED);
        lines.add("done cases=" + lines.size());
        return lines;
    }

    private static FixtureScript script(FixtureScript.Builder start) {
        FixtureScript.Builder script =
                start.plugin(TestEnvironment.viewDrivePlugin())
                        .awaitConsole("drive enabled", "view: enabled")
                        // Ends when the fixture asks the player to leave (staff mode).
                        .joinAndWalk("ErisBot", Duration.ofMinutes(8), "wg: welcome", "wg: leave")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(2),
                                "wg: welcome",
                                "wg: scenario done");
        for (String line : expected(DifferentialRun.Target.ERIS)) {
            String id = line.startsWith("done ") ? "done " : line.substring(0, line.indexOf(": "));
            script.awaitConsole(id, "view: " + java.util.regex.Pattern.quote(id) + ".*");
        }
        return script.stop().build();
    }

    /** One assertion for each case, so that one difference does not hide the others. */
    private static void require(SoftAssertions soft, DifferentialRun.Observed side, String where) {
        List<String> texts =
                side.observations().stream().map(DifferentialRun.Observation::text).toList();
        for (String line : expected(side.target())) {
            String id = line.startsWith("done ") ? "done " : line.substring(0, line.indexOf(": "));
            String seen =
                    texts.stream()
                            .filter(text -> text.startsWith("console: view: " + id))
                            .findFirst()
                            .orElse("(missing)");
            soft.assertThat(seen).as("%s on %s", id, where).isEqualTo("console: view: " + line);
        }
        soft.assertThat(texts).as("steps on %s", where).noneMatch(text -> text.contains("MISSING"));
    }

    @Test
    void savedSwappedAndWrittenStacksReadTheSameOnPaperAndOnEris() throws Exception {
        DifferentialRun.Result result =
                DifferentialRun.both(script(FixtureScript.named("inventory-views")));

        System.out.println(result.markdown());
        SoftAssertions soft = new SoftAssertions();
        require(soft, result.reference(), "Paper");
        require(soft, result.eris(), "Eris");
        soft.assertThat(result.failures()).isEmpty();
        soft.assertAll();
    }

    /**
     * The same with the fixture granted Minecraft access, which turns the CraftBukkit facade on and
     * makes every stack a {@code CraftItemStack}. Eris only: the grant does not exist on Paper.
     */
    @Test
    void theStacksReadTheSameThroughTheCraftBukkitFacade() throws Exception {
        FixtureScript granted =
                script(
                        FixtureScript.named("inventory-views-facade")
                                .prepare((target, directory) ->
                                        ErisTomlFixture.grantNms(directory, "ViewDrive")));

        DifferentialRun.Observed eris = DifferentialRun.run(granted, DifferentialRun.Target.ERIS);

        eris.observations().forEach(observation -> System.out.println(observation.text()));
        SoftAssertions soft = new SoftAssertions();
        require(soft, eris, "Eris with the facade");
        soft.assertAll();
        assertThat(eris.exitCode()).isZero();
    }
}

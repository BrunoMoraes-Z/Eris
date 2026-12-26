// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * ADR-061 with the real EssentialsX jar: {@code /createkit} writes {@code @} lines, and after a
 * restart {@code /kit} gives the same items. Eris only: Paper's default format differs.
 */
class EssentialsKitNbtTest {

    private static final String PLAYER = "KitOwner";

    private static final String SWORD =
            "minecraft:diamond_sword[custom_name='\"Excalibur\"',"
                    + "enchantments={levels:{\"minecraft:sharpness\":3}},custom_data={eris:1}]";

    @Test
    void aCreatedKitKeepsNamesEnchantmentsAndDataAcrossARestart() throws Exception {
        // A kit with a line of a mod that is no longer installed, between two good items.
        String gone =
                "@"
                        + Base64.getEncoder()
                                .encodeToString(
                                        "{id:\"gonemod:thing\",count:1}"
                                                .getBytes(StandardCharsets.UTF_8));
        FixtureScript script =
                FixtureScript.named("essentials-kit-nbt")
                        .plugin(TestEnvironment.essentialsPlugin())
                        .file("ops.json", "[" + op() + "]")
                        .file(
                                "plugins/Essentials/kits.yml",
                                "kits:\n  gone:\n    delay: 0\n    items:\n"
                                        + "    - dirt 1\n    - '"
                                        + gone
                                        + "'\n    - stone 1\n")
                        .awaitConsole("essentials enabled", ".*Using .* permissions\\..*")
                        .hold(PLAYER)
                        .console("minecraft:give " + PLAYER + " " + SWORD + " 1", "Gave 1 .*")
                        .console("sudo " + PLAYER + " createkit named 0", ".*[Ff]orc.*")
                        .awaitFile("plugins/Essentials/kits.yml", "(?s).*named:.*@.*")
                        .restart()
                        .awaitConsole("essentials enabled again", ".*Using .* permissions\\..*")
                        .hold(PLAYER)
                        .console("minecraft:clear " + PLAYER, "Removed .*|No items were found .*")
                        .console("sudo " + PLAYER + " kit named", ".*[Ff]orc.*")
                        // Essentials' /sudo runs the command a tick later.
                        .consoleUntil(
                                "data get entity " + PLAYER + " Inventory",
                                ".*entity data: \\[\\{.*",
                                ".*entity data: \\[\\]")
                        .console("minecraft:clear " + PLAYER, "Removed .*|No items were found .*")
                        .console("sudo " + PLAYER + " kit gone", ".*[Ff]orc.*")
                        .awaitConsole("removed item", ".*Not a serialised item.*")
                        .console("data get entity " + PLAYER + " Inventory", ".*entity data: .*")
                        .stop()
                        .build();

        DifferentialRun.Observed seen = DifferentialRun.run(script, DifferentialRun.Target.ERIS);
        List<String> lines =
                seen.observations().stream().map(DifferentialRun.Observation::description).toList();
        lines.forEach(System.out::println);

        assertThat(seen.observations())
                .allMatch(o -> o.status() == DifferentialRun.Status.OBSERVED);
        List<String> inventories =
                lines.stream().filter(line -> line.contains("entity data: ")).toList();
        assertThat(inventories).hasSize(2);
        assertThat(inventories.get(0))
                .contains("minecraft:diamond_sword")
                .contains("Excalibur")
                .contains("minecraft:sharpness\": 3")
                .contains("eris: 1");
        // The removed mod's line fails the whole kit: nothing is given, not even the good items.
        assertThat(inventories.get(1)).endsWith("entity data: []");
    }

    /**
     * The switch off: EssentialsX writes its own readable line. That path reads the item's
     * enchantments, here the first use of {@code Enchantment} since the boot.
     */
    @Test
    void theSwitchOffKeepsEssentialsOwnFormat() throws Exception {
        FixtureScript script =
                FixtureScript.named("essentials-kit-readable")
                        .plugin(TestEnvironment.essentialsPlugin())
                        .file("ops.json", "[" + op() + "]")
                        .file("eris.toml", "[plugins]\nessentials-nbt-createkit = false\n")
                        .awaitConsole("essentials enabled", ".*Using .* permissions\\..*")
                        .hold(PLAYER)
                        .console("minecraft:give " + PLAYER + " " + SWORD + " 1", "Gave 1 .*")
                        .console("sudo " + PLAYER + " createkit named 0", ".*[Ff]orc.*")
                        // A readable line with the enchantment, and no @ line before it.
                        .awaitFile(
                                "plugins/Essentials/kits.yml",
                                "(?s).*named:[^@]*diamond_sword[^@]*sharpness:3.*")
                        .stop()
                        .build();

        DifferentialRun.Observed seen = DifferentialRun.run(script, DifferentialRun.Target.ERIS);

        assertThat(seen.observations())
                .allMatch(o -> o.status() == DifferentialRun.Status.OBSERVED);
        Path log =
                TestEnvironment.workRoot()
                        .resolve("servers/diff-essentials-kit-readable-eris/logs/latest.log");
        assertThat(Files.readString(log))
                .doesNotContain("Recursive update")
                .doesNotContain("NoClassDefFoundError");
    }

    private static String op() {
        UUID uuid =
                UUID.nameUUIDFromBytes(
                        ("OfflinePlayer:" + PLAYER).getBytes(StandardCharsets.UTF_8));
        return "{\"uuid\":\""
                + uuid
                + "\",\"name\":\""
                + PLAYER
                + "\",\"level\":4,\"bypassesPlayerLimit\":false}";
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-048: the {@code itemmeta} fixture walks through the meta subtypes and the item persistent
 * data container, then shows the NBT of the built items with vanilla {@code data get}. The same
 * script runs on the pinned Paper reference and on Eris and every observation must be identical.
 */
class ItemMetaDifferentialTest {

    /** The observation labels, each awaited as {@code itemmeta: <label> = ...}. */
    private static final List<String> LABELS =
            List.of(
                    "pdc empty",
                    "pdc keys",
                    "pdc int",
                    "pdc string",
                    "pdc bool",
                    "pdc ints",
                    "pdc list",
                    "pdc nested",
                    "pdc has wrong type",
                    "pdc get wrong type",
                    "pdc get absent",
                    "pdc default",
                    "pdc before apply",
                    "pdc after apply",
                    "pdc view",
                    "pdc similar",
                    "pdc differs",
                    "pdc meta equals",
                    "pdc remove all",
                    "pdc bytes",
                    "book empty",
                    "book set title",
                    "book long title",
                    "book read",
                    "book set page",
                    "book page zero",
                    "book page past",
                    "book set page past",
                    "book many",
                    "book setPages empty",
                    "writable title",
                    "writable pages",
                    "writable applied",
                    "writable to written",
                    "written to writable",
                    "potion empty",
                    "potion color none",
                    "potion base",
                    "potion color",
                    "potion add",
                    "potion add again",
                    "potion add same",
                    "potion add over",
                    "potion effects",
                    "potion main",
                    "potion main again",
                    "potion has",
                    "potion remove",
                    "potion clear",
                    "potion unset",
                    "potion types",
                    "potion type WATER",
                    "potion type MUNDANE",
                    "potion type THICK",
                    "potion type AWKWARD",
                    "potion type NIGHT_VISION",
                    "potion type LONG_NIGHT_VISION",
                    "potion type INVISIBILITY",
                    "potion type LONG_INVISIBILITY",
                    "potion type LEAPING",
                    "potion type LONG_LEAPING",
                    "potion type STRONG_LEAPING",
                    "potion type FIRE_RESISTANCE",
                    "potion type LONG_FIRE_RESISTANCE",
                    "potion type SWIFTNESS",
                    "potion type LONG_SWIFTNESS",
                    "potion type STRONG_SWIFTNESS",
                    "potion type SLOWNESS",
                    "potion type LONG_SLOWNESS",
                    "potion type STRONG_SLOWNESS",
                    "potion type WATER_BREATHING",
                    "potion type LONG_WATER_BREATHING",
                    "potion type HEALING",
                    "potion type STRONG_HEALING",
                    "potion type HARMING",
                    "potion type STRONG_HARMING",
                    "potion type POISON",
                    "potion type LONG_POISON",
                    "potion type STRONG_POISON",
                    "potion type REGENERATION",
                    "potion type LONG_REGENERATION",
                    "potion type STRONG_REGENERATION",
                    "potion type STRENGTH",
                    "potion type LONG_STRENGTH",
                    "potion type STRONG_STRENGTH",
                    "potion type WEAKNESS",
                    "potion type LONG_WEAKNESS",
                    "potion type LUCK",
                    "potion type TURTLE_MASTER",
                    "potion type LONG_TURTLE_MASTER",
                    "potion type STRONG_TURTLE_MASTER",
                    "potion type SLOW_FALLING",
                    "potion type LONG_SLOW_FALLING",
                    "potion type WIND_CHARGED",
                    "potion type WEAVING",
                    "potion type OOZING",
                    "potion type INFESTED",
                    "firework empty",
                    "firework bad power",
                    "firework read",
                    "firework removed",
                    "firework remove past",
                    "firework cleared",
                    "star empty",
                    "star read",
                    "star unset",
                    "crossbow empty",
                    "crossbow add",
                    "crossbow other item",
                    "crossbow add null",
                    "crossbow add air",
                    "crossbow set bad",
                    "crossbow set null",
                    "crossbow set empty",
                    "crossbow applied",
                    "stored empty",
                    "stored add",
                    "stored add again",
                    "stored add high",
                    "stored add unsafe",
                    "stored read",
                    "stored remove",
                    "leather default",
                    "leather set",
                    "leather unset",
                    "leather damageable",
                    "banner empty",
                    "banner read",
                    "banner set",
                    "banner remove",
                    "banner past",
                    "banner clear",
                    "factory applicable",
                    "factory as",
                    "across types",
                    "editMeta",
                    "skull empty",
                    "skull set online",
                    "skull online uuid",
                    "skull set name",
                    "skull long name",
                    "skull unset",
                    "skull offline",
                    "skull profile",
                    "skull sound",
                    "textures",
                    "textures bad url",
                    "block state CHEST",
                    "block state SHIELD",
                    "block state SPAWNER",
                    "yaml pdc",
                    "yaml written",
                    "yaml writable",
                    "yaml potion",
                    "yaml rocket",
                    "yaml crossbow",
                    "yaml star",
                    "yaml stored",
                    "yaml leather",
                    "yaml banner",
                    "yaml skull",
                    "existing old",
                    "apply stone to head",
                    "apply head to stone",
                    "apply potion to splash",
                    "apply helmet to stone",
                    "apply writable to written",
                    "apply written to writable",
                    "apply writable to stone",
                    "apply chest to stone",
                    "cross book pages",
                    "cross book factory",
                    "writable generation",
                    "written long page",
                    "writable many",
                    "power -1",
                    "power 127",
                    "power 128",
                    "power 255",
                    "power 256",
                    "textures unset",
                    "skin url https   textures.minecraft.net texture",
                    "skin url http   textures.minecraft.net other",
                    "skin url http   sessionserver.mojang.com texture",
                    "skin url ftp   textures.minecraft.net texture",
                    "list integers",
                    "list booleans",
                    "list bytes",
                    "list shorts",
                    "list longs",
                    "list floats",
                    "list doubles",
                    "list is array",
                    "non finite detached",
                    "non finite slot",
                    "non finite rewritten",
                    "amplifier 127",
                    "amplifier 128",
                    "amplifier 200",
                    "amplifier 255",
                    "conflict sharpness smite",
                    "conflict sharpness sharpness",
                    "conflict loyalty channeling",
                    "conflict loyalty riptide",
                    "conflict mending infinity",
                    "conflict unbreaking mending",
                    "horse applicable LEATHER_HELMET LEATHER_HELMET",
                    "horse apply LEATHER_HELMET LEATHER_HELMET",
                    "horse applicable LEATHER_HELMET LEATHER_HORSE_ARMOR",
                    "horse apply LEATHER_HELMET LEATHER_HORSE_ARMOR",
                    "horse applicable LEATHER_HELMET WOLF_ARMOR",
                    "horse apply LEATHER_HELMET WOLF_ARMOR",
                    "horse applicable LEATHER_HELMET STONE",
                    "horse apply LEATHER_HELMET STONE",
                    "horse applicable LEATHER_HELMET AIR",
                    "horse applicable LEATHER_HORSE_ARMOR LEATHER_HELMET",
                    "horse apply LEATHER_HORSE_ARMOR LEATHER_HELMET",
                    "horse applicable LEATHER_HORSE_ARMOR LEATHER_HORSE_ARMOR",
                    "horse apply LEATHER_HORSE_ARMOR LEATHER_HORSE_ARMOR",
                    "horse applicable LEATHER_HORSE_ARMOR WOLF_ARMOR",
                    "horse apply LEATHER_HORSE_ARMOR WOLF_ARMOR",
                    "horse applicable LEATHER_HORSE_ARMOR STONE",
                    "horse apply LEATHER_HORSE_ARMOR STONE",
                    "horse applicable WOLF_ARMOR LEATHER_HELMET",
                    "horse apply WOLF_ARMOR LEATHER_HELMET",
                    "horse applicable WOLF_ARMOR LEATHER_HORSE_ARMOR",
                    "horse apply WOLF_ARMOR LEATHER_HORSE_ARMOR",
                    "horse applicable WOLF_ARMOR WOLF_ARMOR",
                    "horse apply WOLF_ARMOR WOLF_ARMOR",
                    "horse applicable WOLF_ARMOR STONE",
                    "horse apply WOLF_ARMOR STONE",
                    "horse applicable WOLF_ARMOR AIR",
                    "nocolour star",
                    "nocolour rocket",
                    "nocolour built",
                    "shield ",
                    "shield [base_color=\"red\"]",
                    "shield [banner_patterns=[{pattern:\"minecraft:creeper\",color:\"blue\"}]]",
                    "shield [base_color=\"red\",banner_patterns=[{pattern:\"minecraft:creeper\",color:\"blue\"}]]",
                    "asmeta banner shield",
                    "asmeta shield banner",
                    "asmeta air",
                    "book author meta",
                    "book author slot",
                    "book title meta",
                    "book title slot",
                    "book pages meta",
                    "book pages slot",
                    "book empty title meta",
                    "book empty title slot",
                    "book empty author meta",
                    "book empty author slot",
                    "book title gone meta",
                    "book title gone slot",
                    "book set empty title",
                    "book signed factory",
                    "display name ''",
                    "display name 'x'",
                    "display name component empty",
                    "owner no name",
                    "owner empty",
                    "settype dyed",
                    "settype potion",
                    "settype book",
                    "bytes numbers",
                    "bytes slot");

    /** One item id per shown item, so each {@code data get} answer is found on its own. */
    private static final List<String> SHOWN =
            List.of(
                    "paper",
                    "written_book",
                    "writable_book",
                    "potion",
                    "firework_rocket",
                    "firework_star",
                    "enchanted_book",
                    "leather_boots",
                    "white_banner",
                    "player_head",
                    "stone",
                    "brick");

    private static FixtureScript script() {
        FixtureScript.Builder script =
                FixtureScript.named("itemmeta")
                        .plugin(TestEnvironment.itemMetaPlugin())
                        .awaitConsole("enabled", "itemmeta: enabled")
                        .join("ErisBot", "itemmeta: welcome", "itemmeta: scenario done");
        script.awaitConsole("types done", "itemmeta: types done = .*");
        for (String group :
                List.of(
                        "BookMeta\\+WritableBookMeta",
                        "PotionMeta",
                        "FireworkMeta",
                        "FireworkEffectMeta",
                        "SkullMeta",
                        "EnchantmentStorageMeta",
                        "LeatherArmorMeta",
                        "BannerMeta",
                        "BannerMeta\\+BlockStateMeta",
                        "BlockStateMeta")) {
            script.awaitConsole("types " + group, "itemmeta: types " + group + "\\+ = .*");
        }
        for (String label : LABELS) {
            script.awaitConsole(
                    label, "itemmeta: " + java.util.regex.Pattern.quote(label) + " = .*");
        }
        for (int number : List.of(9, 10, 11, 12, 15, 16, 18, 19, 20, 23)) {
            script.awaitConsole(
                    "case " + number + " applied", "itemmeta: case " + number + " applied = .*");
        }
        for (int number = 1; number <= 24; number++) {
            script.awaitConsole(
                    "case " + number,
                    "ErisBot has the following entity data: \\{.*case-" + number + "[^0-9].*");
        }
        for (String id : SHOWN) {
            script.awaitConsole(
                    "stored " + id,
                    "ErisBot has the following entity data: \\{.*id: \"minecraft:" + id + "\".*");
        }
        return script.stop().build();
    }

    @Test
    void itemMetaBehavesTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(script());
        System.out.println(result.markdown());

        assertThat(result.failures()).isEmpty();
        assertThat(canonical(result.eris())).isEqualTo(canonical(result.reference()));
    }

    /**
     * The observations with every {@code data get} answer in one order: the servers print the
     * entries of a compound in different orders, which is not part of the data.
     */
    private static List<String> canonical(DifferentialRun.Observed observed) {
        return observed.observations().stream()
                .map(o -> {
                    String text = o.text();
                    int at = text.indexOf("entity data: ");
                    return at < 0
                            ? text
                            : text.substring(0, at)
                                    + new SnbtSorter(text.substring(at + 13)).value();
                })
                .toList();
    }

    /** Reads printed SNBT and prints it again with the keys of every compound sorted. */
    private static final class SnbtSorter {
        private final String text;
        private int pos;

        SnbtSorter(String text) {
            this.text = text;
        }

        String value() {
            skip();
            char c = text.charAt(pos);
            if (c == '{') {
                pos++;
                java.util.List<String> entries = new java.util.ArrayList<>();
                while (!close('}')) {
                    String key = token(':');
                    pos++;
                    entries.add(key + ":" + value());
                    separator();
                }
                java.util.Collections.sort(entries);
                return "{" + String.join(",", entries) + "}";
            }
            if (c == '[') {
                pos++;
                String prefix = "";
                if (pos + 1 < text.length() && text.charAt(pos + 1) == ';') {
                    prefix = text.substring(pos, pos + 2);
                    pos += 2;
                }
                java.util.List<String> values = new java.util.ArrayList<>();
                while (!close(']')) {
                    values.add(value());
                    separator();
                }
                return "[" + prefix + String.join(",", values) + "]";
            }
            return token(',');
        }

        /** A bare or quoted token, up to {@code end} or the end of the enclosing value. */
        private String token(char end) {
            skip();
            int start = pos;
            char quote = text.charAt(pos);
            if (quote == '"' || quote == '\'') {
                pos++;
                while (text.charAt(pos) != quote) {
                    pos += text.charAt(pos) == '\\' ? 2 : 1;
                }
                pos++;
            } else {
                while (pos < text.length()
                        && text.charAt(pos) != end
                        && ",}]".indexOf(text.charAt(pos)) < 0) {
                    pos++;
                }
            }
            return text.substring(start, pos);
        }

        private boolean close(char c) {
            skip();
            if (text.charAt(pos) == c) {
                pos++;
                return true;
            }
            return false;
        }

        private void separator() {
            skip();
            if (text.charAt(pos) == ',') {
                pos++;
            }
        }

        private void skip() {
            while (pos < text.length() && text.charAt(pos) == ' ') {
                pos++;
            }
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoublePredicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;

/**
 * Reads the SNBT of the item wire form (ADR-020) without losing non-finite numbers. The game writes
 * them as {@code NaNd}, {@code Infinityf} and so on, but its own parser reads those words back as
 * strings. Only unquoted values are rewritten, so a string that says {@code NaNd} stays a string.
 */
final class WireSnbt {

    private static final String DELIMITERS = "{}[]:,; \t\r\n";

    private WireSnbt() {}

    static Tag parse(String snbt) throws CommandSyntaxException {
        if (!snbt.contains("NaN") && !snbt.contains("Infinity")) {
            return wrapped(snbt);
        }
        // NaN has no literal the parser accepts: it goes through a number that is not in the text.
        double nanDouble = sentinel(v -> snbt.contains(Double.toString(v)));
        float nanFloat = (float) sentinel(v -> snbt.contains(Float.toString((float) v)));
        StringBuilder out = new StringBuilder(snbt.length());
        int i = 0;
        while (i < snbt.length()) {
            char c = snbt.charAt(i);
            if (c == '"' || c == '\'') {
                int end = i + 1;
                while (end < snbt.length() && snbt.charAt(end) != c) {
                    end += snbt.charAt(end) == '\\' ? 2 : 1;
                }
                end = Math.min(end + 1, snbt.length());
                out.append(snbt, i, end);
                i = end;
            } else if (DELIMITERS.indexOf(c) >= 0) {
                out.append(c);
                i++;
            } else {
                int end = i;
                while (end < snbt.length()
                        && DELIMITERS.indexOf(snbt.charAt(end)) < 0
                        && snbt.charAt(end) != '"'
                        && snbt.charAt(end) != '\'') {
                    end++;
                }
                String word = snbt.substring(i, end);
                out.append(isKey(snbt, end) ? word : literal(word, nanDouble, nanFloat));
                i = end;
            }
        }
        Tag tag = wrapped(out.toString());
        return restore(tag, nanDouble, nanFloat);
    }

    /** The value may be any tag, so it is parsed inside a compound. */
    private static Tag wrapped(String snbt) throws CommandSyntaxException {
        return TagParser.parseTag("{v:" + snbt + "}").get("v");
    }

    private static boolean isKey(String text, int after) {
        int i = after;
        while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
            i++;
        }
        return i < text.length() && text.charAt(i) == ':';
    }

    private static double sentinel(DoublePredicate taken) {
        double value;
        do {
            value = ThreadLocalRandom.current().nextDouble(1.0, 2.0) * 1e-30;
        } while (taken.test(value));
        return value;
    }

    private static String literal(String word, double nanDouble, float nanFloat) {
        return switch (word) {
            case "NaNd" -> nanDouble + "d";
            case "NaNf" -> nanFloat + "f";
            case "Infinityd" -> "1e999d";
            case "-Infinityd" -> "-1e999d";
            case "Infinityf" -> "1e39f";
            case "-Infinityf" -> "-1e39f";
            default -> word;
        };
    }

    private static Tag restore(Tag tag, double nanDouble, float nanFloat) {
        if (tag instanceof DoubleTag d && d.getAsDouble() == nanDouble) {
            return DoubleTag.valueOf(Double.NaN);
        }
        if (tag instanceof FloatTag f && f.getAsFloat() == nanFloat) {
            return FloatTag.valueOf(Float.NaN);
        }
        if (tag instanceof CompoundTag compound) {
            for (String key : java.util.List.copyOf(compound.getAllKeys())) {
                compound.put(key, restore(compound.get(key), nanDouble, nanFloat));
            }
        } else if (tag instanceof ListTag list) {
            for (int i = 0; i < list.size(); i++) {
                list.setTag(i, restore(list.get(i), nanDouble, nanFloat));
            }
        }
        return tag;
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

/**
 * Legacy section-sign text to game components, the part of Paper's {@code CraftChatMessage} that
 * ProtocolLib 5.3.0 binds by name ({@code WrappedChatComponent} finds {@code fromString(String,
 * boolean)} in its static initializer, so a missing method disables every chat wrapper).
 *
 * <p>Semantics are those of Paper 1.21.1 build 133, read with {@code javap -c} on {@code
 * CraftChatMessage}, {@code CraftChatMessage$StringMessage} and its two regular expressions, and
 * rewritten here over the vanilla {@link Component} API (no Paper code is copied):
 *
 * <ul>
 *   <li>{@code §0}-{@code §9}, {@code §a}-{@code §f}, {@code §r}: the first colour or reset starts
 *       from a style whose five formats are explicitly off; later ones start from a style with only
 *       italic off, and every format the previous style had on is switched off explicitly;
 *   <li>{@code §k}-{@code §o}: the format is switched on, keeping colour and the other formats;
 *   <li>{@code §x} followed by six hex digits, each written as {@code §d}: an RGB colour on a style
 *       with the five formats off; an unparsable value leaves the colour unset;
 *   <li>a link (with or without a scheme, a host with a two to four letter suffix) becomes an
 *       open-URL click event, with {@code http://} added when no scheme is present; with {@code
 *       plain} it stays plain text;
 *   <li>a line feed starts a new component in the result unless {@code keepNewlines} is set; a null
 *       message gives one empty component.
 * </ul>
 *
 * <p>Members added on demand, by the evidence rule of ADR-018: only the {@code fromString}
 * overloads. Paper's other members ({@code fromJSON}, {@code toJSON}, {@code fromComponent}, ...)
 * wait for a call site.
 */
public final class CraftChatMessage {

    /** Section sign, the legacy colour introducer. */
    private static final char COLOR_CHAR = '\u00a7';

    /** Every formatting code by its lower-case letter, as the game prints them after the sign. */
    private static final java.util.Map<Character, ChatFormatting> FORMAT_MAP = formatMap();

    /** Formatting codes, a link, and (when lines are split) a line feed, in that group order. */
    private static final Pattern INCREMENTAL_PATTERN =
            Pattern.compile(
                    "("
                            + COLOR_CHAR
                            + "[0-9a-fk-orx])|((?:(?:https?):\\/\\/)?(?:[-\\w_\\.]{2,}\\.[a-z]{2,4}"
                            + ".*?(?=[\\.\\?!,;:]?(?:["
                            + COLOR_CHAR
                            + " \\n]|$))))|(\\n)",
                    Pattern.CASE_INSENSITIVE);

    /** The same without the line-feed group (a line feed stays inside the text). */
    private static final Pattern INCREMENTAL_PATTERN_KEEP_NEWLINES =
            Pattern.compile(
                    "("
                            + COLOR_CHAR
                            + "[0-9a-fk-orx])|((?:(?:https?):\\/\\/)?(?:[-\\w_\\.]{2,}\\.[a-z]{2,4}"
                            + ".*?(?=[\\.\\?!,;:]?(?:["
                            + COLOR_CHAR
                            + " ]|$))))",
                    Pattern.CASE_INSENSITIVE);

    /** A style with italic switched off, the base of every colour after the first. */
    private static final Style EMPTY = Style.EMPTY.withItalic(Boolean.FALSE);

    /** A style with the five formats switched off, the base of the first colour or reset. */
    private static final Style RESET =
            Style.EMPTY
                    .withBold(Boolean.FALSE)
                    .withItalic(Boolean.FALSE)
                    .withUnderlined(Boolean.FALSE)
                    .withStrikethrough(Boolean.FALSE)
                    .withObfuscated(Boolean.FALSE);

    private CraftChatMessage() {}

    private static java.util.Map<Character, ChatFormatting> formatMap() {
        java.util.Map<Character, ChatFormatting> map = new java.util.HashMap<>();
        for (ChatFormatting format : ChatFormatting.values()) {
            map.put(Character.toLowerCase(format.toString().charAt(1)), format);
        }
        return java.util.Collections.unmodifiableMap(map);
    }

    /** Paper's {@code fromString(message, false)}. */
    public static Component[] fromString(String message) {
        return fromString(message, false);
    }

    /**
     * Paper's {@code fromString(message, keepNewlines, false)}: the components of a legacy text,
     * one per line unless {@code keepNewlines}.
     */
    public static Component[] fromString(String message, boolean keepNewlines) {
        return fromString(message, keepNewlines, false);
    }

    /**
     * The components of a legacy text: one per line unless {@code keepNewlines}; links stay plain
     * text when {@code plain}.
     */
    public static Component[] fromString(String message, boolean keepNewlines, boolean plain) {
        return new StringMessage(message, keepNewlines, plain).output;
    }

    /** One parse of one message, a straight pass over the pattern's matches. */
    private static final class StringMessage {

        private final List<Component> list = new ArrayList<>();
        private MutableComponent currentChatComponent = Component.empty();
        private Style modifier = Style.EMPTY;
        private final Component[] output;
        private int currentIndex;
        private StringBuilder hex;
        private final String message;

        private StringMessage(String message, boolean keepNewlines, boolean plain) {
            this.message = message;
            if (message == null) {
                this.output = new Component[] {currentChatComponent};
                return;
            }
            list.add(currentChatComponent);

            Matcher matcher =
                    (keepNewlines ? INCREMENTAL_PATTERN_KEEP_NEWLINES : INCREMENTAL_PATTERN)
                            .matcher(message);
            String match = null;
            boolean needsAdd = false;
            boolean colored = false;
            while (matcher.find()) {
                int groupId = 0;
                do {
                    match = matcher.group(++groupId);
                } while (match == null);
                int index = matcher.start(groupId);
                if (index > currentIndex) {
                    needsAdd = false;
                    appendNewComponent(index);
                }
                switch (groupId) {
                    case 1 -> {
                        char code = match.toLowerCase(Locale.ROOT).charAt(1);
                        ChatFormatting format = FORMAT_MAP.get(code);
                        if (code == 'x') {
                            hex = new StringBuilder("#");
                        } else if (hex != null) {
                            hex.append(code);
                            if (hex.length() == 7) {
                                modifier =
                                        RESET.withColor(
                                                TextColor.parseColor(hex.toString())
                                                        .result()
                                                        .orElse(null));
                                hex = null;
                            }
                        } else if (format.isFormat() && format != ChatFormatting.RESET) {
                            modifier = withFormat(modifier, format);
                        } else {
                            Style old = modifier;
                            modifier = (colored ? EMPTY : RESET).withColor(format);
                            colored = true;
                            if (old.isBold()) {
                                modifier = modifier.withBold(Boolean.FALSE);
                            }
                            if (old.isItalic()) {
                                modifier = modifier.withItalic(Boolean.FALSE);
                            }
                            if (old.isObfuscated()) {
                                modifier = modifier.withObfuscated(Boolean.FALSE);
                            }
                            if (old.isStrikethrough()) {
                                modifier = modifier.withStrikethrough(Boolean.FALSE);
                            }
                            if (old.isUnderlined()) {
                                modifier = modifier.withUnderlined(Boolean.FALSE);
                            }
                        }
                        needsAdd = true;
                    }
                    case 2 -> {
                        if (plain) {
                            appendNewComponent(matcher.end(groupId));
                        } else {
                            if (!match.startsWith("http://") && !match.startsWith("https://")) {
                                match = "http://" + match;
                            }
                            modifier =
                                    modifier.withClickEvent(
                                            new ClickEvent(ClickEvent.Action.OPEN_URL, match));
                            appendNewComponent(matcher.end(groupId));
                            modifier = modifier.withClickEvent(null);
                        }
                    }
                    case 3 -> {
                        if (needsAdd) {
                            appendNewComponent(index);
                        }
                        currentChatComponent = null;
                    }
                    default -> {}
                }
                currentIndex = matcher.end(groupId);
            }

            if (currentIndex < message.length() || needsAdd) {
                appendNewComponent(message.length());
            }
            this.output = list.toArray(new Component[0]);
        }

        private static Style withFormat(Style style, ChatFormatting format) {
            return switch (format) {
                case BOLD -> style.withBold(Boolean.TRUE);
                case ITALIC -> style.withItalic(Boolean.TRUE);
                case STRIKETHROUGH -> style.withStrikethrough(Boolean.TRUE);
                case UNDERLINE -> style.withUnderlined(Boolean.TRUE);
                case OBFUSCATED -> style.withObfuscated(Boolean.TRUE);
                default -> throw new AssertionError("Unexpected message format");
            };
        }

        private void appendNewComponent(int index) {
            Component addition =
                    Component.literal(message.substring(currentIndex, index)).setStyle(modifier);
            currentIndex = index;
            if (currentChatComponent == null) {
                currentChatComponent = Component.empty();
                list.add(currentChatComponent);
            }
            currentChatComponent.append(addition);
        }
    }
}

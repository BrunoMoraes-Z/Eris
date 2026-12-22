// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.io.DataInputStream;
import java.io.IOException;

/**
 * Reads the plain text out of a network-NBT text component (protocol 767: a nameless root tag that
 * is a string for plain text, or a compound with {@code text}, {@code translate} and {@code
 * extra}). Style is ignored; only what a plugin message looks like to a player is kept.
 */
final class NbtText {

    private static final int END = 0;
    private static final int BYTE = 1;
    private static final int SHORT = 2;
    private static final int INT = 3;
    private static final int LONG = 4;
    private static final int FLOAT = 5;
    private static final int DOUBLE = 6;
    private static final int BYTE_ARRAY = 7;
    private static final int STRING = 8;
    private static final int LIST = 9;
    private static final int COMPOUND = 10;
    private static final int INT_ARRAY = 11;
    private static final int LONG_ARRAY = 12;

    private NbtText() {}

    /** Reads one nameless root tag and returns its flattened text. */
    static String read(DataInputStream in) throws IOException {
        int type = in.readUnsignedByte();
        return flatten(readPayload(in, type), false);
    }

    /**
     * Like {@link #read}, and keeping the plain strings of a list that also holds compounds, which
     * the wire format wraps under the empty key. {@link #read} drops them; the scripts written
     * against it assert the text it yields, so it stays as it is.
     */
    static String readWhole(DataInputStream in) throws IOException {
        int type = in.readUnsignedByte();
        return flatten(readPayload(in, type), true);
    }

    /** A decoded value: a String, a List of values, or a Compound. */
    private record Compound(java.util.Map<String, Object> entries) {}

    private static Object readPayload(DataInputStream in, int type) throws IOException {
        switch (type) {
            case BYTE -> in.skipNBytes(1);
            case SHORT -> in.skipNBytes(2);
            case INT, FLOAT -> in.skipNBytes(4);
            case LONG, DOUBLE -> in.skipNBytes(8);
            case BYTE_ARRAY -> in.skipNBytes(in.readInt());
            case INT_ARRAY -> in.skipNBytes(4L * in.readInt());
            case LONG_ARRAY -> in.skipNBytes(8L * in.readInt());
            case STRING -> {
                return in.readUTF();
            }
            case LIST -> {
                int elementType = in.readUnsignedByte();
                int count = in.readInt();
                java.util.List<Object> list = new java.util.ArrayList<>();
                for (int i = 0; i < count; i++) {
                    list.add(readPayload(in, elementType));
                }
                return list;
            }
            case COMPOUND -> {
                java.util.Map<String, Object> entries = new java.util.LinkedHashMap<>();
                while (true) {
                    int entryType = in.readUnsignedByte();
                    if (entryType == END) {
                        return new Compound(entries);
                    }
                    String name = in.readUTF();
                    entries.put(name, readPayload(in, entryType));
                }
            }
            default -> throw new IOException("Unknown NBT tag type " + type);
        }
        return null;
    }

    private static String flatten(Object value, boolean whole) {
        if (value instanceof String text) {
            return text;
        }
        if (value instanceof java.util.List<?> list) {
            StringBuilder text = new StringBuilder();
            list.forEach(element -> text.append(flatten(element, whole)));
            return text.toString();
        }
        if (value instanceof Compound compound) {
            StringBuilder text = new StringBuilder();
            Object plain = compound.entries().get("text");
            Object translate = compound.entries().get("translate");
            if (plain != null) {
                text.append(flatten(plain, whole));
            } else if (whole && compound.entries().containsKey("")) {
                text.append(flatten(compound.entries().get(""), whole));
            } else if (translate != null) {
                // The key stands in for the translated text; its arguments follow.
                text.append('<').append(flatten(translate, whole));
                Object with = compound.entries().get("with");
                if (with instanceof java.util.List<?> arguments) {
                    arguments.forEach(
                            argument -> text.append(' ').append(flatten(argument, whole)));
                }
                text.append('>');
            }
            Object extra = compound.entries().get("extra");
            if (extra != null) {
                text.append(flatten(extra, whole));
            }
            return text.toString();
        }
        return "";
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The uncompressed binary NBT of one root compound (type byte, empty name, payload), which is the
 * form of {@code PersistentDataContainer#serializeToBytes} (ADR-048), over the {@link Snbt} tree.
 */
final class NbtBytes {

    private static final int MAX_DEPTH = 512;

    private NbtBytes() {}

    static byte[] write(Map<String, Object> compound) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(10);
            out.writeUTF("");
            payload(out, compound);
        }
        return bytes.toByteArray();
    }

    static Map<String, Object> read(byte[] bytes) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
        if (in.readByte() != 10) {
            throw new IOException("Not a compound tag");
        }
        in.readUTF();
        return compound(in, 0);
    }

    private static int typeOf(Object value) throws IOException {
        if (value instanceof Byte) {
            return 1;
        }
        if (value instanceof Short) {
            return 2;
        }
        if (value instanceof Integer) {
            return 3;
        }
        if (value instanceof Long) {
            return 4;
        }
        if (value instanceof Float) {
            return 5;
        }
        if (value instanceof Double) {
            return 6;
        }
        if (value instanceof byte[]) {
            return 7;
        }
        if (value instanceof String) {
            return 8;
        }
        if (value instanceof List<?>) {
            return 9;
        }
        if (value instanceof Map<?, ?>) {
            return 10;
        }
        if (value instanceof int[]) {
            return 11;
        }
        if (value instanceof long[]) {
            return 12;
        }
        throw new IOException("Not an NBT value: " + value);
    }

    @SuppressWarnings("unchecked")
    private static void payload(DataOutput out, Object value) throws IOException {
        switch (typeOf(value)) {
            case 1 -> out.writeByte((Byte) value);
            case 2 -> out.writeShort((Short) value);
            case 3 -> out.writeInt((Integer) value);
            case 4 -> out.writeLong((Long) value);
            case 5 -> out.writeFloat((Float) value);
            case 6 -> out.writeDouble((Double) value);
            case 7 -> {
                byte[] a = (byte[]) value;
                out.writeInt(a.length);
                out.write(a);
            }
            case 8 -> out.writeUTF((String) value);
            case 9 -> {
                List<?> list = (List<?>) value;
                int type = list.isEmpty() ? 0 : typeOf(list.get(0));
                out.writeByte(type);
                out.writeInt(list.size());
                for (Object element : list) {
                    if (typeOf(element) != type) {
                        throw new IOException("Mixed list");
                    }
                    payload(out, element);
                }
            }
            case 10 -> {
                for (Map.Entry<String, Object> e : ((Map<String, Object>) value).entrySet()) {
                    out.writeByte(typeOf(e.getValue()));
                    out.writeUTF(e.getKey());
                    payload(out, e.getValue());
                }
                out.writeByte(0);
            }
            case 11 -> {
                int[] a = (int[]) value;
                out.writeInt(a.length);
                for (int v : a) {
                    out.writeInt(v);
                }
            }
            default -> {
                long[] a = (long[]) value;
                out.writeInt(a.length);
                for (long v : a) {
                    out.writeLong(v);
                }
            }
        }
    }

    private static Map<String, Object> compound(DataInput in, int depth) throws IOException {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int type = in.readByte(); type != 0; type = in.readByte()) {
            String name = in.readUTF();
            map.put(name, value(in, type, depth + 1));
        }
        return map;
    }

    /** A length from the data, bounded by what the input could still hold. */
    private static int length(DataInputStream in, int elementSize) throws IOException {
        int length = in.readInt();
        if (length < 0 || (long) length * elementSize > in.available()) {
            throw new IOException("Invalid length " + length);
        }
        return length;
    }

    private static Object value(DataInput input, int type, int depth) throws IOException {
        if (depth > MAX_DEPTH) {
            throw new IOException("NBT too deep");
        }
        DataInputStream in = (DataInputStream) input;
        switch (type) {
            case 1:
                return in.readByte();
            case 2:
                return in.readShort();
            case 3:
                return in.readInt();
            case 4:
                return in.readLong();
            case 5:
                return in.readFloat();
            case 6:
                return in.readDouble();
            case 7:
                {
                    byte[] a = new byte[length(in, 1)];
                    in.readFully(a);
                    return a;
                }
            case 8:
                return in.readUTF();
            case 9:
                {
                    int element = in.readByte();
                    int size = length(in, element == 0 ? 0 : 1);
                    if (element == 0 && size > 0) {
                        throw new IOException("Non-empty list without a type");
                    }
                    List<Object> list = new ArrayList<>(size);
                    for (int i = 0; i < size; i++) {
                        list.add(value(in, element, depth + 1));
                    }
                    return list;
                }
            case 10:
                return compound(in, depth);
            case 11:
                {
                    int[] a = new int[length(in, 4)];
                    for (int i = 0; i < a.length; i++) {
                        a[i] = in.readInt();
                    }
                    return a;
                }
            case 12:
                {
                    long[] a = new long[length(in, 8)];
                    for (int i = 0; i < a.length; i++) {
                        a[i] = in.readLong();
                    }
                    return a;
                }
            default:
                throw new IOException("Unknown tag type " + type);
        }
    }
}

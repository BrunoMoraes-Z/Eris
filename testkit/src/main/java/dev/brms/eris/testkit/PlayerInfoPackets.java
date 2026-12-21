// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Reads the two tab-list packets of protocol 767 (Minecraft 1.21.1): {@code Player Info Update}
 * (0x3E) and {@code Player Info Remove} (0x3D). Ids and layout are those of minecraft-data {@code
 * pc/1.21.1/protocol.json}; the layout of the update was also checked against {@code
 * ClientboundPlayerInfoUpdatePacket} of the game. The six update actions of 1.21.1 are, in bit
 * order: add player, initialize chat, update game mode, update listed, update latency, update
 * display name.
 */
final class PlayerInfoPackets {

    static final int INFO_REMOVE = 0x3D;
    static final int INFO_UPDATE = 0x3E;

    private PlayerInfoPackets() {}

    /** One property of an added player. */
    record Property(String name, String value, String signature) {}

    /**
     * One entry of an update.
     *
     * @param properties the properties of an add-player action, empty when the entry had none
     * @param added whether the entry carried the add-player action
     * @param displayName the flattened tab-list display name, or null when the update carried none
     */
    record Entry(
            UUID id, boolean added, String name, List<Property> properties, String displayName) {}

    /** Reads {@code Player Info Update}. */
    static List<Entry> update(byte[] data) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        int actions = in.readUnsignedByte();
        int count = varInt(in);
        List<Entry> entries = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            UUID id = new UUID(in.readLong(), in.readLong());
            boolean added = false;
            String name = null;
            List<Property> properties = new ArrayList<>();
            String displayName = null;
            if ((actions & 1) != 0) {
                added = true;
                name = string(in);
                int size = varInt(in);
                for (int p = 0; p < size; p++) {
                    String propertyName = string(in);
                    String value = string(in);
                    String signature = in.readBoolean() ? string(in) : null;
                    properties.add(new Property(propertyName, value, signature));
                }
            }
            if ((actions & 2) != 0 && in.readBoolean()) {
                in.skipNBytes(16 + 8); // session id, key expiry
                in.skipNBytes(varInt(in)); // public key
                in.skipNBytes(varInt(in)); // key signature
            }
            if ((actions & 4) != 0) {
                varInt(in); // game mode
            }
            if ((actions & 8) != 0) {
                in.readBoolean(); // listed
            }
            if ((actions & 16) != 0) {
                varInt(in); // latency
            }
            if ((actions & 32) != 0 && in.readBoolean()) {
                displayName = NbtText.read(in);
            }
            entries.add(new Entry(id, added, name, properties, displayName));
        }
        return entries;
    }

    /** Reads {@code Player Info Remove}. */
    static List<UUID> remove(byte[] data) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        int count = varInt(in);
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            ids.add(new UUID(in.readLong(), in.readLong()));
        }
        return ids;
    }

    private static int varInt(DataInputStream in) throws IOException {
        int value = 0;
        int shift = 0;
        while (true) {
            int b = in.readUnsignedByte();
            value |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return value;
            }
            shift += 7;
        }
    }

    private static String string(DataInputStream in) throws IOException {
        return new String(in.readNBytes(varInt(in)), StandardCharsets.UTF_8);
    }
}

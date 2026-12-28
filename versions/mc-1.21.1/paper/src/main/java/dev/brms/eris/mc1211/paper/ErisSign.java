// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedSign;
import java.util.AbstractList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.DyeColor;
import org.bukkit.block.sign.Side;
import org.bukkit.block.sign.SignSide;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;

/**
 * A sign state (M4): both sides' lines, colour and glowing, and the waxed flag, over the tags of
 * the sign block entity ({@link EntityData}). Only the lines a plugin sets are encoded again; the
 * others go back as they were read. Legacy accessors use the section sign. Known differences from
 * Paper: the allowed editor is always absent and {@code getTargetSide} answers the front.
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"})
public final class ErisSign extends UnsupportedSign {

    private static final LegacyComponentSerializer LEGACY =
            LegacyComponentSerializer.legacySection();
    private static final String WAXED = "is_waxed";

    private final SignSide frontSide = new Face("front_text");
    private final SignSide backSide = new Face("back_text");

    private final StateData pluginData;

    ErisSign(ErisBlock block, ErisBlockData data, boolean placed, StateData pluginData) {
        super(block, data, placed);
        this.pluginData = pluginData;
    }

    @Override
    public StateData stateData() {
        return pluginData;
    }

    @Override
    public PersistentDataContainer getPersistentDataContainer() {
        return pluginData.container();
    }

    @Override
    public boolean isSnapshot() {
        return !pluginData.isLive();
    }

    private Map<String, Object> view() {
        return pluginData.entity().view();
    }

    private void edit(Consumer<Map<String, Object>> change) {
        pluginData.entity().edit(change);
    }

    /** The saved form of a side nothing was written on. */
    static Map<String, Object> blankSide() {
        Map<String, Object> side = new LinkedHashMap<>();
        side.put(
                "messages",
                new java.util.ArrayList<Object>(List.of("\"\"", "\"\"", "\"\"", "\"\"")));
        side.put("color", "black");
        side.put("has_glowing_text", (byte) 0);
        return side;
    }

    private static void checkLine(int index) {
        if (index < 0 || index > 3) {
            throw new IndexOutOfBoundsException("Sign line " + index + " out of range 0..3");
        }
    }

    @Override
    public List<Component> lines() {
        return frontSide.lines();
    }

    @Override
    public Component line(int index) {
        return frontSide.line(index);
    }

    @Override
    public void line(int index, Component line) {
        frontSide.line(index, line);
    }

    @Override
    public String[] getLines() {
        return frontSide.getLines();
    }

    @Override
    public String getLine(int index) {
        return frontSide.getLine(index);
    }

    @Override
    public void setLine(int index, String line) {
        frontSide.setLine(index, line);
    }

    @Override
    public boolean isEditable() {
        return !isWaxed();
    }

    @Override
    public void setEditable(boolean editable) {
        setWaxed(!editable);
    }

    @Override
    public boolean isWaxed() {
        return EntityData.number(view(), WAXED, 0) != 0;
    }

    @Override
    public void setWaxed(boolean waxed) {
        edit(tags -> tags.put(WAXED, (byte) (waxed ? 1 : 0)));
    }

    @Override
    public boolean isGlowingText() {
        return frontSide.isGlowingText();
    }

    @Override
    public void setGlowingText(boolean glowing) {
        frontSide.setGlowingText(glowing);
    }

    @Override
    public DyeColor getColor() {
        return frontSide.getColor();
    }

    @Override
    public void setColor(DyeColor color) {
        frontSide.setColor(color);
    }

    @Override
    public SignSide getSide(Side side) {
        if (side == null) {
            throw new IllegalArgumentException("side == null");
        }
        return side == Side.FRONT ? frontSide : backSide;
    }

    @Override
    public SignSide getTargetSide(Player player) {
        return frontSide;
    }

    @Override
    public Player getAllowedEditor() {
        return null;
    }

    @Override
    public UUID getAllowedEditorUniqueId() {
        return null;
    }

    @Override
    public Side getInteractableSideFor(double x, double z) {
        return Side.FRONT;
    }

    /** One side of the sign. */
    private final class Face extends dev.brms.eris.mc1211.paper.generated.UnsupportedSignSide {

        private final String key;

        Face(String key) {
            this.key = key;
        }

        private Map<String, Object> side() {
            Map<String, Object> side = EntityData.map(view().get(key));
            return side == null ? new LinkedHashMap<>() : side;
        }

        private List<Object> messages(Map<String, Object> side) {
            List<Object> messages = EntityData.list(side.get("messages"));
            while (messages.size() < 4) {
                messages.add("\"\"");
            }
            return messages;
        }

        /** A side that was never saved gets the vanilla form with the change. */
        private void change(Consumer<Map<String, Object>> change) {
            edit(tags -> {
                Map<String, Object> side = new LinkedHashMap<>();
                Map<String, Object> old = EntityData.map(tags.get(key));
                if (old != null) {
                    side.putAll(old);
                }
                side.put("messages", messages(side));
                side.putIfAbsent("color", "black");
                side.putIfAbsent("has_glowing_text", (byte) 0);
                change.accept(side);
                tags.put(key, side);
            });
        }

        private Component read(int index) {
            Object json = messages(side()).get(index);
            return GsonComponentSerializer.gson().deserialize((String) json);
        }

        private void write(int index, Component line) {
            String json = GsonComponentSerializer.gson().serialize(line);
            change(side -> {
                List<Object> messages = messages(side);
                messages.set(index, json);
                side.put("messages", messages);
                if (side.get("filtered_messages") != null) {
                    List<Object> filtered = EntityData.list(side.get("filtered_messages"));
                    if (index < filtered.size()) {
                        filtered.set(index, json);
                        side.put("filtered_messages", filtered);
                    }
                }
            });
        }

        /** Backed by the state, as Paper's: setting an element sets the line. */
        @Override
        public List<Component> lines() {
            return new AbstractList<>() {
                @Override
                public Component get(int index) {
                    return Face.this.line(index);
                }

                @Override
                public Component set(int index, Component line) {
                    Component old = Face.this.line(index);
                    Face.this.line(index, line);
                    return old;
                }

                @Override
                public int size() {
                    return 4;
                }
            };
        }

        @Override
        public Component line(int index) {
            checkLine(index);
            return read(index);
        }

        @Override
        public void line(int index, Component line) {
            if (line == null) {
                throw new IllegalArgumentException("Line cannot be null");
            }
            checkLine(index);
            write(index, line);
        }

        @Override
        public String[] getLines() {
            String[] out = new String[4];
            for (int i = 0; i < 4; i++) {
                out[i] = LEGACY.serialize(read(i));
            }
            return out;
        }

        @Override
        public String getLine(int index) {
            checkLine(index);
            return LEGACY.serialize(read(index));
        }

        @Override
        public void setLine(int index, String line) {
            checkLine(index);
            write(index, line == null ? Component.empty() : LEGACY.deserialize(line));
        }

        @Override
        public boolean isGlowingText() {
            return EntityData.number(side(), "has_glowing_text", 0) != 0;
        }

        @Override
        public void setGlowingText(boolean glowing) {
            change(side -> side.put("has_glowing_text", (byte) (glowing ? 1 : 0)));
        }

        @Override
        public DyeColor getColor() {
            return side().get("color") instanceof String name
                    ? DyeColor.valueOf(name.toUpperCase(Locale.ROOT))
                    : DyeColor.BLACK;
        }

        @Override
        public void setColor(DyeColor color) {
            if (color == null) {
                throw new IllegalArgumentException("color");
            }
            change(side -> side.put("color", color.name().toLowerCase(Locale.ROOT)));
        }
    }
}

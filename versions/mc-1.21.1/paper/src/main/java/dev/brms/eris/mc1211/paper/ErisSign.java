// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.SignText;
import dev.brms.eris.mc1211.paper.generated.UnsupportedSign;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.DyeColor;
import org.bukkit.block.sign.Side;
import org.bukkit.block.sign.SignSide;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;

/**
 * A snapshot of a sign (M4): both sides' lines as Adventure components, read from the block entity
 * when {@code getState} ran and written back by {@link #update}. Legacy accessors use the section
 * sign. The persistent data container is that of {@link StateData}. Known differences from Paper:
 * dye colour and glowing text are not tracked (black, not glowing), the allowed editor is always
 * absent, and {@code setWaxed} is kept on the snapshot only.
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"})
public final class ErisSign extends UnsupportedSign {

    private static final LegacyComponentSerializer LEGACY =
            LegacyComponentSerializer.legacySection();

    private final Component[] front = blank();
    private final Component[] back = blank();
    private boolean waxed;
    private final SignSide frontSide = new Face(front);
    private final SignSide backSide = new Face(back);

    private final StateData pluginData;

    ErisSign(ErisBlock block, ErisBlockData data, boolean placed, StateData pluginData) {
        super(block, data, placed);
        this.pluginData = pluginData;
        if (placed) {
            block.bridge().sign(block.getX(), block.getY(), block.getZ()).ifPresent(this::load);
        }
    }

    private static Component[] blank() {
        Component[] lines = new Component[4];
        java.util.Arrays.fill(lines, Component.empty());
        return lines;
    }

    private void load(SignText text) {
        GsonComponentSerializer gson = GsonComponentSerializer.gson();
        for (int i = 0; i < 4; i++) {
            front[i] = gson.deserialize(text.frontJson().get(i));
            back[i] = gson.deserialize(text.backJson().get(i));
        }
        waxed = text.waxed();
    }

    private static List<String> json(Component[] lines) {
        GsonComponentSerializer gson = GsonComponentSerializer.gson();
        List<String> out = new ArrayList<>(4);
        for (Component line : lines) {
            out.add(gson.serialize(line));
        }
        return out;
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

    @Override
    public boolean update(boolean force, boolean applyPhysics) {
        boolean updated = super.update(force, applyPhysics);
        if (updated) {
            writeText();
        }
        return updated;
    }

    /** Writes the lines of both sides to the block, once the block itself was updated. */
    public void writeText() {
        if (isPlaced() && !waxed) {
            ErisBlock block = (ErisBlock) getBlock();
            block.bridge().setSign(getX(), getY(), getZ(), true, json(front));
            block.bridge().setSign(getX(), getY(), getZ(), false, json(back));
        }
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
        return !waxed;
    }

    @Override
    public void setEditable(boolean editable) {
        this.waxed = !editable;
    }

    @Override
    public boolean isWaxed() {
        return waxed;
    }

    @Override
    public void setWaxed(boolean waxed) {
        this.waxed = waxed;
    }

    @Override
    public boolean isGlowingText() {
        return false;
    }

    @Override
    public void setGlowingText(boolean glowing) {}

    @Override
    public DyeColor getColor() {
        return DyeColor.BLACK;
    }

    @Override
    public void setColor(DyeColor color) {}

    @Override
    public SignSide getSide(Side side) {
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
    private static final class Face
            extends dev.brms.eris.mc1211.paper.generated.UnsupportedSignSide {

        private final Component[] lines;

        Face(Component[] lines) {
            this.lines = lines;
        }

        @Override
        public List<Component> lines() {
            return List.of(lines.clone());
        }

        @Override
        public Component line(int index) {
            checkLine(index);
            return lines[index];
        }

        @Override
        public void line(int index, Component line) {
            checkLine(index);
            lines[index] = line == null ? Component.empty() : line;
        }

        @Override
        public String[] getLines() {
            String[] out = new String[4];
            for (int i = 0; i < 4; i++) {
                out[i] = LEGACY.serialize(lines[i]);
            }
            return out;
        }

        @Override
        public String getLine(int index) {
            checkLine(index);
            return LEGACY.serialize(lines[index]);
        }

        @Override
        public void setLine(int index, String line) {
            checkLine(index);
            lines[index] = line == null ? Component.empty() : LEGACY.deserialize(line);
        }

        @Override
        public boolean isGlowingText() {
            return false;
        }

        @Override
        public void setGlowingText(boolean glowing) {}

        @Override
        public DyeColor getColor() {
            return DyeColor.BLACK;
        }

        @Override
        public void setColor(DyeColor color) {}
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockTypeInfo;
import dev.brms.eris.mc1211.paper.generated.UnsupportedBlockData;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.bukkit.Material;
import org.bukkit.block.PistonMoveReaction;
import org.bukkit.block.data.BlockData;

/**
 * A {@code BlockData} over the canonical state string of the game (ADR-022): material, string form,
 * merge and match. A data made from text remembers which properties the text named, because Paper's
 * {@code getAsString(true)}, {@code merge} and {@code matches} work on those.
 *
 * <p>Known differences from Paper: of the property sub-interfaces only {@code Waterlogged} (and the
 * two sign types) exist; an {@code instanceof Directional} or the like is false and those
 * properties are reachable through the string form only.
 */
@SuppressWarnings({"unchecked", "this-escape", "removal", "deprecation"})
public class ErisBlockData extends UnsupportedBlockData implements Cloneable {

    private final ErisServer server;
    private volatile String state;

    /**
     * The properties a data made from a text names, or null when all count. The set itself is never
     * changed; a typed setter drops it, as Paper drops its parsed states.
     */
    private volatile Set<String> explicit;

    protected ErisBlockData(ErisServer server, String state, Set<String> explicit) {
        this.server = server;
        this.state = state;
        this.explicit = explicit;
    }

    /** The value of a property of the state, or {@code null} when the block has none. */
    protected final String property(String name) {
        return properties().get(name);
    }

    /**
     * Sets a property the way the typed setters of Paper's {@code BlockData} do: the data object
     * changes, the world does not until it is applied. An unknown name or value is rejected.
     */
    protected final void setProperty(String name, String value) {
        Map<String, String> values = properties();
        if (!values.containsKey(name)) {
            throw new IllegalArgumentException(blockKey() + " has no property " + name);
        }
        values.put(name, value);
        String composed = compose(blockKey(), values);
        if (server.blocks().data(composed) == null) {
            throw new IllegalArgumentException(value + " is not a value of " + name);
        }
        this.state = composed;
        this.explicit = null;
    }

    /** The canonical state string of the game. */
    public final String state() {
        return state;
    }

    public final String blockKey() {
        return Blocks.keyOf(state);
    }

    private BlockTypeInfo info() {
        return server.blocks().info(blockKey()).orElseThrow();
    }

    /** The property values of the state, sorted by name. */
    final Map<String, String> properties() {
        Map<String, String> values = new TreeMap<>();
        int open = state.indexOf('[');
        if (open >= 0) {
            for (String pair : state.substring(open + 1, state.length() - 1).split(",")) {
                int eq = pair.indexOf('=');
                values.put(pair.substring(0, eq), pair.substring(eq + 1));
            }
        }
        return values;
    }

    private static String compose(String key, Map<String, String> values) {
        if (values.isEmpty()) {
            return key;
        }
        StringBuilder out = new StringBuilder(key).append('[');
        boolean first = true;
        for (Map.Entry<String, String> entry : values.entrySet()) {
            out.append(first ? "" : ",")
                    .append(entry.getKey())
                    .append('=')
                    .append(entry.getValue());
            first = false;
        }
        return out.append(']').toString();
    }

    @Override
    public Material getMaterial() {
        return Blocks.materialOf(blockKey());
    }

    @Override
    public String getAsString() {
        return state;
    }

    @Override
    public String getAsString(boolean hideUnspecified) {
        if (!hideUnspecified || explicit == null) {
            return state;
        }
        Map<String, String> shown = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : properties().entrySet()) {
            if (explicit.contains(entry.getKey())) {
                shown.put(entry.getKey(), entry.getValue());
            }
        }
        return compose(blockKey(), shown);
    }

    @Override
    public BlockData merge(BlockData data) {
        ErisBlockData other = asErisData(data);
        if (!other.blockKey().equals(blockKey())) {
            throw new IllegalArgumentException("States must be of the same type");
        }
        Map<String, String> merged = new TreeMap<>(properties());
        Map<String, String> theirs = other.properties();
        Set<String> names = other.explicit == null ? theirs.keySet() : other.explicit;
        Set<String> kept = new java.util.LinkedHashSet<>();
        if (explicit != null) {
            kept.addAll(explicit);
        }
        for (String name : names) {
            merged.put(name, theirs.get(name));
            kept.add(name);
        }
        return server.objects()
                .blockData(compose(blockKey(), merged), explicit == null ? null : kept);
    }

    @Override
    public boolean matches(BlockData data) {
        if (!(data instanceof ErisBlockData other) || !other.blockKey().equals(blockKey())) {
            return false;
        }
        Map<String, String> ours = properties();
        Map<String, String> theirs = other.properties();
        Set<String> names = other.explicit == null ? theirs.keySet() : other.explicit;
        for (String name : names) {
            if (!theirs.get(name).equals(ours.get(name))) {
                return false;
            }
        }
        return true;
    }

    @Override
    public BlockData clone() {
        return server.objects().blockData(state, explicit);
    }

    /**
     * A copy that names no property: what a block state stores and hands out, as Paper, where it
     * holds the game state and nothing about the text it came from.
     */
    final ErisBlockData unspecified() {
        return server.objects().blockData(state, null);
    }

    @Override
    public PistonMoveReaction getPistonMoveReaction() {
        return server.blocks().pistonReaction(state);
    }

    @Override
    public boolean isOccluding() {
        return info().occluding();
    }

    @Override
    public org.bukkit.Material getPlacementMaterial() {
        return info().itemKey() == null ? Material.AIR : Blocks.materialOf(info().itemKey());
    }

    @Override
    public float getDestroySpeed(org.bukkit.inventory.ItemStack tool, boolean considerEnchants) {
        return info().hardness();
    }

    /** Any Bukkit data as an Eris one. */
    static ErisBlockData asErisData(BlockData data) {
        if (data instanceof ErisBlockData eris) {
            return eris;
        }
        throw new IllegalArgumentException("Not a block data of this server: " + data);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ErisBlockData data && data.state.equals(state);
    }

    @Override
    public int hashCode() {
        return state.hashCode();
    }

    @Override
    public String toString() {
        return "CraftBlockData{" + state + "}";
    }
}

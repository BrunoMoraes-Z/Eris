// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.block.data;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.brms.eris.mc1211.paper.ErisBlockData;
import dev.brms.eris.mc1211.paper.ErisServer;
import java.util.Set;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;

/**
 * The {@code BlockData} of a server with the CraftBukkit facade (ADR-012, N2). {@link #getState()}
 * is the game's block state, read with the game's own parser from the canonical string the binding
 * holds, so a modded block's properties are understood; {@link #fromData} goes the other way (Paper
 * 1.21.1 build 133: {@code getState()}, {@code fromData(BlockState)}, {@code
 * createData(BlockState)}, {@code newData(Material, String)}, verified with {@code javap}).
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftBlockData extends ErisBlockData {

    /** The last parse and the string it came from, which the typed setters replace. */
    private volatile Parsed parsed;

    private record Parsed(String text, BlockState state) {}

    public CraftBlockData(ErisServer server, String state, Set<String> explicit) {
        super(server, state, explicit);
    }

    /** The game's block state. */
    public BlockState getState() {
        String text = state();
        Parsed cached = parsed;
        if (cached == null || !cached.text().equals(text)) {
            try {
                cached =
                        new Parsed(
                                text,
                                BlockStateParser.parseForBlock(
                                                BuiltInRegistries.BLOCK.asLookup(), text, false)
                                        .blockState());
            } catch (CommandSyntaxException e) {
                throw new IllegalStateException("Not a block state: " + text, e);
            }
            parsed = cached;
        }
        return cached.state();
    }

    /** Block data of a game state. */
    public static CraftBlockData fromData(BlockState state) {
        return createData(state);
    }

    /** Block data of a game state; null in, null out. */
    public static CraftBlockData createData(BlockState state) {
        if (state == null) {
            return null;
        }
        ErisServer server = (ErisServer) Bukkit.getServer();
        return (CraftBlockData) server.blocks().dataOf(BlockStateParser.serialize(state));
    }

    /** Block data of a block type and an optional state text (the signature of build 133). */
    public static CraftBlockData newData(org.bukkit.block.BlockType type, String data) {
        ErisServer server = (ErisServer) Bukkit.getServer();
        BlockData made =
                type == null
                        ? server.createBlockData(data)
                        : (data == null ? type.createBlockData() : type.createBlockData(data));
        return (CraftBlockData) made;
    }

    /** Block data of a material and an optional state text. */
    public static CraftBlockData newData(Material material, String data) {
        ErisServer server = (ErisServer) Bukkit.getServer();
        BlockData made =
                material == null
                        ? server.createBlockData(data)
                        : server.createBlockData(material, data);
        return (CraftBlockData) made;
    }
}

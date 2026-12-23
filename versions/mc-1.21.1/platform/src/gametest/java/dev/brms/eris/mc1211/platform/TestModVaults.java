// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * Stand-in for a mod machine that exposes only the item handler capability: a block without block
 * entity and without container, with a handler at the positions a test names. GameTest source set
 * only.
 */
@EventBusSubscriber(modid = ErisPlatform.MOD_ID)
public final class TestModVaults {

    /** The handler of the lodestone at a position; other lodestones have none. */
    public static final Map<BlockPos, ItemStackHandler> VAULTS = new ConcurrentHashMap<>();

    private TestModVaults() {}

    @SubscribeEvent
    public static void onCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlock(
                Capabilities.ItemHandler.BLOCK,
                (level, pos, state, entity, side) -> level.isClientSide ? null : VAULTS.get(pos),
                Blocks.LODESTONE);
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.mc1211.platform.PluginService;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-019 Amendment A: without plugins the data of a block entity is still loaded, saved and kept
 * from clients, and a block entity without data gets no key. It runs on the server without plugins.
 */
@GameTestHolder(NoPluginAllocationGameTests.NAMESPACE)
@PrefixGameTestTemplate(false)
public final class BlockEntityDataNoPluginGameTests {

    private static final String KEY = "PublicBukkitValues";

    private BlockEntityDataNoPluginGameTests() {}

    @GameTest(template = "empty", batch = "block_entity_data")
    public static void blockDataIsKeptWithoutPlugins(GameTestHelper helper) {
        helper.assertTrue(!PluginService.active(), "plugins run");
        BlockPos pos = new BlockPos(1, 2, 1);
        helper.setBlock(pos.below(), Blocks.STONE);
        helper.setBlock(pos, Blocks.OAK_SIGN);
        SignBlockEntity sign = helper.getBlockEntity(pos);
        var registries = helper.getLevel().registryAccess();
        CompoundTag plain = sign.saveWithFullMetadata(registries);
        helper.assertTrue(!plain.contains(KEY), "saved " + plain);

        CompoundTag values = new CompoundTag();
        values.putInt("a:owner", 1);
        CompoundTag tag = plain.copy();
        tag.put(KEY, values);
        sign.loadWithComponents(tag, registries);
        CompoundTag saved = sign.saveWithFullMetadata(registries);
        helper.assertTrue(values.equals(saved.getCompound(KEY)), "lost: " + saved);
        helper.assertTrue(!sign.getUpdatePacket().getTag().contains(KEY), "sent to clients");

        sign.loadWithComponents(plain, registries);
        helper.assertTrue(plain.equals(sign.saveWithFullMetadata(registries)), "not as before");
        helper.succeed();
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import static dev.brms.eris.mc1211.platform.bridge.EntityDataGameTests.bytes;
import static dev.brms.eris.mc1211.platform.bridge.EntityDataGameTests.parse;

import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.buffer.Unpooled;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;

/**
 * The limits of a head's profile that the plugin binding enforces: the game's codecs refuse a name
 * outside the player name rule, and save but cannot send more than 16 properties.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SkullProfileGameTests {

    private SkullProfileGameTests() {}

    private static ItemSnapshot head(String profile) {
        return new ItemSnapshot(
                "minecraft:player_head", 1, Map.of("minecraft:profile", profile), Set.of(), null);
    }

    private static String properties(int count) {
        StringBuilder out = new StringBuilder("{name:\"Holder\",properties:[");
        for (int i = 0; i < count; i++) {
            out.append(i == 0 ? "" : ",").append("{name:\"p" + i + "\",value:\"v\"}");
        }
        return out.append("]}").toString();
    }

    private static boolean sends(GameTestHelper helper, ItemStack stack) {
        RegistryFriendlyByteBuf buffer =
                new RegistryFriendlyByteBuf(
                        Unpooled.buffer(),
                        helper.getLevel().registryAccess(),
                        ConnectionType.NEOFORGE);
        try {
            ItemStack.STREAM_CODEC.encode(buffer, stack);
            return true;
        } catch (io.netty.handler.codec.EncoderException e) {
            return false;
        } finally {
            buffer.release();
        }
    }

    @GameTest(template = "empty")
    public static void theGameRefusesOtherNamesAndCannotSendSeventeenProperties(
            GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        var codec = bridge.itemCodec();
        for (String name : new String[] {"Two Words", "Jos\u00e9", "x".repeat(17)}) {
            try {
                codec.toStack(head("{name:\"" + name + "\"}"));
                helper.fail("a stack took the name " + name);
            } catch (IllegalArgumentException expected) {
                // No live stack can hold it.
            }
        }
        ItemStack sixteen = codec.toStack(head(properties(16)));
        ItemStack seventeen = codec.toStack(head(properties(17)));
        sixteen.save(helper.getLevel().registryAccess());
        seventeen.save(helper.getLevel().registryAccess());
        helper.assertTrue(sends(helper, sixteen), "16 properties are not sent");
        helper.assertFalse(sends(helper, seventeen), "17 properties are sent");

        // A block write with such a name is dropped by the game, not stored.
        BlockPos relative = new BlockPos(1, 2, 1);
        helper.setBlock(relative.below(), Blocks.STONE);
        helper.setBlock(relative, Blocks.PLAYER_HEAD);
        BlockPos at = helper.absolutePos(relative);
        WorldBridge world =
                bridge.worlds()
                        .byKey(helper.getLevel().dimension().location().toString())
                        .orElseThrow();
        CompoundTag profile = new CompoundTag();
        profile.putString("name", "Two Words");
        CompoundTag skull = new CompoundTag();
        skull.put("profile", profile);
        world.setBlockEntityData(at.getX(), at.getY(), at.getZ(), "minecraft:skull", bytes(skull));
        CompoundTag read =
                parse(world.blockEntityData(at.getX(), at.getY(), at.getZ()).orElseThrow());
        helper.assertFalse(
                read.toString().contains("Two Words"), "the block kept the name " + read);
        helper.getBlockEntity(relative).saveWithFullMetadata(helper.getLevel().registryAccess());
        helper.succeed();
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.mc1211.platform.PluginService;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-051: without plugins no entity gets an origin, so the saved data stays that of official
 * NeoForge. It runs on the server without plugins and arms no hook.
 */
@GameTestHolder(NoPluginAllocationGameTests.NAMESPACE)
@PrefixGameTestTemplate(false)
public final class EntityOriginNoPluginGameTests {

    private EntityOriginNoPluginGameTests() {}

    @GameTest(template = "empty", batch = "entity_origin")
    public static void noOriginIsRecordedWithoutPlugins(GameTestHelper helper) {
        helper.assertTrue(!PluginService.active(), "plugins run");
        Entity pig = EntityType.PIG.create(helper.getLevel());
        pig.moveTo(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 2, 1))));
        helper.getLevel().addFreshEntity(pig);
        CompoundTag saved = pig.saveWithoutId(new CompoundTag());
        helper.assertTrue(
                saved.getAllKeys().stream().noneMatch(key -> key.startsWith("Paper.")),
                "saved " + saved);
        pig.discard();
        helper.succeed();
    }
}

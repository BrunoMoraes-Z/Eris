// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.mc1211.platform.EntityPluginDataCarrier;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** ADR-059 decision 8: without plugins the wrapper slot stays empty. */
@GameTestHolder(NoPluginAllocationGameTests.NAMESPACE)
@PrefixGameTestTemplate(false)
public final class EntityWrapperNoPluginGameTests {

    private EntityWrapperNoPluginGameTests() {}

    @GameTest(template = "empty", batch = "entity_wrapper")
    public static void noEntityHoldsAWrapperWithoutPlugins(GameTestHelper helper) {
        helper.assertTrue(!PluginService.active(), "plugins run");
        helper.assertTrue(
                MixinAudit.isApplied("EntityPluginDataMixin"),
                "EntityPluginDataMixin was not applied");
        Entity pig = EntityType.PIG.create(helper.getLevel());
        pig.moveTo(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 2, 1))));
        helper.getLevel().addFreshEntity(pig);
        Entity copy = EntityType.PIG.create(helper.getLevel());
        copy.restoreFrom(pig);
        helper.assertTrue(((EntityPluginDataCarrier) pig).eris$wrapper() == null, "on the pig");
        helper.assertTrue(((EntityPluginDataCarrier) copy).eris$wrapper() == null, "on the copy");
        pig.discard();
        helper.succeed();
    }
}

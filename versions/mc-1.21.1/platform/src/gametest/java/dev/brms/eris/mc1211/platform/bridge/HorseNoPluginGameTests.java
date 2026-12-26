// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.mc1211.platform.PluginService;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-057 section 8: without plugins a stored maximum domestication has no effect and is kept, and
 * a horse without one gets no key. It runs on the server without plugins and arms no hook.
 */
@GameTestHolder(NoPluginAllocationGameTests.NAMESPACE)
@PrefixGameTestTemplate(false)
public final class HorseNoPluginGameTests {

    private static final String KEY = "Bukkit.MaxDomestication";

    private HorseNoPluginGameTests() {}

    @GameTest(template = "empty", batch = "horse_no_plugins")
    public static void aStoredMaximumHasNoEffectWithoutPlugins(GameTestHelper helper) {
        helper.assertTrue(!PluginService.active(), "plugins run");
        check(helper, EntityType.HORSE, 100);
        check(helper, EntityType.LLAMA, 30);
        helper.succeed();
    }

    private static void check(
            GameTestHelper helper, EntityType<? extends AbstractHorse> type, int own) {
        AbstractHorse horse = type.create(helper.getLevel());
        CompoundTag untouched = horse.saveWithoutId(new CompoundTag());
        helper.assertTrue(!untouched.contains(KEY), "a key on an untouched horse");
        untouched.putInt(KEY, 55);
        horse.load(untouched);
        helper.assertTrue(horse.getMaxTemper() == own, "maximum " + horse.getMaxTemper());
        CompoundTag saved = horse.saveWithoutId(new CompoundTag());
        helper.assertTrue(saved.getInt(KEY) == 55, "lost: " + saved.get(KEY));
    }
}

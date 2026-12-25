// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The statistic names the Paper binding sends over the bridge, checked against the game's
 * registries. The binding lives in the plugin layer, so it is reached by reflection.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class StatisticGameTests {

    private StatisticGameTests() {}

    @GameTest(template = "empty")
    public static void everyStatisticNamesARegisteredStatistic(GameTestHelper helper)
            throws ReflectiveOperationException {
        ClassLoader layer = PluginService.layerLoader();
        Class<?> statistic = Class.forName("org.bukkit.Statistic", true, layer);
        Class<?> keys = Class.forName("dev.brms.eris.mc1211.paper.StatisticKeys", true, layer);
        Method custom = keys.getMethod("custom", statistic);
        Method type = keys.getMethod("type", statistic);
        Method kind = statistic.getMethod("getType");

        Set<ResourceLocation> named = new HashSet<>();
        for (Object value : statistic.getEnumConstants()) {
            String shape = ((Enum<?>) kind.invoke(value)).name();
            if (shape.equals("UNTYPED")) {
                ResourceLocation key =
                        ResourceLocation.withDefaultNamespace((String) custom.invoke(null, value));
                helper.assertTrue(
                        BuiltInRegistries.CUSTOM_STAT.containsKey(key),
                        value + " names no statistic: " + key);
                helper.assertTrue(named.add(key), value + " shares " + key);
            } else if (!shape.equals("ENTITY")) {
                String typeKey = (String) type.invoke(null, value);
                helper.assertTrue(
                        typeKey != null
                                && BuiltInRegistries.STAT_TYPE.containsKey(
                                        ResourceLocation.parse(typeKey)),
                        value + " names no statistic type: " + typeKey);
            }
        }
        // The other direction: no statistic of the game is left without a Bukkit name.
        for (ResourceLocation key : BuiltInRegistries.CUSTOM_STAT.keySet()) {
            helper.assertTrue(
                    !key.getNamespace().equals("minecraft") || named.contains(key),
                    "no Bukkit statistic names " + key);
        }
        helper.succeed();
    }
}

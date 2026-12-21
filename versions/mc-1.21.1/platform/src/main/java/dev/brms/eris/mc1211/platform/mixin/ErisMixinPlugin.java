// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.MixinAudit;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Records every applied Eris Mixin in {@link MixinAudit}; it changes nothing else. */
public final class ErisMixinPlugin implements IMixinConfigPlugin {

    @Override
    public void onLoad(String mixinPackage) {}

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        // The order probes exist only for the GameTests.
        if (mixinClassName.contains("OrderProbe") && !Boolean.getBoolean("eris.test.mixinProbe")) {
            return false;
        }
        // Test-only (the stability track): a comma-separated list of Mixin simple names left out
        // of a run, so the cost of one injection is measured against the same game without it.
        String skipped = System.getProperty("eris.test.skipMixins");
        if (skipped != null && !skipped.isBlank()) {
            String simple = mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1);
            for (String name : skipped.split(",")) {
                if (name.trim().equals(simple)) {
                    return false;
                }
            }
        }
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(
            String targetClassName,
            ClassNode targetClass,
            String mixinClassName,
            IMixinInfo mixinInfo) {}

    @Override
    public void postApply(
            String targetClassName,
            ClassNode targetClass,
            String mixinClassName,
            IMixinInfo mixinInfo) {
        MixinAudit.applied(targetClassName, mixinClassName);
        // The wraps are applied after this call, to the same node: keep it to inspect them later.
        MixinAudit.watch(targetClassName, mixinClassName, targetClass);
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The per-mod Mixins of {@code platform.compat} (ADR-067). They are optional ({@code require = 0}),
 * so a mod update that moves their site does not stop the server; this class is how that does not
 * go unnoticed. When plugins start to listen to block breaks, every target of a loaded mod that did
 * not take its hook is named once in a warning.
 */
public final class CompatAudit {

    private static final Logger LOGGER = LoggerFactory.getLogger("eris");

    /** One hooked class of an optional mod. */
    public record Site(String modId, String mixin, String target) {}

    private static final String CREATE = "com.simibubi.create.content.";
    private static final String ENDERIO = "com.enderio.enderio.";

    public static final List<Site> SITES =
            List.of(
                    new Site(
                            "create",
                            "CreateWrenchPickupMixin",
                            CREATE + "equipment.wrench.WrenchItem"),
                    new Site(
                            "create",
                            "CreateWrenchHandlerMixin",
                            CREATE + "equipment.wrench.WrenchEventHandler"),
                    new Site(
                            "create",
                            "CreateCartAssemblerWrenchMixin",
                            CREATE + "contraptions.mounted.CartAssemblerBlock"),
                    new Site("ae2", "Ae2WrenchMixin", "appeng.hooks.WrenchHook"),
                    new Site(
                            "mekanism",
                            "MekanismDismantleMixin",
                            "mekanism.common.util.WorldUtils"),
                    new Site("powah", "PowahWrenchMixin", "owmii.powah.util.Wrench"),
                    new Site(
                            "refinedstorage",
                            "RefinedStorageDismantleMixin",
                            "com.refinedmods.refinedstorage.common.support.AbstractBaseBlock"),
                    new Site(
                            "enderio",
                            "EnderIoWrenchMixin",
                            ENDERIO + "foundation.block.entity.MachineBlockEntity"),
                    new Site(
                            "enderio",
                            "EnderIoWrenchMixin",
                            ENDERIO + "foundation.block.entity.legacy.LegacyMachineBlockEntity"),
                    new Site(
                            "enderio",
                            "EnderIoWrenchMixin",
                            ENDERIO + "content.machines.capacitor_bank.CapacitorBankBlockEntity"),
                    new Site(
                            "sophisticatedbackpacks",
                            "BackpackPickupMixin",
                            "net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackBlock"));

    /** Part of the name of every handler of that package; Mixin keeps it in the merged name. */
    private static final String HANDLER = "eris$modbreak";

    // The transformed classes, read when asked: MixinExtras writes its calls after postApply.
    private static final Map<String, ClassNode> TRANSFORMED = new ConcurrentHashMap<>();
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    private CompatAudit() {}

    /** Called by the config plugin when a Mixin was applied to {@code target}. */
    public static void transformed(String target, ClassNode node) {
        TRANSFORMED.put(target, node);
    }

    /** Whether a method of the loaded class {@code target} calls a handler of this package. */
    public static boolean isHooked(String target) {
        ClassNode node = TRANSFORMED.get(target);
        if (node == null) {
            return false;
        }
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.name.contains(HANDLER)) {
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean loaded(String modId) {
        return LoadingModList.get().getModFileById(modId) != null;
    }

    /** Server thread, when the first plugin starts to listen. Silent for absent mods. */
    static void verify() {
        for (Site site : SITES) {
            if (!loaded(site.modId())) {
                continue;
            }
            try {
                // Transforms the class if nothing loaded it yet; it is not initialised.
                Class.forName(site.target(), false, CompatAudit.class.getClassLoader());
            } catch (Throwable e) {
                // A broken Mixin of the mod or of another one can throw any Error while the class
                // is transformed; none may reach the plugin that subscribed.
                if (e instanceof VirtualMachineError fatal) {
                    throw fatal;
                }
                LOGGER.debug("Eris compat target {} is not loadable", site.target(), e);
            }
            if (!isHooked(site.target()) && WARNED.add(site.target())) {
                LOGGER.warn(
                        "Eris could not hook {} of mod '{}' (another mod version?): plugins are not"
                                + " asked before it takes a block down",
                        site.target(),
                        site.modId());
            }
        }
    }
}

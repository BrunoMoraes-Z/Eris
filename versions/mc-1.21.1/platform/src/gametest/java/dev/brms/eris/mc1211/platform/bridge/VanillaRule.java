// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.PermissionDefault;
import dev.brms.eris.bridge.PermissionNodeSpec;
import dev.brms.eris.bridge.PermissionsBridge;
import dev.brms.eris.bridge.ProviderKind;
import dev.brms.eris.mc1211.platform.command.ErisRootNode;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.gametest.framework.GameTestHelper;

/**
 * Switches ADR-014 Amendment F on or off for the length of one synchronous GameTest body. The
 * GameTest server may hold the permission tree of a real plugin binding, so both ways snapshot
 * every {@code minecraft.command} spec, take them all out and put exactly those back on close.
 */
final class VanillaRule implements AutoCloseable {

    /** The commands everybody may use on Paper. */
    private static final Set<String> EVERYONE = Set.of("help", "me", "msg", "teammsg", "trigger");

    private final GameTestHelper helper;
    private final boolean wasOn;
    private final Set<PermissionNodeSpec> before;

    private VanillaRule(GameTestHelper helper) {
        this.helper = helper;
        this.wasOn = PermissionService.paperDefaults();
        this.before = specs();
        before.forEach(spec -> permissions().unregisterNode(spec.node()));
    }

    /** No tree at all, as on a server without plugins. */
    static VanillaRule off(GameTestHelper helper) {
        return new VanillaRule(helper);
    }

    /** Paper's tree for every vanilla root command of the live dispatcher. */
    static VanillaRule on(GameTestHelper helper) {
        VanillaRule rule = new VanillaRule(helper);
        ErisRootNode root =
                (ErisRootNode)
                        helper.getLevel().getServer().getCommands().getDispatcher().getRoot();
        declare("minecraft.command", PermissionDefault.OP);
        for (String label : root.vanillaLabels()) {
            if (label.equals(root.redirectTarget(label))) {
                declare(
                        "minecraft.command." + label,
                        EVERYONE.contains(label) ? PermissionDefault.TRUE : PermissionDefault.OP);
            }
        }
        return rule;
    }

    static void declare(String name, PermissionDefault value) {
        permissions().registerNode(new PermissionNodeSpec(name, "", value, ProviderKind.PLUGIN));
    }

    private static PermissionsBridge permissions() {
        return PermissionService.permissions();
    }

    private static Set<PermissionNodeSpec> specs() {
        return permissions().nodes().stream()
                .filter(spec ->
                        spec.node().equalsIgnoreCase("minecraft.command")
                                || spec.node().startsWith("minecraft.command."))
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public void close() {
        List.copyOf(specs()).forEach(spec -> permissions().unregisterNode(spec.node()));
        before.forEach(permissions()::registerNode);
        if (PermissionService.paperDefaults() != wasOn || !specs().equals(before)) {
            helper.fail("The vanilla permission specs were not restored");
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.command;

import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import net.minecraft.commands.CommandSourceStack;

/**
 * The root of the substituted dispatcher. Every node inserted below it, at any depth, is converted
 * to an Eris node by {@link OriginRegistry} before the stock merge runs (ADR-014, Amendment A.8.7).
 */
public final class ErisRootNode extends RootCommandNode<CommandSourceStack> implements ErisNode {

    private final OriginRegistry origins = new OriginRegistry(this);

    @Override
    public String path() {
        return "";
    }

    @Override
    public String permissionNode() {
        return NodeNames.PREFIX.substring(0, NodeNames.PREFIX.length() - 1);
    }

    @Override
    public OriginRegistry origins() {
        return origins;
    }

    @Override
    public void addChild(CommandNode<CommandSourceStack> node) {
        origins.insert(this, node, super::addChild);
    }
}

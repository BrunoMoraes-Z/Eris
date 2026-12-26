// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.command;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.commands.CommandSourceStack;

/**
 * The root of the substituted dispatcher. Every node inserted below it, at any depth, is converted
 * to an Eris node by {@link OriginRegistry} before the stock merge runs (ADR-014, Amendment A.8.7).
 *
 * <p>It also owns the two things the same-name command policy needs (ADR-023):
 *
 * <ul>
 *   <li>The origin of a root label. {@link #seal} runs once, just before {@code
 *       RegisterCommandsEvent} fires, so every label present then was registered by Minecraft
 *       itself; anything added later (mods, NeoForge, plugins) is not vanilla. A vanilla label that
 *       a mod later extends or merges into counts as a mod's ({@link #touched}), so a plugin never
 *       hides the subcommands a mod added to it.
 *   <li>An overlay: a view that shows a plugin node in place of a root child, plus extra labels
 *       such as {@code minecraft:gamemode}. Brigadier cannot remove a node and reflection on it is
 *       not allowed, so the overlaid node is never touched: {@link #getChild}, {@link #getChildren}
 *       and {@link #getRelevantNodes} answer from the overlay first, and dropping the overlay
 *       brings the original back intact. With an empty overlay each of them is one volatile read
 *       and the stock call.
 * </ul>
 */
public final class ErisRootNode extends RootCommandNode<CommandSourceStack> implements ErisNode {

    /** Who registered a root label. */
    public enum Owner {
        /** No such child. */
        NONE,
        /** Registered by Minecraft itself, untouched by any mod. */
        VANILLA,
        /** Registered by a mod or by NeoForge, or a vanilla label that a mod extended. */
        MOD
    }

    private final OriginRegistry origins = new OriginRegistry(this);
    private final Set<String> touched = ConcurrentHashMap.newKeySet();
    private volatile Set<String> sealed;
    private volatile Map<String, CommandNode<CommandSourceStack>> overlay = Map.of();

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

    // ---- origin ------------------------------------------------------------------------------

    /** Records the current labels as vanilla's. Called once, before the registration event. */
    public void seal() {
        if (sealed == null) {
            // In registration order, so what is derived from it (ADR-023) lists the same way.
            Set<String> names = new java.util.LinkedHashSet<>();
            for (CommandNode<CommandSourceStack> child : super.getChildren()) {
                names.add(child.getName());
            }
            sealed = Collections.unmodifiableSet(names);
        }
    }

    /** Whether {@link #seal} ran. */
    boolean isSealed() {
        return sealed != null;
    }

    /** Marks the vanilla label {@code label} as extended by a mod; ignored for other labels. */
    void touch(String label) {
        Set<String> vanilla = sealed;
        if (vanilla != null && vanilla.contains(label)) {
            touched.add(label);
        }
    }

    /** The registered child, ignoring the overlay. */
    public CommandNode<CommandSourceStack> rawChild(String label) {
        return super.getChild(label);
    }

    /**
     * The name of the node at the end of the redirect chain of the registered child {@code label}
     * (the label itself when it has no redirect), or {@code null} when no such child exists. The
     * overlay is ignored. Paper's {@code VanillaCommandWrapper#getPermission} reads the same name
     * (ADR-034 Amendment A).
     */
    public String redirectTarget(String label) {
        CommandNode<CommandSourceStack> node = super.getChild(label);
        if (node == null) {
            return null;
        }
        // A chain of redirects ends; the bound only guards against a cycle a mod could build.
        for (int hops = 0; node.getRedirect() != null && hops < 16; hops++) {
            node = node.getRedirect();
        }
        return node.getName();
    }

    /** Who registered {@code label}; an unsealed tree reports every child as a mod's. */
    public Owner ownerOf(String label) {
        if (rawChild(label) == null) {
            return Owner.NONE;
        }
        Set<String> vanilla = sealed;
        if (vanilla != null && vanilla.contains(label) && !touched.contains(label)) {
            return Owner.VANILLA;
        }
        return Owner.MOD;
    }

    /** The labels sealed as vanilla's, in registration order (empty before {@link #seal}). */
    public Set<String> vanillaLabels() {
        Set<String> vanilla = sealed;
        return vanilla == null ? Set.of() : vanilla;
    }

    // ---- overlay -----------------------------------------------------------------------------

    /**
     * Replaces the whole overlay. A key that names a registered child shadows it, any other key is
     * an extra child. The map is copied; pass an empty map to restore the plain tree.
     */
    public void publishOverlay(Map<String, CommandNode<CommandSourceStack>> next) {
        overlay =
                next.isEmpty() ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(next));
    }

    /** The current overlay (immutable). */
    public Map<String, CommandNode<CommandSourceStack>> overlay() {
        return overlay;
    }

    /**
     * Converts the plugin command node {@code stock} to Eris nodes for the overlay, under the
     * plugin's namespace: its permission node is {@code command.<namespace>:<label>}, the same
     * identity the plugin's {@code <namespace>:<label>} way in has, never the node of the command
     * it shadows.
     */
    public CommandNode<CommandSourceStack> pluginNode(
            CommandNode<CommandSourceStack> stock, String namespace) {
        return origins.convertDetached(stock, NodeNames.segment(namespace + ":" + stock.getName()));
    }

    /**
     * The overlay node for a label that stands for the vanilla or mod command {@code target}: Paper
     * registers {@code minecraft:<name>} for every vanilla command the same way (verified in Paper
     * 1.21.1 {@code Commands.<init>}): the command and the requirement come from the end of the
     * redirect chain, and the node redirects there. The permission node is the one of the target,
     * so a rank that gates the vanilla command still gates this way in.
     */
    public ErisLiteralNode alias(String name, CommandNode<CommandSourceStack> target) {
        CommandNode<CommandSourceStack> end = target;
        while (end.getRedirect() != null) {
            end = end.getRedirect();
        }
        String permission =
                end instanceof ErisNode eris
                        ? eris.permissionNode()
                        : NodeNames.PREFIX + NodeNames.segment(end.getName());
        ErisLiteralNode literal = end instanceof ErisLiteralNode eris ? eris : null;
        return new ErisLiteralNode(
                origins,
                NodeNames.segment(name),
                name,
                end.getCommand(),
                end.getRequirement(),
                end,
                null,
                false,
                permission,
                literal == null ? null : literal.rootLabel(),
                literal != null && literal.rootChild(),
                literal != null && literal.bare(),
                end);
    }

    /**
     * Every node below the root: the registered children and the overlay nodes. The census and the
     * permission node list walk this, so a command shadowed by a plugin keeps its subtree in them.
     */
    public Collection<CommandNode<CommandSourceStack>> allChildren() {
        Map<String, CommandNode<CommandSourceStack>> view = overlay;
        if (view.isEmpty()) {
            return super.getChildren();
        }
        List<CommandNode<CommandSourceStack>> all = new ArrayList<>(super.getChildren());
        all.addAll(view.values());
        return all;
    }

    @Override
    public CommandNode<CommandSourceStack> getChild(String name) {
        Map<String, CommandNode<CommandSourceStack>> view = overlay;
        if (view.isEmpty()) {
            return super.getChild(name);
        }
        CommandNode<CommandSourceStack> over = view.get(name);
        return over != null ? over : super.getChild(name);
    }

    @Override
    public Collection<CommandNode<CommandSourceStack>> getChildren() {
        Map<String, CommandNode<CommandSourceStack>> view = overlay;
        if (view.isEmpty()) {
            return super.getChildren();
        }
        List<CommandNode<CommandSourceStack>> merged = new ArrayList<>();
        for (CommandNode<CommandSourceStack> child : super.getChildren()) {
            CommandNode<CommandSourceStack> over = view.get(child.getName());
            merged.add(over != null ? over : child);
        }
        for (Map.Entry<String, CommandNode<CommandSourceStack>> entry : view.entrySet()) {
            if (super.getChild(entry.getKey()) == null) {
                merged.add(entry.getValue());
            }
        }
        // Stock Brigadier 1.3.10 keeps insertion order (LinkedHashMap), so a shadowed node keeps
        // its place and the extra labels follow.
        return merged;
    }

    @Override
    public Collection<? extends CommandNode<CommandSourceStack>> getRelevantNodes(
            StringReader input) {
        Map<String, CommandNode<CommandSourceStack>> view = overlay;
        if (view.isEmpty()) {
            return super.getRelevantNodes(input);
        }
        // The same word the stock lookup uses: from the cursor to the next space.
        String text = input.getString();
        int start = input.getCursor();
        int end = start;
        while (end < text.length() && text.charAt(end) != ' ') {
            end++;
        }
        CommandNode<CommandSourceStack> over = view.get(text.substring(start, end));
        return over != null ? Collections.singletonList(over) : super.getRelevantNodes(input);
    }
}

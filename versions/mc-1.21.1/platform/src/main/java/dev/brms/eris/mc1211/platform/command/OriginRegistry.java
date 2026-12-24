// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.command;

import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import net.minecraft.commands.CommandSourceStack;

/**
 * Converts stock Brigadier nodes into Eris nodes at insertion and remembers which stock original
 * each Eris node came from (ADR-014, Amendment A.8.7). One registry belongs to one {@link
 * ErisRootNode}, so it dies with the dispatcher on {@code /reload}.
 *
 * <p>Rules (A.8.3, A.8.7.2): only nodes whose class is exactly {@link LiteralCommandNode} or {@link
 * ArgumentCommandNode} are converted, copying command, requirement object, redirect, modifier, fork
 * flag and custom suggestions; any other class is kept and counted. A node reachable by two paths
 * keeps the first name and stays one shared copy, so the DAG shape of a tree survives. An insertion
 * that meets an existing child of the same name is left to the stock merge, which keeps the
 * existing instance and re-enters {@code addChild} for every grandchild, so conversion applies at
 * every depth.
 *
 * <p>Thread-safety: methods are synchronised; the dispatcher is mutated by one thread at a time in
 * practice (after {@code /reload} the new dispatcher is filled on a worker thread).
 */
public final class OriginRegistry {

    /** One recorded original. */
    private static final class Entry {
        final CommandNode<CommandSourceStack> copy;
        CommandNode<CommandSourceStack> parent;

        Entry(CommandNode<CommandSourceStack> copy, CommandNode<CommandSourceStack> parent) {
            this.copy = copy;
            this.parent = parent;
        }
    }

    /**
     * One original to re-offer to its parent in {@link #sync()}: either the original of a
     * conversion (its parent is the {@link Entry}'s) or an original that a same-name merge
     * absorbed. A merged-away original is <em>not</em> a conversion: it must stay a separate
     * subtree if a mod reuses it elsewhere, exactly as in stock Brigadier.
     */
    private static final class Offer {
        final CommandNode<CommandSourceStack> original;
        final Entry entry;
        final CommandNode<CommandSourceStack> mergedParent;

        Offer(
                CommandNode<CommandSourceStack> original,
                Entry entry,
                CommandNode<CommandSourceStack> mergedParent) {
            this.original = original;
            this.entry = entry;
            this.mergedParent = mergedParent;
        }

        CommandNode<CommandSourceStack> parent() {
            return entry != null ? entry.parent : mergedParent;
        }
    }

    /** Result of a census of the final tree. */
    public record Census(
            int nodes,
            int erisNodes,
            Map<String, Integer> foreignByClass,
            int keptRedirects,
            int desyncs) {

        /** Nodes that stayed stock or foreign. */
        public int foreign() {
            return nodes - erisNodes;
        }
    }

    private final ErisRootNode root;
    private final Map<CommandNode<CommandSourceStack>, Entry> entries = new IdentityHashMap<>();
    // The originals in the order they were first recorded. sync() replays them in this order, so
    // the last writer of a command wins exactly as in the stock merges (hash order would not).
    private final List<Offer> order = new ArrayList<>();
    private final Set<CommandNode<CommandSourceStack>> mergedAway =
            Collections.newSetFromMap(new IdentityHashMap<>());
    private int keptRedirects;

    /** The root of the tree these nodes belong to. */
    ErisRootNode root() {
        return root;
    }

    OriginRegistry(ErisRootNode root) {
        this.root = root;
    }

    // ---- insertion -------------------------------------------------------------------------

    /**
     * The body of every Eris {@code addChild}: converts {@code incoming} unless it is already an
     * Eris node, then runs the stock insertion ({@code stockAdd}) so the stock merge semantics stay
     * authoritative.
     */
    synchronized void insert(
            ErisNode parent,
            CommandNode<CommandSourceStack> incoming,
            Consumer<CommandNode<CommandSourceStack>> stockAdd) {
        if (incoming instanceof ErisNode || incoming instanceof RootCommandNode) {
            stockAdd.accept(incoming); // the stock code throws for a root
            return;
        }
        @SuppressWarnings("unchecked")
        CommandNode<CommandSourceStack> parentNode = (CommandNode<CommandSourceStack>) parent;
        // The raw child: an overlay node (ErisRootNode) must never look like an existing child, or
        // a
        // mod's registration would merge into a plugin command instead of the node it shadows.
        CommandNode<CommandSourceStack> existing =
                parent instanceof ErisRootNode eris
                        ? eris.rawChild(incoming.getName())
                        : parentNode.getChild(incoming.getName());
        noteModChange(parent, incoming);
        if (existing != null) {
            // Stock merge: the existing node keeps its identity, takes the incoming command and
            // receives the grandchildren through this override, which converts them.
            // The record only feeds sync(); it never makes the survivor the "copy" of the
            // incoming node, because stock keeps the incoming node as a detached subtree that a
            // mod may reuse (Occultism hangs the node register() returned under its own root).
            if (existing instanceof ErisNode
                    && !entries.containsKey(incoming)
                    && mergedAway.add(incoming)) {
                order.add(new Offer(incoming, null, parentNode));
            }
            stockAdd.accept(incoming);
            return;
        }
        boolean atRoot = parent instanceof ErisRootNode;
        Conversion conversion =
                new Conversion(
                        atRoot ? incoming.getName() : parent.rootLabel(), atRoot ? incoming : null);
        conversion.collectPaths(incoming, NodeNames.child(parent.path(), incoming.getName()));
        CommandNode<CommandSourceStack> converted = conversion.build(incoming, parentNode);
        stockAdd.accept(converted);
    }

    /**
     * After the seal, a node nobody has seen yet that is added at or below a vanilla root label
     * makes that label a mod's: the mod extended it. Offers of known originals (sync) are not
     * changes.
     */
    private void noteModChange(ErisNode parent, CommandNode<CommandSourceStack> incoming) {
        if (!root.isSealed() || entries.containsKey(incoming) || mergedAway.contains(incoming)) {
            return;
        }
        String label = parent instanceof ErisRootNode ? incoming.getName() : parent.rootLabel();
        if (label != null) {
            root.touch(label);
        }
    }

    /**
     * Converts the stock subtree {@code stock} to Eris nodes under the given path without inserting
     * it anywhere, for the overlay of {@link ErisRootNode}. The result is not a child of any
     * parent, so it never takes part in a merge, and {@link #sync} skips it.
     */
    public synchronized CommandNode<CommandSourceStack> convertDetached(
            CommandNode<CommandSourceStack> stock, String path) {
        Conversion conversion = new Conversion(null, null);
        conversion.collectPaths(stock, path);
        return conversion.build(stock, null);
    }

    /**
     * The Eris copy of a stock original that was converted by {@code addChild}, or {@code null}. An
     * original that a same-name merge absorbed has no copy: stock keeps it detached.
     */
    public synchronized CommandNode<CommandSourceStack> copyOf(
            CommandNode<CommandSourceStack> original) {
        Entry entry = entries.get(original);
        return entry == null ? null : entry.copy;
    }

    // ---- resync and census -----------------------------------------------------------------

    /**
     * Re-offers every recorded original to its Eris parent, which by the stock merge converts any
     * child added to the original after its insertion and propagates a command assigned later
     * (A.8.7.4). Idempotent. Returns the number of originals offered.
     */
    public int sync() {
        List<CommandNode<CommandSourceStack>> originals = new ArrayList<>();
        List<CommandNode<CommandSourceStack>> parents = new ArrayList<>();
        synchronized (this) {
            for (Offer offer : order) {
                originals.add(offer.original);
                parents.add(offer.parent());
            }
        }
        int offered = 0;
        for (int i = 0; i < originals.size(); i++) {
            CommandNode<CommandSourceStack> parent = parents.get(i);
            if (parent != null) {
                parent.addChild(originals.get(i)); // the merge converts anything new
                offered++;
            }
        }
        return offered;
    }

    /** Originals that have a child the registry has not seen (a mutation after the last sync). */
    public synchronized int desyncs() {
        int desynced = 0;
        Set<CommandNode<CommandSourceStack>> originals =
                Collections.newSetFromMap(new IdentityHashMap<>());
        originals.addAll(entries.keySet());
        originals.addAll(mergedAway);
        for (CommandNode<CommandSourceStack> original : originals) {
            for (CommandNode<CommandSourceStack> child : original.getChildren()) {
                if (!entries.containsKey(child)
                        && !mergedAway.contains(child)
                        && !(child instanceof ErisNode)) {
                    desynced++;
                    break;
                }
            }
        }
        return desynced;
    }

    /** Walks the final tree once (shared nodes once) and counts what is not an Eris node. */
    public synchronized Census census() {
        Set<CommandNode<CommandSourceStack>> seen =
                Collections.newSetFromMap(new IdentityHashMap<>());
        Map<String, Integer> foreign = new TreeMap<>();
        int[] counts = new int[2];
        walk(root, seen, foreign, counts);
        return new Census(counts[0], counts[1], Map.copyOf(foreign), keptRedirects, desyncs());
    }

    /** The distinct permission node names of the tree, in depth-first order (root excluded). */
    public synchronized java.util.Set<String> permissionNodes() {
        Set<CommandNode<CommandSourceStack>> seen =
                Collections.newSetFromMap(new IdentityHashMap<>());
        java.util.Set<String> names = new java.util.LinkedHashSet<>();
        collectNames(root, seen, names);
        return names;
    }

    private static void collectNames(
            CommandNode<CommandSourceStack> node,
            Set<CommandNode<CommandSourceStack>> seen,
            java.util.Set<String> names) {
        if (!seen.add(node)) {
            return;
        }
        if (node instanceof ErisNode eris && !(node instanceof RootCommandNode)) {
            names.add(eris.permissionNode());
        }
        for (CommandNode<CommandSourceStack> child : childrenOf(node)) {
            collectNames(child, seen, names);
        }
    }

    private static void walk(
            CommandNode<CommandSourceStack> node,
            Set<CommandNode<CommandSourceStack>> seen,
            Map<String, Integer> foreign,
            int[] counts) {
        if (!seen.add(node)) {
            return;
        }
        if (!(node instanceof RootCommandNode)) {
            counts[0]++;
            if (node instanceof ErisNode) {
                counts[1]++;
            } else {
                foreign.merge(node.getClass().getName(), 1, Integer::sum);
            }
        }
        for (CommandNode<CommandSourceStack> child : childrenOf(node)) {
            walk(child, seen, foreign, counts);
        }
    }

    /** The children for a walk of the whole tree: below the root this includes the overlay. */
    private static java.util.Collection<CommandNode<CommandSourceStack>> childrenOf(
            CommandNode<CommandSourceStack> node) {
        return node instanceof ErisRootNode root ? root.allChildren() : node.getChildren();
    }

    // ---- conversion ------------------------------------------------------------------------

    private static boolean convertible(CommandNode<CommandSourceStack> node) {
        Class<?> type = node.getClass();
        return type == LiteralCommandNode.class || type == ArgumentCommandNode.class;
    }

    /** The state of one top-level conversion of an inserted subtree. */
    private final class Conversion {
        private final Map<CommandNode<CommandSourceStack>, String> paths = new IdentityHashMap<>();
        private final Set<CommandNode<CommandSourceStack>> inProgress =
                Collections.newSetFromMap(new IdentityHashMap<>());

        /** Copies created by this conversion whose children are not attached yet. */
        private final Set<CommandNode<CommandSourceStack>> pending =
                Collections.newSetFromMap(new IdentityHashMap<>());

        private final String rootLabel;

        /** The node that becomes a child of the root, or {@code null}. */
        private final CommandNode<CommandSourceStack> rootChild;

        Conversion(String rootLabel, CommandNode<CommandSourceStack> rootChild) {
            this.rootLabel = rootLabel;
            this.rootChild = rootChild;
        }

        /** First path wins: depth-first order, nodes already converted or foreign are skipped. */
        void collectPaths(CommandNode<CommandSourceStack> node, String path) {
            if (node instanceof ErisNode
                    || entries.containsKey(node)
                    || !convertible(node)
                    || paths.containsKey(node)) {
                return;
            }
            paths.put(node, path);
            for (CommandNode<CommandSourceStack> child : node.getChildren()) {
                collectPaths(child, NodeNames.child(path, child.getName()));
            }
        }

        /** The copy of {@code node} with its converted subtree attached below it. */
        CommandNode<CommandSourceStack> build(
                CommandNode<CommandSourceStack> node, CommandNode<CommandSourceStack> parent) {
            CommandNode<CommandSourceStack> copy = copyOf(node);
            Entry entry = entries.get(node);
            if (entry != null && entry.parent == null) {
                entry.parent = parent;
            }
            if (pending.remove(node)) {
                for (CommandNode<CommandSourceStack> child : node.getChildren()) {
                    // The child copy is an Eris node (or a kept foreign node): attaching it
                    // re-enters addChild only for the foreign case, which is a plain insert.
                    CommandNode<CommandSourceStack> childCopy = build(child, copy);
                    copy.addChild(childCopy);
                }
            }
            return copy;
        }

        private CommandNode<CommandSourceStack> copyOf(CommandNode<CommandSourceStack> node) {
            if (node instanceof ErisNode) {
                return node;
            }
            Entry known = entries.get(node);
            if (known != null) {
                return known.copy;
            }
            if (!convertible(node)) {
                return node;
            }
            inProgress.add(node);
            CommandNode<CommandSourceStack> target = node.getRedirect();
            CommandNode<CommandSourceStack> redirect = target == null ? null : redirectOf(target);
            String path = paths.get(node);
            CommandNode<CommandSourceStack> copy = create(node, path, redirect);
            Entry created = new Entry(copy, null);
            entries.put(node, created);
            order.add(new Offer(node, created, null));
            pending.add(node);
            inProgress.remove(node);
            return copy;
        }

        private CommandNode<CommandSourceStack> redirectOf(CommandNode<CommandSourceStack> target) {
            if (target instanceof ErisNode) {
                return target;
            }
            Entry known = entries.get(target);
            if (known != null) {
                return known.copy;
            }
            if (paths.containsKey(target) && !inProgress.contains(target)) {
                return copyOf(target);
            }
            keptRedirects++; // outside the tree, or a redirect cycle: keep the stock target
            return target;
        }

        private CommandNode<CommandSourceStack> create(
                CommandNode<CommandSourceStack> node,
                String path,
                CommandNode<CommandSourceStack> redirect) {
            if (node instanceof LiteralCommandNode<CommandSourceStack> literal) {
                return new ErisLiteralNode(
                        OriginRegistry.this,
                        path,
                        literal.getLiteral(),
                        literal.getCommand(),
                        literal.getRequirement(),
                        redirect,
                        literal.getRedirectModifier(),
                        literal.isFork(),
                        rootLabel,
                        literal == rootChild);
            }
            return argument((ArgumentCommandNode<CommandSourceStack, ?>) node, path, redirect);
        }

        private <T> CommandNode<CommandSourceStack> argument(
                ArgumentCommandNode<CommandSourceStack, T> node,
                String path,
                CommandNode<CommandSourceStack> redirect) {
            return new ErisArgumentNode<>(
                    OriginRegistry.this,
                    path,
                    node.getName(),
                    node.getType(),
                    node.getCommand(),
                    node.getRequirement(),
                    redirect,
                    node.getRedirectModifier(),
                    node.isFork(),
                    node.getCustomSuggestions(),
                    rootLabel);
        }
    }
}

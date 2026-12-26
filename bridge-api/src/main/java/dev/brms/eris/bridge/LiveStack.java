// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * One game stack object, wherever the game keeps it (ADR-049). It is not tied to a slot: the game
 * may move the object or put another one where it was, and this keeps standing for the same object.
 * Only the platform holds the object; nothing here exposes it.
 *
 * <p>Equality: two instances are equal when both stand for the same object, never because the two
 * objects have equal content. Which object an instance stands for changes when {@link #set} changes
 * the item type and on {@link #detach}, and {@link #equals} and {@link #hashCode} change with it,
 * so an instance must not be used as a hash key across those calls: search with {@link #equals}.
 * Where a container only adapts another storage, each instance has a copy of its own and equals
 * only itself.
 *
 * <p>Threads: the three reads work on any thread and may race with the tick. The writes belong to
 * the server thread and throw {@link IllegalStateException} ({@code Asynchronous item write!})
 * elsewhere, also for a stack that is in no slot any more, because the platform cannot know who
 * else holds the object. Only a detached stack is private and may be written on any thread. A stack
 * of a plugin-made container may be written on any thread too (ADR-009 Amendment E), also after the
 * game moved the object out of that container; this is Paper's race, left to the plugin. For such a
 * stack, a change of count and a {@link #set} with the same item type change the object only: the
 * container is not told and the slot is not written. A {@code set} with another item type has to
 * replace the object in the slot; it checks that the slot still holds it and then writes, so a click
 * between the two can duplicate or lose the item.
 */
public interface LiveStack {

    /**
     * The registry key of the stack's item; {@link ItemSnapshot#EMPTY_KEY} when the stack is empty.
     * Reads no component.
     */
    @AnyThread
    String typeKey();

    /** The stack size, 0 when the stack is empty. Reads no component. */
    @AnyThread
    int count();

    /** A copy of the stack as it is now; an empty snapshot when empty, never {@code null}. */
    @AnyThread
    ItemSnapshot get();

    /**
     * Changes the count only, in place, without reading or writing a component. 0 or less empties
     * the stack; the object keeps its item and components, so a later positive count brings it
     * back. While the slot it was taken from still holds the object, its container is told and may
     * lower the count or refuse. Unless detached, the platform also limits the count to what the
     * game can save or the container declares, but never below the count the stack has now.
     */
    @MainThread
    void setCount(int count);

    /**
     * Makes the stack equal to {@code stack}, with the lossless rule of {@link ItemSnapshot}. With
     * the same item type the object changes in place, whether it is in a slot or not; an emptied
     * object still has its item, although {@link #typeKey} answers the empty key. The item of a
     * game object cannot change, so with another type this instance stands for a new object from
     * then on; the new object takes the old one's place only if the slot it was taken from still
     * holds the old one, and other instances keep the old object. An empty {@code stack} is the
     * same as {@code setCount(0)}: it does empty the slot. Bukkit's {@code setType(AIR)} must not,
     * so the binding lets go of this instance instead of calling it.
     */
    @MainThread
    void set(ItemSnapshot stack);

    /**
     * From now on this instance stands for a private copy of the stack: no write through it reaches
     * a slot or anybody else's object, and it may be written on any thread. A second call has no
     * further effect.
     */
    @MainThread
    void detach();
}

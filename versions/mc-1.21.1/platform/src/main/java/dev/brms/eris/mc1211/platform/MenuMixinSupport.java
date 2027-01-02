// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.CartographyTableMenu;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.LoomMenu;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Entry of the station menu Mixins into the bridge (ADR-070, tracks A, E and T). Each handler field
 * is null unless a plugin listens to its event, so a server without such plugins pays one volatile
 * read per station change and click. The offers of the enchanting table are deferred like the
 * station results, and have a handler of their own: listening to them changes nothing else.
 *
 * <p>While a player's click runs, the changes of the menu he clicks in are only noted and the event
 * is asked when the game is done with the items: after every {@code quickMoveStack} (so a
 * shift-click that repeats sees the plugin's answer each time) and at the end of the click. Asking
 * from the middle of a take would hand plugins inputs that are half consumed, and a window closed
 * there would give back items the take still counts on.
 *
 * <p>A slot changed outside a click and outside a plugin's own write is a mod's: a recipe viewer
 * takes all the ingredients from the player first and inserts them one by one, and a window closed
 * after the first insert would swallow the rest. Such a change is owed instead, and asked when the
 * server has finished the task it came from, or by the next click on that menu, whichever comes
 * first. Until then the result cannot be picked up. A menu nobody would be asked about ({@link
 * #askable}) is never held. Everything here is server thread state.
 */
public final class MenuMixinSupport {

    /** Implemented by the bridge; never throws. */
    public interface Handler {
        /** Asks the plugins about the result {@code menu} holds now. */
        void prepare(AbstractContainerMenu menu);
    }

    /** A menu a mod may refuse to give a result for (ADR-031): plugins are not asked then. */
    public interface MenuVeto {
        boolean eris$vetoed();

        /** Forgets the last refusal; called before the game computes a result. */
        void eris$resetVeto();
    }

    /** The enchanting table's offers; never throws. */
    public interface OffersHandler {
        /** Asks the plugins about the offers {@code menu} shows now. */
        void offers(EnchantmentMenu menu);
    }

    /** A player enchanting an item; never throws. */
    public interface EnchantHandler {
        /**
         * What the game is to enchant with: {@code list} or another one, empty to take nothing.
         * {@code item} and {@code lapis} are the stacks the game is about to use up; the handler
         * may replace them by the ones the slots hold now.
         */
        List<EnchantmentInstance> enchant(
                EnchantmentMenu menu,
                Player player,
                int button,
                ItemStack[] stacks,
                List<EnchantmentInstance> list);
    }

    /** A player picking a trade in a merchant window; never throws. */
    public interface TradeHandler {
        /**
         * Whether the game may select trade {@code index} and move the payment for it. Asked before
         * anything moves; a refusal has already resent the player's window.
         */
        boolean allows(ServerPlayer player, MerchantMenu menu, int index);
    }

    /** Implemented on the enchanting menu by its Mixin. */
    public interface Bookshelves {
        /** The power of the bookshelves of the last computed offers. */
        int eris$bookshelves();
    }

    /** See {@link #unspent}: a number of items, or the stacks of a crafting grid. */
    public record Unspent(int count, @Nullable List<ItemStack> grid) {}

    /** The click that was running before the current one. */
    public record Scope(@Nullable AbstractContainerMenu menu, boolean pending) {}

    private static volatile Handler handler;
    private static volatile OffersHandler offers;
    private static volatile EnchantHandler enchant;
    private static volatile TradeHandler trade;

    private static AbstractContainerMenu clicking;
    private static boolean pending;
    private static AbstractContainerMenu asking;
    private static final Set<AbstractContainerMenu> owed = new LinkedHashSet<>();
    private static int pluginWrites;

    private MenuMixinSupport() {}

    public static Handler handler() {
        return handler;
    }

    public static void handler(Handler value) {
        handler = value;
    }

    public static OffersHandler offers() {
        return offers;
    }

    public static void offers(OffersHandler value) {
        offers = value;
    }

    public static EnchantHandler enchant() {
        return enchant;
    }

    public static void enchant(EnchantHandler value) {
        enchant = value;
    }

    public static TradeHandler trade() {
        return trade;
    }

    public static void trade(TradeHandler value) {
        trade = value;
    }

    /** Whether clicks have to be followed, for a station result or the offers of a table. */
    public static boolean followsClicks() {
        return handler != null || offers != null;
    }

    /** An enchanting table computed its offers. */
    public static void offered(EnchantmentMenu menu) {
        if (offers != null) {
            slotChange(menu);
        }
    }

    /** A station recomputed (or kept) its result after a slot changed. */
    public static void changed(AbstractContainerMenu menu) {
        if (handler != null) {
            slotChange(menu);
        }
    }

    /**
     * A station computed its result for what the player chose in the window, a name or a recipe:
     * nothing is being moved, so outside a click the plugins are asked at once.
     */
    public static void picked(AbstractContainerMenu menu) {
        if (handler == null || menu == asking) {
            return;
        }
        if (menu == clicking) {
            pending = true;
        } else {
            owed.remove(menu);
            ask(menu);
        }
    }

    private static void slotChange(AbstractContainerMenu menu) {
        if (menu == asking) {
            return; // a handler's own change does not ask again
        }
        if (menu == clicking) {
            pending = true;
        } else if (pluginWrites > 0) {
            owed.remove(menu);
            ask(menu);
        } else {
            owe(menu);
        }
    }

    private static void owe(AbstractContainerMenu menu) {
        MinecraftServer server = serverOf(menu);
        if (server == null || !server.isSameThread()) {
            return; // nobody is asked about such a menu
        }
        boolean first = owed.isEmpty();
        owed.add(menu);
        if (first) {
            server.tell(new TickTask(server.getTickCount(), MenuMixinSupport::settle));
        }
    }

    /** The server of the real player who has {@code menu}, or null. */
    @Nullable
    private static MinecraftServer serverOf(AbstractContainerMenu menu) {
        ServerPlayer player = realViewer(menu);
        return player == null ? null : player.server;
    }

    /** The connected player, not a fake one, whose inventory {@code menu} shows, or null. */
    @Nullable
    private static ServerPlayer realViewer(AbstractContainerMenu menu) {
        for (Slot slot : menu.slots) {
            if (slot.container instanceof Inventory inventory) {
                return inventory.player instanceof ServerPlayer player
                                && !(player instanceof FakePlayer)
                                && !player.hasDisconnected()
                        ? player
                        : null;
            }
        }
        return null;
    }

    /**
     * Whether plugins would be asked about {@code menu} now: a real player's open window, or his
     * own screen, which is asked about also while another window is open. A change is noted for a
     * window not open yet too, which may be opened before the server task.
     */
    public static boolean askable(AbstractContainerMenu menu) {
        ServerPlayer player = realViewer(menu);
        return player != null
                && (menu.getClass() == InventoryMenu.class || player.containerMenu == menu);
    }

    /** Asks about every owed change; the game tests call it where the server task would. */
    public static void settle() {
        List<AbstractContainerMenu> due = new ArrayList<>(owed);
        owed.clear();
        due.forEach(MenuMixinSupport::ask);
    }

    /** Around a write of the plugin API: a plugin sees its own write answered at once. */
    public static void beginPluginWrite() {
        pluginWrites++;
    }

    public static void endPluginWrite() {
        pluginWrites--;
    }

    /** Whether {@code slot} is the result of a menu whose plugins have not been asked yet. */
    public static boolean owed(Slot slot) {
        if (owed.isEmpty()) {
            return false;
        }
        for (AbstractContainerMenu menu : owed) {
            int result = resultSlot(menu);
            if (result >= 0 && menu.getSlot(result) == slot && askable(menu)) {
                return true;
            }
        }
        return false;
    }

    public static Scope enter(AbstractContainerMenu menu) {
        Scope outer = new Scope(clicking, pending);
        clicking = menu;
        // What a mod changed before this click is asked before the game acts on it.
        pending = owed.remove(menu);
        return outer;
    }

    public static void leave(Scope outer) {
        clicking = outer.menu();
        pending = outer.pending();
    }

    /**
     * Whether {@code slot} is the result slot of the clicked menu while the plugins have not been
     * asked about its latest change. Nothing may be taken from it then.
     */
    public static boolean unasked(AbstractContainerMenu menu, Slot slot) {
        return handler != null
                && pending
                && menu == clicking
                && slot.index == resultSlot(menu)
                && askable(menu);
    }

    /** The result slot of a vanilla station that is asked about, or -1. */
    public static int resultSlot(AbstractContainerMenu menu) {
        Class<?> type = menu.getClass();
        if (crafting(menu)) {
            return 0;
        } else if (type == AnvilMenu.class
                || type == GrindstoneMenu.class
                || type == CartographyTableMenu.class) {
            return 2;
        } else if (type == SmithingMenu.class || type == LoomMenu.class) {
            return 3;
        }
        return type == StonecutterMenu.class ? 1 : -1;
    }

    /** Whether {@code menu} is the crafting table or the player's own screen (track X). */
    public static boolean crafting(AbstractContainerMenu menu) {
        Class<?> type = menu.getClass();
        return type == CraftingMenu.class || type == InventoryMenu.class;
    }

    /** The first input slot of an asked menu. */
    public static int firstInput(AbstractContainerMenu menu) {
        return crafting(menu) ? 1 : 0;
    }

    /** The slot after the last input slot of an asked menu. */
    public static int endOfInputs(AbstractContainerMenu menu) {
        if (menu.getClass() == CraftingMenu.class) {
            return 10;
        }
        return menu.getClass() == InventoryMenu.class ? 5 : resultSlot(menu);
    }

    /**
     * What a shift-click on {@code slot} has left to use up: the inputs for the result slot, else
     * the stack of the slot; null where nobody is asked. A shift-click that repeats must use some
     * of it each time the plugins were asked, or a handler that puts things back keeps it going
     * forever. A crafting grid is compared stack by stack: a recipe that leaves a bucket or a tool
     * behind uses something up without lowering the number of items.
     */
    @Nullable
    public static Unspent unspent(AbstractContainerMenu menu, int slot) {
        if (menu.getClass() == EnchantmentMenu.class) {
            return offers == null
                    ? null
                    : new Unspent(menu.getSlot(slot).getItem().getCount(), null);
        }
        int result = resultSlot(menu);
        if (handler == null || result < 0) {
            return null;
        }
        if (slot != result) {
            return new Unspent(menu.getSlot(slot).getItem().getCount(), null);
        }
        if (crafting(menu)) {
            List<ItemStack> grid = new ArrayList<>();
            for (int i = firstInput(menu); i < endOfInputs(menu); i++) {
                grid.add(menu.getSlot(i).getItem().copy());
            }
            return new Unspent(0, grid);
        }
        int inputs = 0;
        for (int i = 0; i < result; i++) {
            inputs += menu.getSlot(i).getItem().getCount();
        }
        return new Unspent(inputs, null);
    }

    /** Whether the move that {@code before} was taken before used nothing up. */
    public static boolean nothingUsed(Unspent before, AbstractContainerMenu menu, int slot) {
        Unspent now = unspent(menu, slot);
        if (now == null) {
            return false;
        }
        if (before.grid() == null) {
            return now.count() >= before.count();
        }
        for (int i = 0; i < before.grid().size(); i++) {
            if (!ItemStack.matches(before.grid().get(i), now.grid().get(i))) {
                return false;
            }
        }
        return true;
    }

    /** Asks about a noted change of {@code menu}; true when it asked. */
    public static boolean flush(AbstractContainerMenu menu) {
        if (!followsClicks() || menu != clicking || !pending) {
            return false;
        }
        pending = false;
        ask(menu);
        return true;
    }

    private static void ask(AbstractContainerMenu menu) {
        AbstractContainerMenu outer = asking;
        asking = menu;
        try {
            if (menu instanceof EnchantmentMenu table) {
                OffersHandler current = offers;
                if (current != null) {
                    current.offers(table);
                }
            } else {
                Handler current = handler;
                if (current != null) {
                    current.prepare(menu);
                }
            }
        } finally {
            asking = outer;
        }
    }

    /**
     * Whether a change of the cartography table's result container is ignored: the game would
     * compute its own result over the one the plugins gave. Paper removed that call altogether.
     */
    public static boolean keepsResult(AbstractContainerMenu menu) {
        return handler != null && menu.getClass() == CartographyTableMenu.class;
    }
}

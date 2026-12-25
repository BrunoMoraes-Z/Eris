// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.management.ThreadMXBean;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerBridge;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * The cost budget of ADR-049: reading a full inventory allocates little and asks for no snapshot,
 * which on the platform is what calls the component codecs. The fakes cannot show the cost of a
 * codec, so the number of snapshots asked for stands for it.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class InventoryViewBudgetTest {

    private static final int SLOTS = 41;

    private final FakeBridge game = new FakeBridge();
    private final ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    private PaperBinding binding;
    private Counting counting;
    private Inventory inventory;
    // The same slots without the counting wrappers, for the allocation.
    private Inventory plain;

    /** Delegates to a fake container and counts the snapshots asked for. */
    private static final class Counting implements InventoryBridge {
        private final InventoryBridge target;
        int snapshots;

        Counting(InventoryBridge target) {
            this.target = target;
        }

        @Override
        public int size() {
            return target.size();
        }

        @Override
        public ItemSnapshot get(int slot) {
            snapshots++;
            return target.get(slot);
        }

        @Override
        public ItemSnapshot peek(int slot) {
            snapshots++;
            return target.peek(slot);
        }

        @Override
        public LiveStack live(int slot) {
            return counted(target.live(slot));
        }

        @Override
        public LiveStack peekLive(int slot) {
            return counted(target.peekLive(slot));
        }

        private LiveStack counted(LiveStack stack) {
            return stack == null ? null : new CountingStack(this, stack);
        }

        @Override
        public void set(int slot, ItemSnapshot stack) {
            target.set(slot, stack);
        }

        @Override
        public int maxStackSize() {
            return target.maxStackSize();
        }

        @Override
        public Optional<String> menuTypeKey() {
            return target.menuTypeKey();
        }

        @Override
        public Optional<EntityBridge> holderEntity() {
            return target.holderEntity();
        }

        @Override
        public Optional<LocationRecord> holderBlock() {
            return target.holderBlock();
        }

        @Override
        public List<PlayerBridge> viewers() {
            return target.viewers();
        }

        @Override
        public void clear() {
            target.clear();
        }

        @Override
        public Object nativeHandle() {
            throw new UnsupportedOperationException(); // only the platform may ask
        }
    }

    private record CountingStack(Counting owner, LiveStack target) implements LiveStack {
        @Override
        public String typeKey() {
            return target.typeKey();
        }

        @Override
        public int count() {
            return target.count();
        }

        @Override
        public ItemSnapshot get() {
            owner.snapshots++;
            return target.get();
        }

        @Override
        public void setCount(int count) {
            target.setCount(count);
        }

        @Override
        public void set(ItemSnapshot stack) {
            target.set(stack);
        }

        @Override
        public void detach() {
            target.detach();
        }
    }

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        binding =
                new PaperBinding(
                        game,
                        getClass().getClassLoader(),
                        Files.createDirectories(tmp.resolve("plugins")),
                        System.getLogger("eris-test"));
        binding.start();
        FakeItems.FakeInventory target = new FakeItems.FakeInventory(game, SLOTS, null);
        for (int i = 0; i < SLOTS; i++) {
            target.set(i, ItemSnapshot.of("minecraft:diamond", 1 + i));
        }
        counting = new Counting(target);
        ErisServer server = (ErisServer) Bukkit.getServer();
        inventory = new ErisInventory(server, counting, null) {};
        plain = new ErisInventory(server, target, null) {};
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private long allocated(Runnable work, int rounds) {
        for (int i = 0; i < 20_000; i++) {
            work.run();
        }
        long id = Thread.currentThread().threadId();
        long before = threads.getThreadAllocatedBytes(id);
        for (int i = 0; i < rounds; i++) {
            work.run();
        }
        return (threads.getThreadAllocatedBytes(id) - before) / rounds;
    }

    private ItemStack[] read;

    @Test
    void readingAFullInventoryStaysInBudget() {
        counting.snapshots = 0;
        inventory.getContents();
        int snapshots = counting.snapshots;
        long bytes = allocated(() -> read = plain.getContents(), 10_000);

        System.out.println(
                "getContents() of 41 slots: " + bytes + " B, " + snapshots + " snapshots");
        assertThat(read).hasSize(SLOTS).doesNotContainNull();
        assertThat(snapshots).isZero();
        // Includes the 41 fake live stacks, which stand for the platform's.
        assertThat(bytes).isLessThanOrEqualTo(4096L);
    }

    @Test
    void typeAndAmountAskForNoSnapshot() {
        ItemStack view = inventory.getItem(3);
        counting.snapshots = 0;
        long bytes =
                allocated(
                        () -> {
                            if (view.getType() != Material.DIAMOND || view.getAmount() < 1) {
                                throw new AssertionError();
                            }
                            view.setAmount(4);
                        },
                        10_000);

        System.out.println("getType + getAmount + setAmount: " + bytes + " B");
        assertThat(counting.snapshots).isZero();
        assertThat(bytes).isLessThanOrEqualTo(128L);
    }
}

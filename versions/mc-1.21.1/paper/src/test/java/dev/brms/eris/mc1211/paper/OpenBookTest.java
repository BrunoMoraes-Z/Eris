// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.ItemSnapshot;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import net.kyori.adventure.inventory.Book;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.translation.GlobalTranslator;
import net.kyori.adventure.translation.TranslationRegistry;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code Player#openBook} in both forms against a fake bridge (ADR-022 Amendment H). Paper's
 * checks, messages and conversion were read with {@code javap} on build 133.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings("deprecation")
class OpenBookTest {

    private static final String WRITTEN = "minecraft:written_book_content";

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private ItemStack stack(String key) {
        return ((ErisServer) Bukkit.getServer())
                .items()
                .stack(ItemSnapshot.of("minecraft:" + key, 1));
    }

    private ItemStack written(String title) {
        ItemStack book = stack("written_book");
        BookMeta meta = (BookMeta) book.getItemMeta();
        meta.setTitle(title);
        meta.setAuthor("A");
        meta.addPage("first");
        book.setItemMeta(meta);
        return book;
    }

    @Test
    void theItemFormChecksAsPaperDoes() {
        FakeBridge.FakePlayer fake = bridge.connect("Kim");
        Player player = Bukkit.getPlayer(fake.uuid());

        assertThatThrownBy(() -> player.openBook((ItemStack) null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("ItemStack cannot be null");
        assertThatThrownBy(() -> player.openBook(stack("writable_book")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(
                        "ItemStack Material ("
                                + Material.WRITABLE_BOOK
                                + ") must be Material.WRITTEN_BOOK");
        assertThat(fake.books).isEmpty();
    }

    @Test
    void theBookIsSentAsItWasAtTheCall() {
        FakeBridge.FakePlayer fake = bridge.connect("Lou");
        Player player = Bukkit.getPlayer(fake.uuid());
        ItemStack book = written("Before");
        ItemSnapshot expected = ((ErisItemStack) book).snapshot();

        player.openBook(book);
        BookMeta meta = (BookMeta) book.getItemMeta();
        meta.setTitle("After");
        book.setItemMeta(meta);
        book.setAmount(0);

        assertThat(fake.books).containsExactly(expected);
        assertThat(fake.books.get(0).set().get(WRITTEN)).contains("Before");
    }

    @Test
    void anAdventureBookBecomesAWrittenBookInThePlayersLocale() {
        FakeBridge.FakePlayer fake = bridge.connect("Max");
        Player player = Bukkit.getPlayer(fake.uuid());
        TranslationRegistry registry = TranslationRegistry.create(Key.key("test", "book"));
        registry.register("test.word", Locale.US, new java.text.MessageFormat("word"));
        GlobalTranslator.translator().addSource(registry);
        try {
            player.openBook(
                    Book.book(
                            Component.translatable("test.word"),
                            Component.text("Ann"),
                            Component.translatable("test.word")
                                    .clickEvent(ClickEvent.runCommand("/spawn")),
                            Component.text("two")));
        } finally {
            GlobalTranslator.translator().removeSource(registry);
        }

        assertThat(fake.books).hasSize(1);
        ItemSnapshot sent = fake.books.get(0);
        assertThat(sent.typeKey()).isEqualTo("minecraft:written_book");
        assertThat(sent.count()).isOne();
        BookMeta meta =
                (BookMeta) ((ErisServer) Bukkit.getServer()).items().stack(sent).getItemMeta();
        assertThat(meta.getTitle()).isEqualTo("word");
        assertThat(meta.getAuthor()).isEqualTo("Ann");
        assertThat(meta.getGeneration()).isEqualTo(BookMeta.Generation.ORIGINAL);
        assertThat(sent.set().get(WRITTEN)).contains("resolved:0b").doesNotContain("test.word");
        assertThat(meta.getPageCount()).isEqualTo(2);
        assertThat(meta.page(1).clickEvent()).isEqualTo(ClickEvent.runCommand("/spawn"));
        assertThat(meta.getPage(2)).isEqualTo("two");
    }

    @Test
    void aTitleOverThirtyTwoCharactersIsRefused() {
        FakeBridge.FakePlayer fake = bridge.connect("Ned");
        Player player = Bukkit.getPlayer(fake.uuid());
        String longest = "t".repeat(32);

        player.openBook(Book.book(Component.text(longest), Component.empty()));
        assertThat(fake.books).hasSize(1);

        assertThatThrownBy(() ->
                        player.openBook(
                                Book.book(Component.text(longest + "u"), Component.empty())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(
                        "Field 'title' has a maximum length of 32 but was passed '"
                                + longest
                                + "u', which was 33 characters long.");
        assertThat(fake.books).hasSize(1);
    }

    @Test
    void offThreadCallsAreQueuedWithOneWarning() throws Exception {
        FakeBridge.FakePlayer fake = bridge.connect("Oda");
        Player player = Bukkit.getPlayer(fake.uuid());
        ItemStack book = written("Queued");
        List<LogRecord> warnings = new CopyOnWriteArrayList<>();
        Handler handler =
                new Handler() {
                    @Override
                    public void publish(LogRecord record) {
                        if (record.getLevel() == Level.WARNING
                                && record.getMessage().contains("Player#openBook")) {
                            warnings.add(record);
                        }
                    }

                    @Override
                    public void flush() {}

                    @Override
                    public void close() {}
                };
        Bukkit.getServer().getLogger().addHandler(handler);
        try {
            List<Throwable> thrown = new CopyOnWriteArrayList<>();
            Thread thread =
                    new Thread(() -> {
                        player.openBook(book);
                        player.openBook(Book.book(Component.text("B"), Component.text("A")));
                        try {
                            player.openBook(stack("stone"));
                        } catch (IllegalArgumentException refused) {
                            thrown.add(refused);
                        }
                    });
            thread.start();
            thread.join();
            assertThat(thrown).hasSize(1);
            assertThat(fake.books).isEmpty();
            bridge.tick(1);
            assertThat(fake.books).hasSize(2);
        } finally {
            Bukkit.getServer().getLogger().removeHandler(handler);
        }
        assertThat(warnings).hasSize(1);
    }
}

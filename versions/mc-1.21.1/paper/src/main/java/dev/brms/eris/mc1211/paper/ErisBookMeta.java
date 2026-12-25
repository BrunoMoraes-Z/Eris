// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemSnapshot;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.inventory.Book;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.chat.ComponentSerializer;
import org.bukkit.configuration.serialization.DelegateDeserialization;
import org.bukkit.inventory.meta.BookMeta;

/**
 * Meta of a writable book ({@code writable_book_content}: plain strings) and of a written book
 * ({@code written_book_content}: title, author, generation and text components). Both implement
 * {@code BookMeta}, as on Paper; title, author and generation of a writable book are not stored.
 */
@DelegateDeserialization(ErisItemMeta.class)
@SuppressWarnings({"deprecation", "removal", "unchecked"})
final class ErisBookMeta extends ErisItemMeta implements BookMeta {

    static final String WRITABLE = "minecraft:writable_book_content";
    static final String WRITTEN = "minecraft:written_book_content";

    static final int MAX_PAGES = 100;
    static final int MAX_TITLE = 32;
    static final int MAX_STRING_PAGE = 1024;

    ErisBookMeta(ErisServer server, ItemSnapshot data) {
        super(server, data);
    }

    /**
     * The written book shown for an Adventure {@code Book}, as Paper's {@code
     * PaperAdventure#asItemStack}: generation 0, not resolved, the pages as components. The caller
     * has checked the title's length and rendered the pages for the viewer.
     */
    static ItemSnapshot written(
            ErisServer server, String title, String author, List<Component> pages) {
        ErisBookMeta meta = new ErisBookMeta(server, ItemSnapshot.of("minecraft:written_book", 1));
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("title", raw(title));
        content.put("author", author);
        content.put("generation", 0);
        content.put("resolved", false);
        if (!pages.isEmpty()) {
            List<Object> values = new ArrayList<>(pages.size());
            pages.forEach(page -> values.add(meta.pageOf(page)));
            content.put("pages", values);
        }
        meta.putContent(content);
        return meta.data();
    }

    private boolean signed() {
        return kind() == MetaKind.SIGNED_BOOK;
    }

    private String contentKey() {
        return signed() ? WRITTEN : WRITABLE;
    }

    private Map<String, Object> content() {
        return compound(contentKey());
    }

    private void putContent(Map<String, Object> content) {
        boolean empty =
                !(content.get("pages") instanceof List<?> pages && !pages.isEmpty())
                        && !content.containsKey("title")
                        && !content.containsKey("author")
                        && !content.containsKey("generation")
                        // As CraftMetaBookSigned#isBookEmpty, a resolved book is not empty.
                        && !(content.get("resolved") instanceof Number resolved
                                && resolved.intValue() != 0);
        if (empty) {
            clear(contentKey());
        } else {
            put(contentKey(), content);
        }
    }

    /**
     * A stored written book always has a title and an author, so an item gets empty ones for what
     * the plugin did not set. As on Paper, the meta itself does not report them until it is read
     * back from the item.
     */
    @Override
    ItemSnapshot data() {
        if (!signed() || !super.data().set().containsKey(WRITTEN)) {
            return super.data();
        }
        Map<String, Object> content = new LinkedHashMap<>(content());
        content.putIfAbsent("title", raw(""));
        content.putIfAbsent("author", "");
        return super.data().withComponent(WRITTEN, Snbt.write(content));
    }

    /** The text of a filterable value: a plain string, or a compound with {@code raw}. */
    private static String string(Object value) {
        if (value instanceof Map<?, ?> map) {
            value = ((Map<String, Object>) map).get("raw");
        }
        return value instanceof String s ? s : "";
    }

    private static Map<String, Object> raw(String value) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("raw", value);
        return map;
    }

    /** The stored page values, as they are. */
    private List<Object> rawPages() {
        return content().get("pages") instanceof List<?> pages
                ? new ArrayList<>((List<Object>) pages)
                : new ArrayList<>();
    }

    private void putRawPages(List<Object> pages) {
        Map<String, Object> content = content();
        if (pages.isEmpty()) {
            content.remove("pages");
        } else {
            content.put("pages", pages);
        }
        putContent(content);
    }

    private Component component(Object page) {
        String text = string(page);
        return signed() ? ErisText.fromTree(text) : Component.text(text);
    }

    private String legacy(Object page) {
        return signed() ? ErisText.legacy(component(page)) : string(page);
    }

    private Object pageOf(Component page) {
        if (signed()) {
            return raw(GsonComponentSerializer.gson().serialize(page));
        }
        return raw(truncate(PlainTextComponentSerializer.plainText().serialize(page)));
    }

    private Object pageOf(String page) {
        return signed() ? pageOf(ErisText.fromLegacy(truncate(page))) : raw(truncate(page));
    }

    private static String truncate(String page) {
        return page.length() > MAX_STRING_PAGE ? page.substring(0, MAX_STRING_PAGE) : page;
    }

    /** The content converted to the other kind of book, for {@code ItemFactory#asMetaFor}. */
    static ItemSnapshot convert(ErisServer server, ItemSnapshot data, MetaKind target) {
        ErisBookMeta from = new ErisBookMeta(server, data);
        ItemSnapshot bare = data.withoutComponent(from.contentKey(), false);
        ErisBookMeta to =
                new ErisBookMeta(
                        server,
                        bare.withType(
                                target == MetaKind.SIGNED_BOOK
                                        ? "minecraft:written_book"
                                        : "minecraft:writable_book"));
        List<Object> pages = new ArrayList<>();
        for (Object page : from.rawPages()) {
            pages.add(to.pageOf(from.component(page)));
        }
        if (!pages.isEmpty()) {
            to.putRawPages(pages);
        }
        return to.stored().withType(data.typeKey());
    }

    // --- pages -------------------------------------------------------------------------------

    @Override
    public boolean hasPages() {
        return !rawPages().isEmpty();
    }

    @Override
    public int getPageCount() {
        return rawPages().size();
    }

    private Object pageAt(List<Object> pages, int page) {
        if (page < 1 || page > pages.size()) {
            throw new IllegalArgumentException("Invalid page number " + page);
        }
        return pages.get(page - 1);
    }

    @Override
    public String getPage(int page) {
        return legacy(pageAt(rawPages(), page));
    }

    @Override
    public Component page(int page) {
        return component(pageAt(rawPages(), page));
    }

    @Override
    public void setPage(int page, String text) {
        List<Object> pages = rawPages();
        pageAt(pages, page);
        pages.set(page - 1, pageOf(text == null ? "" : text));
        putRawPages(pages);
    }

    @Override
    public void page(int page, Component text) {
        List<Object> pages = rawPages();
        pageAt(pages, page);
        pages.set(page - 1, pageOf(text == null ? Component.empty() : text));
        putRawPages(pages);
    }

    @Override
    public List<String> getPages() {
        List<String> result = new ArrayList<>();
        rawPages().forEach(p -> result.add(legacy(p)));
        return java.util.Collections.unmodifiableList(result);
    }

    @Override
    public List<Component> pages() {
        List<Component> result = new ArrayList<>();
        rawPages().forEach(p -> result.add(component(p)));
        return java.util.Collections.unmodifiableList(result);
    }

    @Override
    public void setPages(List<String> pages) {
        List<Object> result = new ArrayList<>();
        if (pages != null) {
            for (String page : pages) {
                append(result, pageOf(page == null ? "" : page));
            }
        }
        putRawPages(result);
    }

    @Override
    public void setPages(String... pages) {
        setPages(Arrays.asList(pages));
    }

    @Override
    public void addPage(String... pages) {
        List<Object> result = rawPages();
        for (String page : pages) {
            append(result, pageOf(page == null ? "" : page));
        }
        putRawPages(result);
    }

    @Override
    public void addPages(Component... pages) {
        List<Object> result = rawPages();
        for (Component page : pages) {
            append(result, pageOf(page == null ? Component.empty() : page));
        }
        putRawPages(result);
    }

    private void append(List<Object> pages, Object page) {
        int limit = signed() ? Integer.MAX_VALUE : MAX_PAGES;
        if (pages.size() < limit) {
            pages.add(page);
        }
    }

    // --- title, author, generation -----------------------------------------------------------

    private String field(String name) {
        return signed() ? string(content().get(name)) : "";
    }

    private void putField(String name, Object value) {
        if (!signed()) {
            return;
        }
        Map<String, Object> content = content();
        if (value == null) {
            content.remove(name);
        } else {
            content.put(name, value);
        }
        putContent(content);
    }

    @Override
    public boolean hasTitle() {
        return signed() && content().containsKey("title");
    }

    @Override
    public String getTitle() {
        return hasTitle() ? field("title") : null;
    }

    @Override
    public boolean setTitle(String title) {
        if (!signed()) {
            return false;
        }
        if (title != null && title.length() > MAX_TITLE) {
            return false;
        }
        putField("title", title == null ? null : raw(title));
        return true;
    }

    @Override
    public boolean hasAuthor() {
        return signed() && content().containsKey("author");
    }

    @Override
    public String getAuthor() {
        return hasAuthor() ? field("author") : null;
    }

    @Override
    public void setAuthor(String author) {
        putField("author", author);
    }

    @Override
    public boolean hasGeneration() {
        return signed() && content().containsKey("generation");
    }

    @Override
    public Generation getGeneration() {
        if (!hasGeneration()) {
            return signed() ? Generation.ORIGINAL : null;
        }
        int generation = ((Number) content().get("generation")).intValue();
        return generation < 0 || generation >= Generation.values().length
                ? null
                : Generation.values()[generation];
    }

    @Override
    public void setGeneration(Generation generation) {
        putField("generation", generation == null ? null : generation.ordinal());
    }

    // --- Adventure Book ----------------------------------------------------------------------

    @Override
    public Component title() {
        return hasTitle() ? Component.text(getTitle()) : null;
    }

    @Override
    public BookMeta title(Component title) {
        setTitle(title == null ? null : ErisText.legacy(title));
        return this;
    }

    @Override
    public Component author() {
        return hasAuthor() ? Component.text(getAuthor()) : null;
    }

    @Override
    public BookMeta author(Component author) {
        setAuthor(author == null ? null : ErisText.legacy(author));
        return this;
    }

    @Override
    public Book pages(List<Component> pages) {
        List<Object> result = new ArrayList<>();
        pages.forEach(p -> append(result, pageOf(p)));
        putRawPages(result);
        return this;
    }

    @Override
    public BookMeta.BookMetaBuilder toBuilder() {
        throw Unsupported.method("BookMeta#toBuilder()");
    }

    @Override
    public BookMeta.Spigot spigot() {
        return new SpigotPages();
    }

    @Override
    public ErisBookMeta clone() {
        return (ErisBookMeta) super.clone();
    }

    /**
     * The pages as BungeeCord components, as Paper's {@code CraftMetaBook$SpigotMeta} and {@code
     * CraftMetaBookSigned$SpigotMeta} (read with {@code javap} on build 133). A written book keeps
     * the components, with their click and hover events; a writable book stores their legacy text.
     */
    private final class SpigotPages extends BookMeta.Spigot {

        private BaseComponent[] bungee(Object page) {
            Component component = signed() ? component(page) : ErisText.fromLegacy(string(page));
            return ComponentSerializer.parse(GsonComponentSerializer.gson().serialize(component));
        }

        private Object fromBungee(BaseComponent[] page) {
            BaseComponent[] components = page == null ? new BaseComponent[0] : page;
            Component component =
                    GsonComponentSerializer.gson()
                            .deserialize(ComponentSerializer.toString(components));
            // Not truncated, unlike the String setters.
            return signed() ? pageOf(component) : raw(ErisText.legacy(component));
        }

        @Override
        public BaseComponent[] getPage(int page) {
            List<Object> pages = rawPages();
            if (page < 1 || page > pages.size()) {
                throw new IllegalArgumentException("Invalid page number");
            }
            return bungee(pages.get(page - 1));
        }

        @Override
        public void setPage(int page, BaseComponent... data) {
            List<Object> pages = rawPages();
            if (page < 1 || page > pages.size()) {
                throw new IllegalArgumentException(
                        "Invalid page number " + page + "/" + pages.size());
            }
            pages.set(page - 1, fromBungee(data));
            putRawPages(pages);
        }

        @Override
        public void setPages(BaseComponent[]... pages) {
            setPages(Arrays.asList(pages));
        }

        @Override
        public void setPages(List<BaseComponent[]> pages) {
            List<Object> result = new ArrayList<>();
            pages.forEach(page -> append(result, fromBungee(page)));
            putRawPages(result);
        }

        @Override
        public void addPage(BaseComponent[]... pages) {
            List<Object> result = rawPages();
            for (BaseComponent[] page : pages) {
                append(result, fromBungee(page));
            }
            putRawPages(result);
        }

        /** A snapshot of the pages; each read parses a new array, as on Paper. */
        @Override
        public List<BaseComponent[]> getPages() {
            List<Object> copy = rawPages();
            return new AbstractList<>() {
                @Override
                public BaseComponent[] get(int index) {
                    return bungee(copy.get(index));
                }

                @Override
                public int size() {
                    return copy.size();
                }
            };
        }
    }
}

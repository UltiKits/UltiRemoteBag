package com.ultikits.plugins.remotebag.service;

import com.ultikits.plugins.remotebag.MockBukkitSupport;
import com.ultikits.plugins.remotebag.UltiRemoteBag;
import com.ultikits.plugins.remotebag.UltiRemoteBagTestHelper;
import com.ultikits.plugins.remotebag.config.RemoteBagConfig;
import com.ultikits.plugins.remotebag.entity.RemoteBagData;
import com.ultikits.plugins.remotebag.i18n.CatalogueText;
import com.ultikits.plugins.remotebag.service.RemoteBagService.PageRead;
import com.ultikits.plugins.remotebag.service.RemoteBagService.PageStatus;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers;
import com.ultikits.ultitools.exceptions.DataAccessException;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.interfaces.Query;
import com.ultikits.ultitools.interfaces.impl.logger.PluginLogger;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.DumperOptions.FlowStyle;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.nodes.MappingNode;

import java.io.StringReader;
import java.io.StringWriter;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.function.UnaryOperator;

import static com.ultikits.plugins.remotebag.service.LargePageTest.big;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("How long a stored bag page may be")
class PageRoomTest {

    private static final UUID OWNER = UUID.randomUUID();
    private static final int LIMIT = 65_535;

    private final Map<Object, RemoteBagData> rows = new HashMap<>();
    private PluginLogger logger;
    private DataOperator<RemoteBagData> store;
    private RemoteBagService service;

    /** A store whose transactions keep what they wrote, as a table without transactions does. */
    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {
        MockBukkitSupport.ensureCleanState();
        MockBukkit.mock();
        logger = mock(PluginLogger.class);
        UltiRemoteBag plugin = mock(UltiRemoteBag.class);
        when(plugin.getLogger()).thenReturn(logger);
        store = mock(DataOperator.class);
        when(store.query()).thenReturn(mock(Query.class, RETURNS_DEEP_STUBS));
        when(store.transaction(any(Callable.class))).thenAnswer(call -> ((Callable<?>) call.getArgument(0)).call());
        doAnswer(call -> rows.put(((RemoteBagData) call.getArgument(0)).getId(), call.getArgument(0))).when(store).insert(any());
        when(store.getById(any())).thenAnswer(call -> rows.get(call.getArgument(0)));
        doAnswer(call -> rows.remove(call.getArgument(0))).when(store).delById(any());
        service = new RemoteBagService(plugin, mock(RemoteBagConfig.class));
        UltiRemoteBagTestHelper.setField(service, "dataOperator", store);
        UltiRemoteBagTestHelper.setFieldIfPresent(service, "bagText", CatalogueText.bagText("en"));
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    private PageRead stored(String contents) {
        RemoteBagData row = RemoteBagData.create(OWNER, 1, contents);
        return service.storedRead(SharedDatabaseServers.deserialize(row.getContents()), contents);
    }

    /** What a window reads when the page is stored as {@code contents}; it has to be open for changes. */
    private PageRead opened(String contents) {
        when(store.query().where(anyString()).eq(any()).where(anyString()).eq(any()).list())
                .thenReturn(List.of(RemoteBagData.create(OWNER, 1, contents)));
        PageRead read = service.readPage(OWNER, 1);
        assertThat(read.getStatus()).as("%.2000s", contents).isEqualTo(PageStatus.READY);
        return read;
    }

    private int room() {
        return service.roomFor(stored("{}\n"));
    }

    // ==================== Checking the column ====================

    @Test
    @DisplayName("Only MySQL is checked: SQLite and JSON set no limit and nothing is written")
    void otherStoresAreNotChecked() {
        for (String type : new String[] {"sqlite", "json"}) {
            service.measurePageRoom(type, Runnable::run);
            assertThat(room()).isEqualTo(Integer.MAX_VALUE);
        }
        verify(store, never()).insert(any());
    }

    @Test
    @DisplayName("Until the check has answered, a MySQL page may be as long as a TEXT column holds")
    void theLimitHoldsUntilTheCheckAnswers() {
        Runnable[] check = new Runnable[1];
        service.measurePageRoom("mysql", task -> check[0] = task);
        assertThat(room()).isEqualTo(LIMIT);
        check[0].run();
        assertThat(room()).as("the column gave back the longer text").isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    @DisplayName("A row that a table without transactions kept is deleted by its own id")
    void aRowLeftBehindIsDeleted() {
        rows.put("somebody's page", RemoteBagData.create(OWNER, 1, "{}\n"));
        service.measurePageRoom("mysql", Runnable::run);
        assertThat(rows).containsOnlyKeys("somebody's page");
        verify(store).delById(any());
        verify(logger, never()).error(anyString());
    }

    @Test
    @DisplayName("A row that cannot be deleted is named in the console")
    void aRowThatStaysIsNamed() {
        doAnswer(call -> null).when(store).delById(any());
        service.measurePageRoom("mysql", Runnable::run);
        assertThat(rows).hasSize(1);
        verify(logger).error(contains("a row with the id " + rows.keySet().iterator().next() + ", delete"));
    }

    @Test
    @DisplayName("A store that stops answering after the check leaves the limit as found and names the row")
    void anUnansweredLookupIsNamed() {
        when(store.getById(any())).thenThrow(new IllegalStateException("gone"));
        service.measurePageRoom("mysql", Runnable::run);
        assertThat(room()).isEqualTo(LIMIT);
        verify(logger).error(contains("a row with the id size-check:"));
    }

    @Test
    @DisplayName("A column that cuts the text off, or gives nothing back, is not larger")
    void aShorterAnswerKeepsTheLimit() {
        doAnswer(call -> {
            RemoteBagData cut = RemoteBagData.create(OWNER, 0, ((RemoteBagData) call.getArgument(0)).getContents().substring(1));
            return rows.put(((RemoteBagData) call.getArgument(0)).getId(), cut);
        }).when(store).insert(any());
        service.measurePageRoom("mysql", Runnable::run);
        assertThat(room()).isEqualTo(LIMIT);
        doAnswer(call -> null).when(store).insert(any());
        service.measurePageRoom("mysql", Runnable::run);
        assertThat(room()).isEqualTo(LIMIT);
    }

    @Test
    @DisplayName("The answer of a TEXT column is no news; any other failure is reported once")
    void failuresKeepTheLimit() {
        doAnswer(call -> {
            throw failure(new SQLException("Data truncation: Data too long for column 'contents'", "22001", 1406));
        }).when(store).insert(any());
        service.measurePageRoom("mysql", Runnable::run);
        assertThat(room()).isEqualTo(LIMIT);
        verify(logger, never()).warn(anyString());

        doAnswer(call -> {
            throw failure(new SQLException("Communications link failure", "08S01", 0));
        }).when(store).insert(any());
        service.measurePageRoom("mysql", Runnable::run);
        assertThat(room()).isEqualTo(LIMIT);
        verify(logger).warn(contains("next restart: java.sql.SQLException: Communications link failure"));

        doAnswer(call -> {
            throw new IllegalStateException("closed");
        }).when(store).insert(any());
        service.measurePageRoom("mysql", Runnable::run);
        verify(logger).warn(contains("next restart: java.lang.IllegalStateException"));
    }

    private static DataAccessException failure(SQLException cause) {
        DataAccessException failure = mock(DataAccessException.class);
        when(failure.getCause()).thenReturn(cause);
        return failure;
    }

    // ==================== The text written, and what is said about it beforehand ====================

    private void limited() {
        service.measurePageRoom("mysql", task -> { });
    }

    @Test
    void fourByteCharactersInNestedYaml() {
        String text = """
                items:
                  中文: 中文
                  lore: [plain😀, 'it''s 𠀀', "📖", '\\U0001F600😀']
                  book: |-
                    中文😀
                    second line
                  container:
                    - {name: 😀😀, count: 2}
                """;
        String stored = RemoteBagService.storageYaml(text);
        assertThat(stored).contains("中文: 中文", "\\U0001F600", "\\U00020000").doesNotContain("😀", "𠀀", "📖");
        Yaml yaml = new Yaml();
        assertThat(yaml.<Object>load(stored)).isEqualTo(yaml.<Object>load(text));
        assertThat(RemoteBagService.storageYaml(stored)).isEqualTo(stored);
    }

    @Test
    void fourByteCharactersAtBlockLineBreaks() {
        Yaml yaml = new Yaml();
        for (char end : new char[] {'\r', '\n', '\u0085', '\u2028', '\u2029'}) {
            String text = "name: |\n  中文😀" + end + "count: 1\n";
            String encoded = RemoteBagService.storageYaml(text);
            assertThat(encoded).contains("\\U0001F600");
            assertThat(yaml.<Object>load(encoded)).isEqualTo(yaml.<Object>load(text));
        }
    }

    @Test
    void restoringAnAliasUsesTheProposedItemSize() {
        limited();
        ItemStack[] page = new ItemStack[54];
        page[2] = big(Material.PAPER, 10_000, 1);
        PageRead read = opened(service.serializePage(page).replace("  '2':\n", "  '2': &a\n") + "  '5': *a\n");
        ItemStack[] window = read.getItems().clone();
        window[5] = big(Material.PAPER, 20_000, 2);
        window[20] = big(Material.PAPER, 55_000, 3);
        ItemStack[] next = window.clone();
        next[5] = read.getItems()[5];
        assertThat(PageRoom.bytes(service.encodePage(next, read))).isGreaterThan(LIMIT);
        assertThat(new PageRoom(service, slot -> window[slot]).holds(5, next[5], read)).isFalse();
    }

    @Test
    void partialStackOnAnOlderPageWithLiteralCharacters() {
        limited();
        ItemStack[] page = new ItemStack[54];
        ItemStack book = new ItemStack(Material.BOOK, 16);
        ItemMeta meta = book.getItemMeta();
        meta.setDisplayName("😀".repeat(1_000) + "x".repeat(23_800));
        book.setItemMeta(meta);
        page[1] = book;
        page[2] = book.clone();
        PageRead read = opened(SharedDatabaseServers.serialize(page));
        page[1].setAmount(15);
        assertThat(PageRoom.bytes(service.serializePage(page))).isGreaterThan(LIMIT);
        String text = service.encodePage(page, read);
        assertThat(PageRoom.bytes(text)).isLessThanOrEqualTo(LIMIT);
        assertThat(SharedDatabaseServers.deserialize(text)).isEqualTo(page);
        assertThat(new PageRoom(service, slot -> read.getItems()[slot]).holds(1, page[1], read)).isTrue();
    }

    @Test
    void exactByteLimitIncludesFourByteEscapes() {
        limited();
        ItemStack[] page = LargePageTest.nearlyFullPage();
        PageRead read = stored(service.serializePage(page));
        PageRoom room = new PageRoom(service, slot -> read.getItems()[slot]);
        ItemStack item = new ItemStack(Material.PAPER);
        ItemMeta meta = item.getItemMeta();
        page[15] = item;
        String name = "中文😀";
        meta.setDisplayName(name);
        item.setItemMeta(meta);
        int gap = LIMIT - PageRoom.bytes(service.serializePage(page));
        for (int excess : new int[] {1, 0}) {
            meta.setDisplayName(name + "x".repeat(gap + excess));
            item = item.clone();
            item.setItemMeta(meta);
            page[15] = item;
            String text = service.encodePage(page, read);
            assertThat(text).contains("中文", "\\U0001F600");
            assertThat(PageRoom.bytes(text)).isEqualTo(LIMIT + excess);
            assertThat(room.holds(15, item, read)).isEqualTo(excess == 0);
        }
    }

    @Test
    void compactPageKeepsFourByteEscapes() {
        limited();
        ItemStack[] page = new ItemStack[54];
        page[2] = big(Material.PAPER, 10_000, 1);
        ItemMeta meta = page[2].getItemMeta();
        meta.setDisplayName("中文😀");
        page[2].setItemMeta(meta);
        StringBuilder text = new StringBuilder(service.serializePage(page).replace("  '2':\n", "  '2': &a\n"));
        for (int slot = 3; slot <= 10; slot++) {
            text.append("  '").append(slot).append("': *a\n");
        }
        PageRead read = opened(text.toString());
        ItemStack[] next = read.getItems().clone();
        next[10] = null;
        assertThat(PageRoom.bytes(service.serializePage(next))).isGreaterThan(LIMIT);
        assertThat(new PageRoom(service, slot -> read.getItems()[slot]).holds(10, null, read)).isTrue();
        String encoded = service.encodePage(next, read);
        assertThat(encoded).contains("中文", "\\U0001F600").doesNotContain("😀");
        assertThat(SharedDatabaseServers.deserialize(encoded)).isEqualTo(next);
    }

    @Test
    void olderPageWithLiteralCharactersCanBeEmptiedOneSlotAtATime() {
        limited();
        ItemStack[] page = new ItemStack[54];
        for (int slot = 1; slot <= 3; slot++) {
            ItemStack book = new ItemStack(Material.BOOK);
            ItemMeta meta = book.getItemMeta();
            meta.setLore(java.util.Collections.nCopies(40, "😀".repeat(100)));
            book.setItemMeta(meta);
            page[slot] = book;
        }
        String original = SharedDatabaseServers.serialize(page);
        assertThat(PageRoom.bytes(original)).isLessThan(LIMIT);
        PageRead read = opened(original);
        page[1] = null;
        assertThat(PageRoom.bytes(service.serializePage(page))).isGreaterThan(LIMIT);
        assertThat(new PageRoom(service, slot -> read.getItems()[slot]).holds(1, null, read)).isTrue();
        String text = service.encodePage(page, read);
        assertThat(PageRoom.bytes(text)).isLessThanOrEqualTo(LIMIT);
        assertThat(SharedDatabaseServers.deserialize(text)).isEqualTo(page);
    }

    @Test
    @DisplayName("A page that fits is written exactly as without a limit")
    void aPageThatFitsIsWrittenAsBefore() {
        limited();
        ItemStack[] page = LargePageTest.nearlyFullPage();
        PageRead read = stored(service.serializePage(page));
        page[1] = null;
        assertThat(service.encodePage(page, read)).isEqualTo(service.serializePage(page));
    }

    @Test
    @DisplayName("An unchanged page that would be too long written out keeps its text to the letter")
    void anUnchangedPageKeepsItsText() {
        limited();
        String text = "# by hand\n" + compactPage(new Random(3L));
        PageRead read = stored(text);
        assertThat(PageRoom.bytes(service.serializePage(read.getItems()))).isGreaterThan(LIMIT);
        assertThat(service.encodePage(read.getItems().clone(), read)).isEqualTo(text);
    }

    @Test
    @DisplayName("A stored page longer than the limit shows that the column holds it")
    void aLongerStoredPageMayStayThatLong() {
        limited();
        ItemStack[] page = LargePageTest.nearlyFullPage();
        page[7] = big(Material.PAPER, 20_000, 7);
        PageRead read = stored(service.serializePage(page));
        PageRoom room = new PageRoom(service, slot -> slot < page.length ? page[slot] : null);
        assertThat(room.holds(1, null, read)).isTrue();
        assertThat(room.holds(8, new ItemStack(Material.DIRT), read)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(Form.class)
    @DisplayName("A shorter stored page can be changed and opened again, however it is written")
    void anyReadableFormStaysReadable(Form form) {
        limited();
        String text = form.of(compactPage(new Random(5L)));
        PageRead read = opened(text);
        assertThat(PageRoom.bytes(service.serializePage(read.getItems()))).as("written out").isGreaterThan(LIMIT);
        assertThat(PageRoom.bytes(text)).as("as stored").isLessThan(LIMIT);
        for (int slot : new int[] {0, 2, 20, 30, 53}) {
            for (ItemStack after : new ItemStack[] {new ItemStack(Material.DIAMOND, 5), null}) {
                ItemStack[] next = read.getItems().clone();
                next[slot] = after;
                assertThat(opened(service.encodePage(next, read)).getItems()).as("slot %s: %s", slot, after).isEqualTo(next);
            }
        }
    }

    @Test
    @DisplayName("A shorter stored page of more than 3,145,728 characters can be read and changed")
    void aVeryLongShorterPageCanBeChanged() {
        limited();
        ItemStack[] page = new ItemStack[54];
        page[1] = new ItemStack(Material.DIAMOND, 5);
        page[2] = LargePageTest.manyLines(Material.PAPER, 3_200_000);
        PageRead read = opened(service.serializePage(page).replace("  '2':\n", "  '2': &a\n") + "  '3': *a\n");
        ItemStack[] next = read.getItems().clone();
        next[1] = null;
        String text = service.encodePage(next, read);
        assertThat(text).hasSizeBetween(LargePageTest.YAML_CHARACTERS, read.getContents().length());
        assertThat(opened(text).getItems()).isEqualTo(next);
    }

    @Test
    @DisplayName("What is said before a change is true of the text written for it, on usual and on shorter stored pages")
    void theAnswerIsAboutTheTextWritten() {
        limited();
        Random random = new Random(20261226L);
        int[] answers = new int[2];
        int[] keptForm = new int[1];
        for (int round = 0; round < 2 * Form.values().length; round++) {
            boolean compact = round % 2 == 1;
            PageRead read = compact ? opened(Form.values()[round / 2].of(compactPage(random)))
                    : stored(service.serializePage(randomPage(random)));
            ItemStack[] page = read.getItems().clone();
            PageRoom room = new PageRoom(service, slot -> page[slot]);
            for (int step = 0; step < 25; step++) {
                ItemStack[] next = page.clone();
                int slot = random.nextInt(54);
                next[slot] = random.nextInt(4) == 0 ? null : randomItem(random);
                boolean holds = room.holds(slot, next[slot], read);
                String text = service.encodePage(next, read);
                // The stored text is only considered when it is shorter than its unchanged slots written out.
                ItemStack[] unchanged = next.clone();
                for (int i = 0; i < 54; i++) {
                    unchanged[i] = next[i] != null && next[i].equals(read.getItems()[i]) ? next[i] : null;
                }
                boolean shorter = PageRoom.bytes(read.getContents()) < PageRoom.bytes(service.serializePage(unchanged));
                assertThat(PageRoom.bytes(shorter ? text : service.serializePage(next)) <= service.roomFor(read))
                        .as("round %s step %s", round, step).isEqualTo(holds);
                answers[holds ? 1 : 0]++;
                if (!holds) {
                    continue;
                }
                if (!text.equals(read.getContents())) { // Bukkit's own reader stops at a comment after a "---".
                    assertThat(SharedDatabaseServers.deserialize(text)).as("round %s step %s", round, step).isEqualTo(next);
                }
                assertThat(opened(text).getItems()).as("opened again, round %s step %s", round, step).isEqualTo(next);
                keptForm[0] += text.equals(service.serializePage(next)) ? 0 : 1;
                if (random.nextInt(5) == 0) {
                    continue; // Allowed and then not made, as the first half of a swap whose second half is refused.
                }
                page[slot] = next[slot];
                if (random.nextInt(3) == 0) {
                    read = service.storedRead(page, text);
                }
            }
        }
        assertThat(answers[0]).as("changes that do not fit").isGreaterThan(20);
        assertThat(answers[1]).as("changes that fit").isGreaterThan(100);
        assertThat(keptForm[0]).as("pages written with their stored text").isGreaterThan(20);
    }

    private ItemStack[] randomPage(Random random) {
        ItemStack[] page = new ItemStack[54];
        while (PageRoom.bytes(service.serializePage(page)) < 45_000) {
            page[random.nextInt(54)] = randomItem(random);
        }
        return page;
    }

    private static ItemStack randomItem(Random random) {
        Material[] kinds = {Material.PAPER, Material.BOOK, Material.DIAMOND};
        ItemStack item = big(kinds[random.nextInt(3)], random.nextInt(9_000), random.nextInt(5));
        item.setAmount(1 + random.nextInt(64));
        if (random.nextInt(3) == 0) {
            ItemMeta meta = item.getItemMeta();
            meta.setDisplayName("写了很多字的书 \uD83D\uDCD6 \"it's\": #" + "字 ".repeat(random.nextInt(400)));
            item.setItemMeta(meta);
        }
        return item;
    }

    /** The ways to write a page that a window opens for changes. */
    enum Form {
        AS_WRITTEN_HERE(text -> text),
        ALL_ON_ONE_LINE(text -> written(text, FlowStyle.FLOW, FlowStyle.FLOW, 2)),
        SLOTS_ON_ONE_LINE(text -> written(text, FlowStyle.BLOCK, FlowStyle.FLOW, 2)),
        EACH_ITEM_ON_ONE_LINE(text -> written(text, FlowStyle.BLOCK, FlowStyle.BLOCK, 2)),
        WIDE_INDENT(text -> written(text, FlowStyle.BLOCK, FlowStyle.BLOCK, 6)),
        OTHER_QUOTES(text -> text.replace("items:\n", "\"items\":\n").replaceAll("(?m)^  '(\\d+)':", "  $1:")),
        EXPLICIT_KEYS(text -> text.replace("items:\n", "? items\n:\n").replaceAll("(?m)^  '(\\d+)':", "  ? '$1'\n  :")),
        MARKERS_TAGS_AND_COMMENTS(text -> "# page\n%YAML 1.1\n--- &page !!map # one\n\"items\": &slots !!map # two\n"
                + text.substring("items:\n".length()) + "# end\n...\n# after\n"),
        A_NUMBER_REFERRED_TO_AS_SLOT(text -> text.replaceFirst("count: 3\n", "count: &n 3\n") + "  *n : *a\n"),
        ENDS_WITH_EMPTY_LINES(text -> text + """
                  '41':
                    ==: org.bukkit.inventory.ItemStack
                    schema_version: 1
                    count: 1
                    id: minecraft:dirt
                    DataVersion: 1
                    components:
                      meta-type: UNSPECIFIC
                      minecraft:custom_name: |+
                        "kept"


                """);

        private final UnaryOperator<String> form;

        Form(UnaryOperator<String> form) {
            this.form = form;
        }

        String of(String text) {
            return form.apply(text);
        }

        private static String written(String text, FlowStyle page, FlowStyle slots, int indent) {
            DumperOptions options = new DumperOptions();
            options.setIndent(indent);
            options.setWidth(Integer.MAX_VALUE);
            Yaml yaml = new Yaml(options);
            MappingNode root = (MappingNode) yaml.compose(new StringReader(text));
            root.setFlowStyle(page);
            MappingNode items = (MappingNode) root.getValue().get(0).getValueNode();
            items.setFlowStyle(slots);
            items.getValue().forEach(slot -> ((MappingNode) slot.getValueNode())
                    .setFlowStyle(indent == 2 ? FlowStyle.FLOW : FlowStyle.BLOCK));
            StringWriter written = new StringWriter();
            yaml.serialize(root, written);
            return written.toString();
        }
    }

    /** One item written once and referred to from other slots, with other items between them. */
    private String compactPage(Random random) {
        ItemStack[] page = new ItemStack[54];
        page[2] = big(Material.PAPER, 9_000, 77);
        for (int slot = 20; slot < 26; slot++) {
            page[slot] = randomItem(random);
            page[slot].setAmount(3);
        }
        StringBuilder text = new StringBuilder(service.serializePage(page).replace("  '2':\n", "  '2': &a\n"));
        for (int slot = 30; slot < 40; slot++) {
            text.append("  '").append(slot).append("': *a\n");
        }
        return text.toString();
    }
}

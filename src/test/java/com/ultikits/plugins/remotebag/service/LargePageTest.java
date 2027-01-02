package com.ultikits.plugins.remotebag.service;

import com.ultikits.plugins.remotebag.UltiRemoteBag;
import com.ultikits.plugins.remotebag.entity.RemoteBagData;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.Backend;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.FrameworkLive;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.Server;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.Window;
import com.ultikits.ultitools.UltiTools;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.interfaces.DataStore;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.ui.UiService;

import org.assertj.core.api.SoftAssertions;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

/**
 * Bag pages near and beyond what the database can hold for one page.
 *
 * <p>A MySQL {@code TEXT} column holds 65,535 bytes. The build has no MySQL, so {@link #startLimited} gives a SQLite
 * table that refuses a longer page and lets the framework report {@code mysql} as its store, which is all the module
 * asks. Items are counted where they really are: the player, the window and the stored row, before and after a
 * restart.
 */
@UltiToolsTest(UltiRemoteBag.class)
@DisplayName("Bag pages near the size the database can hold")
class LargePageTest {

    static final int PAGE = 1;
    static final int COLUMN_BYTES = 65_535;
    /** The first slot of the player's own inventory in a six-row window, and the index it shows. */
    private static final int OWN_SLOT = 54;
    private static final int OWN_INDEX = 9;
    private static final int HOTBAR = 3;
    private static final String PUT_REFUSED = "remotebag:remotebag.message.page_too_large_put";
    private static final String TAKE_REFUSED = "remotebag:remotebag.message.page_too_large_take";

    @Autowired UiService ui;
    @Autowired Scheduler scheduler;
    @TempDir Path dir;

    ServerMock mock;
    SharedDatabaseServers servers;
    PlayerMock owner;
    private DataStore realStore;

    @BeforeEach
    void remember(ServerMock serverMock) {
        mock = serverMock;
        realStore = UltiTools.getInstance().getDataStore();
    }

    @AfterEach
    void stop() throws Exception {
        UltiTools.getInstance().setDataStore(realStore);
        if (servers != null) {
            servers.kickAllPlayers();
            servers.stop();
        }
    }

    // ==================== What the servers store pages in ====================

    /** A table whose pages hold at most 65,535 bytes. */
    void startLimited() throws Exception {
        startWide();
        try (Connection sqlite = DriverManager.getConnection("jdbc:sqlite:" + dir.resolve("shared.db"));
             var statement = sqlite.createStatement()) {
            for (String change : List.of("INSERT", "UPDATE")) {
                statement.execute("CREATE TRIGGER limit_" + change + " BEFORE " + change + " ON remote_bags"
                        + " WHEN length(CAST(NEW.contents AS BLOB)) > " + COLUMN_BYTES
                        + " BEGIN SELECT RAISE(ABORT, 'Data too long for column contents'); END");
            }
        }
    }

    /** The same store with a column that was made larger. */
    void startWide() throws Exception {
        start(Backend.SQLITE);
        reportStoreType("mysql");
    }

    final void start(Backend backend) throws Exception {
        servers = SharedDatabaseServers.start(new FrameworkLive(mock, ui, scheduler), dir, backend);
        owner = mock.addPlayer("Owner");
    }

    final void reportStoreType(String type) {
        DataStore reported = mock(DataStore.class, delegatesTo(realStore));
        doReturn(type).when(reported).getStoreType();
        UltiTools.getInstance().setDataStore(reported);
    }

    /** One server, started as the module starts at enable. */
    final Server newServer(String name) throws Exception {
        Server server = servers.newServer(name);
        server.healthyCallsGetAGenerousDeadline();
        server.useResourceFolder(Files.createDirectories(dir.resolve("module")));
        server.useProductionRenewalTick();
        servers.awaitStorageCallsSettled();
        return server;
    }

    // ==================== Items and gestures ====================

    /** One item whose stored form takes about {@code bytes} bytes; the same arguments give an equal item. */
    static ItemStack big(Material material, int bytes, int seed) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        Random random = new Random(seed);
        List<String> lore = new ArrayList<>();
        for (int left = bytes; left > 0; left -= 70) {
            StringBuilder line = new StringBuilder();
            for (int i = 0; i < Math.min(60, left); i++) {
                line.append((char) ('a' + random.nextInt(26)));
            }
            lore.add(line.toString());
        }
        meta.setLore(lore);
        item.setItemMeta(meta);
        return item;
    }

    static int bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8).length;
    }

    /** Five diamonds in slot 1 and five large papers in slots 2 to 6: about 58,500 bytes. */
    static ItemStack[] nearlyFullPage() {
        ItemStack[] page = new ItemStack[SharedDatabaseServers.PAGE_SIZE];
        page[1] = new ItemStack(Material.DIAMOND, 5);
        for (int i = 2; i < 7; i++) {
            page[i] = big(Material.PAPER, 11_000, i);
        }
        return page;
    }

    /** A stick whose name makes {@code page} with it in {@code slot} exactly {@code target} bytes long. */
    private static ItemStack filler(ItemStack[] page, int slot, int target) {
        ItemStack[] filled = page.clone();
        ItemStack stick = new ItemStack(Material.STICK);
        for (int length = 1; ; ) {
            ItemMeta meta = stick.getItemMeta();
            meta.setDisplayName("n".repeat(length));
            stick.setItemMeta(meta);
            filled[slot] = stick;
            int gap = target - bytes(SharedDatabaseServers.serialize(filled));
            if (gap == 0) {
                return stick;
            }
            length += gap;
        }
    }

    /** Seven equal papers written once and referred to six times: about 11,900 bytes, seven times that written out. */
    void seedCompactPage() {
        seedCompactPage(false);
    }

    private void seedCompactPage(boolean onOneLine) {
        ItemStack[] one = new ItemStack[SharedDatabaseServers.PAGE_SIZE];
        one[1] = new ItemStack(Material.DIAMOND, 5);
        one[2] = big(Material.PAPER, 11_000, 2);
        one[2].setAmount(2);
        StringBuilder text = new StringBuilder(SharedDatabaseServers.serialize(one).replace("  '2':\n", "  '2': &a\n"));
        for (int slot = 3; slot < 9; slot++) {
            text.append("  '").append(slot).append("': *a\n");
        }
        servers.bagStore().insert(RemoteBagData.create(owner.getUniqueId(), PAGE,
                (onOneLine ? PageRoomTest.Form.ALL_ON_ONE_LINE : PageRoomTest.Form.AS_WRITTEN_HERE).of(text.toString())));
    }

    void numberKey(Window window, int slot) {
        Bukkit.getPluginManager().callEvent(new InventoryClickEvent(window.view(), InventoryType.SlotType.CONTAINER,
                slot, ClickType.NUMBER_KEY, InventoryAction.HOTBAR_SWAP, HOTBAR));
        mock.getScheduler().performTicks(2L);
    }

    static void shift(Window window, int slot) {
        window.click(slot, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);
    }

    /** Waits until the page's write is answered; the page then accepts the next change. */
    static void settle(Server server, Window window) {
        assertThat(server.awaitUntil("the page's write is answered", window.gui::isWriteSettled)).isTrue();
    }

    List<String> toldPlayer() {
        List<String> told = new ArrayList<>();
        for (String next = owner.nextMessage(); next != null; next = owner.nextMessage()) {
            told.add(org.bukkit.ChatColor.stripColor(next));
        }
        return told;
    }

    /** Closes the page, stops the server and starts it again with the player back: what was given back has arrived. */
    Server restart(Server server, Window window) throws Exception {
        window.close();
        server.shutdown();
        server.runMainThread();
        Server next = newServer("restarted");
        next.join(owner);
        next.pumpTicks(500L);
        return next;
    }

    int total(Material material) {
        return servers.total(material, owner.getUniqueId(), owner);
    }

    String stored() {
        RemoteBagData row = servers.storedRow(owner.getUniqueId(), PAGE);
        return row == null ? null : row.getContents();
    }

    @Test
    @DisplayName("An item with four-byte characters fits a three-byte MySQL table")
    void fourByteCharactersOnOlderTables() throws Exception {
        startLimited();
        try (Connection sqlite = DriverManager.getConnection("jdbc:sqlite:" + dir.resolve("shared.db"));
             var statement = sqlite.createStatement()) {
            for (String change : List.of("INSERT", "UPDATE")) {
                statement.execute("CREATE TRIGGER charset_" + change + " BEFORE " + change + " ON remote_bags"
                        + " WHEN NEW.contents GLOB ('*[' || char(65536) || '-' || char(1114111) || ']*')"
                        + " BEGIN SELECT RAISE(ABORT, 'Incorrect string value for column contents'); END");
            }
        }
        servers.seedPage(owner.getUniqueId(), PAGE,
                SharedDatabaseServers.pageWith(1, new ItemStack(Material.DIAMOND, 5)));
        ItemStack book = namedBook();
        assertThat(SharedDatabaseServers.serialize(new ItemStack[] {book})).contains("😀");
        owner.getInventory().setItem(HOTBAR, book);
        Server server = newServer("A");
        Window window = server.openAsOwner(owner, PAGE);
        numberKey(window, 1);
        servers.awaitStorageCallsSettled();
        Server next = restart(server, window);

        assertThat(total(Material.DIAMOND)).isEqualTo(5);
        assertThat(total(Material.BOOK)).isEqualTo(1);
        assertThat(stored()).contains("中文").doesNotContain("😀");
        assertThat(servers.storedPage(owner.getUniqueId(), PAGE)[1]).isEqualTo(book);
        assertThat(next.openAsOwner(owner, PAGE).shown(1)).isEqualTo(book);
    }

    @Test
    void existingFourByteTextIsReadAndComparedAsStored() throws Exception {
        startWide();
        ItemStack book = namedBook();
        servers.seedPage(owner.getUniqueId(), PAGE, SharedDatabaseServers.pageWith(1, book));
        String original = stored();
        assertThat(original).contains("😀");
        Server server = newServer("A");
        Window window = server.openAsOwner(owner, PAGE);
        assertThat(window.shown(1)).isEqualTo(book);
        Server next = restart(server, window);
        assertThat(stored()).isEqualTo(original);

        Window again = next.openAsOwner(owner, PAGE);
        owner.getInventory().setItem(HOTBAR, new ItemStack(Material.DIAMOND));
        numberKey(again, 2);
        settle(next, again);
        assertThat(stored()).contains("中文").doesNotContain("😀");
        ItemStack[] page = servers.storedPage(owner.getUniqueId(), PAGE);
        assertThat(page[1]).isEqualTo(book);
        assertThat(page[2]).isEqualTo(new ItemStack(Material.DIAMOND));
    }

    @Test
    void refundTextWithFourByteCharacters() throws Exception {
        startLimited();
        Server server = newServer("A");
        server.manualPassesOnly();
        server.quit(owner);
        server.claimService.oweUndelivered(owner.getUniqueId(), owner.getUniqueId(), PAGE, List.of(namedBook()));
        server.runMainThread();
        servers.awaitStorageCallsSettled();
        try (Connection sqlite = DriverManager.getConnection("jdbc:sqlite:" + dir.resolve("shared.db"));
             var statement = sqlite.createStatement();
             var rows = statement.executeQuery("SELECT contents FROM remote_bag_refunds")) {
            assertThat(rows.next()).isTrue();
            String text = rows.getString(1);
            assertThat(text).contains("中文").doesNotContain("😀");
            var yaml = new org.bukkit.configuration.file.YamlConfiguration();
            yaml.loadFromString(text);
            assertThat(yaml.getList("items")).isEqualTo(List.of(namedBook()));
        }
    }

    private static ItemStack namedBook() {
        ItemStack book = new ItemStack(Material.BOOK);
        ItemMeta meta = book.getItemMeta();
        meta.setDisplayName("中文😀");
        book.setItemMeta(meta);
        return book;
    }

    // ==================== Changes that do not fit ====================

    @Test
    @DisplayName("Swapping a large item in for another one moves neither when the page would not fit")
    void swapThatDoesNotFit() throws Exception {
        startLimited();
        servers.seedPage(owner.getUniqueId(), PAGE, nearlyFullPage());
        owner.getInventory().setItem(HOTBAR, big(Material.BOOK, 11_000, 99));
        Server server = newServer("A");
        String before = stored();
        Window window = server.openAsOwner(owner, PAGE);
        toldPlayer();

        numberKey(window, 1);

        SoftAssertions softly = new SoftAssertions();
        softly.assertThat(window.shown(1)).as("slot 1").isEqualTo(new ItemStack(Material.DIAMOND, 5));
        softly.assertThat(owner.getInventory().getItem(HOTBAR)).as("hotbar").isEqualTo(big(Material.BOOK, 11_000, 99));
        softly.assertThat(toldPlayer()).containsExactly(PUT_REFUSED);
        softly.assertThat(window.gui.isWriteSettled()).as("no write was started").isTrue();
        softly.assertThat(stored()).isEqualTo(before);

        // The page stays editable: the same diamonds come out on their own.
        shift(window, 1);
        settle(server, window);
        restart(server, window);
        softly.assertThat(total(Material.DIAMOND)).as("diamonds after a restart").isEqualTo(5);
        softly.assertThat(total(Material.BOOK)).as("books after a restart").isEqualTo(1);
        softly.assertThat(total(Material.PAPER)).as("papers after a restart").isEqualTo(5);
        softly.assertThat(SharedDatabaseServers.count(owner.getInventory(), Material.DIAMOND)).as("taken out").isEqualTo(5);
        softly.assertAll();
    }

    @Test
    @DisplayName("Swapping with the cursor moves neither item when the page would not fit")
    void cursorSwapThatDoesNotFit() throws Exception {
        startLimited();
        servers.seedPage(owner.getUniqueId(), PAGE, nearlyFullPage());
        Server server = newServer("A");
        Window window = server.openAsOwner(owner, PAGE);
        toldPlayer();
        owner.setItemOnCursor(big(Material.BOOK, 11_000, 99));

        window.click(1, ClickType.LEFT, InventoryAction.SWAP_WITH_CURSOR);

        assertThat(window.shown(1)).isEqualTo(new ItemStack(Material.DIAMOND, 5));
        assertThat(owner.getItemOnCursor()).isEqualTo(big(Material.BOOK, 11_000, 99));
        assertThat(toldPlayer()).containsExactly(PUT_REFUSED);
        restart(server, window);
        assertThat(total(Material.DIAMOND)).isEqualTo(5);
        assertThat(total(Material.BOOK)).isEqualTo(1);
    }

    @Test
    @DisplayName("Putting in an item that does not fit leaves it with the player, with one message")
    void putInThatDoesNotFit() throws Exception {
        startLimited();
        servers.seedPage(owner.getUniqueId(), PAGE, nearlyFullPage());
        owner.getInventory().setItem(OWN_INDEX, big(Material.BOOK, 11_000, 99));
        Server server = newServer("A");
        Window window = server.openAsOwner(owner, PAGE);
        toldPlayer();

        shift(window, OWN_SLOT);

        assertThat(owner.getInventory().getItem(OWN_INDEX)).isEqualTo(big(Material.BOOK, 11_000, 99));
        assertThat(toldPlayer()).containsExactly(PUT_REFUSED);
        assertThat(window.gui.isWriteSettled()).isTrue();
        restart(server, window);
        assertThat(total(Material.BOOK)).isEqualTo(1);
    }

    @Test
    @DisplayName("A shift-click fills up the stacks that fit and leaves the rest with the player")
    void shiftClickThatFitsInPart() throws Exception {
        startLimited();
        ItemStack[] page = nearlyFullPage();
        page[7] = big(Material.BOOK, 5_000, 8);
        page[7].setAmount(60);
        page[6] = null;
        page[8] = big(Material.PAPER, 9_000, 9);
        servers.seedPage(owner.getUniqueId(), PAGE, page);
        ItemStack books = big(Material.BOOK, 5_000, 8);
        books.setAmount(20);
        owner.getInventory().setItem(OWN_INDEX, books);
        Server server = newServer("A");
        Window window = server.openAsOwner(owner, PAGE);
        toldPlayer();

        shift(window, OWN_SLOT);
        settle(server, window);

        assertThat(window.shown(7).getAmount()).isEqualTo(64);
        assertThat(owner.getInventory().getItem(OWN_INDEX).getAmount()).isEqualTo(16);
        assertThat(toldPlayer()).containsExactly(PUT_REFUSED);
        restart(server, window);
        assertThat(total(Material.BOOK)).isEqualTo(80);
        assertThat(SharedDatabaseServers.count(servers.storedPage(owner.getUniqueId(), PAGE), Material.BOOK)).isEqualTo(64);
    }

    @Test
    @DisplayName("A drag fills the slots that fit and leaves the rest on the cursor")
    void dragThatFitsInPart() throws Exception {
        startLimited();
        ItemStack[] page = nearlyFullPage();
        page[6] = null;
        servers.seedPage(owner.getUniqueId(), PAGE, page);
        Server server = newServer("A");
        Window window = server.openAsOwner(owner, PAGE);
        toldPlayer();
        ItemStack books = big(Material.BOOK, 7_000, 8);
        books.setAmount(3);
        owner.setItemOnCursor(books);
        Map<Integer, ItemStack> slots = new HashMap<>();
        for (int slot : new int[] {10, 11, 12}) {
            slots.put(slot, books.asOne());
        }
        Bukkit.getPluginManager().callEvent(new InventoryDragEvent(window.view(), null, books, false, slots));
        mock.getScheduler().performTicks(2L);
        settle(server, window);

        assertThat(toldPlayer()).containsExactly(PUT_REFUSED);
        assertThat(owner.getItemOnCursor().getAmount()).isEqualTo(1);
        restart(server, window);
        assertThat(total(Material.BOOK)).isEqualTo(3);
        assertThat(SharedDatabaseServers.count(servers.storedPage(owner.getUniqueId(), PAGE), Material.BOOK)).isEqualTo(2);
    }

    @Test
    @DisplayName("Moving an item to a slot that makes the page one byte too long is refused")
    void rearrangingAtTheLimit() throws Exception {
        startLimited();
        ItemStack[] page = nearlyFullPage();
        page[9] = page[1];
        page[1] = null;
        page[1] = filler(page, 1, COLUMN_BYTES);
        servers.seedPage(owner.getUniqueId(), PAGE, page);
        assertThat(bytes(stored())).isEqualTo(COLUMN_BYTES);
        Server server = newServer("A");
        Window window = server.openAsOwner(owner, PAGE);
        toldPlayer();
        window.pickUp(9);
        settle(server, window);

        window.place(10);

        assertThat(toldPlayer()).containsExactly(PUT_REFUSED);
        assertThat(owner.getItemOnCursor()).isEqualTo(new ItemStack(Material.DIAMOND, 5));
        window.place(9);
        settle(server, window);
        assertThat(bytes(stored())).isEqualTo(COLUMN_BYTES);
        window.pickUp(9);
        settle(server, window);
        restart(server, window);
        assertThat(total(Material.DIAMOND)).isEqualTo(5);
    }

    @Test
    @DisplayName("A page of exactly the largest size is stored, and one byte more is refused")
    void theExactLimit() throws Exception {
        startLimited();
        ItemStack[] page = nearlyFullPage();
        servers.seedPage(owner.getUniqueId(), PAGE, page);
        Server server = newServer("A");
        Window window = server.openAsOwner(owner, PAGE);
        toldPlayer();
        ItemStack oneTooMany = filler(page, 9, COLUMN_BYTES + 1);
        owner.getInventory().setItem(HOTBAR, oneTooMany);

        numberKey(window, 9);

        assertThat(owner.getInventory().getItem(HOTBAR)).isEqualTo(oneTooMany);
        assertThat(toldPlayer()).containsExactly(PUT_REFUSED);

        ItemStack exact = filler(page, 9, COLUMN_BYTES);
        owner.getInventory().setItem(HOTBAR, exact);
        numberKey(window, 9);
        settle(server, window);

        assertThat(window.shown(9)).isEqualTo(exact);
        assertThat(bytes(stored())).isEqualTo(COLUMN_BYTES);
        shift(window, 1);
        settle(server, window);
        restart(server, window);
        assertThat(total(Material.DIAMOND)).isEqualTo(5);
        assertThat(total(Material.STICK)).isEqualTo(1);
    }

    // ==================== Pages stored in a shorter form ====================

    @Test
    @DisplayName("Whole stacks leave a page stored in a shorter form one by one")
    void compactPageIsEmptiedStackByStack() throws Exception {
        startLimited();
        seedCompactPage();
        Server server = newServer("A");
        Window window = server.openAsOwner(owner, PAGE);
        toldPlayer();
        int size = bytes(stored());
        SoftAssertions softly = new SoftAssertions();
        // Slot 2 holds the one paper that is written out; the others only refer to it.
        for (int slot : new int[] {1, 2}) {
            shift(window, slot);
            settle(server, window);
            softly.assertThat(servers.storedPage(owner.getUniqueId(), PAGE)[slot]).as("slot " + slot).isNull();
            softly.assertThat(bytes(stored())).as("stored size without slot " + slot).isLessThan(size);
            size = bytes(stored());
        }
        // Without this one the page fits written out in full, as every other page is.
        shift(window, 5);
        settle(server, window);
        softly.assertThat(stored()).isEqualTo(SharedDatabaseServers.serialize(servers.storedPage(owner.getUniqueId(), PAGE)));
        softly.assertThat(toldPlayer()).isEmpty();
        Server next = restart(server, window);
        softly.assertThat(total(Material.DIAMOND)).as("diamonds").isEqualTo(5);
        softly.assertThat(total(Material.PAPER)).as("papers").isEqualTo(14);
        softly.assertThat(SharedDatabaseServers.count(owner.getInventory(), Material.DIAMOND)).isEqualTo(5);
        Window again = next.openAsOwner(owner, PAGE);
        softly.assertThat(again.isEdit()).isTrue();
        for (int slot : new int[] {3, 4, 6, 7, 8}) {
            shift(again, slot);
            settle(next, again);
        }
        softly.assertThat(servers.storedPage(owner.getUniqueId(), PAGE)).as("the emptied page").containsOnlyNulls();
        softly.assertThat(total(Material.PAPER)).isEqualTo(14);
        softly.assertAll();
    }

    @Test
    @DisplayName("Part of a stack that would no longer fit stays, and the player is told to take the whole stack")
    void partOfAStackFromACompactPage() throws Exception {
        startLimited();
        // Written out once more, this paper alone is longer than the page may still grow.
        ItemStack[] one = new ItemStack[SharedDatabaseServers.PAGE_SIZE];
        one[2] = big(Material.PAPER, 38_000, 2);
        one[2].setAmount(2);
        String text = SharedDatabaseServers.serialize(one).replace("  '2':\n", "  '2': &a\n") + "  '3': *a\n";
        servers.bagStore().insert(RemoteBagData.create(owner.getUniqueId(), PAGE, text));
        Server server = newServer("A");
        Window window = server.openAsOwner(owner, PAGE);
        toldPlayer();

        window.click(3, ClickType.RIGHT, InventoryAction.PICKUP_HALF);

        assertThat(toldPlayer()).containsExactly(TAKE_REFUSED);
        assertThat(window.shown(3).getAmount()).isEqualTo(2);
        assertThat(stored()).isEqualTo(text);
        window.pickUp(3);
        settle(server, window);
        assertThat(owner.getItemOnCursor().getAmount()).isEqualTo(2);
        restart(server, window);
        assertThat(total(Material.PAPER)).isEqualTo(4);
    }

    @Test
    @DisplayName("An item put into a page stored in a shorter form is stored with the rest unchanged")
    void putIntoACompactPage() throws Exception {
        startLimited();
        seedCompactPage();
        owner.getInventory().setItem(HOTBAR, big(Material.BOOK, 11_000, 99));
        Server server = newServer("A");
        Window window = server.openAsOwner(owner, PAGE);

        numberKey(window, 1);
        settle(server, window);
        restart(server, window);

        ItemStack[] page = servers.storedPage(owner.getUniqueId(), PAGE);
        assertThat(page[1]).isEqualTo(big(Material.BOOK, 11_000, 99));
        assertThat(SharedDatabaseServers.count(page, Material.PAPER)).isEqualTo(14);
        assertThat(total(Material.DIAMOND)).isEqualTo(5);
        assertThat(total(Material.BOOK)).isEqualTo(1);
    }

    @Test
    @DisplayName("A page stored on one line can be changed, and opens again after a restart")
    void putIntoAPageOnOneLine() throws Exception {
        startLimited();
        seedCompactPage(true);
        owner.getInventory().setItem(HOTBAR, big(Material.BOOK, 11_000, 99));
        Server server = newServer("A");
        Window window = server.openAsOwner(owner, PAGE);
        toldPlayer();

        numberKey(window, 1);
        settle(server, window);
        assertThat(toldPlayer()).isEmpty();
        assertThat(servers.storedPage(owner.getUniqueId(), PAGE)[1]).isEqualTo(big(Material.BOOK, 11_000, 99));
        Server next = restart(server, window);

        assertThat(SharedDatabaseServers.count(owner.getInventory(), Material.DIAMOND)).isEqualTo(5);
        Window again = next.openAsOwner(owner, PAGE);
        assertThat(again.isEdit()).isTrue();
        for (int slot = 1; slot < 9; slot++) {
            shift(again, slot);
            settle(next, again);
        }
        assertThat(SharedDatabaseServers.count(owner.getInventory(), Material.BOOK)).isEqualTo(1);
        assertThat(SharedDatabaseServers.count(owner.getInventory(), Material.PAPER)).isEqualTo(14);
        assertThat(servers.storedPage(owner.getUniqueId(), PAGE)).containsOnlyNulls();
    }

    // ==================== Stores that hold more ====================

    @Test
    @DisplayName("A column that was made larger stores a page of 70 KB and gives it back")
    void widerColumn() throws Exception {
        startWide();
        seventyKilobytes();
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = Backend.class, names = {"SQLITE", "JSON"})
    @DisplayName("SQLite and JSON store a page of 70 KB and give it back")
    void otherStores(Backend backend) throws Exception {
        start(backend);
        reportStoreType(backend.name().toLowerCase(java.util.Locale.ROOT));
        seventyKilobytes();
    }

    private void seventyKilobytes() throws Exception {
        servers.seedPage(owner.getUniqueId(), PAGE, nearlyFullPage());
        owner.getInventory().setItem(HOTBAR, big(Material.BOOK, 11_000, 99));
        Server server = newServer("A");
        Window window = server.openAsOwner(owner, PAGE);
        toldPlayer();
        numberKey(window, 1);
        settle(server, window);
        assertThat(bytes(stored())).isGreaterThan(70_000);
        assertThat(toldPlayer()).isEmpty();
        Server next = restart(server, window);
        Window again = next.openAsOwner(owner, PAGE);
        shift(again, 1);
        settle(next, again);
        assertThat(SharedDatabaseServers.count(owner.getInventory(), Material.BOOK)).isEqualTo(1);
        assertThat(SharedDatabaseServers.count(owner.getInventory(), Material.DIAMOND)).isEqualTo(5);
        assertThat(Arrays.stream(servers.storedPage(owner.getUniqueId(), PAGE)).filter(item -> item != null).count()).isEqualTo(5);
    }

    /** SnakeYAML reads this many characters unless told otherwise. */
    static final int YAML_CHARACTERS = 3 * 1024 * 1024;

    /** An item that takes about {@code characters} in the stored page, in lines of a book page's length. */
    static ItemStack manyLines(Material material, int characters) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.setLore(java.util.Collections.nCopies(characters / 1_000, "n".repeat(1_000)));
        item.setItemMeta(meta);
        return item;
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"SQLite", "a larger MySQL column"})
    @DisplayName("A page of more than 3,145,728 characters opens again after a restart with every item")
    void veryLongPageOpensAgain(String where) throws Exception {
        if ("SQLite".equals(where)) {
            start(Backend.SQLITE);
            reportStoreType("sqlite");
        } else {
            startWide();
        }
        ItemStack[] page = new ItemStack[SharedDatabaseServers.PAGE_SIZE];
        page[1] = new ItemStack(Material.DIAMOND, 5);
        page[2] = manyLines(Material.PAPER, 1_600_000);
        servers.seedPage(owner.getUniqueId(), PAGE, page);
        page[40] = manyLines(Material.BOOK, 1_600_000);
        owner.getInventory().setItem(HOTBAR, page[40]);
        Server server = newServer("A");
        Window window = server.openAsOwner(owner, PAGE);
        toldPlayer();
        numberKey(window, 40);
        settle(server, window);
        assertThat(toldPlayer()).isEmpty();
        assertThat(stored()).isEqualTo(SharedDatabaseServers.serialize(page)).hasSizeGreaterThan(YAML_CHARACTERS);
        Server next = restart(server, window);

        assertThat(next.bagService.readPage(owner.getUniqueId(), PAGE).getItems()).isEqualTo(Arrays.copyOf(page, 54));
        Window again = next.openAsOwner(owner, PAGE);
        assertThat(again.isEdit()).isTrue();
        for (int slot : new int[] {1, 2, 40}) {
            assertThat(again.shown(slot)).as("slot " + slot).isEqualTo(page[slot]);
            shift(again, slot);
            settle(next, again);
        }
        assertThat(servers.storedPage(owner.getUniqueId(), PAGE)).containsOnlyNulls();
        assertThat(SharedDatabaseServers.count(owner.getInventory(), Material.DIAMOND)).isEqualTo(5);
        assertThat(SharedDatabaseServers.count(owner.getInventory(), Material.PAPER)).isEqualTo(1);
        assertThat(SharedDatabaseServers.count(owner.getInventory(), Material.BOOK)).isEqualTo(1);
    }
}

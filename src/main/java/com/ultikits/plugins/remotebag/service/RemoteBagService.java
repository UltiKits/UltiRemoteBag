package com.ultikits.plugins.remotebag.service;
import com.ultikits.plugins.remotebag.text.BagText;
import com.ultikits.ultitools.annotations.Autowired;

import com.ultikits.plugins.remotebag.config.RemoteBagConfig;
import com.ultikits.plugins.remotebag.entity.RemoteBagData;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.annotations.Service;
import com.ultikits.ultitools.entities.WhereCondition;
import com.ultikits.ultitools.exceptions.DataAccessException;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.utils.EconomyUtils;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.Tag;
import org.yaml.snakeyaml.reader.StreamReader;
import org.yaml.snakeyaml.representer.Representer;
import org.yaml.snakeyaml.scanner.ScannerImpl;
import org.yaml.snakeyaml.tokens.ScalarToken;
import org.yaml.snakeyaml.tokens.Token;
import org.yaml.snakeyaml.DumperOptions;

import java.io.StringReader;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletableFuture;
import com.ultikits.ultitools.scheduling.Scheduler;
import java.util.function.BinaryOperator;
import java.util.stream.Collectors;

/**
 * Service for remote bag operations.
 *
 * @author wisdomme
 * @version 1.0.0
 */
@Service
public class RemoteBagService {

    @Autowired
    private BagText bagText;

    private final UltiToolsPlugin plugin;
    private final RemoteBagConfig config;

    private DataOperator<RemoteBagData> dataOperator;

    @com.ultikits.ultitools.annotations.Autowired
    private BagEditClaimService claimService;

    /**
     * Read cache of players' bag pages, {@code Map<PlayerUUID, Map<PageNumber, ItemStack[]>>}, for the
     * views that only display them (the main window's counts, {@code /bag list}). Both map levels are concurrent:
     * committed saves update a page from the storage pool while the main thread reads or changes the cache (#57).
     * <p>
     * Nothing is ever written to the database from it (UltiKits/UltiRemoteBag#54; maintainer decision of
     * 2026-10-06 00:04). A page is written only by its own window, from what that window shows, and only if
     * the stored page is still what the window read ({@link #savePage}); a page is created, cleared or deleted
     * from what the database holds at that moment. An entry belongs to the session that read it: the owner's
     * is dropped when they quit this server, and one read for another player is dropped when the view or
     * command that read it is done, unless that player is on this server ({@link #forgetUnlessOnline}).
     */
    private final Map<UUID, Map<Integer, ItemStack[]>> bagCache = new ConcurrentHashMap<>();

    // IDs stay fixed across saves. Never merge inventories or discard a legacy row.
    private static final Comparator<RemoteBagData> ROW_ORDER =
            Comparator.comparing(RemoteBagData::getId, Comparator.nullsLast(Comparator.naturalOrder()));

    /** Persisted-slot ceiling; never lowered when configuration shrinks. */
    static final int MAX_PAGE_SLOTS = RemoteBagConfig.MAX_ADDRESSABLE_SLOTS;

    /** What a MySQL {@code TEXT} column holds, in bytes. */
    private static final int TEXT_COLUMN_BYTES = 65_535;

    /** The longest page text the database takes, in bytes; {@code Integer.MAX_VALUE} when it sets no limit. Only rises. */
    private volatile int pageRoom = Integer.MAX_VALUE;

    public RemoteBagService(UltiToolsPlugin plugin, RemoteBagConfig config) {
        this.plugin = plugin;
        this.config = config;
    }

    /**
     * Initialize the service.
     */
    public void init() {
        this.dataOperator = plugin.getDataOperator(RemoteBagData.class);
    }

    /**
     * Sets how long a page may be. On MySQL that is what a {@code TEXT} column holds, until a check run by
     * {@code storage} shows that this column was made larger; SQLite and JSON set no limit and are not checked.
     */
    void measurePageRoom(String storeType, java.util.concurrent.Executor storage) {
        if ("mysql".equalsIgnoreCase(storeType)) {
            pageRoom = TEXT_COLUMN_BYTES;
            storage.execute(this::checkColumn);
        }
    }

    /** Writes a row one byte longer than a {@code TEXT} column holds, reads it back, and rolls it back. */
    private void checkColumn() {
        String text = "x".repeat(TEXT_COLUMN_BYTES + 1);
        RemoteBagData row = RemoteBagData.create(new UUID(0L, 0L), 0, text);
        row.setId("size-check:" + UUID.randomUUID());
        boolean[] larger = new boolean[1];
        try {
            dataOperator.transaction(() -> {
                dataOperator.insert(row);
                RemoteBagData stored = dataOperator.getById(row.getId());
                larger[0] = stored != null && text.equals(stored.getContents());
                throw new java.util.concurrent.CancellationException("rolls the row back");
            });
        } catch (java.util.concurrent.CancellationException rolledBack) {
            pageRoom = larger[0] ? Integer.MAX_VALUE : TEXT_COLUMN_BYTES;
        } catch (Exception e) {
            // 22001 is the answer of a column that is not larger. Any other failure is named by its cause: the
            // exception's own message can quote the whole row.
            if (!(e.getCause() instanceof SQLException refused && "22001".equals(refused.getSQLState()))) {
                plugin.getLogger().warn(bagText.log("log.page_size_unknown",
                        String.valueOf(e.getCause() == null ? e.getClass().getName() : e.getCause())));
            }
        }
        try {
            if (dataOperator.getById(row.getId()) != null) {
                // A table without transactions keeps the row.
                dataOperator.delById(row.getId());
            }
            if (dataOperator.getById(row.getId()) == null) {
                return;
            }
        } catch (RuntimeException e) {
            // Whether the row is there is unknown: the line below names it.
        }
        plugin.getLogger().error(bagText.log("log.page_size_row_left", row.getId()));
    }

    /** The longest text that may be written over {@code read}: at least as long as what is stored now. */
    int roomFor(PageRead read) {
        int room = pageRoom;
        return room == Integer.MAX_VALUE || read.contents == null ? room : Math.max(room, PageRoom.bytes(read.contents));
    }

    /**
     * The page as every save writes it: {@link #serializePage}, or, when that is too long for the database, with the
     * unchanged slots kept as they are stored. {@link PageRoom} says beforehand whether it fits. Main thread only.
     *
     * @param read what the window read, or what its last save wrote
     */
    public String encodePage(ItemStack[] items, PageRead read) {
        String text = serializeItems(items);
        int room = roomFor(read);
        return room == Integer.MAX_VALUE || PageRoom.bytes(text) <= room ? text : PageRoom.keepingStoredText(items, read);
    }

    /**
     * Get number of pages a player has access to.
     */
    public int getPlayerMaxPages(Player player) {
        if (!config.isPermissionBasedPages()) {
            return config.getMaxPages();
        }
        
        for (int i = config.getMaxPages(); i >= 1; i--) {
            if (player.hasPermission(config.getPermissionPrefix() + i)) {
                return i;
            }
        }
        
        return config.getDefaultPages();
    }
    
    /**
     * Load bag from database if not in cache.
     *
     * @param playerUuid 玩家 UUID
     */
    public void loadBagIfNeeded(UUID playerUuid) {
        if (bagCache.containsKey(playerUuid)) {
            return;
        }

        cacheRows(playerUuid, readRows(playerUuid));
    }

    /** Fetch only storage data on the worker. Item decoding belongs on the player thread. */
    public List<RemoteBagData> readRows(UUID playerUuid) {
        return dataOperator.query().where("player_uuid").eq(playerUuid.toString()).list();
    }

    public void cacheRows(UUID playerUuid, List<RemoteBagData> data) {
        Map<Integer, ItemStack[]> pages = new ConcurrentHashMap<>();
        for (RemoteBagData bagData : data.stream().collect(Collectors.toMap(
                RemoteBagData::getPageNumber, row -> row, BinaryOperator.minBy(ROW_ORDER))).values()) {
            PageRead read = decodePage(playerUuid, bagData.getPageNumber(), bagData);
            pages.put(bagData.getPageNumber(), read.getItems());
        }

        bagCache.put(playerUuid, pages);
    }
    
    /**
     * Get a specific bag page.
     */
    public ItemStack[] getBagPage(UUID playerUuid, int page) {
        Map<Integer, ItemStack[]> pages = bagCache.get(playerUuid);
        if (pages == null) {
            return null;
        }
        return pages.get(page);
    }
    
    /**
     * What one window read of one stored page: its items, and what it must still find stored for its
     * save to be written ({@link #savePage}).
     */
    public enum PageStatus {
        ABSENT, READY, DAMAGED_SLOTS, UNREADABLE
    }

    public static final class PageRead {
        private final ItemStack[] items;
        private final PageStatus status;
        private final String contents;
        private final long lastUpdated;
        private final Set<Integer> damagedSlots;

        PageRead(ItemStack[] items, boolean stored, String contents, long lastUpdated) {
            this(items, stored ? PageStatus.READY : PageStatus.ABSENT, contents, lastUpdated, Set.of());
        }

        private PageRead(ItemStack[] items, PageStatus status, String contents, long lastUpdated) {
            this(items, status, contents, lastUpdated, Set.of());
        }

        private PageRead(ItemStack[] items, PageStatus status, String contents, long lastUpdated,
                         Set<Integer> damagedSlots) {
            this.items = items;
            this.status = status;
            this.contents = contents;
            this.lastUpdated = lastUpdated;
            this.damagedSlots = Set.copyOf(damagedSlots);
        }

        /** The page's items as read. */
        public ItemStack[] getItems() {
            return items;
        }

        /** Whether a row was stored for the page when it was read. */
        public boolean isStored() {
            return status != PageStatus.ABSENT;
        }

        public PageStatus getStatus() {
            return status;
        }

        public boolean isWritable() {
            return status == PageStatus.ABSENT || status == PageStatus.READY;
        }

        /**
         * The slot indexes this page holds that could not be read, in ascending order; empty unless
         * {@link #getStatus()} is {@link PageStatus#DAMAGED_SLOTS}. The window shows these slots as unusable
         * instead of as empty, and never writes the page over them.
         */
        public Set<Integer> getDamagedSlots() {
            return damagedSlots;
        }

        /** The stored contents as read, in the storage format; {@code null} when none were stored. */
        public String getContents() {
            return contents;
        }
    }

    /**
     * Reads one page from the database for a window that shows it, and refreshes this page in the read
     * cache if the player's bag is cached. The window keeps the result: its save is written only if the
     * stored page is still this (UltiKits/UltiRemoteBag#54).
     *
     * @param playerUuid the bag's owner
     * @param page       the page number
     * @return the page as stored now; an empty page, not stored, when no row exists
     * @throws java.util.concurrent.CompletionException if the storage read fails or exceeds the claim service's
     *         caller deadline; this is never represented as an empty page
     */
    public PageRead readPage(UUID playerUuid, int page) {
        // Only raw storage access runs off-thread. Bukkit item decoding and cache publication stay with
        // the caller, so a timed-out read cannot later replace a view or its cached baseline.
        List<RemoteBagData> rows = claimService == null ? storedRows(playerUuid, page)
                : claimService.readWithinDeadline(() -> storedRows(playerUuid, page));
        PageRead read = rows.isEmpty()
                ? new PageRead(new ItemStack[MAX_PAGE_SLOTS], false, null, 0L)
                : decodePage(playerUuid, page, rows.get(0));
        Map<Integer, ItemStack[]> pages = bagCache.get(playerUuid);
        if (pages != null && read.isStored()) {
            pages.put(page, com.ultikits.plugins.remotebag.util.ItemReturns.deepCopy(read.getItems()));
        }
        return read;
    }

    /**
     * Saves one page from the window that shows it, so that it can never overwrite a change another server
     * sharing the database made to the page (UltiKits/UltiRemoteBag#54; maintainer decision of 2026-10-06
     * 00:04).
     * <p>
     * The write is {@code DataOperator#updateIf} conditioned on the stored contents {@code read} saw (on its
     * {@code last_updated} for a row whose contents were {@code NULL}), so it applies only if nobody has
     * written the page since the window read it. A page that had no row is inserted only if it still has none.
     * Otherwise nothing is written, {@code log_bag_update_failed} is logged, and the stored page stays as the
     * other writer left it: an item this window put in is then not in the bag, and an item it took out is
     * still stored (two servers cannot have one page open for editing at once, so this takes a writer outside
     * the module, or a server that stalled past {@code lock.timeout_seconds}). Only this page is written; no
     * other page of the player is touched. On MySQL the comparison follows the column's collation, which
     * ignores letter case: a change that only altered the case of an item's text is not detected.
     *
     * @param playerUuid the bag's owner
     * @param page       the page number
     * @param items      what the window shows now
     * @param read       what the window read, or what its last save wrote
     * @return the page as now stored, for the window's next save; {@code null} if nothing was written
     */
    public PageRead savePage(UUID playerUuid, int page, ItemStack[] items, PageRead read) {
        return write(playerUuid, page, items, encodePage(items, read), read, true);
    }

    /**
     * The page as stored after a write of {@code contents} that is known to have landed, for the window's next save.
     *
     * @param items    the items written
     * @param contents {@code items} in the storage format
     * @return what the window's next save is conditioned on
     */
    public PageRead storedRead(ItemStack[] items, String contents) {
        return new PageRead(com.ultikits.plugins.remotebag.util.ItemReturns.deepCopy(items), true, contents, 0L);
    }

    /**
     * Runs {@code action} in one transaction of the page table's operator (UltiKits/UltiRemoteBag#54, gate 1 round 2).
     * On SQLite and MySQL the framework gives every operator of one module the same transaction manager, whose
     * connection is bound to the calling thread: a claim written through the claims operator inside {@code action}
     * is in the same transaction. On JSON, which belongs to one server, only this table's changes are rolled back.
     *
     * @param action what to run
     * @param <R>    its result
     * @return what {@code action} returned, after the commit
     * @throws Exception what {@code action} or the commit threw, after the rollback
     */
    public <R> R inPageTransaction(java.util.concurrent.Callable<R> action) throws Exception {
        return dataOperator.transaction(action);
    }

    /**
     * The page's items written out in full in the storage format. Run where the items may be read (the main thread).
     *
     * @param items the page's items
     * @return the stored form
     */
    public String serializePage(ItemStack[] items) {
        return serializeItems(items);
    }

    /**
     * The write of {@link #savePage}, with the contents already in the storage format and without its log line:
     * the caller decides what a write that was not applied means (UltiKits/UltiRemoteBag#54). Safe off the main
     * thread: it touches no Bukkit state.
     *
     * @param playerUuid the bag's owner
     * @param page       the page number
     * @param items      what the window shows (kept as the stored page's items in the result)
     * @param contents   {@code items} in the storage format ({@link #encodePage})
     * @param read       what the window read, or what its last save wrote
     * @return the page as now stored; {@code null} if nothing was written because the stored page is not
     *         {@code read} (or no longer exists)
     * @throws RuntimeException a storage failure, as the data operator reports it
     */
    public PageRead writePage(UUID playerUuid, int page, ItemStack[] items, String contents, PageRead read) {
        return write(playerUuid, page, items, contents, read, false);
    }

    private PageRead write(UUID playerUuid, int page, ItemStack[] items, String contents, PageRead read, boolean logMiss) {
        if (!read.isWritable()) {
            return null;
        }
        List<RemoteBagData> rows = storedRows(playerUuid, page);
        boolean written;
        RemoteBagData target = null;
        if (rows.isEmpty()) {
            // The row this window read was deleted since (another server, an administrator): nothing to
            // write it over, and re-creating it would undo the deletion (UltiKits/UltiRemoteBag#50).
            written = !read.isStored() && insertPage(playerUuid, page, contents);
        } else if (!read.isStored()) {
            // A row was created for this page since the window read none: it is somebody else's.
            written = false;
        } else {
            target = rows.get(0);
            WhereCondition asRead = read.contents != null
                    ? WhereCondition.builder().column("contents").value(read.contents).build()
                    : WhereCondition.builder().column("last_updated").value(read.lastUpdated).build();
            target.setContents(contents);
            target.setLastUpdated(System.currentTimeMillis());
            try {
                written = dataOperator.updateIf(target, asRead);
            } catch (DataAccessException e) {
                // updateIf wraps a field-access failure of the write in this exception; any other storage
                // failure propagates exactly as it did.
                if (!(e.getCause() instanceof IllegalAccessException)) {
                    throw e;
                }
                plugin.getLogger().error(bagText.log("log_bag_update_failed"), e.getCause());
                return null;
            }
        }
        if (!written) {
            if (logMiss) {
                plugin.getLogger().error(bagText.log("log_bag_update_failed"));
            }
            return null;
        }
        // Detached from the window's live stacks: this is the window's next baseline (gate 2 Codex P1).
        ItemStack[] stored = com.ultikits.plugins.remotebag.util.ItemReturns.deepCopy(items);
        if (logMiss) {
            // A plain save: written with its own commit, so the display cache follows now. A fenced save's caller
            // updates it after its transaction committed (rememberWritten).
            rememberWritten(playerUuid, page, stored);
        }
        return new PageRead(stored, true, contents, target != null ? target.getLastUpdated() : 0L);
    }

    /**
     * Shows a page in the display cache as written, if the player's bag is cached. Called only once the write has
     * committed, so the cache never shows a page that a rollback took back (UltiKits/UltiRemoteBag#54, gate 1 R3-3).
     *
     * @param playerUuid the bag's owner
     * @param page       the page number
     * @param items      the page as written
     */
    public void rememberWritten(UUID playerUuid, int page, ItemStack[] items) {
        Map<Integer, ItemStack[]> pages = bagCache.get(playerUuid);
        if (pages != null) {
            pages.put(page, com.ultikits.plugins.remotebag.util.ItemReturns.deepCopy(items));
        }
    }

    /**
     * Inserts a page row, unless one is already stored for the page. Never overwrites a row.
     *
     * @return true if the row was inserted
     */
    private boolean insertPage(UUID playerUuid, int page, String contents) {
        if (!storedRows(playerUuid, page).isEmpty()) {
            return false;
        }
        // The lookup also finds legacy random IDs. The primary key arbitrates concurrent new inserts.
        RemoteBagData row = RemoteBagData.create(playerUuid, page, contents);
        row.setId(playerUuid + "_" + page);
        try {
            dataOperator.insert(row);
            return true;
        } catch (DataAccessException failure) {
            // Only a definite duplicate permits refunding a purchase. An unknown outcome must propagate.
            // MySQL ER_DUP_ENTRY or SQLite SQLITE_CONSTRAINT on the page primary key.
            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                if (cause instanceof SQLException sql && (sql.getErrorCode() == 1062
                        || (sql.getErrorCode() == 19 && String.valueOf(sql.getMessage())
                        .contains("UNIQUE constraint failed: remote_bags.id")))) {
                    return false;
                }
            }
            throw failure;
        }
    }

    /** The active row for this page, or an empty list when absent. */
    private List<RemoteBagData> storedRows(UUID playerUuid, int page) {
        List<RemoteBagData> rows = dataOperator.query()
                .where("player_uuid").eq(playerUuid.toString())
                .where("page_number").eq(page)
                .list();
        return rows.size() < 2 ? rows : List.of(Collections.min(rows, ROW_ORDER));
    }

    /**
     * Whether this player has any page in the cache at all.
     * <p>
     * Lets {@code /bag save} tell "there is nothing of yours on this server" from "everything is stored":
     * every change is written when it is made, so a cached page is always one that is stored.
     *
     * @param playerUuid 玩家 UUID
     * @return true if at least one page is cached for this player
     */
    public boolean hasCachedPages(UUID playerUuid) {
        Map<Integer, ItemStack[]> pages = bagCache.get(playerUuid);
        return pages != null && !pages.isEmpty();
    }

    /**
     * Re-reads a player's bag into the read cache, so a decision about which pages exist is made on what
     * the database holds now, not on what this server read earlier (another server may have added or
     * deleted pages since).
     *
     * @param playerUuid the player
     */
    public void refreshBag(UUID playerUuid) {
        bagCache.remove(playerUuid);
        loadBagIfNeeded(playerUuid);
    }

    /**
     * Drops a player's read cache entry unless that player is on this server, where their own session
     * keeps it until they quit. Called when an administrator's view or command for another player is done,
     * so no copy of a bag outlives the session that read it (UltiKits/UltiRemoteBag#54).
     *
     * @param playerUuid the bag's owner
     */
    public void forgetUnlessOnline(UUID playerUuid) {
        if (Bukkit.getServer() == null || Bukkit.getPlayer(playerUuid) == null) {
            bagCache.remove(playerUuid);
        }
    }

    /** Whether a stack represents an empty page slot (null, air, or non-positive amount). */
    static boolean isEmptySlot(ItemStack item) {
        return item == null || item.getType() == null || item.getType().isAir() || item.getAmount() <= 0;
    }

    /**
     * Serialize items to YAML string, skipping empty slots so only occupied slots take keys.
     */
    static String serializeItems(ItemStack[] items) {
        if (items == null) return "";

        YamlConfiguration yaml = new YamlConfiguration();
        for (int i = 0; i < items.length; i++) {
            if (!isEmptySlot(items[i])) {
                yaml.set("items." + i, items[i]);
            }
        }
        return storageYaml(yaml.saveToString());
    }

    /**
     * MySQL tables created by UltiTools-API through 7.7.1 can store only three-byte UTF-8.
     * YAML interprets escapes only in double quotes. Requote just the affected scalars so the
     * bytes of every other slot stay identical to those measured separately by PageRoom.
     */
    static String storageYaml(String text) {
        if (text.codePoints().noneMatch(Character::isSupplementaryCodePoint)) {
            return text;
        }
        LoaderOptions input = new LoaderOptions();
        input.setCodePointLimit(Integer.MAX_VALUE);
        ScannerImpl scanner = new ScannerImpl(new StreamReader(text), input);
        DumperOptions output = new DumperOptions();
        output.setDefaultScalarStyle(DumperOptions.ScalarStyle.DOUBLE_QUOTED);
        output.setSplitLines(false);
        Yaml quotes = new Yaml(output);
        StringBuilder result = new StringBuilder(text.length());
        int offset = 0;
        int points = 0;
        while (!scanner.checkToken(Token.ID.StreamEnd)) {
            if (scanner.getToken() instanceof ScalarToken scalar
                    && scalar.getValue().codePoints().anyMatch(Character::isSupplementaryCodePoint)) {
                // SnakeYAML marks count code points, whereas substring offsets count UTF-16 units.
                int start = text.offsetByCodePoints(offset, scalar.getStartMark().getIndex() - points);
                result.append(text, offset, start);
                points = scalar.getEndMark().getIndex();
                offset = text.offsetByCodePoints(start, points - scalar.getStartMark().getIndex());
                String quoted = quotes.dump(scalar.getValue()).stripTrailing();
                quoted.codePoints().forEach(cp -> {
                    if (Character.isSupplementaryCodePoint(cp)) {
                        result.append("\\U").append(HexFormat.of().withUpperCase().toHexDigits(cp));
                    } else {
                        result.append((char) cp);
                    }
                });
                if ("\r\n\u0085\u2028\u2029".indexOf(text.charAt(offset - 1)) >= 0) {
                    result.append('\n'); // A block scalar owns its final line break.
                }
            }
        }
        return result.append(text, offset, text.length()).toString();
    }
    
    private PageRead decodePage(UUID owner, int page, RemoteBagData row) {
        String data = row.getContents();
        ItemStack[] items = new ItemStack[MAX_PAGE_SLOTS];
        PageStatus status = PageStatus.READY;
        Set<Integer> damaged = new TreeSet<>();
        try {
            Yaml yaml = pageYaml(new DumperOptions());
            Node root = data == null ? null : yaml.compose(new StringReader(data));
            Set<String> seen = new HashSet<>();
            for (NodeTuple entry : slotNodes(root)) {
                String key = entry.getKeyNode() instanceof ScalarNode
                        ? ((ScalarNode) entry.getKeyNode()).getValue() : "<non-scalar key>";
                Integer slot = parseSlot(owner, page, key);
                if (slot == null) {
                    status = PageStatus.DAMAGED_SLOTS;
                    // An index that is not an index has no slot to mark; the page is unreadable in that key only.
                    damaged.add(UNPLACEABLE_SLOT);
                } else if (!seen.add(key)) {
                    items[slot] = null;
                    damaged.add(slot);
                    status = PageStatus.DAMAGED_SLOTS;
                    warnSkippedSlot(owner, page, key, "duplicate slot");
                } else {
                    ItemStack decoded = decodeSlot(yaml, entry.getValueNode());
                    if (decoded == null) {
                        warnSkippedSlot(owner, page, key, "unreadable item");
                        damaged.add(slot);
                        status = PageStatus.DAMAGED_SLOTS;
                    } else if (!isEmptySlot(decoded)) {
                        items[slot] = decoded;
                    }
                }
            }
        } catch (RuntimeException e) {
            plugin.getLogger().warn(e, bagText.log("log_bag_deserialize_failed") + pageLocation(owner, page));
            return new PageRead(new ItemStack[MAX_PAGE_SLOTS], PageStatus.UNREADABLE, data, row.getLastUpdated());
        }
        return new PageRead(items, status, data, row.getLastUpdated(), damaged);
    }

    /** Reads a stored page of any length, as Bukkit's own reader does; by default SnakeYAML stops at 3,145,728 characters. */
    static Yaml pageYaml(DumperOptions output) {
        LoaderOptions input = new LoaderOptions();
        input.setCodePointLimit(Integer.MAX_VALUE);
        return new Yaml(new SafeConstructor(input), new Representer(output), output, input);
    }

    /**
     * Marks a page whose stored data holds a key that is not a slot index at all: the value has no slot to show,
     * so the page is damaged somewhere the window cannot point at.
     */
    public static final int UNPLACEABLE_SLOT = -1;

    static List<NodeTuple> slotNodes(Node root) {
        if (root == null) {
            return Collections.emptyList();
        }
        if (root instanceof MappingNode && Tag.MAP.equals(root.getTag())) {
            List<NodeTuple> entries = ((MappingNode) root).getValue();
            if (entries.isEmpty()) {
                return entries;
            }
            NodeTuple entry = entries.get(0);
            Node value = entry.getValueNode();
            if (entries.size() == 1 && entry.getKeyNode() instanceof ScalarNode
                    && "items".equals(((ScalarNode) entry.getKeyNode()).getValue())
                    && value instanceof MappingNode && Tag.MAP.equals(value.getTag())) {
                return ((MappingNode) value).getValue();
            }
        }
        throw new IllegalArgumentException("Expected a bag page with an items mapping");
    }

    /** Isolate Bukkit deserialization to one slot so a bad value cannot hide valid neighbors. */
    private static ItemStack decodeSlot(Yaml yaml, Node node) {
        ScalarNode key = new ScalarNode(Tag.STR, "item", null, null, DumperOptions.ScalarStyle.PLAIN);
        Node document = new MappingNode(Tag.MAP, Collections.singletonList(new NodeTuple(key, node)),
                DumperOptions.FlowStyle.BLOCK);
        try {
            StringWriter serialized = new StringWriter();
            yaml.serialize(document, serialized);
            YamlConfiguration config = new YamlConfiguration();
            config.loadFromString(serialized.toString());
            return config.getItemStack("item");
        } catch (Exception e) {
            return null;
        }
    }

    private Integer parseSlot(UUID owner, int page, String key) {
        int slot;
        try {
            slot = Integer.parseInt(key);
        } catch (NumberFormatException e) {
            warnSkippedSlot(owner, page, key, bagText.log("log_skipped_slot_not_a_number"));
            return null;
        }
        String reason;
        if (slot < 0) {
            reason = bagText.log("log_skipped_slot_negative");
        } else if (!key.equals(Integer.toString(slot))) {
            reason = bagText.log("log_skipped_slot_not_canonical");
        } else if (slot >= MAX_PAGE_SLOTS) {
            reason = bagText.log("log_skipped_slot_beyond_max", String.valueOf(MAX_PAGE_SLOTS));
        } else {
            return slot;
        }
        warnSkippedSlot(owner, page, key, reason);
        return null;
    }

    private void warnSkippedSlot(UUID owner, int page, String key, String reason) {
        plugin.getLogger().warn(bagText.log("log_skipped_slot", String.valueOf(page), key, reason) + pageLocation(owner, page));
    }

    private static String pageLocation(UUID owner, int page) {
        return " (owner " + owner + ", page " + page + ")";
    }

    /**
     * Clear cache for a player.
     * 
     * @param playerUuid 玩家 UUID
     */
    public void clearCache(UUID playerUuid) {
        bagCache.remove(playerUuid);
    }
    
    public RemoteBagConfig getConfig() {
        return config;
    }
    
    // ==================== GUI 支持方法 ====================
    
    /**
     * The player's stored bag pages, sorted; empty when nothing is stored.
     * <p>
     * It used to answer page 1 when nothing was stored, so an administrator's {@code /bag list} and
     * {@code /bag see} could never report that a player has no bags, even after deleting every page
     * (UltiKits/UltiRemoteBag#26). The owner's own views still offer page 1 through
     * {@link #pagesOfferedToOwner}.
     *
     * @param playerUuid the player's UUID / 玩家 UUID
     * @return the stored page numbers, sorted; empty when nothing is stored / 已存储的背包页码列表（已排序，可能为空）
     */
    public List<Integer> getPlayerBagPages(UUID playerUuid) {
        loadBagIfNeeded(playerUuid);
        Map<Integer, ItemStack[]> pages = bagCache.get(playerUuid);
        if (pages == null || pages.isEmpty()) {
            return Collections.emptyList();
        }
        return pages.keySet().stream()
                .sorted()
                .collect(Collectors.toList());
    }
    
    /**
     * The pages a player is offered in their own views ({@code /bag}, {@code /bag <page>}, and the
     * next page a purchase or free creation adds): every stored page plus page 1, which is every
     * player's default page whether or not anything has been stored on it yet. A player who adds
     * page 2 before ever opening page 1 therefore keeps page 1 (UltiKits/UltiRemoteBag#26).
     *
     * @param storedPages the player's stored pages, as {@link #getPlayerBagPages} returns them
     * @return the pages offered to their owner, sorted
     */
    public static List<Integer> pagesOfferedToOwner(List<Integer> storedPages) {
        TreeSet<Integer> offered = new TreeSet<>();
        offered.add(1);
        if (storedPages != null) {
            offered.addAll(storedPages);
        }
        return new ArrayList<>(offered);
    }

    /**
     * The number the next page a purchase or a free creation adds gets: one past the highest page
     * the owner is offered, whatever gaps an administrator's deletions left below it.
     * <p>
     * The owner's window (the icon and its price), {@link #purchaseBag} (the limit check and the
     * price) and the creation itself all take this one number, so what the player is shown, what
     * they are charged for and what they are given are the same page. They used to count pages
     * instead ({@code size + 1}), which disagrees with the created page as soon as the pages are
     * not contiguous: with pages 1 and 3 the icon and the price said page 3 and page 4 was
     * created (UltiKits/UltiRemoteBag#46).
     *
     * @param pagesOffered the pages offered to the owner, as {@link #pagesOfferedToOwner} returns
     *                     them; never empty
     * @return the page number a new page gets
     */
    public static int nextPageNumber(List<Integer> pagesOffered) {
        return Collections.max(pagesOffered) + 1;
    }

    /**
     * 获取指定背包页的物品总数量
     *
     * @param playerUuid 玩家 UUID
     * @param page       背包页码
     * @return 物品总数量（所有堆叠物品的数量总和）
     */
    public int getItemCount(UUID playerUuid, int page) {
        ItemStack[] contents = getBagPage(playerUuid, page);
        if (contents == null) {
            return 0;
        }
        int count = 0;
        for (ItemStack item : contents) {
            if (item != null && item.getType() != Material.AIR) {
                count += item.getAmount();
            }
        }
        return count;
    }
    
    /**
     * 获取指定背包页占用的槽位数量
     *
     * @param playerUuid 玩家 UUID
     * @param page       背包页码
     * @return 占用槽位数量
     */
    public int getStackCount(UUID playerUuid, int page) {
        ItemStack[] contents = getBagPage(playerUuid, page);
        if (contents == null) {
            return 0;
        }
        int count = 0;
        for (ItemStack item : contents) {
            if (item != null && item.getType() != Material.AIR) {
                count++;
            }
        }
        return count;
    }
    
    /**
     * 计算购买第 N 个背包的价格
     * <p>
     * 如果启用价格递增，公式为：basePrice * (1 + priceIncreaseRate)^(n-1)
     * <p>
     * Calculated in decimal: in binary a whole price such as 12100 comes out a tiny bit above itself, and rounding
     * up then charges 12101 (UltiKits/UltiRemoteBag#123). Real fractions round up; the result is capped at the
     * largest {@code int}.
     *
     * @param bagNumber 背包编号（第几个背包）
     * @return 购买价格
     */
    public int calculatePrice(int bagNumber) {
        int basePrice = config.getBasePrice();
        if (!config.isPriceIncreaseEnabled() || bagNumber <= 1) {
            return basePrice;
        }
        BigDecimal multiplier = BigDecimal.ONE.add(BigDecimal.valueOf(config.getPriceIncreaseRate())).pow(bagNumber - 1);
        return BigDecimal.valueOf(basePrice).multiply(multiplier).setScale(0, RoundingMode.CEILING)
                .min(BigDecimal.valueOf(Integer.MAX_VALUE)).intValue();
    }
    
    /**
     * What a page purchase did, so the window can tell the player what happened to their money.
     */
    public enum PurchaseResult {
        /** The page was created (and paid for, when pages cost money). */
        CREATED,
        /** No page was created and no money moved: over the page limit, or the payment was refused. */
        NOT_CREATED,
        /** The paid offer is stale. No money moved. */
        OFFER_CHANGED,
        /** Another page insert for this owner is still in flight. */
        PENDING,
        /** An unreadable file already occupies this page ID. */
        UNREADABLE,
        /** The write outcome is uncertain. Never refund automatically in this case. */
        UNKNOWN,
        /**
         * The payment was taken, then the page could not be created because another server sharing the database
         * created that page number first; the payment was given back (UltiKits/UltiRemoteBag#81).
         */
        REFUNDED,
        /** As {@link #REFUNDED}, but giving the payment back failed; the console says so for the operator. */
        REFUND_FAILED
    }

    /**
     * 玩家购买新背包
     *
     * @param player 玩家
     * @return 购买是否成功
     * @see #purchasePage(Player)
     */
    public boolean purchaseBag(Player player) {
        return purchasePage(player) == PurchaseResult.CREATED;
    }

    /**
     * Buys (or, while pages are free, creates) the player's next page.
     * <p>
     * A paid purchase whose page is not created after the payment was taken -- another server sharing the database
     * created the same page number between this server's read and its insert -- gives the payment back with one
     * deposit and logs it; a refund the economy refuses or that throws is logged as an error for the operator and
     * not retried (UltiKits/UltiRemoteBag#81). A storage failure while creating the page propagates as before and is
     * not refunded: whether the row was written is unknown.
     *
     * @param player the buyer
     * @return what happened
     */
    public PurchaseResult purchasePage(Player player) {
        return purchasePage(player, null);
    }

    /** The next page and price shown on a paid purchase icon. */
    public record PaidOffer(int page, int price) {}

    /** Recheck a paid offer after refreshing storage. A null offer uses the current terms. */
    public PurchaseResult purchasePage(Player player, PaidOffer offer) {
        refreshBag(player.getUniqueId());
        if (!config.isEconomyEnabled() || !EconomyUtils.isAvailable()) {
            if (offer != null) {
                return PurchaseResult.OFFER_CHANGED;
            }
            return createNewBagPage(player) ? PurchaseResult.CREATED : PurchaseResult.NOT_CREATED;
        }

        List<Integer> existingPages = pagesOfferedToOwner(getPlayerBagPages(player.getUniqueId()));
        int nextBagNum = nextPageNumber(existingPages);
        int price = calculatePrice(nextBagNum);
        if (offer != null && (offer.page() != nextBagNum || offer.price() != price)) {
            return PurchaseResult.OFFER_CHANGED;
        }
        if (nextBagNum > getPlayerMaxPages(player)) {
            return PurchaseResult.NOT_CREATED;
        }

        if (unreadablePage(player.getUniqueId(), nextBagNum)) return PurchaseResult.UNREADABLE;

        // 扣款
        if (!EconomyUtils.withdraw(player, price)) {
            return PurchaseResult.NOT_CREATED;
        }
        
        // 创建新背包页
        if (createNewBagPage(player)) {
            return PurchaseResult.CREATED;
        }
        return refundLostPurchase(player, nextBagNum, price);
    }

    private boolean unreadablePage(UUID owner, int page) {
        return dataOperator.unreadableIds().contains(owner + "_" + page);
    }

    private final Set<UUID> addingPage = ConcurrentHashMap.newKeySet();

    /**
     * Called on the player thread immediately after caching a fresh read. Keep one outstanding
     * insert per owner across dialog sessions. Only storage runs off-thread. A definite conflict
     * must still be compensated if the buyer leaves while the insert is in flight.
     */
    public CompletableFuture<PurchaseResult> acceptOffer(Player player, int page, Integer price, Scheduler scheduler) {
        UUID owner = player.getUniqueId();
        boolean paid = config.isEconomyEnabled() && EconomyUtils.isAvailable();
        if (paid != (price != null) || nextOwnerPage(player) != page || (paid && calculatePrice(page) != price)
                || page > getPlayerMaxPages(player)) {
            return CompletableFuture.completedFuture(PurchaseResult.OFFER_CHANGED);
        }
        if (unreadablePage(owner, page)) return CompletableFuture.completedFuture(PurchaseResult.UNREADABLE);
        String name = player.getName();
        if (!addingPage.add(owner)) return CompletableFuture.completedFuture(PurchaseResult.PENDING);
        String empty;
        try {
            empty = serializeItems(new ItemStack[config.getPageCapacity()]);
            if (paid && !EconomyUtils.withdraw(player, price)) {
                addingPage.remove(owner);
                return CompletableFuture.completedFuture(PurchaseResult.NOT_CREATED);
            }
        } catch (RuntimeException failure) {
            addingPage.remove(owner);
            throw failure;
        }

        CompletableFuture<PurchaseResult> write;
        try {
            write = scheduler.async().supply(() -> insertPage(owner, page, empty))
                    .thenApplyAsync(created -> {
                        bagCache.remove(owner);
                        if (created) return PurchaseResult.CREATED;
                        plugin.getLogger().warn(bagText.log("log_page_exists") + pageLocation(owner, page));
                        return paid ? refundLostPurchase(player, page, price) : PurchaseResult.NOT_CREATED;
                    }, scheduler.global());
        } catch (RuntimeException failure) {
            write = CompletableFuture.failedFuture(failure);
        }
        // The dialog can expire before storage replies. Keep reconciliation independent of its lifetime.
        return write.handle((result, failure) -> {
            addingPage.remove(owner);
            if (failure == null) return result;
            plugin.getLogger().error(failure, bagText.log("log_purchase_unknown")
                    + " player=" + name + " uuid=" + owner + " page=" + page + " amount=" + (paid ? price : 0));
            return PurchaseResult.UNKNOWN;
        });
    }

    /** The economy's text for {@code price}, or the plain number when the economy cannot format it. */
    public static String formatAmount(int price) {
        try {
            String text = EconomyUtils.format(price);
            return text == null ? String.valueOf(price) : text;
        } catch (RuntimeException e) {
            return String.valueOf(price);
        }
    }

    /** Give back a payment whose page was not created; one deposit, never retried (UltiKits/UltiRemoteBag#81). */
    private PurchaseResult refundLostPurchase(Player player, int page, int price) {
        boolean refunded;
        RuntimeException failure = null;
        try {
            refunded = EconomyUtils.deposit(player, price);
        } catch (RuntimeException e) {
            refunded = false;
            failure = e;
        }
        String amount = formatAmount(price);
        if (refunded) {
            plugin.getLogger().warn(bagText.log("log_purchase_refunded", player.getName(), player.getUniqueId().toString(), String.valueOf(page), amount));
            return PurchaseResult.REFUNDED;
        }
        String line = bagText.log("log_purchase_refund_failed", player.getName(), player.getUniqueId().toString(), String.valueOf(page), amount);
        if (failure != null) {
            plugin.getLogger().error(failure, line);
        } else {
            plugin.getLogger().error(line);
        }
        return PurchaseResult.REFUND_FAILED;
    }
    
    public enum FreePageResult { CREATED, PRICE_CHANGED, PAGE_CHANGED, NOT_CREATED }

    /** Refresh once and create only the page offered by the free icon. */
    public FreePageResult createFreePage(Player player, int offeredPage) {
        if (config.isEconomyEnabled() && EconomyUtils.isAvailable()) {
            return FreePageResult.PRICE_CHANGED;
        }
        refreshBag(player.getUniqueId());
        if (offeredPage != nextOwnerPage(player)) {
            return FreePageResult.PAGE_CHANGED;
        }
        return createNewBagPage(player, offeredPage) ? FreePageResult.CREATED : FreePageResult.NOT_CREATED;
    }

    private int nextOwnerPage(Player player) {
        return nextPageNumber(pagesOfferedToOwner(getPlayerBagPages(player.getUniqueId())));
    }

    private boolean createNewBagPage(Player player) {
        return createNewBagPage(player, nextOwnerPage(player));
    }

    private boolean createNewBagPage(Player player, int nextPage) {
        return nextPage <= getPlayerMaxPages(player) && addEmptyPage(player.getUniqueId(), nextPage);
    }

    /**
     * Stores a new empty page and adds it to the cache. A storage failure propagates with the cache
     * unchanged; a row already stored for the page number (created on another server since this one read
     * the bag) is left alone and reported as not created.
     */
    private boolean addEmptyPage(UUID playerUuid, int page) {
        ItemStack[] emptyContents = new ItemStack[config.getPageCapacity()];
        if (!insertPage(playerUuid, page, serializeItems(emptyContents))) {
            plugin.getLogger().warn(bagText.log("log_page_exists") + pageLocation(playerUuid, page));
            return false;
        }
        bagCache.computeIfAbsent(playerUuid, k -> new ConcurrentHashMap<>()).put(page, emptyContents);
        return true;
    }

    // ==================== 管理员命令支持方法 ====================
    
    /**
     * 为指定玩家创建新的背包页（管理员操作）
     *
     * @param playerUuid 玩家 UUID
     * @return 新创建的背包页码，失败返回 -1
     */
    public int createBagPage(UUID playerUuid) {
        // Decided on what is stored now (UltiKits/UltiRemoteBag#54).
        refreshBag(playerUuid);
        
        // One past the highest STORED page; page 1 when nothing is stored (UltiKits/UltiRemoteBag#26).
        List<Integer> existingPages = getPlayerBagPages(playerUuid);
        int nextPage = existingPages.isEmpty() ? 1 : Collections.max(existingPages) + 1;
        
        return addEmptyPage(playerUuid, nextPage) ? nextPage : -1;
    }
    
    /**
     * 删除指定玩家的背包页（管理员操作）
     *
     * @param playerUuid 玩家 UUID
     * @param page       背包页码
     * @return 是否成功
     */
    public boolean deleteBagPage(UUID playerUuid, int page) {
        // Decided on what is stored now (UltiKits/UltiRemoteBag#54).
        refreshBag(playerUuid);
        
        Map<Integer, ItemStack[]> pages = bagCache.get(playerUuid);
        if (pages == null || !pages.containsKey(page)) {
            return false;
        }
        
        // 从缓存中移除
        pages.remove(page);

        // 从数据库中删除
        List<RemoteBagData> existing = dataOperator.query()
                .where("player_uuid").eq(playerUuid.toString())
                .where("page_number").eq(page)
                .list();

        for (RemoteBagData data : existing) {
            dataOperator.delById(data.getId());
        }

        return true;
    }
    
    /**
     * 清空指定玩家的背包页内容（管理员操作）
     *
     * @param playerUuid 玩家 UUID
     * @param page       背包页码
     * @return 是否成功
     */
    public boolean clearBagPage(UUID playerUuid, int page) {
        // Decided on what is stored now (UltiKits/UltiRemoteBag#54).
        refreshBag(playerUuid);
        
        Map<Integer, ItemStack[]> pages = bagCache.get(playerUuid);
        if (pages == null || !pages.containsKey(page)) {
            return false;
        }
        
        // Only this page is written, conditioned on the contents it holds at each attempt: a clear empties
        // whatever is stored, but never writes over a row it did not read (UltiKits/UltiRemoteBag#54).
        ItemStack[] emptyContents = new ItemStack[config.getPageCapacity()];
        String empty = serializeItems(emptyContents);
        for (int attempt = 1; attempt <= MAX_CLEAR_ATTEMPTS; attempt++) {
            List<RemoteBagData> rows = storedRows(playerUuid, page);
            if (rows.isEmpty()) {
                pages.remove(page);
                return false;
            }
            RemoteBagData row = rows.get(0);
            WhereCondition asRead = row.getContents() != null
                    ? WhereCondition.builder().column("contents").value(row.getContents()).build()
                    : WhereCondition.builder().column("last_updated").value(row.getLastUpdated()).build();
            row.setContents(empty);
            row.setLastUpdated(System.currentTimeMillis());
            if (dataOperator.updateIf(row, asRead)) {
                pages.put(page, emptyContents);
                return true;
            }
        }
        plugin.getLogger().error(bagText.log("log_bag_update_failed"));
        return false;
    }

    /** At most this many read-and-write attempts for one {@code /bag clear} before it reports failure. */
    private static final int MAX_CLEAR_ATTEMPTS = 3;
}

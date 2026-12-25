package com.ultikits.plugins.remotebag.testsupport;

import com.ultikits.plugins.remotebag.UltiRemoteBag;
import com.ultikits.plugins.remotebag.UltiRemoteBagTestHelper;
import com.ultikits.plugins.remotebag.config.RemoteBagConfig;
import com.ultikits.plugins.remotebag.entity.BagOpenResult;
import com.ultikits.plugins.remotebag.entity.RemoteBagEditClaim;
import com.ultikits.plugins.remotebag.entity.RemoteBagRefund;
import com.ultikits.plugins.remotebag.entity.RemoteBagData;
import com.ultikits.plugins.remotebag.gui.RemoteBagContentGUI;
import com.ultikits.plugins.remotebag.listener.BagListener;
import com.ultikits.plugins.remotebag.service.BagEditClaimService;
import com.ultikits.plugins.remotebag.service.BagLockService;
import com.ultikits.plugins.remotebag.service.RemoteBagService;
import com.ultikits.plugins.remotebag.text.BagText;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.ui.UiService;
import com.ultikits.ultitools.entities.WhereCondition;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.interfaces.impl.data.json.SimpleJsonDataOperator;
import com.ultikits.ultitools.interfaces.impl.data.sqlite.SQLiteDataOperator;
import com.ultikits.ultitools.interfaces.impl.logger.PluginLogger;

import org.bukkit.Material;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.Material;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.sqlite.SQLiteDataSource;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.util.Queue;
import java.util.concurrent.Executor;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

/**
 * Test support: two servers that share one database, for the shared-database bag tests
 * (UltiKits/UltiRemoteBag#54, Phase 17 plan 17-84).
 *
 * <h2>What is real</h2>
 * The live MockBukkit server is the one {@code @UltiToolsTest(UltiRemoteBag.class)} booted, so every page
 * window here is a real framework window: its container is the framework's own {@code SlotContainer}, and
 * pages are opened, clicked and closed through real events and the framework's own UI listener, as in
 * {@code KitEditorGestureTest}. Each "server" is its own {@link RemoteBagService},
 * {@link BagLockService} and {@link BagListener}, with its own logger, exactly as two server processes
 * have their own beans. Both read and write one store: one instance of the framework's real
 * {@link SimpleJsonDataOperator}, which hands out detached copies of its rows and performs
 * {@code updateIf} as one check-and-write -- the two properties a database shared by two servers has
 * that a per-server cache does not.
 *
 * <p>
 * Two backends. {@link #startSqlite}: one real SQLite file that every server opens through its own framework
 * {@link SQLiteDataOperator}s (its own connections), as two servers open one MySQL database. {@link #start}:
 * the framework's JSON operator, one instance shared by every server. The edit claims
 * ({@code remote_bag_claims}, UltiKits/UltiRemoteBag#54) reach each server through a {@link PrimaryKeyStore}
 * whose shared hooks let one server act between another's read and write; on JSON it also gives the table the
 * relational primary key ({@link #startWithoutPrimaryKey} keeps the JSON behaviour).
 * <p>
 * Each server has its own wall clock, its own monotonic clock ({@code System.nanoTime} stand-in) and its own
 * main-thread queue: work the claim service hands to the main thread waits there until the test runs it, so
 * a stalled main thread is a queue nobody drains. Renewals are run on a separate thread
 * ({@link Server#renewOffMainThread}).
 *
 * <h2>What is modelled</h2>
 * The two servers share one player list (a player is on one of them at a time in the scenarios), and the
 * store is in memory. Item counts are read from the stored row itself ({@link #storedPage}), never from a
 * service's cache.
 */
public final class SharedDatabaseServers {

    public static final int PAGE_SIZE = RemoteBagConfig.PAGE_CAPACITY;
    /** Bottom row slot 4 -- the Save icon in edit mode. */
    public static final int TOOLBAR_SAVE_SLOT = 49;
    /** The real-time deadline of one storage call in these tests, in milliseconds. */
    public static final long CALL_DEADLINE_MILLIS = 300L;
    /**
     * The deadline for a healthy call the main thread waits on, when a test opts in
     * ({@link Server#healthyCallsGetAGenerousDeadline}). A background pass still waits at most one renewal tick
     * (one second by default), shared between its stages. Five seconds gives ordinary calls more runner headroom
     * than {@link #CALL_DEADLINE_MILLIS}, but cannot guarantee success on an arbitrarily slow runner.
     */
    public static final long HEALTHY_CALL_DEADLINE_MILLIS = 5_000L;
    /** How long {@link #awaitStorageCallsSettled} and {@link Server#stopClaimService} wait, at most. */
    private static final long SETTLE_PATIENCE_MILLIS = 20_000L;

    /** Which storage the servers share. */
    public enum Backend {
        /** The framework's JSON operator: one instance, shared. */
        JSON,
        /** The framework's JSON operator, with a duplicate insert ignored as JSON does (no primary key). */
        JSON_WITHOUT_PRIMARY_KEY,
        /** One real SQLite file, opened by every server through its own operators. */
        SQLITE
    }

    /**
     * What {@code @UltiToolsTest(UltiRemoteBag.class)} supplies and a page window cannot be built without:
     * the live server, and the framework's own UI service and scheduler. One pair serves every simulated
     * server, because one MockBukkit server hosts every player here, and a player has one open window.
     */
    public record FrameworkLive(ServerMock server, UiService ui, Scheduler scheduler) {
    }

    private final ServerMock server;
    private final UiService ui;
    private final Scheduler scheduler;
    private final RemoteBagConfig config;
    private final Backend backend;
    private final Path sqliteFile;
    private final PrimaryKeyStore.Hooks hooks = new PrimaryKeyStore.Hooks();
    /** The test's own view of the shared tables (JSON: the shared instances). */
    private final DataOperator<RemoteBagData> bags;
    private final DataOperator<RemoteBagEditClaim> claims;
    private final DataOperator<RemoteBagRefund> jsonRefunds;
    /** Every server started, so their storage pools can be waited for together. */
    private final List<Server> started = new java.util.concurrent.CopyOnWriteArrayList<>();

    private SharedDatabaseServers(FrameworkLive live, Path storeDir, Backend backend) throws Exception {
        server = live.server();
        ui = live.ui();
        scheduler = live.scheduler();
        config = new RemoteBagConfig("config/remotebag.yml");
        this.backend = backend;
        this.sqliteFile = storeDir.resolve("shared.db");
        jsonRefunds = backend == Backend.SQLITE ? null
                : new SimpleJsonDataOperator<>(storeDir.resolve("remote_bag_refunds").toString(), RemoteBagRefund.class);
        if (backend == Backend.SQLITE) {
            bags = openSqlite(RemoteBagData.class);
            claims = openSqlite(RemoteBagEditClaim.class);
        } else {
            bags = new SimpleJsonDataOperator<>(storeDir.resolve("remote_bags").toString(), RemoteBagData.class);
            claims = new SimpleJsonDataOperator<>(storeDir.resolve("remote_bag_claims").toString(), RemoteBagEditClaim.class);
        }
    }

    /** Empty shared JSON stores in {@code storeDir}; claims have a primary key. */
    public static SharedDatabaseServers start(FrameworkLive live, Path storeDir) throws Exception {
        return start(live, storeDir, Backend.JSON);
    }

    /** As {@link #start}, but the claims store ignores a duplicate insert, as the JSON backend does. */
    public static SharedDatabaseServers startWithoutPrimaryKey(FrameworkLive live, Path storeDir) throws Exception {
        return start(live, storeDir, Backend.JSON_WITHOUT_PRIMARY_KEY);
    }

    /** One empty SQLite file in {@code storeDir} that every server opens. */
    public static SharedDatabaseServers startSqlite(FrameworkLive live, Path storeDir) throws Exception {
        return start(live, storeDir, Backend.SQLITE);
    }

    public static SharedDatabaseServers start(FrameworkLive live, Path storeDir, Backend backend) throws Exception {
        return new SharedDatabaseServers(live, storeDir, backend);
    }

    public Backend backend() {
        return backend;
    }

    /** A new framework SQLite operator (its own connections) on the shared file. */
    public <T extends com.ultikits.ultitools.abstracts.data.BaseDataEntity<String>> DataOperator<T> openSqlite(Class<T> type) {
        SQLiteDataSource source = new SQLiteDataSource();
        source.setUrl("jdbc:sqlite:" + sqliteFile.toAbsolutePath());
        return new SQLiteDataOperator<>(source, type);
    }

    private SQLiteDataSource sqliteSource() {
        SQLiteDataSource source = new SQLiteDataSource();
        source.setUrl("jdbc:sqlite:" + sqliteFile.toAbsolutePath());
        return source;
    }

    /** A framework SQLite operator on {@code source}, in {@code transactions}' transactions. */
    private <T extends com.ultikits.ultitools.abstracts.data.BaseDataEntity<String>> DataOperator<T> openSqlite(
            SQLiteDataSource source, com.ultikits.ultitools.manager.DataSourceTransactionManager transactions, Class<T> type) {
        SQLiteDataOperator<T> operator = new SQLiteDataOperator<>(source, type);
        operator.setTransactionManager(transactions);
        return operator;
    }

    /** Whether the shared SQLite file has a table of this name (SQLite backend only). */
    public boolean sqliteTableExists(String table) throws Exception {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + sqliteFile.toAbsolutePath());
             ResultSet rows = connection.createStatement().executeQuery(
                     "SELECT name FROM sqlite_master WHERE type = 'table' AND name = '" + table + "'")) {
            return rows.next();
        }
    }

    /** The shared claims table, as the test reads it (no hooks). */
    public DataOperator<RemoteBagEditClaim> claimStore() {
        return claims;
    }

    /** The hooks shared by every server's claims store. */
    public PrimaryKeyStore.Hooks claimHooks() {
        return hooks;
    }

    /** The stored claim of a page, or {@code null}. */
    public RemoteBagEditClaim claimRow(UUID ownerUuid, int page) {
        return claims.getById(ownerUuid + ":" + page);
    }

    /**
     * Lets every open page window settle before the test class's framework shuts down, so no window's
     * close-time write races the temporary store being deleted. The MockBukkit server itself belongs to
     * {@code @UltiToolsTest}, which is why this does not unmock anything.
     */
    public void stop() throws Exception {
        com.ultikits.plugins.remotebag.gui.RemoteBagContentGUI.keepOpenEditWindowsForDisable();
        server.getScheduler().performTicks(2L);
        for (Server each : started) {
            if (!each.stopClaimService()) {
                throw new IllegalStateException("storage pools on server " + each.name + " did not terminate before @TempDir cleanup");
            }
        }
    }

    public ServerMock live() {
        return server;
    }

    /**
     * The settings every server here reads: a real object with the shipped defaults, changed with its setters. It is
     * not a mock, because the claim service reads it from its background threads: Mockito keeps the call being
     * stubbed per mock and not per thread, so a value given to one setting could land on the one such a thread had
     * just read.
     */
    public RemoteBagConfig config() {
        return config;
    }

    /** The shared store, as a second server sees it. */
    public DataOperator<RemoteBagData> bagStore() {
        return bags;
    }

    /**
     * Takes every player off the shared MockBukkit server. One booted server lives for the whole test class,
     * so without this a later case's {@code Bukkit.getPlayerExact("Owner")} answers with an earlier case's
     * still-online player (and their UUID), and reads that case's deleted store.
     */
    public void kickAllPlayers() {
        for (org.mockbukkit.mockbukkit.entity.PlayerMock each
                : new java.util.ArrayList<>(server.getOnlinePlayers())) {
            each.kick(net.kyori.adventure.text.Component.text("test over"));
        }
        server.getScheduler().performTicks(2L);
    }

    /** A new "server" on the shared store. */
    public Server newServer(String name) throws Exception {
        Server next = new Server(name);
        started.add(next);
        return next;
    }

    /**
     * Waits until no storage call of any server is still running, unless some call is held in a
     * {@link StorageFaults} hang (then returns at once: inside a stall the test drives the timing itself).
     * <p>
     * A background pass and a kept write's settling leave calls running by design -- a release is submitted and
     * never waited for, a receipt is deleted best-effort -- so a test that reads the store right after them must
     * first let them finish, or it races them (plan 17-86). Current and previously observed pools are counted,
     * including a pool the claim service forgot at disable (#57). The pools are only read, never replaced.
     *
     * @throws IllegalStateException if calls are still running after twenty seconds
     */
    public void awaitStorageCallsSettled() throws Exception {
        long until = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(SETTLE_PATIENCE_MILLIS);
        int quietPolls = 0;
        // Three quiet polls in a row: a call handed to an idle worker is briefly neither queued nor counted active.
        while (quietPolls < 3) {
            if (System.nanoTime() > until) {
                throw new IllegalStateException("storage calls still running after " + SETTLE_PATIENCE_MILLIS + " ms");
            }
            quietPolls = StorageFaults.anyCallParked() || runningStorageCalls() == 0 ? quietPolls + 1 : 0;
            Thread.sleep(5L);
        }
    }

    private int runningStorageCalls() throws Exception {
        int running = 0;
        for (Server each : started) {
            List<java.util.concurrent.ExecutorService> pools;
            synchronized (each) {
                each.observeStoragePool();
                pools = new ArrayList<>(each.pools);
            }
            for (java.util.concurrent.ExecutorService pool : pools) {
                if (pool instanceof java.util.concurrent.ThreadPoolExecutor) {
                    java.util.concurrent.ThreadPoolExecutor threads = (java.util.concurrent.ThreadPoolExecutor) pool;
                    running += threads.getActiveCount() + threads.getQueue().size();
                }
            }
        }
        return running;
    }

    /** What a test does inside a log call. */
    public interface LogAction {
        void run() throws Exception;
    }

    private record LogHook(String level, java.util.function.Predicate<String> line, LogAction action) {
    }

    /** One server's own beans over the shared store. */
    public final class Server {
        public final String name;
        public final UltiRemoteBag plugin;
        public final PluginLogger logger;
        public final RemoteBagService bagService;
        public final BagLockService lockService;
        public final BagListener listener;
        public final BagEditClaimService claimService;
        /** What every string this server sends answers with: the 6.x name of the call site (see {@link #command()}). */
        public final BagText text;
        /** This server's wall clock, in epoch milliseconds. */
        public final AtomicLong wallClock = new AtomicLong(1_700_000_000_000L);
        /** This server's monotonic clock, in nanoseconds; its origin is arbitrary, as {@code System.nanoTime}'s is. */
        public final AtomicLong nanos;
        /** Work handed to this server's main thread, run only when the test drains it. */
        public final Queue<Runnable> mainThreadTasks = new java.util.concurrent.ConcurrentLinkedQueue<>();
        private final DataOperator<RemoteBagData> serverBags;
        /** The deadline of this server's storage calls while no hang is armed on it. */
        private long healthyDeadlineMillis = CALL_DEADLINE_MILLIS;
        /** How many {@link StorageFaults} hangs are armed on this server's stores. */
        private int hangsArmed;
        /** Every storage pool this server's claim service has had, so stopping can wait for each to end. */
        private final java.util.Set<java.util.concurrent.ExecutorService> pools =
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

        /** What {@code plugin.getResourceFolderPath()} answers. */
        private volatile String resourceFolder;
        /** What {@code plugin} hands out for the claims table. */
        private volatile DataOperator<RemoteBagEditClaim> claimStore;
        private final List<LogHook> logHooks = new java.util.concurrent.CopyOnWriteArrayList<>();

        private Server(String name) throws Exception {
            this.name = name;
            this.nanos = new AtomicLong(Math.abs((long) name.hashCode()) * 1_000_000_007L);
            // On SQLite each server's operators share one data source and one transaction manager, as the
            // framework's SQLiteDataStore wires the operators of one module: a transaction spans both tables.
            SQLiteDataSource serverSource = backend == Backend.SQLITE ? sqliteSource() : null;
            com.ultikits.ultitools.manager.DataSourceTransactionManager transactions = backend == Backend.SQLITE
                    ? new com.ultikits.ultitools.manager.DataSourceTransactionManager(serverSource) : null;
            this.serverBags = backend == Backend.SQLITE ? openSqlite(serverSource, transactions, RemoteBagData.class) : bags;
            plugin = mock(UltiRemoteBag.class);
            logger = mock(PluginLogger.class, this::logged);
            lenient().when(plugin.getLogger()).thenReturn(logger);
            lenient().when(plugin.getResourceFolderPath()).thenAnswer(call -> resourceFolder);
            // Every string these tests assert on is a 6.x message name; the identity channel answers calls
            // with the name the call site used, so the assertions below stay the sentences they always were.
            BagText serverText = com.ultikits.plugins.remotebag.i18n.CatalogueText.identityBagText();
            text = serverText;
            bagService = new RemoteBagService(plugin, config);
            UltiRemoteBagTestHelper.setField(bagService, "dataOperator", serverBags);
            UltiRemoteBagTestHelper.setFieldIfPresent(bagService, "bagText", serverText);
            lockService = new BagLockService();
            UltiRemoteBagTestHelper.setField(lockService, "plugin", plugin);
            UltiRemoteBagTestHelper.setField(lockService, "config", config);
            UltiRemoteBagTestHelper.setFieldIfPresent(lockService, "bagText", serverText);
            claimService = new BagEditClaimService();
            UltiRemoteBagTestHelper.setField(claimService, "plugin", plugin);
            UltiRemoteBagTestHelper.setField(claimService, "config", config);
            UltiRemoteBagTestHelper.setFieldIfPresent(claimService, "bagText", serverText);
            DataOperator<RemoteBagEditClaim> serverClaims = backend == Backend.SQLITE
                    ? new PrimaryKeyStore<>(openSqlite(serverSource, transactions, RemoteBagEditClaim.class), false, hooks)
                    : new PrimaryKeyStore<>(claims, backend == Backend.JSON, hooks);
            UltiRemoteBagTestHelper.setField(claimService, "claims", serverClaims);
            // What the container's plugin hands out, so the claim service's own start (init) works here.
            lenient().when(plugin.getDataOperator(RemoteBagRefund.class)).thenReturn(
                    backend == Backend.SQLITE ? openSqlite(RemoteBagRefund.class) : jsonRefunds);
            claimStore = serverClaims;
            lenient().when(plugin.getDataOperator(RemoteBagEditClaim.class)).thenAnswer(call -> claimStore);
            UltiRemoteBagTestHelper.setField(claimService, "clock", (java.util.function.LongSupplier) wallClock::get);
            UltiRemoteBagTestHelper.setFieldIfPresent(claimService, "nanoTime", (java.util.function.LongSupplier) nanos::get);
            UltiRemoteBagTestHelper.setFieldIfPresent(claimService, "mainThread", (Executor) mainThreadTasks::add);
            UltiRemoteBagTestHelper.setFieldIfPresent(lockService, "claimService", claimService);
            // The page writes the claim service keeps and retries (UltiKits/UltiRemoteBag#54, gate-1 F2), and a
            // short real-time deadline for every storage call, so a call that never returns is given up on
            // within the test's patience.
            UltiRemoteBagTestHelper.setFieldIfPresent(claimService, "bagService", bagService);
            UltiRemoteBagTestHelper.setFieldIfPresent(claimService, "callDeadlineMillis", CALL_DEADLINE_MILLIS);
            // The background task that renews claims and settles kept writes runs here as it does in production,
            // only faster: a test that wants the page's write settled does not wait a second for each pass.
            startClaimService(100L);
            listener = new BagListener(bagService, lockService);
        }

        // Background threads use this server's plugin and logger mocks, so a test changes what they answer here and
        // never stubs them again once the server runs (see SharedDatabaseServers#config).

        /** The module's own folder, read when the claim service starts. */
        public void useResourceFolder(Path folder) {
            resourceFolder = folder.toString();
        }

        /** The claims table the claim service gets at its next start. */
        public void useClaimStore(DataOperator<RemoteBagEditClaim> store) {
            claimStore = store;
        }

        /**
         * Runs {@code action} inside every {@code level} call ({@code info}, {@code warn}, {@code error}) whose only
         * argument is a line that passes {@code line}.
         */
        public void onLog(String level, java.util.function.Predicate<String> line, LogAction action) {
            logHooks.add(new LogHook(level, line, action));
        }

        private Object logged(org.mockito.invocation.InvocationOnMock call) throws Throwable {
            if (call.getArguments().length == 1 && call.getRawArguments()[0] instanceof String) {
                for (LogHook hook : logHooks) {
                    if (hook.level.equals(call.getMethod().getName()) && hook.line.test(call.getArgument(0))) {
                        hook.action.run();
                    }
                }
            }
            return org.mockito.Mockito.RETURNS_DEFAULTS.answer(call);
        }

        /** The framework services every page window of this server is shown and written through. */
        public UiService ui() {
            return ui;
        }

        public Scheduler scheduler() {
            return scheduler;
        }

        /**
         * This server's {@code /bag} command, wired the way the container wires it: the three framework
         * services a window needs are the ones the test booted, not mocks, because the command opens real
         * windows.
         */
        /**
         * Waits (up to twenty seconds) until {@code condition} holds, pumping this server's ticks and the work its
         * main thread was given. A page's write is settled by the module's background task, which runs about once a
         * second and then hands any refunded items back on the main thread, so a test that wants the outcome of a
         * refused write waits here instead of guessing a duration.
         *
         * @param what      what is waited for, named in the log if it never happens
         * @param condition the fact to wait for
         * @return true if it happened
         */
        public boolean awaitUntil(String what, java.util.function.BooleanSupplier condition) {
            long until = System.currentTimeMillis() + 20_000L;
            while (System.currentTimeMillis() < until) {
                if (condition.getAsBoolean()) {
                    return true;
                }
                pause(20L);
                runMainThread();
                server.getScheduler().performTicks(1L);
            }
            System.err.println("UltiRemoteBag test harness: still not true after 20s: " + what);
            return condition.getAsBoolean();
        }

        /** Sleeps, ignoring the interrupt (tests are not interrupted except at teardown). */
        public static void pause(long millis) {
            try {
                java.util.concurrent.TimeUnit.MILLISECONDS.sleep(millis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        public com.ultikits.plugins.remotebag.commands.BagCommand command() {
            com.ultikits.plugins.remotebag.commands.BagCommand command =
                    new com.ultikits.plugins.remotebag.commands.BagCommand(plugin, bagService, lockService, config);
            try {
                UltiRemoteBagTestHelper.setField(command, "bagText", text);
                UltiRemoteBagTestHelper.setField(command, "ui", ui);
                UltiRemoteBagTestHelper.setField(command, "scheduler", scheduler);
            } catch (Exception e) {
                throw new IllegalStateException("BagCommand no longer has the framework fields it wires", e);
            }
            return command;
        }

        /**
         * Healthy storage calls of this server get {@link #HEALTHY_CALL_DEADLINE_MILLIS}; the short
         * {@link #CALL_DEADLINE_MILLIS} applies only while a hang is armed on it ({@link #hangArmed}), where the
         * test stalls a call on purpose and wants it given up on quickly.
         */
        public synchronized void healthyCallsGetAGenerousDeadline() throws Exception {
            healthyDeadlineMillis = HEALTHY_CALL_DEADLINE_MILLIS;
            applyDeadline();
        }

        /** A {@link StorageFaults} hang on this server's stores was armed ({@code true}) or disarmed. */
        public synchronized void hangArmed(boolean armed) {
            hangsArmed += armed ? 1 : -1;
            try {
                applyDeadline();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        private void applyDeadline() throws Exception {
            UltiRemoteBagTestHelper.setFieldIfPresent(claimService, "callDeadlineMillis",
                    hangsArmed > 0 ? CALL_DEADLINE_MILLIS : healthyDeadlineMillis);
        }

        /** The claim service's current storage pool ({@code null} before first use), remembered for stopping. */
        synchronized java.util.concurrent.ExecutorService observeStoragePool() throws Exception {
            Object pool;
            try {
                pool = UltiRemoteBagTestHelper.getField(claimService, "storage");
            } catch (NoSuchFieldException none) {
                return null;
            }
            if (pool instanceof java.util.concurrent.ExecutorService) {
                pools.add((java.util.concurrent.ExecutorService) pool);
                return (java.util.concurrent.ExecutorService) pool;
            }
            return null;
        }

        /**
         * Stops this server's claim service and waits (bounded) until every storage pool it had has ended, so no
         * storage thread still writes to the test's temporary directory while it is deleted (plan 17-86). Hung calls
         * must be let go first ({@link StorageFaults#heal}).
         *
         * @return whether every pool ended in time
         */
        public boolean stopClaimService() throws Exception {
            observeStoragePool();
            claimService.shutdown();
            long until = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(SETTLE_PATIENCE_MILLIS);
            List<java.util.concurrent.ExecutorService> ending;
            synchronized (this) {
                ending = new ArrayList<>(pools);
            }
            boolean ended = true;
            for (java.util.concurrent.ExecutorService pool : ending) {
                pool.shutdown();
                long left = Math.max(0L, until - System.nanoTime());
                ended &= pool.awaitTermination(left, java.util.concurrent.TimeUnit.NANOSECONDS);
            }
            return ended;
        }

        /** The player joins this server again (the module's join handler, if it has one). */
        public void join(PlayerMock player) throws Exception {
            java.lang.reflect.Method onJoin;
            try {
                onJoin = BagListener.class.getMethod("onPlayerJoin", org.bukkit.event.player.PlayerJoinEvent.class);
            } catch (NoSuchMethodException none) {
                return;
            }
            onJoin.invoke(listener, new org.bukkit.event.player.PlayerJoinEvent(player, "join"));
        }

        /**
         * Runs this server's storage calls on the calling thread instead of the claim service's pool, so a hook of
         * the shared claims store ({@link PrimaryKeyStore.Hooks}) runs another server's open on the test's main
         * thread, in the middle of this server's claim. Not for the hang cases: an inline call cannot be given up on.
         */
        public void runStorageCallsInline() throws Exception {
            UltiRemoteBagTestHelper.setField(claimService, "storage", new InlineExecutorService());
        }

        /** Moves this server's monotonic clock on (its wall clock is left alone). */
        /** Runs this server's scheduled tasks on the real clock, without moving its fake clock at all. */
        public void pumpTicks(long millis) {
            long until = System.currentTimeMillis() + millis;
            while (System.currentTimeMillis() < until) {
                pause(25L);
                server.getScheduler().performTicks(2L);
                runMainThread();
            }
        }

        public void advance(long millis) {
            nanos.addAndGet(millis * 1_000_000L);
        }

        /**
         * Runs one renewal pass of this server's claims serially on the claim service's own {@code renewer}
         * executor when it is active, falling back to a single-use thread only after {@code renewer} is shut down.
         */
        public void renewOffMainThread() throws InterruptedException {
            java.util.concurrent.ScheduledExecutorService executor = activeRenewer();
            if (executor != null) {
                try {
                    executor.submit(claimService::renewDue).get(10_000L, java.util.concurrent.TimeUnit.MILLISECONDS);
                    return;
                } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
                    throw new IllegalStateException("renewal pass failed on " + name + "'s renewer", e);
                }
            }
            Thread fallback = new Thread(claimService::renewDue, name + "-renewal-test-thread");
            fallback.start();
            fallback.join(10_000L);
        }

        /**
         * Submits one manual renewal pass onto this server's single-threaded {@code renewer} executor without
         * blocking the caller, so probes launched inside storage hooks still serialize with any scheduled tick.
         */
        public java.util.concurrent.Future<?> submitManualPass() {
            java.util.concurrent.ScheduledExecutorService executor = activeRenewer();
            if (executor != null) {
                return executor.submit(claimService::renewDue);
            }
            java.util.concurrent.CompletableFuture<Void> done = new java.util.concurrent.CompletableFuture<>();
            Thread fallback = new Thread(() -> {
                try {
                    claimService.renewDue();
                    done.complete(null);
                } catch (Throwable t) {
                    done.completeExceptionally(t);
                }
            }, name + "-renewal-test-thread");
            fallback.start();
            return done;
        }

        /**
         * Lets every pass from now on wait up to {@code millis} for the renewals and writes it starts, instead of the
         * 100 ms of this harness's fast tick. A pass retries a kept write only once the claim's renewal has answered,
         * and leaves the rest to the next pass; so a test that runs one pass and relies on what it did must give that
         * pass time for a slow renewal. The pass still returns as soon as its calls have answered. The call deadline
         * bounds the wait as well.
         */
        public void passesWaitForTheirCalls(long millis) throws Exception {
            UltiRemoteBagTestHelper.setField(claimService, "renewTickMillis", millis);
        }

        /**
         * Stops the automatic periodic background ticker while keeping a single-threaded {@code renewer}
         * executor in place, for cases that verify intermediate state before an explicit manual pass runs.
         */
        public void manualPassesOnly() throws InterruptedException {
            java.util.concurrent.ScheduledExecutorService current;
            try {
                current = (java.util.concurrent.ScheduledExecutorService)
                        UltiRemoteBagTestHelper.getField(claimService, "renewer");
            } catch (Exception e) {
                throw new IllegalStateException("cannot read claimService.renewer", e);
            }
            if (current != null) {
                current.shutdownNow();
                current.awaitTermination(5_000L, java.util.concurrent.TimeUnit.MILLISECONDS);
            }
            java.util.concurrent.ScheduledExecutorService manual = java.util.concurrent.Executors
                    .newSingleThreadScheduledExecutor(runnable -> {
                        Thread thread = new Thread(runnable, name + "-manual-claim-renewal");
                        thread.setDaemon(true);
                        return thread;
                    });
            try {
                UltiRemoteBagTestHelper.setField(claimService, "renewer", manual);
            } catch (Exception e) {
                manual.shutdownNow();
                throw new IllegalStateException("cannot replace claimService.renewer", e);
            }
        }

        /**
         * Waits until the background thread has finished what it was doing when this was called. A kept write is
         * settled there in steps: it stops being kept first ({@code hasKeptWrite} turns false), and only at the end
         * is its outcome queued for the main thread. A test that saw the first step and needs the last one calls
         * this in between.
         */
        public void awaitBackgroundStepsQueued() {
            java.util.concurrent.ScheduledExecutorService executor = activeRenewer();
            if (executor == null) {
                throw new IllegalStateException("no background thread to wait for");
            }
            try {
                executor.submit(() -> { }).get(20L, java.util.concurrent.TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IllegalStateException("the background thread did not finish its work", e);
            }
        }

        private java.util.concurrent.ScheduledExecutorService activeRenewer() {
            try {
                java.util.concurrent.ScheduledExecutorService executor =
                        (java.util.concurrent.ScheduledExecutorService)
                                UltiRemoteBagTestHelper.getField(claimService, "renewer");
                return executor != null && !executor.isShutdown() ? executor : null;
            } catch (Exception e) {
                return null;
            }
        }

        /**
         * Starts this server's claim service the way the module does at enable ({@code init}), with the
         * background renewal ticking every {@code tickMillis} of real time; renewals become due on this server's
         * monotonic clock ({@link #nanos}).
         */
        public void startClaimService(long tickMillis) throws Exception {
            UltiRemoteBagTestHelper.setFieldIfPresent(claimService, "renewTickMillis", tickMillis);
            claimService.init();
        }

        /**
         * Restarts this server's claim service with production's default {@code 1000 ms} renewal interval instead
         * of the harness's fast {@code 100 ms} tick, so fast write-completion callbacks are exercised without a
         * fast periodic poll masking delays.
         */
        public void useProductionRenewalTick() throws Exception {
            claimService.shutdown();
            startClaimService(1_000L);
        }

        /** The main thread runs the work queued for it (it was stalled until now). */
        public void runMainThread() {
            Runnable task;
            while ((task = mainThreadTasks.poll()) != null) {
                task.run();
            }
        }

        /** The owner opens their own page on this server, as {@code /bag <page>} does. */
        public Window openAsOwner(PlayerMock owner, int page) {
            owner.closeInventory();
            BagOpenResult result = lockService.ownerOpen(owner.getUniqueId(), page, owner);
            return open(owner, owner.getUniqueId(), page, result);
        }

        /** An administrator opens another player's page on this server, as {@code /bag see} does. */
        public Window openAsAdmin(PlayerMock admin, UUID ownerUuid, int page) {
            admin.closeInventory();
            bagService.loadBagIfNeeded(ownerUuid);
            BagOpenResult result = lockService.adminOpen(ownerUuid, page, admin);
            return open(admin, ownerUuid, page, result);
        }

        private Window open(PlayerMock viewer, UUID ownerUuid, int page, BagOpenResult result) {
            if (!result.isSuccess()) {
                return new Window(viewer, null, ownerUuid, page, result);
            }
            RemoteBagContentGUI gui = new RemoteBagContentGUI(viewer, plugin, ownerUuid, page,
                    bagService, lockService, config, result.getAccessMode(), ui, scheduler, text);
            gui.open();
            // Opening a framework window is dispatched to the viewer's lane; two ticks let it appear.
            server.getScheduler().performTicks(2L);
            return new Window(viewer, gui, ownerUuid, page, result);
        }

        /**
         * The player leaves this server: Paper closes their open window, the module's quit handler runs,
         * and the player then really comes off the server (MockBukkit's {@code disconnect()}), so a case
         * that means "the player is away" observes an actually offline player rather than one the test
         * merely told the module about.
         */
        public void quit(PlayerMock player) {
            player.closeInventory();
            server.getScheduler().performTicks(2L);
            listener.onPlayerQuit(new org.bukkit.event.player.PlayerQuitEvent(player, "quit"));
            if (player.isOnline()) {
                player.disconnect();
                server.getScheduler().performTicks(2L);
            }
        }

        /** This server's module is disabled (server stop, {@code /upm uninstall}). */
        public void shutdown() throws Exception {
            // The pool the disable shuts down (and forgets), so stopping the test can still wait for it.
            observeStoragePool();
            UltiRemoteBag module = mock(UltiRemoteBag.class);
            lenient().when(module.getLogger()).thenReturn(logger);
            // What registerSelf() looked up when the module started.
            UltiRemoteBagTestHelper.setField(module, "bagText", beanOf(BagText.class));
            UltiRemoteBagTestHelper.setField(module, "claimService", beanOf(BagEditClaimService.class));
            java.lang.reflect.Method onUnregister = UltiRemoteBag.class.getDeclaredMethod("onUnregister");
            onUnregister.setAccessible(true); // NOPMD - test drives the module's own disable hook
            // Protected: stubbed and called through reflection, since this helper is in another package.
            onUnregister.invoke(doCallRealMethod().when(module));
            onUnregister.invoke(module);
        }

        /** This server's bean of {@code type}, as its container would hand it out; {@code null} if it has none. */
        public Object beanOf(Class<?> type) {
            if (type == RemoteBagService.class) {
                return bagService;
            }
            if (type == BagLockService.class) {
                return lockService;
            }
            if (type == RemoteBagConfig.class) {
                return config;
            }
            if (type == BagEditClaimService.class) {
                return claimService;
            }
            if (type == BagText.class) {
                return com.ultikits.plugins.remotebag.i18n.CatalogueText.identityBagText();
            }
            return null;
        }
    }

    /** A content window one viewer has open, or the refusal they got. */
    public final class Window {
        public final PlayerMock viewer;
        public final RemoteBagContentGUI gui;
        public final UUID ownerUuid;
        public final int page;
        public final BagOpenResult result;

        private Window(PlayerMock viewer, RemoteBagContentGUI gui, UUID ownerUuid, int page, BagOpenResult result) {
            this.viewer = viewer;
            this.gui = gui;
            this.ownerUuid = ownerUuid;
            this.page = page;
            this.result = result;
        }

        public boolean isEdit() {
            return result.isEditMode();
        }

        public boolean isReadOnly() {
            return result.isReadOnlyMode();
        }

        /** Picks up whatever is in a content slot onto the cursor (vanilla, when not refused). */
        public InventoryClickEvent pickUp(int slot) {
            return click(slot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        }

        /** Places the cursor into an empty content slot (vanilla, when not refused). */
        public InventoryClickEvent place(int slot) {
            return click(slot, ClickType.LEFT, InventoryAction.PLACE_ALL);
        }

        /** Clicks the Save icon. */
        public void save() {
            click(TOOLBAR_SAVE_SLOT, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        }

        /**
         * The viewer closes the window (escape, or the framework replacing it): the framework ends the
         * session, the window settles its own write through its container, and the items the viewer was
         * holding on the cursor stay where the framework left them.
         */
        public void close() {
            // Paper gives the item a player is holding back to them when their window closes; MockBukkit
            // simply loses the cursor with the view, so the harness performs that part of the rule here.
            returnCursorToInventory(viewer);
            viewer.closeInventory();
            server.getScheduler().performTicks(2L);
            returnCursorToInventory(viewer);
        }

        /** Whether this window is still the page the viewer is looking at. */
        public boolean isClosed() {
            return !RemoteBagContentGUI.isPageOpenBy(ownerUuid, page, viewer.getUniqueId());
        }

        /** What this window shows in a content slot. */
        public ItemStack shown(int slot) {
            return viewer.getOpenInventory().getItem(slot);
        }

        /** The viewer's open view, as the framework shows it. */
        public InventoryView view() {
            return viewer.getOpenInventory();
        }

        /** Clicks a toolbar icon (its action runs; nothing moves). */
        public InventoryClickEvent click(int rawSlot) {
            return click(rawSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        }

        /**
         * Dispatches one click and lets the framework's own listener act on it: the framework applies the
         * item movement itself (that is what the 7.x UI does with a gesture), so this models no vanilla
         * effect of its own, and anything the module refuses shows up as a cancelled event.
         */
        public InventoryClickEvent click(int rawSlot, ClickType type, InventoryAction action) {
            InventoryView view = viewer.getOpenInventory();
            InventoryType.SlotType slotType = rawSlot < view.getTopInventory().getSize()
                    ? InventoryType.SlotType.CONTAINER
                    : InventoryType.SlotType.QUICKBAR;
            InventoryClickEvent event = new InventoryClickEvent(view, slotType, rawSlot, type, action);
            org.bukkit.Bukkit.getPluginManager().callEvent(event);
            server.getScheduler().performTicks(2L);
            return event;
        }
    }

    /** An executor service that runs each task on the thread that submits it. */
    private static final class InlineExecutorService extends java.util.concurrent.AbstractExecutorService {
        private volatile boolean shut;

        @Override
        public void execute(Runnable command) {
            command.run();
        }

        @Override
        public void shutdown() {
            shut = true;
        }

        @Override
        public List<Runnable> shutdownNow() {
            shut = true;
            return new ArrayList<>();
        }

        @Override
        public boolean isShutdown() {
            return shut;
        }

        @Override
        public boolean isTerminated() {
            return shut;
        }

        @Override
        public boolean awaitTermination(long timeout, java.util.concurrent.TimeUnit unit) {
            return true;
        }
    }

    // ==================== The shared store ====================

    /** Writes a page row as an earlier server run would have, in the module's own storage format. */
    public RemoteBagData seedPage(UUID ownerUuid, int page, ItemStack[] items) {
        RemoteBagData row = RemoteBagData.create(ownerUuid, page, serialize(items));
        bags.insert(row);
        return row;
    }

    /** Overwrites a stored page as another server (or an operator with {@code sqlite3}) would. */
    public void writePageElsewhere(UUID ownerUuid, int page, ItemStack[] items) {
        RemoteBagData row = storedRow(ownerUuid, page);
        if (row == null) {
            seedPage(ownerUuid, page, items);
            return;
        }
        row.setContents(serialize(items));
        row.setLastUpdated(System.currentTimeMillis());
        bags.updateCounted(row);
    }

    /** The stored row of a page, or {@code null}. */
    public RemoteBagData storedRow(UUID ownerUuid, int page) {
        List<RemoteBagData> rows = bags.getAll(
                WhereCondition.builder().column("player_uuid").value(ownerUuid.toString()).build(),
                WhereCondition.builder().column("page_number").value(page).build());
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** How many rows are stored for a page. */
    public int storedRowCount(UUID ownerUuid, int page) {
        return bags.getAll(
                WhereCondition.builder().column("player_uuid").value(ownerUuid.toString()).build(),
                WhereCondition.builder().column("page_number").value(page).build()).size();
    }

    /** The items of a stored page, read from the row itself; an empty page when no row is stored. */
    public ItemStack[] storedPage(UUID ownerUuid, int page) {
        RemoteBagData row = storedRow(ownerUuid, page);
        return row == null ? new ItemStack[PAGE_SIZE] : deserialize(row.getContents());
    }

    public static ItemStack[] pageWith(int slot, ItemStack item) {
        ItemStack[] page = new ItemStack[PAGE_SIZE];
        page[slot] = item;
        return page;
    }

    public static String serialize(ItemStack[] items) {
        YamlConfiguration yaml = new YamlConfiguration();
        for (int i = 0; i < items.length; i++) {
            if (items[i] != null) {
                yaml.set("items." + i, items[i]);
            }
        }
        return yaml.saveToString();
    }

    public static ItemStack[] deserialize(String contents) {
        // Independent storage instrument: read every persisted index, including the newly exposed sixth row.
        ItemStack[] items = new ItemStack[RemoteBagConfig.MAX_ADDRESSABLE_SLOTS];
        if (contents == null || contents.isEmpty()) {
            return items;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.loadFromString(contents);
        } catch (InvalidConfigurationException e) {
            throw new IllegalStateException("stored page is not readable", e);
        }
        if (!yaml.isConfigurationSection("items")) {
            return items;
        }
        for (String key : yaml.getConfigurationSection("items").getKeys(false)) {
            items[Integer.parseInt(key)] = yaml.getItemStack("items." + key);
        }
        return items;
    }

    // ==================== Counting ====================

    public static int count(ItemStack[] contents, Material material) {
        int total = 0;
        for (ItemStack item : contents) {
            if (item != null && item.getType() == material) {
                total += item.getAmount();
            }
        }
        return total;
    }

    public static int count(Inventory inventory, Material material) {
        return count(inventory.getContents(), material);
    }

    /** Every place an item can be: the owner's stored pages 1-3 and each listed player's inventory and cursor. */
    public int total(Material material, UUID ownerUuid, PlayerMock... players) {
        int total = 0;
        for (int page = 1; page <= 3; page++) {
            total += count(storedPage(ownerUuid, page), material);
        }
        for (PlayerMock player : players) {
            total += count(player.getInventory(), material);
            ItemStack onCursor = player.getItemOnCursor();
            if (onCursor != null && onCursor.getType() == material) {
                total += onCursor.getAmount();
            }
        }
        return total;
    }

    /** A cursor item is still that player's; fold it into their inventory. */
    public static void returnCursorToInventory(PlayerMock player) {
        ItemStack onCursor = player.getItemOnCursor();
        if (onCursor != null && onCursor.getType() != Material.AIR) {
            player.getInventory().addItem(onCursor);
            player.setItemOnCursor(null);
        }
    }

    /** The page numbers stored for a player, read from the store. */
    public List<Integer> storedPages(UUID ownerUuid) {
        List<Integer> pages = new ArrayList<>();
        for (RemoteBagData row : bags.getAll(
                WhereCondition.builder().column("player_uuid").value(ownerUuid.toString()).build())) {
            pages.add(row.getPageNumber());
        }
        return pages;
    }
}

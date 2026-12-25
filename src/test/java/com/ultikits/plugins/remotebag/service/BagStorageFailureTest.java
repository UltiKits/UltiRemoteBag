package com.ultikits.plugins.remotebag.service;

import com.ultikits.plugins.remotebag.UltiRemoteBagTestHelper;
import com.ultikits.plugins.remotebag.commands.BagCommand;
import com.ultikits.plugins.remotebag.entity.RemoteBagEditClaim;
import com.ultikits.plugins.remotebag.entity.RemoteBagRefund;
import com.ultikits.plugins.remotebag.gui.RemoteBagContentGUI;
import com.ultikits.plugins.remotebag.UltiRemoteBag;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.FrameworkLive;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.Server;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.Window;
import com.ultikits.plugins.remotebag.testsupport.StorageFaults;


import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.ui.UiService;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.count;
import static com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.pageWith;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Every storage call of the edit claim and the page save can fail in three ways -- it is refused, it throws, or it
 * never returns -- and each has its decided answer (UltiKits/UltiRemoteBag#54, gate-1 findings F1-F4 and F8 of
 * plan 17-84; maintainer decisions of 2026-10-06).
 *
 * <h2>The rules under test</h2>
 * <ul>
 *   <li><b>F1.</b> A renewal that throws, or does not return within its deadline, turns the holder's window
 *       read-only at once; one hung renewal does not hold up the renewal of other claims; and a window whose claim
 *       has not been confirmed for longer than the renewal schedule allows is read-only even if the renewal task
 *       itself is stuck. What the window shows at that moment is kept and written as soon as the claim is
 *       confirmed again; nothing is given back while that write can still land.</li>
 *   <li><b>F2.</b> A save that throws or does not return keeps the claim, keeps the page's content in memory and
 *       retries the same conditional write in the background until it lands; meanwhile the page is read-only
 *       everywhere, and a reopen on this server shows the kept content. Only a write the database refuses (the
 *       stored page is not what the window read) gives back the items put in. A write that landed although the
 *       server was told it failed is not taken for a refusal. Kept writes survive quit, a reopen and module
 *       disable (a final bounded flush; what still cannot land is logged with its items).</li>
 *   <li><b>F3.</b> Module disable saves the edit windows still open.</li>
 *   <li><b>F4.</b> {@code /bag clear} and {@code /bag delete} claim the page for their own action.</li>
 * </ul>
 *
 * <h2>The instrument</h2>
 * Real SQLite, as in {@link BagEditClaimTest}: each server opens the shared file through its own operators, has its
 * own monotonic clock moved by the test, and its own main-thread queue. {@link StorageFaults} breaks one server's
 * store only. {@link BagStorageFailureJsonTest} runs every case on the JSON backend as well.
 * <p>
 * <b>Timing (plan 17-86).</b> Healthy calls the main thread waits on get
 * {@link SharedDatabaseServers#HEALTHY_CALL_DEADLINE_MILLIS} (five seconds). A background pass still shares at most
 * one renewal tick (one second by default) between its stages; an arbitrarily slow runner can exceed either bound.
 * The short {@link SharedDatabaseServers#CALL_DEADLINE_MILLIS} applies only while a case holds a call in a hang. A
 * case waits for the calls the service leaves running by design (a release after a kept write lands, a receipt
 * deletion) before it reads the store ({@link #renewOffMainThread}); a case that times a pass does not.
 */
@DisplayName("Storage failures of the edit claim and the page save have their decided answers (UltiRemoteBag#54, gate 1 F1-F4, F8)")
@UltiToolsTest(UltiRemoteBag.class)
class BagStorageFailureTest {

    private static final int PAGE = 1;
    private static final int SLOT = 0;
    private static final int OTHER_SLOT = 5;
    private static final long TIMEOUT_MS = 300_000L;
    /** Longer than a renewal schedule allows (a third of the timeout, its deadline, one tick of the task). */
    private static final long PAST_THE_RENEWAL_SCHEDULE_MS = TIMEOUT_MS / 2 + 1_001L;

    /** The framework's own UI service and scheduler: what every page window here is shown through. */
    @Autowired
    private UiService ui;
    @Autowired
    private Scheduler scheduler;

    private static final java.util.concurrent.atomic.AtomicInteger NAME_SEQ =
            new java.util.concurrent.atomic.AtomicInteger();

    @TempDir
    Path dir;

    private SharedDatabaseServers servers;
    private Server serverA;
    private Server serverB;
    private PlayerMock owner;
    private PlayerMock admin;
    private final List<StorageFaults> faults = new ArrayList<>();

    /** The shared storage; {@link BagStorageFailureJsonTest} overrides it. */
    protected SharedDatabaseServers.Backend backend() {
        return SharedDatabaseServers.Backend.SQLITE;
    }

    @BeforeEach
    void setUp(ServerMock server) throws Exception {
        servers = SharedDatabaseServers.start(new FrameworkLive(server, ui, scheduler), dir, backend());
        serverA = servers.newServer("A");
        serverB = servers.newServer("B");
        serverA.healthyCallsGetAGenerousDeadline();
        serverB.healthyCallsGetAGenerousDeadline();
        // Unique per test: this class runs every case on one MockBukkit server that lives for the whole
        // class, and a name-based target lookup answers with the earliest player that ever used the name.
        owner = servers.live().addPlayer("Owner" + NAME_SEQ.incrementAndGet());
        admin = servers.live().addPlayer("Admin" + NAME_SEQ.incrementAndGet());
        servers.seedPage(ownerId(), PAGE, pageWith(SLOT, new ItemStack(Material.DIAMOND)));
    }

    @AfterEach
    void tearDown() throws Exception {
        for (StorageFaults fault : faults) {
            fault.heal();
        }
        // Attempt both stops and assert their results; always release the shared Bukkit fixtures.
        try {
            org.junit.jupiter.api.Assertions.assertAll("storage pools end before temporary-directory deletion",
                    () -> assertThat(serverA == null || serverA.stopClaimService()).as("server A pools ended").isTrue(),
                    () -> assertThat(serverB == null || serverB.stopClaimService()).as("server B pools ended").isTrue());
        } finally {
            servers.stop();
        }
    }

    private UUID ownerId() {
        return owner.getUniqueId();
    }

    private StorageFaults claimsOf(Server server) throws Exception {
        StorageFaults fault = StorageFaults.install(server.claimService, "claims").whileHangArmed(server::hangArmed);
        faults.add(fault);
        return fault;
    }

    private StorageFaults bagsOf(Server server) throws Exception {
        StorageFaults fault = StorageFaults.install(server.bagService, "dataOperator").whileHangArmed(server::hangArmed);
        faults.add(fault);
        return fault;
    }

    /**
     * From here on no attempt of a kept write starts: every one that failed leaves its claim unconfirmed, and the
     * renewal that would confirm it fails. A stop with the page store still down then reaches its decision with no retry
     * running; otherwise one started in the last milliseconds of the stop's flush may still be, and the write is left to
     * restart recovery instead of being decided. Releases of the claim still work.
     */
    private void noFurtherRetries(Server server) throws Exception {
        assertThat(server.awaitUntil("the first attempt failed",
                () -> server.claimService.isSaveAwaitingRetry(ownerId(), PAGE))).isTrue();
        claimsOf(server).onlyMethods("updateIf")
                .onlyFirstArgument(row -> !((RemoteBagEditClaim) row).getHolderToken().isEmpty())
                .set(StorageFaults.Mode.THROW);
    }

    private RemoteBagEditClaim claim() {
        return servers.claimRow(ownerId(), PAGE);
    }

    private static boolean held(RemoteBagEditClaim claim) {
        return claim != null && claim.getHolderToken() != null && !claim.getHolderToken().isEmpty();
    }

    /** Like {@link #messages}, giving the server's threads up to {@code millis} to have queued them. */
    private static List<String> messagesWithin(Server server, PlayerMock player, long millis) throws InterruptedException {
        List<String> all = new ArrayList<>();
        long until = System.currentTimeMillis() + millis;
        while (true) {
            String next;
            while ((next = player.nextMessage()) != null) {
                all.add(org.bukkit.ChatColor.stripColor(next));
            }
            if (!all.isEmpty() || System.currentTimeMillis() >= until) {
                return all;
            }
            server.pause(25L);
            server.advance(250L);
            server.runMainThread();
        }
    }

    /** Every message the player has been sent and not yet read, without colour codes. */
    private static List<String> messages(PlayerMock player) {
        List<String> all = new ArrayList<>();
        String next;
        while ((next = player.nextMessage()) != null) {
            all.add(org.bukkit.ChatColor.stripColor(next));
        }
        return all;
    }

    /**
     * Moves one item from the viewer's own inventory into an empty content slot of their open window, then waits
     * for that gesture's write to settle (or to be kept): 7.x writes every change as it is made, and a player
     * never clicks faster than their previous write answers.
     */
    private void putIn(Server server, Window window, int slot, Material material) {
        windowPlace(window, slot, material);
        awaitWriteSettled(server, window);
    }

    /**
     * As {@link #putIn}, for the gesture made while the store is broken: its write will be kept and the page
     * will stay frozen, so this waits for the kept record, not for a clean settle.
     */
    private void putInWhileBroken(Server server, Window window, int slot, Material material) {
        windowPlace(window, slot, material);
        // Waiting without moving the server's clock: what is waited for here must not change age while
        // the test still has steps to run on a claim that is already past its deadline.
        long until = System.currentTimeMillis() + 20_000L;
        while (!server.claimService.hasKeptWrite(window.ownerUuid, window.page)
                && System.currentTimeMillis() < until) {
            server.pause(25L);
            server.pumpTicks(50L);
        }
        assertThat(server.claimService.hasKeptWrite(window.ownerUuid, window.page))
                .as("the broken write is kept").isTrue();
        server.runMainThread();
    }

    /** Moves one item from the viewer's own inventory into an empty content slot, without waiting for its write. */
    private static void windowPlace(Window window, int slot, Material material) {
        window.viewer.getInventory().removeItem(new ItemStack(material));
        window.viewer.setItemOnCursor(new ItemStack(material));
        window.place(slot);
    }

    /**
     * Waits until this window's page write has settled cleanly: the write gate is open again and nothing of this
     * page is kept. (A kept record also appears for a moment while a healthy write is on its way, so waiting on
     * the kept flag alone would return before the window accepts its next gesture.)
     */
    private void awaitWriteSettled(Server server, Window window) {
        assertThat(server.awaitUntil("the page's write settles",
                () -> window.gui.isWriteSettled() && !server.claimService.hasKeptWrite(window.ownerUuid, window.page)))
                .as("the page's write settles").isTrue();
        server.runMainThread();
    }

    /** The owner takes the page's diamond out and puts an emerald in: the edit every case starts from. */
    private Window ownerEditsPage(Server server) throws Exception {
        return ownerEditsPage(server, null);
    }

    /**
     * The owner takes the page's diamond out and puts an emerald in, each write awaited after its gesture.
     * {@code armBetween} runs after the take-out's write settled and before the put-in: a case that means to
     * break the store arms it there, so the put-in's write is the one that may not land -- the 7.x shape of
     * "a save that does not succeed". The take-out of such a case is already stored when the write fails, so
     * the kept write is the put-in, and a write the database refuses gives exactly the emerald back.
     */
    private Window ownerEditsPage(Server server, Runnable armBetween) throws Exception {
        owner.getInventory().addItem(new ItemStack(Material.EMERALD));
        Window editing = server.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).as("precondition: the owner edits").isTrue();
        editing.pickUp(SLOT);
        SharedDatabaseServers.returnCursorToInventory(owner);
        awaitWriteSettled(server, editing);
        if (armBetween != null) {
            armBetween.run();
            putInWhileBroken(server, editing, OTHER_SLOT, Material.EMERALD);
        } else {
            putIn(server, editing, OTHER_SLOT, Material.EMERALD);
        }
        return editing;
    }

    /** {@code server}'s administrator tries the page and closes again; whether it opened for editing. */
    private boolean triesToEdit(Server server, PlayerMock viewer) {
        Window window = server.openAsAdmin(viewer, ownerId(), PAGE);
        boolean edit = window.isEdit();
        if (window.gui != null) {
            window.close();
        }
        return edit;
    }

    /** One background pass of {@code server} (renewals and kept writes), then its main thread runs. */
    private void backgroundPass(Server server) throws Exception {
        server.advance(TIMEOUT_MS / 3 + 1);
        renewOffMainThread(server);
        server.runMainThread();
    }

    /**
     * Runs real background passes until {@code settled} (under machine load a healthy retry or release can exceed one
     * 100 ms tick budget and be harvested on the next pass, matching {@code BagEditClaimStateMachineTest}).
     */
    private void backgroundPassUntil(Server server, String what, java.util.function.BooleanSupplier settled)
            throws Exception {
        for (int pass = 0; pass < 8 && !settled.getAsBoolean(); pass++) {
            backgroundPass(server);
        }
        assertThat(settled.getAsBoolean()).as(what).isTrue();
    }

    /**
     * One renewal pass of {@code server} off the main thread, then the calls it left running by design (a release,
     * a receipt deletion) are let finish, so the store is read after them, not racing them. Not for a pass the case
     * times: those call {@link Server#renewOffMainThread} directly.
     */
    private void renewOffMainThread(Server server) throws Exception {
        server.renewOffMainThread();
        servers.awaitStorageCallsSettled();
    }

    /** The claim row shows released (a release is submitted, never waited for, so the read waits too). */
    private void assertClaimReleased() throws Exception {
        assertThat(serverA.awaitUntil("the claim is released", () -> !held(claim()))).isTrue();
    }

    /** The stone never reached the page: it stayed with the player, on the cursor or in the inventory. */
    private static void assertStoneStayedWith(PlayerMock player) {
        int withPlayer = count(player.getInventory(), Material.STONE)
                + (player.getItemOnCursor() == null || player.getItemOnCursor().getType() != Material.STONE
                        ? 0 : player.getItemOnCursor().getAmount());
        assertThat(withPlayer).as("the stone stayed with the player").isEqualTo(1);
        player.setItemOnCursor(null);
    }

    /** The owner's edit is stored: the emerald in, the diamond out; each exists exactly once. */
    private void assertTheEditIsStoredOnce() {
        ItemStack[] stored = servers.storedPage(ownerId(), PAGE);
        assertThat(count(stored, Material.EMERALD)).as("the emerald put in is stored").isEqualTo(1);
        assertThat(count(stored, Material.DIAMOND)).as("the diamond taken out is not").isZero();
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("the emerald was not given back as well").isZero();
        assertThat(servers.total(Material.EMERALD, ownerId(), owner, admin)).as("one emerald").isEqualTo(1);
        assertThat(servers.total(Material.DIAMOND, ownerId(), owner, admin)).as("one diamond").isEqualTo(1);
    }

    // ==================== F1: a renewal that throws or never returns ====================

    @Test
    @DisplayName("F1: a renewal that throws turns the window read-only at once; its content is written when the claim is confirmed again")
    void aRenewalThatThrowsTurnsTheWindowReadOnlyAtOnce() throws Exception {
        StorageFaults claimsA = claimsOf(serverA);
        Window editing = ownerEditsPage(serverA);
        claimsA.set(StorageFaults.Mode.THROW);

        backgroundPass(serverA);

        assertThat(messages(owner)).as("the owner is told").contains("bag_storage_trouble_read_only");
        owner.setItemOnCursor(new ItemStack(Material.STONE));
        editing.place(OTHER_SLOT + 1);
        assertThat(owner.getItemOnCursor().getType()).as("the window is read-only now: the stone stays on the cursor")
                .isEqualTo(Material.STONE);
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.STONE)).isZero();
        owner.setItemOnCursor(null);
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("nothing is given back while the write is kept").isZero();
        assertThat(triesToEdit(serverB, admin)).as("the page stays claimed: read-only on B").isFalse();

        claimsA.heal();
        backgroundPass(serverA);

        assertTheEditIsStoredOnce();
        verify(serverA.logger, never()).error(contains("log_bag_claim_lost"));
        editing.close();
        assertClaimReleased();
        assertThat(triesToEdit(serverB, admin)).as("B can edit once A closed").isTrue();
    }

    @Test
    @DisplayName("F1: a renewal that never returns turns the window read-only by its deadline; its late success still counts")
    void aRenewalThatNeverReturnsTurnsTheWindowReadOnlyByItsDeadline() throws Exception {
        StorageFaults claimsA = claimsOf(serverA).onlyMethods("updateIf");
        Window editing = ownerEditsPage(serverA);
        claimsA.set(StorageFaults.Mode.HANG);

        long started = System.currentTimeMillis();
        backgroundPass(serverA);
        long took = System.currentTimeMillis() - started;

        assertThat(took).as("the pass gave up on the hung call (ms)").isLessThan(5_000L);
        assertThat(messagesWithin(serverA, owner, 8_000L)).contains("bag_storage_trouble_read_only");
        owner.setItemOnCursor(new ItemStack(Material.STONE));
        editing.place(OTHER_SLOT + 1);
        assertThat(owner.getItemOnCursor().getType()).as("read-only: the stone stays on the cursor").isEqualTo(Material.STONE);
        owner.setItemOnCursor(null);

        claimsA.heal();
        assertThat(waitUntil(() -> claimsA.hungCalls() == 0)).as("the hung renewal finished").isTrue();
        backgroundPass(serverA);
        backgroundPass(serverA);

        assertTheEditIsStoredOnce();
        verify(serverA.logger, never()).error(contains("log_bag_claim_lost"));
    }

    @Test
    @DisplayName("F1: with the renewal task itself stuck, a click past the renewal schedule finds the window read-only")
    void aStuckRenewalTaskStillTurnsTheWindowReadOnly() throws Exception {
        StorageFaults claimsA = claimsOf(serverA).onlyMethods("updateIf");
        Window editing = serverA.openAsOwner(owner, PAGE);
        serverA.advance(TIMEOUT_MS / 3 + 1);
        editing.pickUp(SLOT);
        SharedDatabaseServers.returnCursorToInventory(owner);
        assertThat(count(owner.getInventory(), Material.DIAMOND)).as("control: within the schedule the window edits").isEqualTo(1);
        awaitWriteSettled(serverA, editing);

        // 7.x: the renewal task is stuck when every renewal call it makes parks; arm the hang and wait past
        // the renewal schedule. From then on the window is read-only with no confirmed renewal.
        claimsA.set(StorageFaults.Mode.HANG);
        serverA.advance(PAST_THE_RENEWAL_SCHEDULE_MS - TIMEOUT_MS / 3 - 1);
        assertThat(messagesWithin(serverA, owner, 8_000L)).contains("bag_storage_trouble_read_only");
        owner.setItemOnCursor(new ItemStack(Material.STONE));

        editing.place(OTHER_SLOT);
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.STONE))
                .as("past the schedule with no confirmed renewal: read-only").isZero();
        assertStoneStayedWith(owner);

        // The task recovers; the diamond taken out at control was stored when it was made (7.x).
        claimsA.heal();
        assertThat(waitUntil(() -> claimsA.hungCalls() == 0)).isTrue();
        backgroundPass(serverA);
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.DIAMOND)).as("the take-out is stored").isZero();
        assertThat(servers.total(Material.DIAMOND, ownerId(), owner)).as("one diamond").isEqualTo(1);
    }

    @Test
    @DisplayName("F1: one hung renewal does not hold up the renewal of this server's other claims")
    void oneHungRenewalDoesNotHoldUpTheOthers() throws Exception {
        servers.seedPage(ownerId(), 2, pageWith(SLOT, new ItemStack(Material.EMERALD)));
        StorageFaults claimsA = claimsOf(serverA).onlyMethods("updateIf")
                .onlyFirstArgument(row -> row instanceof RemoteBagEditClaim && ((RemoteBagEditClaim) row).getPageNumber() == PAGE);
        Window pageOne = serverA.openAsOwner(owner, PAGE);
        Window pageTwo = serverA.openAsAdmin(admin, ownerId(), 2);
        long pageTwoBefore = servers.claimRow(ownerId(), 2).getRenewals();
        claimsA.set(StorageFaults.Mode.HANG);

        backgroundPass(serverA);

        // The pass gives up waiting after its deadline, so page 2's renewal may still be running when it returns.
        assertThat(waitUntil(() -> servers.claimRow(ownerId(), 2).getRenewals() > pageTwoBefore))
                .as("page 2's claim was renewed").isTrue();
        assertThat(claimsA.hungCalls()).as("while page 1's renewal still hung").isPositive();
        assertThat(messagesWithin(serverA, owner, 8_000L))
                .as("page 1's hung renewal passes its deadline: that window turns read-only")
                .contains("bag_storage_trouble_read_only");
        pageTwo.pickUp(SLOT);
        SharedDatabaseServers.returnCursorToInventory(admin);
        assertThat(count(admin.getInventory(), Material.EMERALD)).as("page 2 still edits").isEqualTo(1);
        owner.setItemOnCursor(new ItemStack(Material.STONE));
        pageOne.place(OTHER_SLOT);
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.STONE)).as("page 1 is read-only").isZero();
        assertStoneStayedWith(owner);
    }

    @Test
    @DisplayName("F1: a renewal that landed although it reported an error is not taken for a lost claim")
    void aRenewalThatLandedButReportedAnErrorIsNotALoss() throws Exception {
        StorageFaults claimsA = claimsOf(serverA).onlyMethods("updateIf");
        ownerEditsPage(serverA);
        claimsA.set(StorageFaults.Mode.COMMIT_THEN_THROW);

        backgroundPass(serverA);
        backgroundPass(serverA);

        verify(serverA.logger, never()).error(contains("log_bag_claim_lost"));
        assertTheEditIsStoredOnce();
    }

    @Test
    @DisplayName("F1: cut off for a full timeout while another server takes over -- the edits made before the cut are already stored, nothing is given back twice")
    void aTakeoverAfterAFullOutageKeepsTheStoredEditStored() throws Exception {
        StorageFaults claimsA = claimsOf(serverA);
        // 7.x: each change was written when it was made, so the cut finds nothing in doubt -- the kept copy of
        // the page is refused as lost and refunds nothing; the emerald stays stored, the diamond stays taken.
        Window editing = ownerEditsPage(serverA);
        claimsA.set(StorageFaults.Mode.THROW);
        backgroundPass(serverA);
        owner.setItemOnCursor(new ItemStack(Material.STONE));
        editing.place(OTHER_SLOT + 1);
        assertThat(owner.getItemOnCursor().getType()).as("read-only from the first failed renewal").isEqualTo(Material.STONE);
        owner.setItemOnCursor(null);

        // B sees the claim unchanged for one full timeout of its own clock and takes the page over.
        assertThat(triesToEdit(serverB, admin)).isFalse();
        serverB.advance(TIMEOUT_MS + 1);
        backgroundPass(serverA);
        Window taken = serverB.openAsAdmin(admin, ownerId(), PAGE);
        assertThat(taken.isEdit()).as("B took the page over").isTrue();
        assertThat(count(java.util.Arrays.copyOfRange(taken.view().getTopInventory().getStorageContents(), 0, 45),
                Material.EMERALD))
                .as("B takes over the page as stored, emerald included")
                .isEqualTo(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD));
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD)).as("the put-in was stored").isEqualTo(1);
        taken.close();

        claimsA.heal();
        backgroundPass(serverA);

        assertThat(count(owner.getInventory(), Material.EMERALD)).as("nothing to give back: the put-in was stored at the change").isZero();
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD)).as("the emerald stays stored").isEqualTo(1);
        assertThat(servers.total(Material.EMERALD, ownerId(), owner, admin)).as("one emerald").isEqualTo(1);
        verify(serverA.logger, never()).warn(contains("log_bag_items_returned"));
        assertThat(servers.total(Material.DIAMOND, ownerId(), owner, admin)).as("one diamond, with its owner").isEqualTo(1);
    }

    @Test
    @DisplayName("Capacity #38: the kept write carries every screen of the page, hidden ones included, and lands as one page")
    void keptWriteIncludesAllContentScreens() throws Exception {
        StorageFaults fault = bagsOf(serverA);
        // The store breaks before the last gesture: that gesture's write is the one kept, and it carries the
        // whole page -- the emeralds the earlier, stored write had already placed on the second screen included.
        Window editing = editBothScreens(() -> fault.set(StorageFaults.Mode.THROW));
        editing.close();
        assertThat(serverA.claimService.keptItems(ownerId(), PAGE)[44].getAmount()).isEqualTo(3);
        assertThat(serverA.claimService.keptItems(ownerId(), PAGE)[53].getAmount()).isEqualTo(2);
        fault.heal();
        backgroundPassUntil(serverA, "the kept write settles",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE));
        assertThat(servers.storedPage(ownerId(), PAGE)[44]).isEqualTo(new ItemStack(Material.EMERALD, 3));
        assertThat(servers.storedPage(ownerId(), PAGE)[53]).isEqualTo(new ItemStack(Material.GOLD_INGOT, 2));
    }

    @Test
    @DisplayName("Capacity #38: a refused write returns its own write's put-ins from every content screen, exactly once")
    void refusedWriteReturnsAllContentScreens() throws Exception {
        // The emeralds were stored by their own write before the outside rewrite; only the gold's write is in doubt.
        StorageFaults fault = bagsOf(serverA);
        Window editing = editBothScreens(() -> fault.set(StorageFaults.Mode.THROW));
        servers.writePageElsewhere(ownerId(), PAGE, pageWith(0, new ItemStack(Material.DIRT)));
        editing.close();
        fault.heal();
        backgroundPassUntil(serverA, "the refused write settles",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE));
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("the stored emeralds are not given back").isZero();
        assertThat(count(owner.getInventory(), Material.GOLD_INGOT)).as("the refused write's gold comes back").isEqualTo(2);
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.GOLD_INGOT)).isZero();
    }

    @Test
    @DisplayName("Capacity #38: every content screen of an open window is stored as it is changed")
    void disableKeepsAllContentScreensStored() throws Exception {
        Window both = editBothScreens();
        serverA.shutdown();
        assertThat(servers.storedPage(ownerId(), PAGE)[44]).isEqualTo(new ItemStack(Material.EMERALD, 3));
        assertThat(servers.storedPage(ownerId(), PAGE)[53]).isEqualTo(new ItemStack(Material.GOLD_INGOT, 2));
    }

    /** Two writes to two content screens; {@code armBetween} breaks the store before the second one. */
    private Window editBothScreens(Runnable armBetween) throws Exception {
        org.mockito.Mockito.when(servers.config().getPageCapacity()).thenReturn(54);
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        owner.setItemOnCursor(new ItemStack(Material.EMERALD, 3));
        editing.place(44);
        awaitWriteSettled(serverA, editing);
        editing.click(52);
        if (armBetween != null) {
            armBetween.run();
        }
        owner.setItemOnCursor(new ItemStack(Material.GOLD_INGOT, 2));
        editing.place(8);
        assertThat(serverA.awaitUntil("the second write settles or is kept",
                () -> editing.gui.isWriteSettled() || serverA.claimService.hasKeptWrite(ownerId(), PAGE))).isTrue();
        return editing;
    }

    private Window editBothScreens() throws Exception {
        return editBothScreens(null);
    }

    // ==================== F2: a save that throws or never returns ====================

    @Test
    @DisplayName("F2: a save that throws at close keeps the claim and the content; the write lands when the database is back")
    void aSaveThatThrowsAtCloseIsKeptAndLands() throws Exception {
        StorageFaults bagsA = bagsOf(serverA);
        // 7.x: the take-out was stored when it was made; the put-in's write is the save that does not succeed.
        Window editing = ownerEditsPage(serverA, () -> bagsA.set(StorageFaults.Mode.THROW));

        editing.close();

        assertThat(count(owner.getInventory(), Material.EMERALD)).as("the emerald is in the kept write, not given back").isZero();
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD)).as("the put-in not stored yet").isZero();
        assertThat(held(claim())).as("the claim is kept").isTrue();
        assertThat(triesToEdit(serverB, admin)).as("read-only on B").isFalse();
        serverB.advance(TIMEOUT_MS + 1);
        backgroundPass(serverA);
        assertThat(triesToEdit(serverB, admin)).as("A renews the claim while the write is kept").isFalse();

        bagsA.heal();
        backgroundPassUntil(serverA, "the kept write settles and releases its claim",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE) && !held(claim()));

        assertTheEditIsStoredOnce();
        assertClaimReleased();
        assertThat(triesToEdit(serverB, admin)).as("B can edit now").isTrue();
        verify(serverA.logger, never()).warn(contains("log_bag_items_returned"));
    }

    @Test
    @DisplayName("F2: a save that never returns at close is given up on by its deadline; its late success counts")
    void aSaveThatHangsAtCloseIsKeptAndItsLateResultCounts() throws Exception {
        StorageFaults bagsA = bagsOf(serverA).onlyMethods("updateIf");
        Window editing = ownerEditsPage(serverA, () -> bagsA.set(StorageFaults.Mode.HANG));

        long started = System.currentTimeMillis();
        editing.close();
        long took = System.currentTimeMillis() - started;

        assertThat(took).as("the close gave up on the hung write (ms)").isLessThan(5_000L);
        assertThat(count(owner.getInventory(), Material.EMERALD)).isZero();
        assertThat(held(claim())).isTrue();

        bagsA.heal();
        assertThat(waitUntil(() -> bagsA.hungCalls() == 0)).isTrue();
        backgroundPass(serverA);
        backgroundPass(serverA);

        assertTheEditIsStoredOnce();
        assertClaimReleased();
    }

    @Test
    @DisplayName("F2: a write that landed although it reported an error is not taken for a refusal")
    void aWriteThatLandedButReportedAnErrorIsNotGivenBack() throws Exception {
        StorageFaults bagsA = bagsOf(serverA).onlyMethods("transaction", "updateIf");
        Window editing = ownerEditsPage(serverA, () -> bagsA.set(StorageFaults.Mode.COMMIT_THEN_THROW));

        editing.close();
        backgroundPassUntil(serverA, "the landed write settles and releases its claim",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE) && !held(claim()));

        assertTheEditIsStoredOnce();
        assertThat(held(claim())).isFalse();
        verify(serverA.logger, never()).warn(contains("log_bag_items_returned"));
    }

    @Test
    @DisplayName("F2: a kept write the database refuses (an outside writer changed the page) gives back the put-in and releases")
    void aKeptWriteThatIsRefusedGivesBackThePutIn() throws Exception {
        StorageFaults bagsA = bagsOf(serverA);
        Window editing = ownerEditsPage(serverA, () -> bagsA.set(StorageFaults.Mode.THROW));
        editing.close();
        servers.writePageElsewhere(ownerId(), PAGE, pageWith(SLOT + 1, new ItemStack(Material.GOLD_INGOT)));

        bagsA.heal();
        backgroundPassUntil(serverA, "the refused write settles and releases its claim",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE) && !held(claim()));

        assertThat(count(owner.getInventory(), Material.EMERALD)).as("given back").isEqualTo(1);
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.GOLD_INGOT)).as("the other writer's page stays").isEqualTo(1);
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD)).isZero();
        assertClaimReleased();
        verify(serverA.logger, atLeastOnce()).warn(contains("log_bag_items_returned"));
    }

    @Test
    @DisplayName("F2: a kept write survives the player's quit")
    void aKeptWriteSurvivesQuit() throws Exception {
        StorageFaults bagsA = bagsOf(serverA);
        ownerEditsPage(serverA, () -> bagsA.set(StorageFaults.Mode.THROW));

        serverA.quit(owner);

        assertThat(held(claim())).as("still claimed after the quit").isTrue();
        assertThat(triesToEdit(serverB, admin)).isFalse();
        bagsA.heal();
        backgroundPassUntil(serverA, "the kept write settles after quit",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE) && !held(claim()));
        assertTheEditIsStoredOnce();
        assertClaimReleased();
    }

    @Test
    @DisplayName("F2: a reopen on this server while the write is kept shows the kept content, read-only")
    void aReopenWhileTheWriteIsKeptShowsTheKeptContent() throws Exception {
        StorageFaults bagsA = bagsOf(serverA);
        Window editing = ownerEditsPage(serverA, () -> bagsA.set(StorageFaults.Mode.THROW));
        editing.close();
        messages(owner);

        Window reopened = serverA.openAsOwner(owner, PAGE);

        assertThat(reopened.isReadOnly()).as("read-only while the write is kept").isTrue();
        assertThat(reopened.result.getNotice().messageKey()).isEqualTo("bag_read_only_save_pending");
        assertThat(reopened.shown(OTHER_SLOT)).as("the kept content: the emerald").isNotNull();
        assertThat(reopened.shown(OTHER_SLOT).getType()).isEqualTo(Material.EMERALD);
        assertThat(reopened.shown(SLOT)).as("the diamond was taken out").isNull();
        reopened.pickUp(OTHER_SLOT);
        assertThat(owner.getItemOnCursor().getType()).as("read-only: nothing leaves the kept page").isEqualTo(Material.AIR);
        reopened.close();
        // The database answers again, but the kept write has not been retried yet (/bag see reads the bag first).
        serverA.manualPassesOnly();
        bagsA.heal();
        Window adminView = serverA.openAsAdmin(admin, ownerId(), PAGE);
        assertThat(adminView.isReadOnly()).as("another player on this server: read-only too").isTrue();
        assertThat(adminView.shown(OTHER_SLOT)).as("showing the kept content").isNotNull();
        adminView.close();

        backgroundPassUntil(serverA, "the kept write settles and releases its claim",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE) && !held(claim()));
        assertTheEditIsStoredOnce();
        Window afterwards = serverA.openAsOwner(owner, PAGE);
        assertThat(afterwards.isEdit()).as("editable once written").isTrue();
        afterwards.close();
    }

    @Test
    @DisplayName("F2: module disable flushes a kept write")
    void disableFlushesAKeptWrite() throws Exception {
        StorageFaults bagsA = bagsOf(serverA);
        Window editing = ownerEditsPage(serverA, () -> bagsA.set(StorageFaults.Mode.THROW));
        editing.close();
        bagsA.heal();

        serverA.shutdown();

        assertTheEditIsStoredOnce();
        assertThat(held(claim())).isFalse();
    }

    @Test
    @DisplayName("F2: a kept write that still cannot land at disable is logged with its items, and the put-in goes back to the online player")
    void disableLogsAKeptWriteThatCannotLand() throws Exception {
        StorageFaults bagsA = bagsOf(serverA);
        Window editing = ownerEditsPage(serverA, () -> bagsA.set(StorageFaults.Mode.THROW));
        editing.close();
        noFurtherRetries(serverA);

        long started = System.currentTimeMillis();
        serverA.shutdown();
        long took = System.currentTimeMillis() - started;

        assertThat(took).as("disable is bounded (ms)").isLessThan(10_000L);
        verify(serverA.logger, atLeastOnce()).error(contains("log_bag_save_abandoned"));
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("the put-in goes back").isEqualTo(1);
        assertClaimReleased();
    }

    @Test
    void confirmedRollbackAtStopIsShared() throws Exception {
        Path pending = Files.createDirectories(dir.resolve("pending-deposits"));
        org.mockito.Mockito.when(serverA.plugin.getResourceFolderPath()).thenReturn(dir.toString());
        serverA.useProductionRenewalTick();
        StorageFaults bags = bagsOf(serverA);
        ownerEditsPage(serverA, () -> bags.set(StorageFaults.Mode.THROW));
        serverA.quit(owner);
        noFurtherRetries(serverA);

        // Page writes fail, but the claim store can still prove that the deposit never landed.
        serverA.shutdown();
        assertThat(pending).as("only undecided deposits need local recovery").isEmptyDirectory();
        assertThat(serverB.plugin.getDataOperator(RemoteBagRefund.class).getAll())
                .extracting(RemoteBagRefund::getDelivery).containsExactly("due");
        owner.reconnect();
        serverB.join(owner);
        assertThat(serverB.awaitUntil("refund on a server without the recovery folder",
                () -> count(owner.getInventory(), Material.EMERALD) == 1)).isTrue();
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isOne();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(value = StorageFaults.Mode.class, names = {"THROW_ONCE", "THROW"})
    void failedRefundInsertAtStop(StorageFaults.Mode failure) throws Exception {
        refundFault(serverA, "insert").set(failure);
        queueOfflineRefund();
        owner.disconnect();
        var store = serverB.plugin.getDataOperator(RemoteBagRefund.class);
        assertThat(store.getAll()).isEmpty();
        serverA.shutdown();

        if (failure == StorageFaults.Mode.THROW) {
            verify(serverA.logger).error(contains("log_bag_items_owed_dropped"));
            assertThat(store.getAll()).isEmpty();
        } else {
            verify(serverA.logger, never()).error(contains("log_bag_items_owed_dropped"));
            assertThat(store.getAll()).extracting(RemoteBagRefund::getDelivery).containsExactly("due");
        }
    }

    @Test
    void failedClaimLeavesRefundCollectible() throws Exception {
        queueOfflineRefund();
        serverA.runStorageCallsInline();
        serverB.runStorageCallsInline();
        refundFault(serverA, "updateIf").set(StorageFaults.Mode.THROW_ONCE);
        serverA.join(owner);
        serverA.runMainThread();
        assertThat(count(owner.getInventory(), Material.EMERALD)).isZero();
        serverB.join(owner);
        serverB.runMainThread();
        assertThat(count(owner.getInventory(), Material.EMERALD)).isOne();
    }

    @Test
    void localRecoveryAndSharedRefundAreIndependent() throws Exception {
        Path pending = stopWithDeposit("rollback");
        serverB.claimService.shutdown();
        org.mockito.Mockito.when(serverB.plugin.getResourceFolderPath()).thenReturn(dir.toString());
        owner.disconnect();
        serverB.startClaimService(100L);
        serverB.manualPassesOnly();
        serverB.claimService.oweUndelivered(ownerId(), ownerId(), PAGE, List.of(new ItemStack(Material.GOLD_INGOT)));
        serverB.runMainThread();
        servers.awaitStorageCallsSettled();
        serverB.runMainThread();
        servers.awaitStorageCallsSettled();
        serverB.runMainThread();
        serverB.join(admin);
        assertThat(pending).isNotEmptyDirectory();

        owner.reconnect();
        serverB.join(owner);
        assertThat(serverB.awaitUntil("both refunds delivered",
                () -> count(owner.getInventory(), Material.GOLD_INGOT) == 1)).isTrue();
        assertThat(pending).isEmptyDirectory();
        assertThat(count(owner.getInventory(), Material.EMERALD)).isOne();
    }

    private void queueOfflineRefund() throws Exception {
        serverA.manualPassesOnly();
        serverB.manualPassesOnly();
        serverA.quit(owner);
        serverA.claimService.oweUndelivered(ownerId(), ownerId(), PAGE, List.of(new ItemStack(Material.EMERALD)));
        serverA.runMainThread();
        servers.awaitStorageCallsSettled();
        owner.reconnect();
    }

    private StorageFaults refundFault(Server server, String method) throws Exception {
        StorageFaults fault = StorageFaults.install(server.claimService, "refunds").onlyMethods(method);
        faults.add(fault);
        return fault;
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(value = StorageFaults.Mode.class,
            names = {"COMMIT_THEN_THROW", "THROW_ONCE", "THROW"})
    void refundFinalizationReportsRetryOutcomeWithoutReplay(StorageFaults.Mode failure) throws Exception {
        queueOfflineRefund();
        var escaped = new java.util.concurrent.atomic.AtomicReference<Throwable>();
        var store = serverB.plugin.getDataOperator(RemoteBagRefund.class);
        String id = store.getAll().getFirst().getId();
        StorageFaults finish = refundFault(serverA, "updateIf")
                .onlyFirstArgument(row -> "paid".equals(((RemoteBagRefund) row).getDelivery()))
                .onceBefore(() -> Thread.currentThread().setUncaughtExceptionHandler(
                        (thread, error) -> escaped.set(error)))
                .set(failure);

        serverA.join(owner);
        assertThat(serverA.awaitUntil("one emerald before finalization",
                () -> count(owner.getInventory(), Material.EMERALD) == 1)).isTrue();
        servers.awaitStorageCallsSettled();
        Server original = serverA;
        serverA.shutdown();
        finish.heal();

        serverA = servers.newServer("restarted");
        for (Server server : List.of(serverB, serverA)) {
            server.join(owner);
            servers.awaitStorageCallsSettled();
            server.runMainThread();
            servers.awaitStorageCallsSettled();
            server.runMainThread();
            assertThat(count(owner.getInventory(), Material.EMERALD)).as("no replay on either server").isOne();
        }
        RemoteBagRefund receipt = store.getById(id);
        String outcome = switch (failure) {
            case COMMIT_THEN_THROW -> "receipt already closed";
            case THROW_ONCE -> "retry succeeded";
            case THROW -> "retry unconfirmed, refund remains closed";
            default -> throw new AssertionError(failure);
        };
        verify(original.logger).warn(contains("Delivered bag refund " + id));
        verify(original.logger).warn(org.mockito.ArgumentMatchers.matches(
                "Delivered bag refund " + id + " once[.] Receipt cleanup failed .*?, " + outcome + "[.]"));
        assertThat(escaped.get()).as("uncaught refund worker exception").isNull();
        if (failure == StorageFaults.Mode.THROW) {
            assertThat(receipt.getDelivery()).startsWith("closed:");
        } else {
            assertThat(receipt.getDelivery()).isEqualTo("paid");
            assertThat(receipt.getContents()).isEmpty();
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void refundClaimChecksItsOwnTokenAfterLostResponse(boolean otherWins) throws Exception {
        queueOfflineRefund();
        serverA.runStorageCallsInline();
        serverB.runStorageCallsInline();
        serverA.join(owner);
        serverB.join(owner);
        // Both lookups saw the same debt. A loses the response whether or not it won.
        refundFault(serverA, "updateIf").set(StorageFaults.Mode.COMMIT_THEN_THROW);
        if (otherWins) {
            serverB.runMainThread();
        }
        serverA.runMainThread();
        assertThat(count(owner.getInventory(), Material.EMERALD)).isOne();
        serverB.runMainThread();
        serverA.join(owner);
        serverA.runMainThread();
        assertThat(count(owner.getInventory(), Material.EMERALD)).isOne();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
            "queued,false", "queued,true", "before,false", "before,true", "after,false", "after,true"
    })
    void refundHandoffCanBeCancelledBeforeDelivery(String timing, boolean stop) throws Exception {
        checkRefundHandoff(timing, stop);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void lostClaimResponseReleasedAfterOtherServerJoin(boolean stop) throws Exception {
        checkRefundHandoff("lost", stop);
    }

    private void checkRefundHandoff(String timing, boolean stop) throws Exception {
        queueOfflineRefund();
        Thread main = Thread.currentThread();
        AtomicBoolean onMain = new AtomicBoolean();
        StorageFaults update = refundFault(serverA, "updateIf")
                .onceBefore(() -> onMain.set(Thread.currentThread() == main));
        StorageFaults blocked = null;
        if ("before".equals(timing) || "lost".equals(timing)) {
            blocked = update.onlyFirstArgument(row -> Thread.currentThread() != main
                    && ((RemoteBagRefund) row).getDelivery().startsWith("closed:"))
                    .set("lost".equals(timing) ? StorageFaults.Mode.COMMIT_THEN_HANG_THEN_THROW
                            : StorageFaults.Mode.HANG);
        } else if ("after".equals(timing)) {
            update.set(StorageFaults.Mode.COMMIT_THEN_THROW);
            blocked = refundFault(serverA, "getById").onlyFirstArgument(id -> Thread.currentThread() != main)
                    .set(StorageFaults.Mode.HANG);
        }
        serverA.runMainThread();
        serverA.join(owner);
        servers.awaitStorageCallsSettled();
        serverA.mainThreadTasks.remove().run(); // Start the claim, leaving its inventory callback queued.
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("no delivery on A before handoff").isZero();
        assertThat(onMain.get()).as("payment update ran on the server thread").isFalse();
        if (blocked == null) {
            servers.awaitStorageCallsSettled();
        } else {
            assertThat(blocked.awaitHung(1)).isTrue();
        }
        var store = serverB.plugin.getDataOperator(RemoteBagRefund.class);
        if ("lost".equals(timing)) {
            assertThat(store.getAll().getFirst().getDelivery()).startsWith("closed:");
        }
        if (stop) {
            serverA.shutdown();
        } else {
            serverA.quit(owner);
            owner.reconnect();
        }
        assertThat(waitUntil(() -> store.getAll().getFirst().getDelivery().startsWith("due:")))
                .as("another server can claim the unpaid refund").isTrue();
        serverB.runStorageCallsInline();
        serverB.join(owner);
        serverB.runMainThread();
        assertThat(count(owner.getInventory(), Material.EMERALD)).isOne();
        if (blocked != null) {
            assertThat(blocked.hungCalls()).as("response still held after B paid").isOne();
            blocked.heal();
        }
        servers.awaitStorageCallsSettled();
        serverA.runMainThread();
        serverB.join(owner);
        serverB.runMainThread();
        assertThat(count(owner.getInventory(), Material.EMERALD)).isOne();
        assertThat(store.getAll()).extracting(RemoteBagRefund::getDelivery).containsExactly("paid");
        if (stop) {
            serverA = servers.newServer("restarted");
        }
        serverA.join(owner);
        servers.awaitStorageCallsSettled();
        serverA.runMainThread();
        servers.awaitStorageCallsSettled();
        serverA.runMainThread();
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("no replay on A").isOne();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void refundCommittedAfterStopAndOtherServerJoin(boolean stopBeforeCommit) throws Exception {
        StorageFaults insert = StorageFaults.install(serverA.claimService, "refunds").onlyMethods("insert");
        faults.add(insert);
        insert.set(StorageFaults.Mode.HANG);
        serverA.quit(owner);
        serverA.claimService.oweUndelivered(ownerId(), ownerId(), PAGE, List.of(new ItemStack(Material.EMERALD)));
        serverA.runMainThread();
        assertThat(insert.awaitHung(1)).isTrue();

        if (stopBeforeCommit) {
            serverA.shutdown();
        }
        serverB.useProductionRenewalTick();
        // Finish B's join query before the refund is visible.
        serverB.runStorageCallsInline();
        owner.reconnect();
        serverB.join(owner);
        serverB.runMainThread();
        assertThat(count(owner.getInventory(), Material.EMERALD)).isZero();
        assertThat(insert.hungCalls()).as("insert still blocked after B joined").isOne();
        var store = serverB.plugin.getDataOperator(RemoteBagRefund.class);
        assertThat(store.getAll()).isEmpty();
        long released = System.nanoTime();
        insert.heal();
        assertThat(waitUntil(() -> insert.hungCalls() == 0)).isTrue();
        assertThat(store.getAll()).as("insert committed").hasSize(1);
        if (!stopBeforeCommit) {
            serverA.shutdown();
        }

        assertThat(serverB.awaitUntil("refund without another join",
                () -> count(owner.getInventory(), Material.EMERALD) == 1)).isTrue();
        assertThat(java.time.Duration.ofNanos(System.nanoTime() - released))
                .as("delivery within two ten-second checks").isLessThanOrEqualTo(java.time.Duration.ofSeconds(20));
        assertThat(store.getAll()).extracting(RemoteBagRefund::getDelivery).containsExactly("paid");
        serverB.join(owner);
        serverB.runMainThread();
        assertThat(count(owner.getInventory(), Material.EMERALD)).isOne();
        serverA = servers.newServer("restarted");
        serverA.runStorageCallsInline();
        serverA.join(owner);
        serverA.runMainThread();
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("no replay on A").isOne();
    }

    @Test
    void shutdownDoesNotReissueARefundCollectedAfterALostInsertResponse() throws Exception {
        StorageFaults refunds = StorageFaults.install(serverA.claimService, "refunds").onlyMethods("insert");
        faults.add(refunds);
        StorageFaults readback = StorageFaults.install(serverA.claimService, "refunds").onlyMethods("getById");
        faults.add(readback);
        serverB.runStorageCallsInline();
        readback.set(StorageFaults.Mode.HANG);
        refunds.set(StorageFaults.Mode.COMMIT_THEN_THROW);
        serverA.quit(owner);
        serverA.claimService.oweUndelivered(ownerId(), ownerId(), PAGE, List.of(new ItemStack(Material.EMERALD)));
        serverA.runMainThread();
        assertThat(readback.awaitHung(1)).isTrue();

        // Finish collection on B while A still lacks the insert response and its readback.
        owner.reconnect();
        serverB.join(owner);
        serverB.runMainThread();
        assertThat(count(owner.getInventory(), Material.EMERALD)).isOne();
        readback.heal();
        servers.awaitStorageCallsSettled();
        serverA.shutdown();
        serverB.join(owner);
        servers.awaitStorageCallsSettled();
        serverB.runMainThread();
        assertThat(count(owner.getInventory(), Material.EMERALD)).isOne();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void offlineRefundSurvivesStop(boolean duringStop) throws Exception {
        serverA.manualPassesOnly();
        StorageFaults bags = bagsOf(serverA);
        ownerEditsPage(serverA, () -> bags.set(StorageFaults.Mode.THROW));
        serverA.quit(owner);
        RemoteBagEditClaim takeover = claim();
        takeover.setHolderRun("other-run");
        takeover.setHolderToken("other-session");
        servers.claimStore().updateCounted(takeover);
        bags.heal();
        if (!duringStop) {
            backgroundPassUntil(serverA, "refusal before stop", () -> loggedNow(serverA, "log_bag_items_owed"));
        }
        serverA.shutdown();
        verify(serverA.logger, atLeastOnce()).error(contains("log_bag_items_owed"));
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isZero();

        serverA = servers.newServer("restarted");
        owner.reconnect();
        Server first = duringStop ? serverB : serverA;
        first.join(owner);
        // Both reads can see the same unpaid row before either server runs its delivery.
        Server other = duringStop ? serverA : serverB;
        other.join(owner);
        servers.awaitStorageCallsSettled();
        assertThat(first.awaitUntil("one confirmed refund after stop",
                () -> count(owner.getInventory(), Material.EMERALD) == 1)).isTrue();
        other.runMainThread();
        serverA.join(owner);
        serverB.join(owner);
        servers.awaitStorageCallsSettled();
        serverA.runMainThread();
        serverB.runMainThread();
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isOne();
    }

    @Test
    @DisplayName("F2: a kept write refused after the player left gives the put-in back at their next join")
    void aRefusedKeptWriteOfAPlayerWhoLeftIsGivenBackAtTheirNextJoin() throws Exception {
        StorageFaults bagsA = bagsOf(serverA);
        ownerEditsPage(serverA, () -> bagsA.set(StorageFaults.Mode.THROW));
        serverA.quit(owner); // 7.x: the quit path takes the player really offline (pi5, gate D)
        servers.writePageElsewhere(ownerId(), PAGE, pageWith(SLOT + 1, new ItemStack(Material.GOLD_INGOT)));

        bagsA.heal();
        backgroundPass(serverA);
        // The refusal's refund drains on the main thread after the storage call that decided it, which the
        // renewal pass only waits for its own calls on: run the main thread until the owed line appears.
        // (This is the effect the old single runMainThread raced -- the pi4 flake, given-back 0 vs 1.)
        assertThat(serverA.awaitUntil("the absent player's refund is owed", () -> {
            serverA.runMainThread();
            return loggedNow(serverA, "log_bag_items_owed");
        })).as("the refund is recorded as owed while the player is away").isTrue();
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("not yet: the player is away").isZero();

        owner.reconnect();
        serverA.join(owner);
        assertThat(serverA.awaitUntil("the owed emerald reaches the returning player",
                () -> count(owner.getInventory(), Material.EMERALD) > 0)).isTrue();

        assertThat(count(owner.getInventory(), Material.EMERALD)).as("given back at the join").isEqualTo(1);
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isEqualTo(1);
    }

    @Test
    @DisplayName("D: a write hung across a disconnect meets a page another server changed, is refused while the player is away, and the put-in reaches them at their next join")
    void aWriteHungAcrossADisconnectIsRefusedAndThePutInComesBackAtTheNextJoin() throws Exception {
        StorageFaults bagsA = bagsOf(serverA);
        owner.getInventory().addItem(new ItemStack(Material.EMERALD));
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).as("precondition: the owner edits").isTrue();
        editing.pickUp(SLOT); // the page's diamond taken out -- 7.x stores that at once
        SharedDatabaseServers.returnCursorToInventory(owner);
        awaitWriteSettled(serverA, editing);
        bagsA.set(StorageFaults.Mode.HANG); // armed between gestures: the put-in's write is the one that stalls
        windowPlace(editing, OTHER_SLOT, Material.EMERALD);
        assertThat(waitUntil(StorageFaults::anyCallParked)).as("precondition: the put-in's write is hung").isTrue();

        serverA.quit(owner); // disconnect while the write is still hung

        // Another server rewrites the page in the meantime; the hung call then runs and its conditional
        // write misses the changed page -- the disconnect end-to-end's "write refused" step.
        servers.writePageElsewhere(ownerId(), PAGE, pageWith(SLOT + 1, new ItemStack(Material.GOLD_INGOT)));
        bagsA.release();
        bagsA.heal();
        assertThat(waitUntil(() -> bagsA.hungCalls() == 0)).as("the hung call finished").isTrue();

        assertThat(serverA.awaitUntil("the refused refund is owed to the away player", () -> {
            serverA.runMainThread();
            return loggedNow(serverA, "log_bag_items_owed");
        })).as("the refund is owed, not lost").isTrue();
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD))
                .as("the refused write did not store the emerald").isZero();
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.GOLD_INGOT))
                .as("the other writer's page stands").isEqualTo(1);

        owner.reconnect();
        serverA.join(owner);
        assertThat(serverA.awaitUntil("the owed emerald reaches the returning player",
                () -> count(owner.getInventory(), Material.EMERALD) > 0)).isTrue();
        assertThat(servers.total(Material.EMERALD, ownerId(), owner))
                .as("the emerald exists exactly once, with the player").isEqualTo(1);
        assertThat(servers.total(Material.DIAMOND, ownerId(), owner))
                .as("the diamond taken out before the disconnect stayed taken out").isEqualTo(1);
        assertThat(serverA.awaitUntil("the claim is released", () -> !held(claim()))).isTrue();
    }

    // ==================== F3: disable saves open edit windows ====================

    @Test
    @DisplayName("F3: module disable saves an edit window that is still open, and closes it")
    void disableSavesAnOpenEditWindow() throws Exception {
        ownerEditsPage(serverA);

        serverA.shutdown();

        assertTheEditIsStoredOnce();
        assertThat(held(claim())).isFalse();
        assertThat(RemoteBagContentGUI.isPageOpenBy(ownerId(), PAGE, owner.getUniqueId()))
                .as("the window is closed").isFalse();
    }

    // ==================== F4: clear and delete claim the page ====================

    @Test
    @DisplayName("F4: /bag clear and /bag delete claim the page for their action: another server cannot edit it meanwhile")
    void clearAndDeleteClaimThePage() throws Exception {
        servers.awaitStorageCallsSettled();
        serverA.runMainThread();

        StorageFaults bagsA = bagsOf(serverA);
        BagCommand commandOnA = serverA.command();
        otherPlayer();  // created on the main thread here, not inside the probe below
        AtomicBoolean editedDuringClear = new AtomicBoolean(true);
        // The probe runs on A's storage thread, so it asks B's claim service directly rather than opening a
        // window there: an edit claim is what decides whether B may edit at all.
        bagsA.onlyMethods("updateIf").onceBefore(() -> {
            com.ultikits.plugins.remotebag.service.BagEditClaimService.Outcome bDecision =
                    serverB.claimService.claim(ownerId(), PAGE, otherPlayer().getUniqueId());
            editedDuringClear.set(bDecision
                    == com.ultikits.plugins.remotebag.service.BagEditClaimService.Outcome.CLAIMED);
        });

        commandOnA.clearBag(admin, owner.getName(), PAGE);

        assertThat(editedDuringClear.get()).as("B was read-only while A cleared").isFalse();
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.DIAMOND)).as("cleared").isZero();
        assertThat(held(claim())).as("released after the clear").isFalse();

        AtomicBoolean editedDuringDelete = new AtomicBoolean(true);
        bagsA.onlyMethods("delById").onceBefore(() -> editedDuringDelete.set(
                serverB.claimService.claim(ownerId(), PAGE, otherPlayer().getUniqueId())
                        == com.ultikits.plugins.remotebag.service.BagEditClaimService.Outcome.CLAIMED));
        commandOnA.deleteBag(admin, owner.getName(), PAGE);

        assertThat(editedDuringDelete.get()).as("B was read-only while A deleted").isFalse();
        assertThat(servers.storedRowCount(ownerId(), PAGE)).as("deleted").isZero();
        assertThat(held(claim())).as("released after the delete").isFalse();
    }

    // ==================== Gate 1 round 2: fenced saves, settled outcomes, guards ====================

    /** B's admin sees the claim, waits one full timeout of B's clock, takes the page over and empties it. */
    private boolean bTakesOverAndAdminTakesAll() {
        return bTakesOver(true);
    }

    /** B's admin sees the claim, waits one full timeout of B's clock and takes the page over; empties it if asked. */
    private boolean bTakesOver(boolean emptyIt) {
        Window look = serverB.openAsAdmin(admin, ownerId(), PAGE);
        if (look.gui != null) {
            look.close();
        }
        serverB.advance(TIMEOUT_MS + 1);
        Window taken = serverB.openAsAdmin(admin, ownerId(), PAGE);
        if (!taken.isEdit()) {
            if (taken.gui != null) {
                taken.close();
            }
            return false;
        }
        for (int slot = 0; emptyIt && slot < SharedDatabaseServers.PAGE_SIZE; slot++) {
            if (taken.shown(slot) != null) {
                taken.pickUp(slot);
                SharedDatabaseServers.returnCursorToInventory(admin);
                awaitWriteSettled(serverB, taken);
            }
        }
        taken.close();
        return true;
    }

    private void assumeRelational() {
        org.junit.jupiter.api.Assumptions.assumeTrue(backend() == SharedDatabaseServers.Backend.SQLITE,
                "the JSON backend belongs to one server: its two files share no transaction");
    }

    @Test
    @DisplayName("R2-1 (N1): a save that landed although it reported an error is not given back at disable, the database still down")
    void aLandedSaveThatReportedAnErrorIsNotGivenBackAtDisable() throws Exception {
        serverA.manualPassesOnly();
        StorageFaults bagsA = bagsOf(serverA).onlyMethods("transaction", "updateIf");
        // 7.x: the put-in's write commits and then reports an error.
        Window editing = ownerEditsPage(serverA, () -> bagsA.set(StorageFaults.Mode.COMMIT_THEN_THROW));
        editing.close();
        assertThat(serverA.awaitUntil("COMMIT_THEN_THROW write attempt failed on storage",
                () -> serverA.claimService.isSaveAwaitingRetry(ownerId(), PAGE))).isTrue();
        servers.awaitStorageCallsSettled();
        bagsA.onlyMethods();
        bagsA.set(StorageFaults.Mode.THROW);
        noFurtherRetries(serverA);

        serverA.shutdown();
        bagsA.heal();

        verify(serverA.logger).info(contains("log_bag_save_landed"));
        assertThat(servers.total(Material.EMERALD, ownerId(), owner, admin)).as("one emerald").isEqualTo(1);
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("not given back: the save had landed").isZero();
    }

    @Test
    @DisplayName("R2-1 (N2): a save that landed although it reported an error is not given back when the claim is later found lost")
    void aLandedSaveThatReportedAnErrorIsNotGivenBackAfterATakeover() throws Exception {
        serverA.manualPassesOnly();
        StorageFaults bagsA = bagsOf(serverA).onlyMethods("transaction", "updateIf");
        StorageFaults claimsA = claimsOf(serverA);
        // 7.x: the put-in's write commits and then reports an error.
        Window editing = ownerEditsPage(serverA, () -> bagsA.set(StorageFaults.Mode.COMMIT_THEN_THROW));
        editing.close();
        assertThat(serverA.awaitUntil("COMMIT_THEN_THROW write attempt failed on storage",
                () -> serverA.claimService.isSaveAwaitingRetry(ownerId(), PAGE))).isTrue();
        servers.awaitStorageCallsSettled();
        bagsA.onlyMethods();
        bagsA.set(StorageFaults.Mode.THROW);
        claimsA.set(StorageFaults.Mode.THROW);
        backgroundPass(serverA);

        assertThat(bTakesOverAndAdminTakesAll()).as("B took the page over and emptied it").isTrue();
        bagsA.heal();
        claimsA.heal();
        backgroundPass(serverA);
        backgroundPass(serverA);

        assertThat(servers.total(Material.EMERALD, ownerId(), owner, admin)).as("one emerald (B's admin has it)").isEqualTo(1);
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("not given back to the owner").isZero();
    }

    @Test
    @DisplayName("R2-2 (N4): a save started while the claim was confirmed and held up past a takeover writes nothing once it runs")
    void aLateSaveCannotLandAfterATakeover() throws Exception {
        StorageFaults bagsA = bagsOf(serverA).onlyMethods("transaction", "updateIf");
        StorageFaults claimsA = claimsOf(serverA).onlyMethods("updateIf", "getById");
        // 7.x: the edit's own writes landed before the outage; the second put-in's write is the one held up.
        Window editing = ownerEditsPage(serverA, () -> bagsA.set(StorageFaults.Mode.HANG));
        Window look = serverB.openAsAdmin(admin, ownerId(), PAGE);
        if (look.gui != null) {
            look.close();
        }
        claimsA.set(StorageFaults.Mode.HANG);
        serverA.advance(TIMEOUT_MS / 2);

        serverB.advance(TIMEOUT_MS + 1);
        Window taken = serverB.openAsAdmin(admin, ownerId(), PAGE);
        assertThat(taken.isEdit()).as("B took over after a full timeout").isTrue();
        taken.close();
        bagsA.heal();
        claimsA.heal();
        assertThat(waitUntil(() -> bagsA.hungCalls() == 0 && claimsA.hungCalls() == 0)).isTrue();
        servers.awaitStorageCallsSettled();

        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD))
                .as("A's late save did not land after B took over").isZero();
        backgroundPass(serverA);
        backgroundPass(serverA);
        editing.close();
        backgroundPass(serverA);
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("the given-up put-in came back").isEqualTo(1);
        assertThat(servers.total(Material.EMERALD, ownerId(), owner, admin)).as("one emerald, none lost, none twice").isEqualTo(1);
    }

    @Test
    @DisplayName("R2-4: a claim found lost while its save is still running gives nothing back until that save settles, then once")
    void aLostClaimWithASaveInFlightGivesBackOnceAfterItSettles() throws Exception {
        StorageFaults bagsA = bagsOf(serverA).onlyMethods("transaction", "updateIf");
        StorageFaults claimsA = claimsOf(serverA);
        Window editing = ownerEditsPage(serverA, () -> bagsA.set(StorageFaults.Mode.HANG));
        editing.close();
        claimsA.set(StorageFaults.Mode.THROW);
        serverA.advance(TIMEOUT_MS / 3 + 1);
        serverA.renewOffMainThread();
        serverA.runMainThread();
        // B takes over and changes nothing: the page still is what A's save read, so only the claim can stop it.
        assertThat(bTakesOver(false)).as("B took the page over").isTrue();
        claimsA.heal();
        backgroundPass(serverA);
        backgroundPass(serverA);
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("nothing given back while the save may still land").isZero();

        bagsA.heal();
        assertThat(waitUntil(() -> bagsA.hungCalls() == 0)).isTrue();
        servers.awaitStorageCallsSettled();
        backgroundPass(serverA);
        backgroundPass(serverA);

        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD))
                .as("the late save wrote nothing").isZero();
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("given back once it settled").isEqualTo(1);
        assertThat(servers.total(Material.EMERALD, ownerId(), owner, admin)).as("one emerald").isEqualTo(1);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"before", "during", "after", "rollback"})
    void stopRecoversOneDeposit(String timing) throws Exception {
        Path pending = stopWithDeposit(timing);
        // A fresh service sees the same local recovery directory and SQLite rows.
        serverB.claimService.shutdown();
        org.mockito.Mockito.when(serverB.plugin.getResourceFolderPath()).thenReturn(dir.toString());
        if ("rollback".equals(timing)) {
            owner.disconnect();
        }
        serverB.startClaimService(100L);
        if ("rollback".equals(timing)) {
            AtomicBoolean checked = new AtomicBoolean();
            StorageFaults unavailable = claimsOf(serverB).onlyMethods("transaction")
                    .onceBefore(() -> checked.set(true)).set(StorageFaults.Mode.THROW);
            owner.reconnect();
            serverB.join(owner);
            assertThat(count(owner.getInventory(), Material.EMERALD)).as("no refund on join before recovery").isZero();
            assertThat(serverB.awaitUntil("the unavailable database delayed the decision",
                    checked::get)).isTrue();
            assertThat(count(owner.getInventory(), Material.EMERALD)).isZero();
            unavailable.heal();
        }
        assertThat(serverB.awaitUntil("one emerald after recovery",
                () -> receiptRows() == 0 && servers.total(Material.EMERALD, ownerId(), owner) == 1)).isTrue();
        serverB.join(owner);
        assertThat(count(owner.getInventory(), Material.EMERALD)).isEqualTo("rollback".equals(timing) ? 1 : 0);
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isOne();
        assertThat(pending).isEmptyDirectory();
    }

    private Path stopWithDeposit(String timing) throws Exception {
        assumeRelational();
        Path pending = Files.createDirectories(dir.resolve("pending-deposits"));
        var service = serverA.claimService;
        org.mockito.Mockito.when(serverA.plugin.getResourceFolderPath()).thenReturn(dir.toString());
        service.shutdown();
        serverA.startClaimService(100L);
        serverA.manualPassesOnly();
        assertThat(service.claim(ownerId(), PAGE, ownerId())).isEqualTo(BagEditClaimService.Outcome.CLAIMED);
        var base = serverA.bagService.readPage(ownerId(), PAGE);
        ItemStack[] items = base.getItems().clone();
        items[OTHER_SLOT] = new ItemStack(Material.EMERALD);
        StorageFaults update = bagsOf(serverA).onlyMethods("updateIf");
        update.set(StorageFaults.Mode.HANG);
        service.submitUiWrite(ownerId(), ownerId(), PAGE, items, serverA.bagService.serializePage(items),
                base, service.tokenOf(ownerId(), PAGE));
        assertThat(update.awaitHung(1)).isTrue();
        Map<?, ?> kept = (Map<?, ?>) UltiRemoteBagTestHelper.getField(service, "kept");
        Object write = kept.values().iterator().next();
        var attempt = (java.util.concurrent.Future<?>) UltiRemoteBagTestHelper.getField(write, "inFlight");
        // Hold the response through the first check. Commit as shutdown takes the write for settlement.
        var response = new java.util.concurrent.CompletableFuture<>();
        UltiRemoteBagTestHelper.setField(write, "inFlight", response);
        if ("during".equals(timing)) {
            Map<?, ?> observed = org.mockito.Mockito.mock(Map.class, org.mockito.AdditionalAnswers.delegatesTo(kept));
            org.mockito.Mockito.doAnswer(call -> {
                update.heal();
                response.complete(attempt.get(5, java.util.concurrent.TimeUnit.SECONDS));
                return kept.remove(call.getArgument(0), call.getArgument(1));
            }).when(observed).remove(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
            UltiRemoteBagTestHelper.setField(service, "kept", observed);
        }
        if ("before".equals(timing)) {
            update.heal();
            attempt.get(5, java.util.concurrent.TimeUnit.SECONDS);
        }
        if ("rollback".equals(timing)) {
            claimsOf(serverA).onlyMethods("insert").set(StorageFaults.Mode.THROW);
        }
        UltiRemoteBagTestHelper.setField(service, "callDeadlineMillis", 150L);
        serverA.shutdown();
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("no speculative refund").isZero();
        update.heal();
        assertThat(waitUntil(attempt::isDone)).isTrue();
        servers.awaitStorageCallsSettled();

        return pending;
    }

    @Test
    void fallbackStoreCannotRefundACommittedDeposit() throws Exception {
        Path pending = stopWithDeposit("before");
        var fallback = new com.ultikits.ultitools.interfaces.impl.data.json.SimpleJsonDataOperator<>(
                dir.resolve("fallback").toString(), RemoteBagEditClaim.class);
        var other = servers.newServer("fallback");
        other.claimService.shutdown();
        org.mockito.Mockito.when(other.plugin.getResourceFolderPath()).thenReturn(dir.toString());
        org.mockito.Mockito.when(other.plugin.getDataOperator(RemoteBagEditClaim.class)).thenReturn(fallback);
        other.startClaimService(100L);
        servers.awaitStorageCallsSettled();
        other.runMainThread();
        servers.awaitStorageCallsSettled();
        other.runMainThread();
        other.join(owner);
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).as("fallback cannot disprove a commit").isOne();
        assertThat(pending).isNotEmptyDirectory();
        other.claimService.shutdown();

        serverB.claimService.shutdown();
        org.mockito.Mockito.when(serverB.plugin.getResourceFolderPath()).thenReturn(dir.toString());
        serverB.startClaimService(100L);
        assertThat(serverB.awaitUntil("original receipt settled", () -> receiptRows() == 0)).isTrue();
        assertThat(pending).isEmptyDirectory();
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isOne();
    }

    @Test
    void unreadableDepositDoesNotBlockOthersAndRetries() throws Exception {
        Path pending = stopWithDeposit("rollback");
        Path rolledBack;
        try (var files = Files.list(pending)) {
            rolledBack = files.findFirst().orElseThrow();
        }
        Path backup = Files.move(rolledBack, dir.resolve("rollback.bak"));
        stopWithDeposit("before");
        Files.move(backup, rolledBack);
        Path unreadable;
        try (var files = Files.newDirectoryStream(pending, "*.yml")) {
            unreadable = files.iterator().next();
        }
        byte[] original = Files.readAllBytes(unreadable);
        Files.write(unreadable, new byte[]{(byte) 0xff}); // Invalid UTF-8 fails the file read.
        serverB.claimService.shutdown();
        org.mockito.Mockito.when(serverB.plugin.getResourceFolderPath()).thenReturn(dir.toString());
        serverB.startClaimService(100L);
        servers.awaitStorageCallsSettled();
        serverB.runMainThread();
        servers.awaitStorageCallsSettled();
        serverB.runMainThread();
        try (var files = Files.list(pending)) {
            assertThat(files.toList()).as("only the unreadable file should remain").containsExactly(unreadable);
        }
        Files.write(unreadable, original);
        assertThat(serverB.awaitUntil("repaired file retried without restarting",
                () -> !Files.exists(unreadable))).isTrue();
        assertThat(count(owner.getInventory(), Material.EMERALD)).isOne();
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isEqualTo(2);
    }

    @Test
    @DisplayName("#119: a proven rollback stays on disk, under a name no start reads, until the items are handed over")
    void aDepositStaysOnDiskUntilItsItemsAreHandedOver() throws Exception {
        Path pending = stopWithDeposit("rollback");
        Path deposit = onlyFile(pending);
        java.util.concurrent.atomic.AtomicReference<Path> during = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicReference<String> contents = new java.util.concurrent.atomic.AtomicReference<>();
        org.mockito.Mockito.doAnswer(call -> {
            during.set(onlyFile(pending));
            contents.set(Files.readString(during.get()));
            return null;
        }).when(serverB.logger).warn(contains("Gave back to"));

        recoverOn(serverB);
        assertThat(serverB.awaitUntil("the deposit is handed over",
                () -> count(owner.getInventory(), Material.EMERALD) == 1)).isTrue();

        assertThat(during.get()).isEqualTo(delivering(deposit));
        assertThat(contents.get()).contains("emerald");
        assertThat(pending).as("nothing is left once it is delivered").isEmptyDirectory();
        verify(serverB.logger).info(org.mockito.ArgumentMatchers.<String>argThat(line -> line != null
                && line.contains("About to give back") && line.contains("EMERALD x1")
                && line.contains(delivering(deposit).toString())));
    }

    @Test
    @DisplayName("#119: a hand-over that breaks off keeps the file, names its items, and is never repeated")
    void anInterruptedDepositHandOverIsKeptAndNeverRepeated() throws Exception {
        Path pending = stopWithDeposit("rollback");
        Path deposit = onlyFile(pending);
        org.mockito.Mockito.doThrow(new IllegalStateException("broken off")).when(serverB.logger)
                .warn(contains("Gave back to"));

        recoverOn(serverB);
        assertThat(serverB.awaitUntil("the interrupted hand-over",
                () -> count(owner.getInventory(), Material.EMERALD) == 1)).isTrue();
        serverB.join(owner);
        serverB.runMainThread();

        verify(serverB.logger).error(org.mockito.ArgumentMatchers.any(Throwable.class), unfinished(deposit));
        assertThat(onlyFile(pending)).isEqualTo(delivering(deposit));
        assertThat(Files.readString(delivering(deposit))).contains("emerald");

        // The next start reports the file and leaves it alone.
        serverB.claimService.shutdown();
        Server restarted = servers.newServer("restarted");
        recoverOn(restarted);
        assertThat(restarted.awaitUntil("the kept file is reported", () -> loggedUnfinished(restarted, deposit))).isTrue();
        restarted.join(owner);
        restarted.runMainThread();
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("never handed out twice").isOne();
        assertThat(onlyFile(pending)).isEqualTo(delivering(deposit));
    }

    @Test
    @DisplayName("#119: a file left by a crash is handed out only after an operator gives it its old name back")
    void aLeftoverDepositIsHandedOutOnlyAfterTheOperatorRenamesIt() throws Exception {
        Path pending = stopWithDeposit("rollback");
        Path deposit = onlyFile(pending);
        Files.move(deposit, delivering(deposit)); // As a crash right after the rename leaves it.

        recoverOn(serverB);
        assertThat(serverB.awaitUntil("the kept file is reported", () -> loggedUnfinished(serverB, deposit))).isTrue();
        serverB.join(owner);
        servers.awaitStorageCallsSettled();
        serverB.runMainThread();
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("not handed out by itself").isZero();
        serverB.claimService.shutdown();

        Files.move(delivering(deposit), deposit);
        Server restarted = servers.newServer("restarted");
        recoverOn(restarted);
        assertThat(restarted.awaitUntil("handed out after the operator renamed it",
                () -> count(owner.getInventory(), Material.EMERALD) == 1)).isTrue();
        assertThat(pending).isEmptyDirectory();
    }

    @Test
    @DisplayName("#119: a refund row's items are in the log before the hand-over, and again if it breaks off")
    void aRefundRowsItemsAreLoggedBeforeAndAfterABrokenHandOver() throws Exception {
        queueOfflineRefund();
        var store = serverB.plugin.getDataOperator(RemoteBagRefund.class);
        String record = "remote_bag_refunds " + store.getAll().getFirst().getId();
        UltiRemoteBagTestHelper.setField(serverB.claimService, "bagText",
                com.ultikits.plugins.remotebag.testsupport.BagTexts.in("en"));
        AtomicBoolean announced = new AtomicBoolean();
        org.mockito.Mockito.doAnswer(call -> {
            announced.set(count(owner.getInventory(), Material.EMERALD) == 0
                    && store.getAll().getFirst().getDelivery().startsWith("due"));
            return null;
        }).when(serverB.logger).info(org.mockito.ArgumentMatchers.<String>argThat(line -> line != null
                && line.contains("About to give back") && line.contains("EMERALD x1") && line.contains(record)));
        org.mockito.Mockito.doThrow(new IllegalStateException("broken off")).when(serverB.logger)
                .warn(contains("Gave back to"));

        serverB.runStorageCallsInline();
        serverB.join(owner);
        serverB.runMainThread();

        assertThat(announced).as("logged before the row was closed and before any item moved").isTrue();
        verify(serverB.logger).error(org.mockito.ArgumentMatchers.any(Throwable.class),
                org.mockito.ArgumentMatchers.<String>argThat(line -> line != null && line.contains("did not finish")
                        && line.contains("EMERALD x1") && line.contains(record)));
        assertThat(store.getAll().getFirst().getDelivery()).startsWith("closed:");
        assertThat(store.getAll().getFirst().getContents()).as("the row keeps the items").contains("emerald");
        serverB.join(owner);
        serverB.runMainThread();
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("never handed out twice").isOne();

        // What the README tells an operator to do once the player is known to have received nothing.
        owner.getInventory().clear();
        RemoteBagRefund reopened = store.getAll().getFirst();
        reopened.setDelivery("due");
        store.update(reopened);
        serverA.runStorageCallsInline();
        serverA.join(owner);
        serverA.runMainThread();
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("handed out after the operator reopened it").isOne();
        assertThat(store.getAll().getFirst().getDelivery()).isEqualTo("paid");
    }

    /** Starts {@code server}'s claim service on the shared recovery folder, with the real English log lines. */
    private void recoverOn(Server server) throws Exception {
        server.claimService.shutdown();
        org.mockito.Mockito.when(server.plugin.getResourceFolderPath()).thenReturn(dir.toString());
        UltiRemoteBagTestHelper.setField(server.claimService, "bagText",
                com.ultikits.plugins.remotebag.testsupport.BagTexts.in("en"));
        server.startClaimService(100L);
    }

    private static Path onlyFile(Path directory) throws java.io.IOException {
        try (var files = Files.list(directory)) {
            List<Path> all = files.toList();
            assertThat(all).hasSize(1);
            return all.getFirst();
        }
    }

    private static Path delivering(Path deposit) {
        return deposit.resolveSibling(deposit.getFileName() + ".delivering");
    }

    private static String unfinished(Path deposit) {
        return org.mockito.ArgumentMatchers.argThat(line -> line != null && line.contains("did not finish")
                && line.contains("EMERALD x1") && line.contains(delivering(deposit).toString()));
    }

    private static boolean loggedUnfinished(Server server, Path deposit) {
        return org.mockito.Mockito.mockingDetails(server.logger).getInvocations().stream()
                .filter(call -> "error".equals(call.getMethod().getName()))
                .map(call -> String.valueOf(call.getArguments()[call.getArguments().length - 1]))
                .anyMatch(line -> line.contains("did not finish") && line.contains("EMERALD x1")
                        && line.contains(delivering(deposit).toString()));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    @DisplayName("R2-4: disable with a save still running gives nothing back; the save landing afterwards leaves one emerald")
    void disableWithASaveInFlightGivesNothingBack(boolean writable) throws Exception {
        serverA.claimService.shutdown();
        org.mockito.Mockito.when(serverA.plugin.getResourceFolderPath()).thenReturn(dir.toString());
        serverA.startClaimService(100L);
        if (!writable) {
            Files.createFile(dir.resolve("pending-deposits")); // A regular file blocks directory creation.
        }
        StorageFaults bagsA = bagsOf(serverA).onlyMethods("updateIf");
        Window editing = ownerEditsPage(serverA, () -> bagsA.set(StorageFaults.Mode.HANG));
        editing.close();

        serverA.shutdown();
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("not given back: the save is still running").isZero();
        bagsA.heal();
        assertThat(waitUntil(() -> bagsA.hungCalls() == 0)).isTrue();
        servers.awaitStorageCallsSettled();

        assertThat(servers.total(Material.EMERALD, ownerId(), owner, admin)).as("the two put-in emeralds, never three").isLessThanOrEqualTo(2);
        if (writable) {
            verify(serverA.logger).warn(contains("log_bag_deposit_pending"));
        } else {
            verify(serverA.logger).error(org.mockito.ArgumentMatchers.any(Throwable.class),
                    contains("log_bag_deposit_file_failed"));
            verify(serverA.logger, never()).warn(contains("log_bag_deposit_pending"));
        }
        verify(serverA.logger, never()).error(contains("log_bag_save_abandoned"));
    }

    @Test
    @DisplayName("R2-2: a save is fenced on the claim in one transaction -- it raises the claim's counter, and a failed page write takes that back")
    void aSaveIsFencedOnTheClaimInOneTransaction() throws Exception {
        assumeRelational();
        StorageFaults bagsA = bagsOf(serverA).onlyMethods("updateIf");
        Window editing = ownerEditsPage(serverA);
        // 7.x: every change is written as it is made, and each of those writes is fenced on the claim.
        long afterEdit = claim().getRenewals();

        owner.getInventory().addItem(new ItemStack(Material.GOLD_INGOT));
        putIn(serverA, editing, OTHER_SLOT + 2, Material.GOLD_INGOT);
        long afterWrite = claim().getRenewals();
        assertThat(afterWrite).as("the write's fence raised the counter").isEqualTo(afterEdit + 1);

        owner.getInventory().addItem(new ItemStack(Material.GOLD_INGOT));
        bagsA.set(StorageFaults.Mode.THROW);
        windowPlace(editing, OTHER_SLOT + 3, Material.GOLD_INGOT);
        assertThat(serverA.awaitUntil("the failing write is kept",
                () -> serverA.claimService.hasKeptWrite(ownerId(), PAGE))).isTrue();
        assertThat(claim().getRenewals()).as("the page write failed: the fence was rolled back with it").isEqualTo(afterWrite);
    }

    @Test
    @DisplayName("R2-2: another server's takeover started while a save runs does not succeed (the fence moved the counter it waits on); "
            + "that fence and page write are one transaction is proven by aSaveIsFencedOnTheClaimInOneTransaction")
    void aTakeoverStartedDuringASaveDoesNotSucceed() throws Exception {
        assumeRelational();
        StorageFaults bagsA = bagsOf(serverA).onlyMethods("updateIf");
        Window editing = ownerEditsPage(serverA);
        Window look = serverB.openAsAdmin(admin, ownerId(), PAGE);
        if (look.gui != null) {
            look.close();
        }
        serverB.advance(TIMEOUT_MS + 1);
        java.util.concurrent.atomic.AtomicReference<BagEditClaimService.Outcome> fromB = new java.util.concurrent.atomic.AtomicReference<>();
        Thread[] other = new Thread[1];
        bagsA.onceBefore(() -> {
            other[0] = new Thread(() -> fromB.set(serverB.claimService.claim(ownerId(), PAGE, admin.getUniqueId())));
            other[0].start();
        });

        // 7.x: the write runs when the change is made; its updateIf is what admits B's claim thread.
        owner.getInventory().addItem(new ItemStack(Material.GOLD_INGOT));
        windowPlace(editing, OTHER_SLOT + 2, Material.GOLD_INGOT);
        if (other[0] != null) {
            other[0].join(5_000L);
        }

        assertThat(fromB.get()).as("B did not take the page over in the middle of A's save").isNotEqualTo(BagEditClaimService.Outcome.CLAIMED);
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD)).as("A's save landed").isEqualTo(1);
    }

    @Test
    @DisplayName("R2-3: a give-back that cannot reach the main thread (framework disabled at stop) is made at disable, on the disabling thread")
    void aGiveBackTheMainThreadRejectedIsMadeAtDisable() throws Exception {
        StorageFaults bagsA = bagsOf(serverA);
        Window editing = ownerEditsPage(serverA, () -> bagsA.set(StorageFaults.Mode.THROW));
        editing.close();
        servers.writePageElsewhere(ownerId(), PAGE, pageWith(SLOT + 1, new ItemStack(Material.GOLD_INGOT)));
        bagsA.heal();
        // As Bukkit's scheduler is reached while the framework is already disabled at server stop: nothing runs.
        com.ultikits.plugins.remotebag.UltiRemoteBagTestHelper.setField(serverA.claimService, "mainThread",
                (java.util.concurrent.Executor) task -> { });

        backgroundPass(serverA);
        serverA.shutdown();

        assertThat(count(owner.getInventory(), Material.EMERALD)).as("given back at disable").isEqualTo(1);
        assertThat(servers.total(Material.EMERALD, ownerId(), owner, admin)).isEqualTo(1);
    }

    // ==================== Gate 1 round 3 ====================

    /**
     * Models MySQL's {@code socketTimeout} on {@code server}'s page store: its next transaction runs on a thread of its
     * own (the database server), and the caller is told it failed after 200 ms while that transaction goes on.
     *
     * @return the "database server" thread, once the transaction has started
     */
    private java.util.concurrent.atomic.AtomicReference<Thread> clientGivesUpOnTheNextTransaction(Server server) throws Exception {
        Object real = com.ultikits.plugins.remotebag.UltiRemoteBagTestHelper.getField(server.bagService, "dataOperator");
        java.util.concurrent.atomic.AtomicReference<Thread> databaseSide = new java.util.concurrent.atomic.AtomicReference<>();
        Object proxy = java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {com.ultikits.ultitools.interfaces.DataOperator.class}, (self, method, args) -> {
                    if (method.getName().equals("transaction") && args != null && args.length == 1
                            && args[0] instanceof java.util.concurrent.Callable && databaseSide.get() == null) {
                        Thread transaction = new Thread(() -> {
                            try {
                                method.invoke(real, args);
                            } catch (Exception ignored) {
                                // The database side's own outcome; the test reads the store.
                            }
                        }, "modelled database-side transaction");
                        databaseSide.set(transaction);
                        transaction.start();
                        transaction.join(200L);
                        if (transaction.isAlive()) {
                            throw new com.ultikits.ultitools.exceptions.DataAccessException(
                                    com.ultikits.ultitools.exceptions.ErrorCode.DATA_OPERATION_FAILED,
                                    "test: socket timeout -- the client gave up, the database goes on",
                                    new java.sql.SQLException("test: read timed out"));
                        }
                        return null;
                    }
                    try {
                        return method.invoke(real, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
        com.ultikits.plugins.remotebag.UltiRemoteBagTestHelper.setField(server.bagService, "dataOperator", proxy);
        return databaseSide;
    }

    /** How many record rows (a session's save receipt: an id without {@code :}) the claims table holds. */
    private long receiptRows() {
        return servers.claimStore().getAll().stream().filter(row -> !row.getId().contains(":")).count();
    }

    @Test
    @DisplayName("R3-1 (PC): a save still running on the database when the module stops is not given back; it commits afterwards and exists once")
    void aSaveStillRunningOnTheDatabaseAtDisableIsNotGivenBack() throws Exception {
        assumeRelational();
        java.util.concurrent.atomic.AtomicReference<Thread> databaseSide = clientGivesUpOnTheNextTransaction(serverA);
        StorageFaults receiptInsert = claimsOf(serverA).onlyMethods("insert");
        Window editing = serverA.openAsOwner(owner, PAGE);
        receiptInsert.set(StorageFaults.Mode.HANG);
        // 7.x: the change's write starts on the gesture. The database has fenced the claim and written the page;
        // its receipt write -- the last statement -- waits, and the client has already given up on the call.
        editing.pickUp(SLOT);
        SharedDatabaseServers.returnCursorToInventory(owner);
        assertThat(serverA.awaitUntil("the write of doubt is kept",
                () -> serverA.claimService.hasKeptWrite(ownerId(), PAGE))).isTrue();
        editing.close();

        serverA.shutdown();
        assertThat(count(owner.getInventory(), Material.DIAMOND)).as("not given back twice: the save may still commit").isEqualTo(1);
        verify(serverA.logger, atLeastOnce()).error(contains("log_bag_save_abandoned"));

        receiptInsert.heal();
        databaseSide.get().join(5_000L);
        servers.awaitStorageCallsSettled();
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.DIAMOND)).as("the save committed after the stop").isZero();
        assertThat(servers.total(Material.DIAMOND, ownerId(), owner, admin)).as("one diamond").isEqualTo(1);
    }

    @Test
    @DisplayName("R3-2: a claim found lost with no save pending leaves no receipt row behind")
    void aLostClaimLeavesNoReceiptRow() throws Exception {
        // 7.x: each change's write leaves the session's receipt row behind, as a close-time save did in 6.x.
        Window editing = ownerEditsPage(serverA);
        assertThat(receiptRows()).as("precondition: the writes left a receipt").isEqualTo(1L);
        assertThat(bTakesOver(false)).isTrue();
        serverA.advance(TIMEOUT_MS / 3 + 1);
        renewOffMainThread(serverA);
        serverA.runMainThread();
        editing.close();
        backgroundPass(serverA);

        assertThat(receiptRows()).as("the receipt of a session that lost its claim is deleted").isZero();
    }

    @Test
    @DisplayName("R3-3: the display cache shows a page only once its save committed")
    void theCacheIsUpdatedOnlyAfterTheCommit() throws Exception {
        StorageFaults receiptInsert = claimsOf(serverA).onlyMethods("insert");
        serverA.bagService.loadBagIfNeeded(ownerId());
        Window editing = serverA.openAsOwner(owner, PAGE);
        // 7.x: the first change's write carries the session's first receipt insert: breaking it rolls the
        // whole fenced write back, page included.
        receiptInsert.set(StorageFaults.Mode.THROW);
        editing.pickUp(SLOT);
        SharedDatabaseServers.returnCursorToInventory(owner);
        assertThat(serverA.awaitUntil("the rolled-back write is kept",
                () -> serverA.claimService.hasKeptWrite(ownerId(), PAGE))).isTrue();
        editing.close();

        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.DIAMOND)).as("rolled back").isEqualTo(1);
        assertThat(count(serverA.bagService.getBagPage(ownerId(), PAGE), Material.DIAMOND))
                .as("the cache does not show the rolled-back page").isEqualTo(1);
        receiptInsert.heal();
    }

    @Test
    @DisplayName("R4-1: the stop-time decision writes the claim row before it reads anything (on MySQL a read first would miss a save still running)")
    void theStopDecisionWritesTheClaimRowBeforeItReads() throws Exception {
        serverA.manualPassesOnly();
        StorageFaults receiptInsert = claimsOf(serverA).onlyMethods("insert");
        Window editing = serverA.openAsOwner(owner, PAGE);
        // 7.x: every write stays a write of doubt (its receipt insert throws, rolling its transaction back),
        // so the decision of doubt is still owed when the module disables.
        receiptInsert.set(StorageFaults.Mode.THROW);
        editing.pickUp(SLOT);
        SharedDatabaseServers.returnCursorToInventory(owner);
        assertThat(serverA.awaitUntil("the write of doubt is kept",
                () -> serverA.claimService.isSaveAwaitingRetry(ownerId(), PAGE))).isTrue();
        editing.close();

        // Records, in order, the claims calls made inside a transaction of the claims store: the stop-time decision.
        List<String> insideDecision = new java.util.concurrent.CopyOnWriteArrayList<>();
        ThreadLocal<Boolean> deciding = ThreadLocal.withInitial(() -> false);
        Object real = com.ultikits.plugins.remotebag.UltiRemoteBagTestHelper.getField(serverA.claimService, "claims");
        Object recorder = java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {com.ultikits.ultitools.interfaces.DataOperator.class}, (self, method, args) -> {
                    // Leave the claim unconfirmed so no retry can still be running at the decision deadline.
                    if (!deciding.get() && method.getName().equals("updateIf")) {
                        throw new IllegalStateException("renewal unavailable");
                    }
                    boolean outer = method.getName().equals("transaction") && !deciding.get();
                    if (deciding.get()) {
                        insideDecision.add(method.getName());
                    }
                    if (outer) {
                        deciding.set(true);
                    }
                    try {
                        return method.invoke(real, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    } finally {
                        if (outer) {
                            deciding.set(false);
                        }
                    }
                });
        com.ultikits.plugins.remotebag.UltiRemoteBagTestHelper.setField(serverA.claimService, "claims", recorder);

        serverA.advance(PAST_THE_RENEWAL_SCHEDULE_MS);
        serverA.shutdown();
        receiptInsert.heal();
        servers.awaitStorageCallsSettled();

        assertThat(insideDecision).as("the decision made claims calls").isNotEmpty();
        assertThat(insideDecision.get(0)).as("its first call is the claim-row write").isEqualTo("updateIf");
        assertThat(insideDecision).as("and it reads the receipt after it").contains("getById");
        // No receipt ever committed (every transaction rolled back): the take-out is given back, once,
        // on top of the diamond the window's closed session still holds.
        assertThat(servers.total(Material.DIAMOND, ownerId(), owner, admin)).as("the take-out given back once").isEqualTo(2);

    }

    // ==================== Gate 2, Codex run 1 ====================

    /**
     * Physically lifts {@code amount} of {@code material} out of the player's inventory onto the cursor: a real
     * pick-up removes the items from the inventory, which MockBukkit's {@code setItemOnCursor} alone does not.
     */
    private static void holdInCursor(org.bukkit.entity.Player player, Material material, int amount) {
        int remaining = amount;
        org.bukkit.inventory.PlayerInventory inv = player.getInventory();
        for (int slot = 0; slot < inv.getSize() && remaining > 0; slot++) {
            ItemStack stack = inv.getItem(slot);
            if (stack == null || stack.getType() != material) {
                continue;
            }
            int take = Math.min(stack.getAmount(), remaining);
            remaining -= take;
            if (take == stack.getAmount()) {
                inv.setItem(slot, null);
            } else {
                stack.setAmount(stack.getAmount() - take);
            }
        }
        assertThat(remaining).as("the inventory held enough %s", material).isZero();
        player.setItemOnCursor(new ItemStack(material, amount));
    }

    @Test
    @DisplayName("Codex P1: what an earlier write already stored is not refunded twice -- only the change made after it comes back when the claim is lost")
    void itemsPutInAfterASavedChangeAreGivenBackExactly() throws Exception {
        servers.writePageElsewhere(ownerId(), PAGE, pageWith(SLOT, new ItemStack(Material.DIAMOND, 32)));
        owner.getInventory().addItem(new ItemStack(Material.DIAMOND, 64));
        Window editing = serverA.openAsOwner(owner, PAGE);
        // 7.x writes every change as it is made, so the first 32 are stored by their own write; the refund
        // a lost claim triggers must count from what that write moved the baseline to, not from the page
        // as it looked when the window opened, or the first 32 would be given back as well as stored.
        holdInCursor(owner, Material.DIAMOND, 32);
        editing.place(OTHER_SLOT);
        awaitWriteSettled(serverA, editing);
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.DIAMOND))
                .as("precondition: the first 32 are stored").isEqualTo(64);
        StorageFaults bagsA = bagsOf(serverA);
        holdInCursor(owner, Material.DIAMOND, 32);
        // The claim is stolen by another holder while this write is in flight (freshly stamped, so A's own
        // takeover rule cannot reclaim it first); when the write's fence runs it finds the intruder's row.
        bagsA.onlyMethods("transaction", "updateIf").onceBefore(() -> {
            RemoteBagEditClaim mid = servers.claimRow(ownerId(), PAGE);
            mid.setClaimedAt(mid.getClaimedAt() + 1_000L);
            mid.setHolderRun("intruder-run");
            mid.setHolderToken("intruder-token");
            mid.setRenewals(mid.getRenewals() + 1);
            servers.claimStore().updateCounted(mid);
        });
        bagsA.set(StorageFaults.Mode.HANG);
        editing.place(OTHER_SLOT + 1);
        assertThat(waitUntil(() -> bagsA.hungCalls() >= 1)).as("the write is in flight").isTrue();
        bagsA.heal();
        assertThat(serverA.awaitUntil("the lost write's put-ins are given back",
                () -> count(owner.getInventory(), Material.DIAMOND) >= 32)).isTrue();

        assertThat(count(owner.getInventory(), Material.DIAMOND))
                .as("only the 32 put in after the stored change are given back").isEqualTo(32);
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.DIAMOND))
                .as("the stored 64 stay stored").isEqualTo(64);
        assertThat(servers.total(Material.DIAMOND, ownerId(), owner, admin)).as("96 diamonds, none lost").isEqualTo(96);
    }

    @Test
    @DisplayName("Codex P2: receipt reads of several abandoned saves share one deadline")
    void receiptReadsOfAbandonedSavesShareOneDeadline() throws Exception {
        servers.seedPage(ownerId(), 2, pageWith(SLOT, new ItemStack(Material.EMERALD)));
        servers.seedPage(ownerId(), 3, pageWith(SLOT, new ItemStack(Material.EMERALD)));
        StorageFaults bagsA = bagsOf(serverA);
        StorageFaults claimsA = claimsOf(serverA);
        Window one = serverA.openAsOwner(owner, PAGE);
        Window two = serverA.openAsAdmin(admin, ownerId(), 2);
        Window three = serverA.openAsAdmin(otherPlayer(), ownerId(), 3);
        // 7.x: a change per window, so each session has a write of doubt whose receipt read later hangs.
        bagsA.set(StorageFaults.Mode.THROW);
        windowPlace(one, OTHER_SLOT, Material.EMERALD);
        windowPlace(two, OTHER_SLOT, Material.EMERALD);
        windowPlace(three, OTHER_SLOT, Material.EMERALD);
        assertThat(serverA.awaitUntil("every window's write is kept",
                () -> serverA.claimService.hasKeptWrite(ownerId(), PAGE)
                        && serverA.claimService.hasKeptWrite(ownerId(), 2)
                        && serverA.claimService.hasKeptWrite(ownerId(), 3))).isTrue();
        one.close();
        two.close();
        three.close();
        claimsA.set(StorageFaults.Mode.THROW);
        backgroundPass(serverA);
        for (int page = 1; page <= 3; page++) {
            Window look = serverB.openAsAdmin(admin, ownerId(), page);
            if (look.gui != null) {
                look.close();
            }
        }
        serverB.advance(TIMEOUT_MS + 1);
        for (int page = 1; page <= 3; page++) {
            Window taken = serverB.openAsAdmin(admin, ownerId(), page);
            assertThat(taken.isEdit()).as("B took page %d over", page).isTrue();
            taken.close();
        }
        bagsA.heal();
        // A's claims answer again, but every receipt read (a receipt's id is a bare token) hangs.
        claimsA.onlyMethods("getById").onlyFirstArgument(id -> !String.valueOf(id).contains(":"));
        claimsA.set(StorageFaults.Mode.HANG);

        serverA.advance(TIMEOUT_MS / 3 + 1);
        long started = System.currentTimeMillis();
        serverA.renewOffMainThread();
        long took = System.currentTimeMillis() - started;

        assertThat(took).as("one shared deadline (%d ms each), not one per page (ms)", SharedDatabaseServers.CALL_DEADLINE_MILLIS)
                .isLessThan(3 * SharedDatabaseServers.CALL_DEADLINE_MILLIS - 100);
        claimsA.heal();
    }

    @Test
    @DisplayName("Codex P2: /bag <page> and /bag see reopen a page whose save is kept read-only from the kept content, without reading the database")
    void reopeningAKeptPageDoesNotReadTheDatabase() throws Exception {
        servers.awaitStorageCallsSettled();
        serverA.runMainThread();

        StorageFaults bagsA = bagsOf(serverA);
        Window editing = ownerEditsPage(serverA, () -> bagsA.set(StorageFaults.Mode.THROW));
        editing.close();
        messages(owner);
        BagCommand commandOnA = serverA.command();
        commandOnA.openPage(owner, PAGE);
        servers.live().getScheduler().performTicks(2L);

        assertThat(messages(owner)).as("the owner is told").contains("bag_read_only_save_pending");
        org.bukkit.inventory.InventoryView view = owner.getOpenInventory();
        assertThat(view.getTopInventory().getItem(OTHER_SLOT)).as("the kept content is shown").isNotNull();
        assertThat(view.getTopInventory().getItem(OTHER_SLOT).getType()).isEqualTo(Material.EMERALD);
        owner.closeInventory();
        servers.live().getScheduler().performTicks(2L);
        commandOnA.seePlayerBagPage(admin, owner.getName(), PAGE);
        servers.live().getScheduler().performTicks(2L);
        assertThat(messages(admin)).as("the administrator too").contains("bag_read_only_save_pending");
        admin.closeInventory();
        bagsA.heal();
    }

    @Test
    @DisplayName("Codex P2: /bag save answers 'not saved yet' while a save of the sender's is kept")
    void bagSaveSaysNotSavedYetWhileASaveIsKept() throws Exception {
        StorageFaults bagsA = bagsOf(serverA);
        serverA.bagService.loadBagIfNeeded(ownerId());
        Window editing = ownerEditsPage(serverA);
        // 7.x: the kept save is the one a change started while the store was broken.
        bagsA.set(StorageFaults.Mode.THROW);
        owner.getInventory().addItem(new ItemStack(Material.GOLD_INGOT));
        windowPlace(editing, OTHER_SLOT + 2, Material.GOLD_INGOT);
        assertThat(serverA.awaitUntil("the write is kept",
                () -> serverA.claimService.hasKeptWrite(ownerId(), PAGE))).isTrue();
        messages(owner);
        BagCommand commandOnA = serverA.command();

        commandOnA.saveBag(owner);
        // saveBag does not block the server thread; advance the scheduler past the 2s wait deadline.
        servers.live().getScheduler().performTicks(45L);
        serverA.runMainThread();

        List<String> said = messages(owner);
        assertThat(said).as("not reported as saved").doesNotContain("bag_saved_manually");
        assertThat(said).as("told it is not saved yet").contains("msg_save_pending");
        bagsA.heal();
    }

    // ==================== Gate 2, Codex run 2 ====================

    @Test
    @DisplayName("Codex run 2: a claim-lost notice queued for the old session does not touch the window of a new session of the same page")
    void aStaleClaimLostNoticeLeavesTheNextSessionAlone() throws Exception {
        Window old = serverA.openAsOwner(owner, PAGE);
        // Something outside this server releases the claim and moves the counter: A's next renewal finds it lost
        // and queues the notice for A's main thread, which has not run it yet.
        RemoteBagEditClaim released = claim();
        released.setHolderRun("intruder-run");
        released.setHolderToken("");
        released.setRenewals(released.getRenewals() + 1);
        servers.claimStore().updateCounted(released);
        serverA.passesWaitForTheirCalls(SharedDatabaseServers.HEALTHY_CALL_DEADLINE_MILLIS);
        serverA.advance(TIMEOUT_MS / 3 + 1);
        renewOffMainThread(serverA);
        assertThat(serverA.mainThreadTasks).as("precondition: the notice is queued").isNotEmpty();

        old.close();
        Window next = serverA.openAsOwner(owner, PAGE);
        assertThat(next.isEdit()).as("precondition: the page was claimed again").isTrue();
        owner.getInventory().addItem(new ItemStack(Material.GOLD_INGOT));
        putIn(serverA, next, OTHER_SLOT, Material.GOLD_INGOT);
        messages(owner);

        serverA.runMainThread();

        assertThat(messages(owner)).as("the new session is not told its claim was lost").doesNotContain("bag_claim_lost_read_only");
        owner.setItemOnCursor(new ItemStack(Material.STONE));
        next.place(OTHER_SLOT + 1);
        serverA.runMainThread();
        assertThat(next.shown(OTHER_SLOT + 1) == null ? null : next.shown(OTHER_SLOT + 1).getType())
                .as("the new window still edits").isEqualTo(Material.STONE);
        SharedDatabaseServers.returnCursorToInventory(owner);
        assertThat(count(owner.getInventory(), Material.GOLD_INGOT)).as("its put-in is not given back").isZero();
        next.close();
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.GOLD_INGOT)).as("and it is saved").isEqualTo(1);
    }

    @Test
    @DisplayName("Codex run 2: an unconfirmed-claim notice queued for the old session does not touch the window of a new session of the same page")
    void aStaleUnconfirmedNoticeLeavesTheNextSessionAlone() throws Exception {
        StorageFaults claimsA = claimsOf(serverA).onlyMethods("updateIf");
        Window old = serverA.openAsOwner(owner, PAGE);
        // 7.x: a change whose fence cannot be confirmed: its write is kept (the claim is unconfirmed).
        claimsA.set(StorageFaults.Mode.THROW);
        owner.getInventory().addItem(new ItemStack(Material.GOLD_INGOT));
        windowPlace(old, OTHER_SLOT, Material.GOLD_INGOT);
        assertThat(serverA.awaitUntil("the write is kept",
                () -> serverA.claimService.hasKeptWrite(ownerId(), PAGE))).isTrue();
        serverA.advance(TIMEOUT_MS / 3 + 1);
        renewOffMainThread(serverA);
        assertThat(serverA.mainThreadTasks).as("precondition: the notice is queued").isNotEmpty();
        claimsA.heal();
        // The old window closes before the notice runs: the kept write lands, and the claim is released;
        // the owner claims the page again.
        old.close();
        serverA.advance(1);
        renewOffMainThread(serverA);
        renewOffMainThread(serverA);
        Window next = serverA.openAsOwner(owner, PAGE);
        assertThat(next.isEdit()).as("precondition: the page was claimed again").isTrue();
        owner.getInventory().addItem(new ItemStack(Material.GOLD_INGOT));
        putIn(serverA, next, OTHER_SLOT, Material.GOLD_INGOT);
        messages(owner);

        serverA.runMainThread();

        assertThat(messages(owner)).as("the new session is not turned read-only").doesNotContain("bag_storage_trouble_read_only");
        owner.setItemOnCursor(new ItemStack(Material.STONE));
        next.place(OTHER_SLOT + 1);
        serverA.runMainThread();
        assertThat(next.shown(OTHER_SLOT + 1) == null ? null : next.shown(OTHER_SLOT + 1).getType())
                .as("the new window still edits").isEqualTo(Material.STONE);
        SharedDatabaseServers.returnCursorToInventory(owner);
        next.close();
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.GOLD_INGOT))
                .as("the old session's kept gold landed and the new session's put-in is saved too").isEqualTo(2);
    }

    @Test
    @DisplayName("Codex run 2: releases that do not answer, after kept saves land, do not hold up a background pass")
    void hungReleasesDoNotHoldUpThePass() throws Exception {
        servers.seedPage(ownerId(), 2, pageWith(SLOT, new ItemStack(Material.EMERALD)));
        servers.seedPage(ownerId(), 3, pageWith(SLOT, new ItemStack(Material.EMERALD)));
        StorageFaults bagsA = bagsOf(serverA);
        StorageFaults claimsA = claimsOf(serverA);
        Window one = serverA.openAsOwner(owner, PAGE);
        Window two = serverA.openAsAdmin(admin, ownerId(), 2);
        Window three = serverA.openAsAdmin(otherPlayer(), ownerId(), 3);
        // 7.x: a change per window, so each session has a kept save that must land on a later pass.
        bagsA.set(StorageFaults.Mode.THROW);
        windowPlace(one, OTHER_SLOT, Material.EMERALD);
        windowPlace(two, OTHER_SLOT, Material.EMERALD);
        windowPlace(three, OTHER_SLOT, Material.EMERALD);
        assertThat(serverA.awaitUntil("every window's write is kept",
                () -> serverA.claimService.hasKeptWrite(ownerId(), PAGE)
                        && serverA.claimService.hasKeptWrite(ownerId(), 2)
                        && serverA.claimService.hasKeptWrite(ownerId(), 3))).isTrue();
        one.close();
        two.close();
        three.close();
        bagsA.heal();
        backgroundPass(serverA);
        backgroundPass(serverA);
        // Every release (an updateIf that empties the token) hangs; renewals and the saves themselves answer.
        claimsA.onlyMethods("updateIf").onlyFirstArgument(row -> row instanceof RemoteBagEditClaim
                && ((RemoteBagEditClaim) row).getHolderToken() != null && ((RemoteBagEditClaim) row).getHolderToken().isEmpty());
        claimsA.set(StorageFaults.Mode.HANG);

        serverA.advance(1);
        long started = System.currentTimeMillis();
        serverA.renewOffMainThread();
        long took = System.currentTimeMillis() - started;

        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.DIAMOND)).as("precondition: the kept saves landed").isEqualTo(1);
        assertThat(took).as("the pass did not wait for the hung releases one after another (ms)")
                .isLessThan(2 * SharedDatabaseServers.CALL_DEADLINE_MILLIS);
        claimsA.heal();
    }

    @Test
    @DisplayName("The settle instrument still counts storage calls after disable forgets their pool (#57)")
    void settlingStillObservesADisabledPool() throws Exception {
        java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch finish = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ThreadPoolExecutor pool = new java.util.concurrent.ThreadPoolExecutor(1, 1,
                0L, java.util.concurrent.TimeUnit.MILLISECONDS, new java.util.concurrent.LinkedBlockingQueue<>(), task -> {
                    Thread thread = new Thread(task, "test-disabled-storage-pool");
                    thread.setDaemon(true);
                    return thread;
                });
        com.ultikits.plugins.remotebag.UltiRemoteBagTestHelper.setField(serverA.claimService, "storage", pool);
        pool.submit(() -> {
            entered.countDown();
            boolean interrupted = false;
            while (finish.getCount() != 0) {
                try {
                    finish.await();
                } catch (InterruptedException ignored) {
                    interrupted = true; // model a JDBC call that shutdownNow cannot stop
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        java.lang.reflect.Method running = SharedDatabaseServers.class.getDeclaredMethod("runningStorageCalls");
        running.setAccessible(true); // NOPMD - verify the settle instrument without a timing-based negative assertion
        try {
            assertThat(entered.await(5L, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThat(running.invoke(servers)).as("positive control: the current pool's call is visible").isEqualTo(1);
            serverA.shutdown();

            assertThat(running.invoke(servers)).as("the same unfinished call is visible after storage becomes null")
                    .isEqualTo(1);
        } finally {
            finish.countDown();
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5L, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        }
    }

    // ==================== Gate 2 top-up: session state is per session, not per page ====================

    private String claimToken() {
        RemoteBagEditClaim row = claim();
        return row == null ? null : row.getHolderToken();
    }

    @Test
    @DisplayName("Top-up P1 (probe): a stale renewal of session T1 finding T1's claim lost does not mark the reopened session T2 lost; T2's take-out exists once")
    void aStaleLostRenewalLeavesTheNextSessionAlone() throws Exception {
        StorageFaults claimsA = claimsOf(serverA);
        StorageFaults bagsA = bagsOf(serverA);
        Window first = serverA.openAsOwner(owner, PAGE);
        String t1 = claimToken();
        AtomicBoolean armed = new AtomicBoolean(false);
        claimsA.onlyMethods("updateIf").onlyFirstArgument(row -> armed.get()
                && row instanceof RemoteBagEditClaim && t1.equals(((RemoteBagEditClaim) row).getHolderToken()));
        claimsA.set(StorageFaults.Mode.HANG);
        java.util.concurrent.atomic.AtomicReference<java.util.concurrent.Future<?>> renewer =
                new java.util.concurrent.atomic.AtomicReference<>();
        bagsA.onlyMethods("updateIf").onceBefore(() -> {
            // Inside T1's close-time save (it holds the claim's lock): a background pass starts on the service's
            // own renewer executor and its renewal of T1 waits for that lock; once the save is done, its updateIf on T1 hangs.
            serverA.advance(TIMEOUT_MS / 3 + 1);
            renewer.set(serverA.submitManualPass());
            try {
                Map<?, ?> held = (Map<?, ?>) com.ultikits.plugins.remotebag.UltiRemoteBagTestHelper.getField(serverA.claimService, "held");
                long until = System.currentTimeMillis() + 2_000L;
                while (System.currentTimeMillis() < until) {
                    Object claim = held.values().iterator().next();
                    if (com.ultikits.plugins.remotebag.UltiRemoteBagTestHelper.getField(claim, "inFlight") != null) {
                        break;
                    }
                    Thread.sleep(2L);
                }
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            armed.set(true);
        });
        // 7.x: the take-out's write is the save that hosts the racing renewal, as the close-time save was in 6.x.
        first.pickUp(SLOT);
        SharedDatabaseServers.returnCursorToInventory(owner);
        assertThat(serverA.awaitUntil("T1's healthy write settled cleanly",
                () -> first.gui.isWriteSettled() && !serverA.claimService.hasKeptWrite(ownerId(), PAGE))).isTrue();
        first.close();

        Window second = serverA.openAsOwner(owner, PAGE);
        assertThat(second.isEdit()).as("precondition: T2 claimed the released page").isTrue();
        second.pickUp(SLOT);
        SharedDatabaseServers.returnCursorToInventory(owner);
        claimsA.heal();
        assertThat(com.ultikits.plugins.remotebag.UltiRemoteBagTestHelper.getField(serverA.claimService,
                "callDeadlineMillis")).as("healthy T2 calls no longer use the hang deadline")
                .isEqualTo(SharedDatabaseServers.HEALTHY_CALL_DEADLINE_MILLIS);
        renewer.get().get(10_000L, java.util.concurrent.TimeUnit.MILLISECONDS);
        serverA.runMainThread();

        assertThat(serverA.claimService.isLost(ownerId(), PAGE)).as("T2's page is not lost").isFalse();
        owner.setItemOnCursor(new ItemStack(Material.STONE));
        second.place(OTHER_SLOT);
        serverA.runMainThread();
        assertThat(second.shown(OTHER_SLOT) == null ? null : second.shown(OTHER_SLOT).getType())
                .as("T2 still edits").isEqualTo(Material.STONE);
        SharedDatabaseServers.returnCursorToInventory(owner);
        second.close();
        assertThat(servers.total(Material.DIAMOND, ownerId(), owner)).as("one diamond").isEqualTo(1);
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.DIAMOND)).as("T2's take-out was saved").isZero();
    }

    @Test
    @DisplayName("Top-up sweep: a page this run holds for one player's session is not handed to another player's session")
    void aHeldClaimIsNotReusedForAnotherPlayersSession() {
        assertThat(serverA.claimService.claim(ownerId(), PAGE, owner.getUniqueId())).isEqualTo(BagEditClaimService.Outcome.CLAIMED);

        BagEditClaimService.Outcome second = serverA.claimService.claim(ownerId(), PAGE, admin.getUniqueId());

        assertThat(second).as("another player's session does not take over this one's claim").isNotEqualTo(BagEditClaimService.Outcome.CLAIMED);
    }

    @Test
    @DisplayName("Top-up sweep: releasing a page's claim names the session; another session's token releases nothing")
    void aReleaseNamingAnotherSessionReleasesNothing() throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        String token = claimToken();
        java.lang.reflect.Method scoped = null;
        try {
            scoped = BagEditClaimService.class.getMethod("release", UUID.class, int.class, String.class);
        } catch (NoSuchMethodException absent) {
            // Before the sweep a release named the page only.
        }

        if (scoped != null) {
            scoped.invoke(serverA.claimService, ownerId(), PAGE, "an-earlier-session");
        } else {
            serverA.claimService.release(ownerId(), PAGE);
        }

        assertThat(claimToken()).as("the session's claim is still held").isEqualTo(token);
        editing.close();
    }

    /** Whether {@code server}'s logger has already received a line containing {@code needle}. */
    private static boolean loggedNow(Server server, String needle) {
        try {
            verify(server.logger, atLeastOnce()).error(contains(needle));
            return true;
        } catch (AssertionError notYet) {
            return false;
        }
    }

    private PlayerMock otherPlayer() {
        PlayerMock other = (PlayerMock) servers.live().getPlayerExact("OtherAdmin");
        return other != null ? other : servers.live().addPlayer("OtherAdmin" + NAME_SEQ.incrementAndGet());
    }

    private static boolean waitUntil(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000L;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return true;
            }
            Thread.sleep(10L);
        }
        return condition.getAsBoolean();
    }
}

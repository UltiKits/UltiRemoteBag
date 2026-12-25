package com.ultikits.plugins.remotebag.service;

import com.ultikits.plugins.remotebag.UltiRemoteBag;
import com.ultikits.plugins.remotebag.UltiRemoteBagTestHelper;
import com.ultikits.plugins.remotebag.entity.RemoteBagEditClaim;
import com.ultikits.plugins.remotebag.service.BagEditClaimService.EditState;
import com.ultikits.plugins.remotebag.service.BagEditClaimService.Outcome;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.FrameworkLive;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.Server;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.Window;
import com.ultikits.plugins.remotebag.testsupport.StorageFaults;

import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.scheduling.TaskContext;
import com.ultikits.ultitools.scheduling.TaskHandle;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.ui.CommitOutcome;
import com.ultikits.ultitools.ui.ContainerState;
import com.ultikits.ultitools.ui.SlotContainer;
import com.ultikits.ultitools.ui.UiService;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.count;
import static com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.pageWith;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * The claim service's session-state machine at the seam the windows use: what {@code claim},
 * {@code editState(token)}, {@code mayTakeOut}, {@code submitUiWrite} and the background pass answer for
 * a session that is the page's holder, a second session of the same server, a stale token after a
 * takeover, an unconfirmed claim, or no claim at all -- and what the store and the player's inventory
 * hold after each answer (UltiKits/UltiRemoteBag#54).
 *
 * <p>The suites beside this one drive the same service through windows and storage faults; this one
 * pins the per-session decisions directly, because on 7.x the window asks these before every gesture
 * and every store, and a wrong answer is a lost or duplicated item. Every case ends in something a
 * player or an operator can observe: the stored page, the claim row, the inventory, the refusal.
 */
@UltiToolsTest(UltiRemoteBag.class)
@DisplayName("The claim service answers per session: holder, second session, stale token, unconfirmed, none (UltiRemoteBag#54)")
class BagEditClaimStateMachineTest {

    private static final int PAGE = 1;
    private static final int SLOT = 0;
    private static final int OTHER_SLOT = 5;
    private static final long TIMEOUT_MS = 300_000L;

    @Autowired
    private UiService ui;
    @Autowired
    private Scheduler scheduler;

    @TempDir
    Path dir;

    private SharedDatabaseServers servers;
    private Server serverA;
    private Server serverB;
    private PlayerMock owner;
    private PlayerMock admin;
    private PlayerMock other;
    private final java.util.List<StorageFaults> faults = new java.util.ArrayList<>();

    @BeforeEach
    void setUp(ServerMock server) throws Exception {
        servers = SharedDatabaseServers.start(new FrameworkLive(server, ui, scheduler), dir,
                SharedDatabaseServers.Backend.SQLITE);
        serverA = servers.newServer("A");
        serverB = servers.newServer("B");
        // These cases drive the healthy retry path; on a busy machine 300 ms is not a fair budget.
        serverA.healthyCallsGetAGenerousDeadline();
        serverB.healthyCallsGetAGenerousDeadline();
        owner = servers.live().addPlayer("Owner");
        admin = servers.live().addPlayer("Admin");
        other = servers.live().addPlayer("Other");
        servers.seedPage(owner.getUniqueId(), PAGE, pageWith(SLOT, new ItemStack(Material.DIAMOND)));
    }

    @AfterEach
    void tearDown() throws Exception {
        for (StorageFaults fault : faults) {
            fault.heal();
        }
        servers.kickAllPlayers();
        for (Server server : new Server[] {serverA, serverB}) {
            if (server != null) {
                server.claimService.shutdown();
            }
        }
        servers.stop();
    }

    private UUID ownerId() {
        return owner.getUniqueId();
    }

    private RemoteBagEditClaim claim() {
        return servers.claimRow(ownerId(), PAGE);
    }

    private static boolean held(RemoteBagEditClaim row) {
        return row != null && row.getHolderToken() != null && !row.getHolderToken().isEmpty();
    }

    /** One background pass of {@code server} (renewals and kept writes), then its main thread runs. */
    private void backgroundPass(Server server) throws Exception {
        server.advance(TIMEOUT_MS / 3 + 1);
        server.renewOffMainThread();
        servers.awaitStorageCallsSettled();
        server.runMainThread();
    }

    /**
     * Passes until {@code settled} -- a kept retry that the machine is busy with may only report
     * uncertain on its first attempt, and the next pass is the retry of that (each pass is a real
     * background pass, no sleep-waiting).
     */
    private void backgroundPassUntil(Server server, String what, java.util.function.BooleanSupplier settled)
            throws Exception {
        for (int pass = 0; pass < 8 && !settled.getAsBoolean(); pass++) {
            backgroundPass(server);
        }
        assertThat(settled.getAsBoolean()).as(what).isTrue();
    }

    /** Runs background passes off the main thread until {@code settled}, keeping main-thread notifications queued. */
    private void backgroundPassOffMainThreadUntil(Server server, String what, java.util.function.BooleanSupplier settled)
            throws Exception {
        for (int pass = 0; pass < 8 && !settled.getAsBoolean(); pass++) {
            server.advance(TIMEOUT_MS / 3 + 1);
            server.renewOffMainThread();
            awaitRenewerSettlement(server);
        }
        assertThat(settled.getAsBoolean()).as(what).isTrue();
    }

    /** Every line {@code player} has been sent, draining for up to {@code millis}. */
    private List<String> messagesWithin(Server server, PlayerMock player, long millis)
            throws InterruptedException {
        List<String> all = new java.util.ArrayList<>();
        long until = System.currentTimeMillis() + millis;
        while (System.currentTimeMillis() < until) {
            servers.live().getScheduler().performTicks(2L);
            server.runMainThread();
            String next;
            while ((next = player.nextMessage()) != null) {
                all.add(org.bukkit.ChatColor.stripColor(next));
            }
            if (!all.isEmpty() || System.currentTimeMillis() >= until) {
                break;
            }
            Thread.sleep(20L);
        }
        return all;
    }

    /** How many of {@code material} a single stack holds. */
    private static int countIn(ItemStack stack, Material material) {
        return stack != null && stack.getType() == material ? stack.getAmount() : 0;
    }

    /** A page holding a diamond in {@link #SLOT} and an emerald in {@link #OTHER_SLOT}. */
    private static ItemStack[] diamondAndEmerald() {
        ItemStack[] page = new ItemStack[SharedDatabaseServers.PAGE_SIZE];
        page[SLOT] = new ItemStack(Material.DIAMOND);
        page[OTHER_SLOT] = new ItemStack(Material.EMERALD);
        return page;
    }

    /** Moves one item from the viewer's inventory onto the cursor and places it into a content slot. */
    private static void putIn(Window window, int slot, Material material) {
        window.viewer.getInventory().removeItem(new ItemStack(material));
        window.viewer.setItemOnCursor(new ItemStack(material));
        window.place(slot);
    }

    /** Something outside this server rewrites the claim row with another run's token. */
    private void stealClaim() {
        RemoteBagEditClaim stolen = claim();
        stolen.setHolderRun("intruder-run");
        stolen.setHolderToken("intruder-token");
        stolen.setRenewals(stolen.getRenewals() + 1);
        servers.claimStore().updateCounted(stolen);
    }

    // ==================== the holder and a second session of the same server ====================

    @Test
    @DisplayName("A page the same session already holds: claiming it again answers CLAIMED and the row keeps its first token and counter")
    void reClaimByTheSameSessionTouchesNothing() {
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).as("precondition: the owner edits").isTrue();
        String tokenBefore = claim().getHolderToken();
        long counterBefore = claim().getRenewals();

        assertThat(serverA.claimService.claim(ownerId(), PAGE, owner.getUniqueId()))
                .as("the session's own claim stands").isEqualTo(Outcome.CLAIMED);

        assertThat(claim().getHolderToken()).as("the row kept its token").isEqualTo(tokenBefore);
        assertThat(claim().getRenewals()).as("the row kept its counter").isEqualTo(counterBefore);
        putIn(editing, OTHER_SLOT, Material.EMERALD);
        assertThat(serverA.awaitUntil("the still-valid session still stores",
                () -> count(servers.storedPage(ownerId(), PAGE), Material.EMERALD) == 1)).isTrue();
        editing.close();
    }

    @Test
    @DisplayName("A page this server holds for one session: another player's claim of it answers HELD_ELSEWHERE and cannot move the row")
    void secondSessionOnTheSameServerIsHeldElsewhere() {
        Window editing = serverA.openAsAdmin(admin, ownerId(), PAGE);
        assertThat(editing.isEdit()).as("precondition: A's administrator edits").isTrue();
        String tokenBefore = claim().getHolderToken();
        long counterBefore = claim().getRenewals();

        assertThat(serverA.claimService.claim(ownerId(), PAGE, other.getUniqueId()))
                .as("the second session of the same run is not handed the page").isEqualTo(Outcome.HELD_ELSEWHERE);

        assertThat(claim().getHolderToken()).as("the row kept the holder's token").isEqualTo(tokenBefore);
        assertThat(claim().getRenewals()).as("the row kept the holder's counter").isEqualTo(counterBefore);
        putIn(editing, OTHER_SLOT, Material.EMERALD);
        assertThat(serverA.awaitUntil("the holder still stores",
                () -> count(servers.storedPage(ownerId(), PAGE), Material.EMERALD) == 1)).isTrue();
        assertThat(count(other.getInventory(), Material.EMERALD)).as("the refused player lost nothing").isZero();
        editing.close();
    }

    // ==================== tokens after a takeover ====================

    @Test
    @DisplayName("After a takeover the lost session's token answers LOST everywhere; a token that never held the page is not lost; the window tells and refuses")
    void editStateAnswersPerTokenAfterATakeover() throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).as("precondition: the owner edits").isTrue();
        String myToken = serverA.claimService.tokenOf(ownerId(), PAGE);
        assertThat(myToken).as("precondition: the session recorded a token").isNotNull();

        serverA.passesWaitForTheirCalls(SharedDatabaseServers.HEALTHY_CALL_DEADLINE_MILLIS);
        stealClaim();
        serverA.advance(TIMEOUT_MS / 3 + 1);
        serverA.renewOffMainThread();
        serverA.runMainThread();

        assertThat(serverA.claimService.editState(ownerId(), PAGE, myToken))
                .as("the lost session's token").isEqualTo(EditState.LOST);
        assertThat(serverA.claimService.editState(ownerId(), PAGE))
                .as("no token: the page's last session is the lost one").isEqualTo(EditState.LOST);
        assertThat(serverA.claimService.isLost(ownerId(), PAGE)).isTrue();
        assertThat(serverA.claimService.editState(ownerId(), PAGE, "a-token-that-never-held-this-page"))
                .as("a later session of the page is not the lost one").isEqualTo(EditState.EDITABLE);
        assertThat(owner.nextMessage()).as("the owner is told").isEqualTo("bag_claim_lost_read_only");
        assertThat(editing.pickUp(SLOT).isCancelled()).as("the frozen window refuses").isTrue();
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.DIAMOND))
                .as("the refused gesture moved nothing").isEqualTo(1);
        editing.close();
    }

    @Test
    @DisplayName("A write under a token that does not hold the page stores nothing and gives the items put in back once")
    void aWriteUnderALostTokenStoresNothing() throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).as("precondition: the owner edits").isTrue();
        String myToken = serverA.claimService.tokenOf(ownerId(), PAGE);
        stealClaim();
        backgroundPass(serverA);

        for (PlayerMock holder : List.of(owner, admin)) {
            var write = submit(holder, diamondAndEmerald(), serverA.bagService.readPage(ownerId(), PAGE),
                    holder == owner ? myToken : "no-such-session");
            assertThat(write.getStage().toCompletableFuture().get().written()).isFalse();
            assertThat(write.getStatus().getVerdict()).isEqualTo(BagEditClaimService.WriteVerdict.ABANDONED);
            serverA.claimService.drainReturns();
            assertThat(count(holder.getInventory(), Material.EMERALD)).as("returned once").isOne();
        }
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD))
                .as("the refused writes stored nothing").isZero();
        editing.close();
    }

    @Test
    @DisplayName("A token taken over while its renewal was unconfirmed is found lost by the next pass (the unconfirmed re-read path)")
    void anUnconfirmedClaimTakenOverIsLostOnTheNextPass() throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).as("precondition: the owner edits").isTrue();
        serverA.advance(TIMEOUT_MS / 2 + 2_000); // past what a confirmed claim may claim
        stealClaim();

        backgroundPassUntil(serverA, "the unconfirmed renewal re-reads the row and finds another token",
                () -> serverA.claimService.isLost(ownerId(), PAGE));
        assertThat(claim().getHolderToken()).as("the intruder's token stands").isEqualTo("intruder-token");
        editing.close();
    }

    // ==================== another run's claim, seen but not yet takeable ====================

    @Test
    @DisplayName("Another run's live claim answers held-elsewhere until this server has seen it unchanged for a full timeout")
    void aForeignClaimMaturesIntoTakeable() throws Exception {
        assertThat(serverA.claimService.claim(ownerId(), PAGE, owner.getUniqueId()))
                .as("precondition: A claims the page (a row exists)").isEqualTo(Outcome.CLAIMED);
        RemoteBagEditClaim foreign = claim();
        assertThat(foreign).as("precondition: a row exists after a real claim").isNotNull();
        // This case wants only the observation rule, so it keeps a foreign run in the row.
        foreign.setHolderRun("other-run");
        foreign.setHolderToken("other-token");
        servers.claimStore().updateCounted(foreign);
        servers.awaitStorageCallsSettled();
        serverA.runMainThread();
        serverA.claimService.release(ownerId(), PAGE); // forget A's in-memory hold; the row stays foreign-held

        assertThat(serverB.claimService.isHeldElsewhere(ownerId(), PAGE))
                .as("first sight: held elsewhere").isTrue();
        serverB.advance(TIMEOUT_MS + 1);
        assertThat(serverB.claimService.isHeldElsewhere(ownerId(), PAGE))
                .as("seen unchanged for a full timeout of B's own clock: takeable").isFalse();
        assertThat(claim().getHolderToken()).as("nothing was taken").isEqualTo("other-token");

        assertThat(serverA.claimService.isHeldElsewhere(ownerId(), PAGE)).as("A re-observed: held elsewhere").isTrue();
        serverA.advance(TIMEOUT_MS + 1);
        assertThat(serverA.claimService.isHeldElsewhere(ownerId(), PAGE)).isFalse();
        serverA.advance(TIMEOUT_MS + 1);
        assertThat(serverA.claimService.isHeldElsewhere(ownerId(), PAGE))
                .as("still takeable while it stays unchanged").isFalse();
    }

    @Test
    @DisplayName("A claim row whose token is empty is held by nobody: nothing is elsewhere-held")
    void aRowWithoutATokenIsNotHeld() throws Exception {
        assertThat(serverA.claimService.claim(ownerId(), PAGE, owner.getUniqueId()))
                .as("precondition: A claims the page (a row exists)").isEqualTo(Outcome.CLAIMED);
        RemoteBagEditClaim empty = claim();
        assertThat(empty).isNotNull();
        empty.setHolderToken("");
        servers.claimStore().updateCounted(empty);
        servers.awaitStorageCallsSettled();

        assertThat(serverB.claimService.isHeldElsewhere(ownerId(), PAGE)).isFalse();
        assertThat(serverA.claimService.isHeldElsewhere(ownerId(), PAGE)).isFalse();
    }

    // ==================== unconfirmed claims ====================

    @Test
    @DisplayName("A claim whose confirmations lapsed: the page turns UNCONFIRMED, taking out is refused, the window is kept not written, and the next healthy pass stores it")
    void anUnconfirmedClaimKeepsInsteadOfWriting() throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).as("precondition: the owner edits").isTrue();
        String myToken = serverA.claimService.tokenOf(ownerId(), PAGE);
        assertThat(serverA.claimService.mayTakeOut(ownerId(), PAGE, myToken))
                .as("precondition: a fresh claim may take out").isTrue();

        serverA.advance(TIMEOUT_MS / 2 + 2_000); // past what a confirmed claim may claim

        assertThat(serverA.claimService.mayTakeOut(ownerId(), PAGE, myToken))
                .as("taking out needs a recently confirmed claim").isFalse();
        assertThat(serverA.claimService.editState(ownerId(), PAGE, myToken))
                .as("first ask marks the claim").isEqualTo(EditState.UNCONFIRMED);
        assertThat(serverA.claimService.editState(ownerId(), PAGE, myToken))
                .as("the marked claim answers UNCONFIRMED again without re-telling").isEqualTo(EditState.UNCONFIRMED);

        ItemStack[] withEmerald = diamondAndEmerald();
        assertThat(serverA.claimService.keepWindow(owner.getUniqueId(), ownerId(), PAGE, withEmerald,
                serverA.bagService.readPage(ownerId(), PAGE), myToken))
                .as("an unconfirmed claim keeps, it does not write").isTrue();
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD))
                .as("the kept write stored nothing yet").isZero();
        assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE)).isTrue();
        assertThat(serverA.claimService.hasKeptWriteOf(ownerId()))
                .as("the owner has a kept page on this server").isTrue();
        assertThat(count(serverA.claimService.keptItems(ownerId(), PAGE), Material.EMERALD))
                .as("the kept items are the window's").isEqualTo(1);

        backgroundPassUntil(serverA, "the retry stores the kept page",
                () -> count(servers.storedPage(ownerId(), PAGE), Material.EMERALD) == 1
                        && !serverA.claimService.hasKeptWrite(ownerId(), PAGE));

        assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE)).isFalse();
        assertThat(serverA.claimService.hasKeptWriteOf(ownerId())).isFalse();
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).as("one emerald").isEqualTo(1);
        editing.close();
    }

    @Test
    @DisplayName("A kept write whose claim is then lost is abandoned and its put-in comes back to the player, once")
    void aKeptWriteWithALostClaimComesBack() throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).as("precondition: the owner edits").isTrue();
        String myToken = serverA.claimService.tokenOf(ownerId(), PAGE);
        serverA.advance(TIMEOUT_MS / 2 + 2_000);
        ItemStack[] withEmerald = diamondAndEmerald();
        assertThat(serverA.claimService.keepWindow(owner.getUniqueId(), ownerId(), PAGE, withEmerald,
                serverA.bagService.readPage(ownerId(), PAGE), myToken))
                .as("precondition: the window is kept").isTrue();

        stealClaim();
        backgroundPassUntil(serverA, "the takeover is found and the abandoned put-in given back",
                () -> serverA.claimService.isLost(ownerId(), PAGE)
                        && count(owner.getInventory(), Material.EMERALD) == 1);

        assertThat(serverA.claimService.isLost(ownerId(), PAGE)).isTrue();
        verify(serverA.logger, atLeastOnce()).warn(contains("log_bag_items_returned"));
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD))
                .as("the abandoned write never reached the page").isZero();
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).as("one emerald").isEqualTo(1);
        serverA.runMainThread();
        editing.close();
    }

    // ==================== pages nobody claimed ====================

    @Test
    @DisplayName("A page this server never claimed: no token, EDITABLE, nothing kept, nothing owed")
    void anUnclaimedPageAnswersCleanly() throws Exception {
        assertThat(serverA.claimService.tokenOf(ownerId(), 2)).as("no token for page 2").isNull();
        assertThat(serverA.claimService.editState(ownerId(), 2)).isEqualTo(EditState.EDITABLE);
        assertThat(serverA.claimService.hasKeptWrite(ownerId(), 2)).isFalse();
        assertThat(serverA.claimService.hasKeptWriteOf(ownerId())).isFalse();
        assertThat(serverA.claimService.isLost(ownerId(), 2)).isFalse();
        assertThat(serverA.claimService.tokenOf(ownerId(), PAGE)).isNull();

        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(serverA.claimService.tokenOf(ownerId(), PAGE))
                .as("the claim token appears with the claim").isNotNull();
        editing.close();
        assertThat(serverA.awaitUntil("the close releases the claim", () -> !held(claim()))).isTrue();
        assertThat(serverA.claimService.tokenOf(ownerId(), PAGE)).as("released: no token left").isNull();
    }

    @Test
    @DisplayName("Owing nothing back owes nothing: an empty give-back records no debt and a join delivers nothing")
    void anEmptyOwedReturnChangesNothing() throws Exception {
        serverA.claimService.oweUndelivered(owner.getUniqueId(), ownerId(), PAGE, List.of());

        serverA.runMainThread();
        serverA.claimService.deliverOwed(owner);
        serverA.runMainThread();

        assertThat(count(owner.getInventory(), Material.EMERALD)).isZero();
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isZero();
    }

    // ==================== releases per holder ====================

    @Test
    @DisplayName("Releasing one holder frees only that holder's pages; a foreign token cannot release a live session")
    void releasesAreScopedToTheirSession() throws Exception {
        Window mine = serverA.openAsOwner(owner, PAGE);
        assertThat(held(claim())).as("precondition: claimed").isTrue();

        serverA.claimService.release(ownerId(), PAGE, "a-token-that-is-not-this-session");
        assertThat(held(claim())).as("a foreign token's release leaves the session alone").isTrue();
        mine.pickUp(SLOT);
        assertThat(countIn(mine.viewer.getItemOnCursor(), Material.DIAMOND))
                .as("the window still edits: the click took the diamond onto the cursor").isEqualTo(1);
        SharedDatabaseServers.returnCursorToInventory(owner);

        Window theirs = serverB.openAsAdmin(admin, ownerId(), PAGE);
        assertThat(theirs.isReadOnly()).as("precondition: B is read-only while A holds").isTrue();

        serverA.claimService.releaseHeldBy(other.getUniqueId()); // a holder with nothing held
        assertThat(held(claim())).as("releasing an empty holder changes nothing").isTrue();

        serverA.claimService.releaseHeldBy(owner.getUniqueId());
        assertThat(serverA.awaitUntil("the holder's release lands", () -> !held(claim()))).isTrue();
        assertThat(serverB.openAsAdmin(admin, ownerId(), PAGE).isEdit())
                .as("after A's release, B takes the page").isTrue();
    }

    // ==================== the window's own view of all this ====================

    @Test
    @DisplayName("A write the database refuses keeps the page, freezes the window out loud, and the retry stores it once the store heals")
    void aFailedWriteFreezesTheWindowAndIsKept() throws Exception {
        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .whileHangArmed(serverA::hangArmed);
        faults.add(bagsA);
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).as("precondition: the owner edits").isTrue();
        bagsA.set(StorageFaults.Mode.THROW);

        putIn(editing, OTHER_SLOT, Material.EMERALD);

        assertThat(serverA.awaitUntil("the failed write is kept", () -> {
            serverA.runMainThread();
            return serverA.claimService.hasKeptWrite(ownerId(), PAGE);
        })).as("the refused write is kept, not lost").isTrue();
        assertThat(messagesWithin(serverA, owner, 8_000L))
                .as("the window freezes read-only on storage trouble, without lying msg_save_failed")
                .contains("bag_storage_trouble_read_only")
                .doesNotContain("msg_save_failed");
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD))
                .as("nothing stored while the store is down").isZero();

        // The failed container accepts nothing further until the page is reopened on what is stored.
        editing.pickUp(SLOT);
        assertThat(countIn(owner.getItemOnCursor(), Material.DIAMOND))
                .as("the dead container moved nothing onto the cursor").isZero();
        assertThat(count(owner.getInventory(), Material.DIAMOND)).isZero();
        ItemStack shown = editing.shown(SLOT);
        assertThat(shown == null ? 0 : countIn(shown, Material.DIAMOND))
                .as("the view shows the stored page, not a phantom").isIn(0, 1);

        bagsA.heal();
        backgroundPassUntil(serverA, "the healed store takes the kept page",
                () -> count(servers.storedPage(ownerId(), PAGE), Material.EMERALD) == 1
                        && !serverA.claimService.hasKeptWrite(ownerId(), PAGE));

        assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE)).isFalse();
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.DIAMOND)).isEqualTo(1);
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).as("one emerald").isEqualTo(1);
        editing.close();
    }

    @Test
    @DisplayName("isPageOpenBy follows the window: the viewer who opened the page, not the page's owner who did not")
    void openPageFollowsTheViewerThatOpenedIt() {
        Window view = serverA.openAsAdmin(admin, ownerId(), PAGE);
        assertThat(view.gui).as("precondition: the window opened").isNotNull();

        assertThat(com.ultikits.plugins.remotebag.gui.RemoteBagContentGUI.isPageOpenBy(ownerId(), PAGE, ownerId()))
                .as("the owner is not the viewer").isFalse();
        assertThat(com.ultikits.plugins.remotebag.gui.RemoteBagContentGUI.isPageOpenBy(ownerId(), PAGE,
                admin.getUniqueId())).as("the administrator is").isTrue();

        view.close();
        assertThat(com.ultikits.plugins.remotebag.gui.RemoteBagContentGUI.isPageOpenBy(ownerId(), PAGE,
                admin.getUniqueId())).as("closed: the viewer no longer has it").isFalse();
    }

    // ==================== keep() overwrite & concurrent settlement (RED -> GREEN) ====================

    @Test
    @DisplayName("Variant B (deterministic): claimTroubled after COMMIT_THEN_THROW between retries does not overwrite Kept or duplicate put-in")
    void variantB_claimTroubledBetweenRetriesDoesNotOverwriteKeptOrDuplicate() throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).as("precondition: owner edits").isTrue();
        editing.pickUp(SLOT);
        SharedDatabaseServers.returnCursorToInventory(owner);
        assertThat(serverA.awaitUntil("take-out write settled",
                () -> editing.gui.isWriteSettled() && !serverA.claimService.hasKeptWrite(ownerId(), PAGE))).isTrue();
        serverA.manualPassesOnly();

        StorageFaults bags = StorageFaults.install(serverA.bagService, "dataOperator")
                .onlyMethods("transaction", "updateIf").whileHangArmed(serverA::hangArmed);
        faults.add(bags);
        bags.set(StorageFaults.Mode.COMMIT_THEN_THROW);

        putIn(editing, OTHER_SLOT, Material.EMERALD);
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("emerald left inventory for bag").isZero();
        servers.awaitStorageCallsSettled();
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD))
                .as("precondition: write1 committed before throwing").isEqualTo(1);
        bags.heal();

        StorageFaults claimsF = StorageFaults.install(serverA.claimService, "claims")
                .onlyMethods("getById", "updateIf").whileHangArmed(serverA::hangArmed);
        faults.add(claimsF);
        claimsF.set(StorageFaults.Mode.THROW);

        // Pass P1: renewal throws -> claimTroubled queued on main thread; write1 fails settle -> uncertain=true, inFlight=null.
        serverA.advance(TIMEOUT_MS / 3 + 1);
        serverA.renewOffMainThread();
        assertThat(serverA.mainThreadTasks).as("precondition: claimTroubled queued").isNotEmpty();

        // Main thread runs claimTroubled AFTER P1 finished (between retries: inFlight==null).
        serverA.runMainThread();
        assertThat(messagesWithin(serverA, owner, 500L))
                .as("trouble notice sent on claimTroubled").contains("bag_storage_trouble_read_only");
        claimsF.heal();

        // Subsequent passes settle the kept write cleanly via its receipt without false msg_save_failed.
        backgroundPassUntil(serverA, "kept write settles via receipt",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE));
        servers.live().getScheduler().performTicks(4L);
        serverA.runMainThread();
        serverA.claimService.drainReturns();

        org.junit.jupiter.api.Assertions.assertAll("variantB conservation and settlement",
                () -> assertThat(count(owner.getInventory(), Material.EMERALD))
                        .as("already-committed emerald is not refunded again").isZero(),
                () -> assertThat(countIn(owner.getItemOnCursor(), Material.EMERALD))
                        .as("cursor empty after place").isZero(),
                () -> assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD))
                        .as("stored emerald").isEqualTo(1),
                () -> assertThat(servers.total(Material.EMERALD, ownerId(), owner))
                        .as("emerald conserved (1 -> 1)").isEqualTo(1),
                () -> assertThat(servers.total(Material.DIAMOND, ownerId(), owner))
                        .as("diamond conserved (1 -> 1)").isEqualTo(1));
        assertThat(editing.gui.isWriteSettled()).as("container pageWrite settled cleanly without timeout").isTrue();
        assertThat(messagesWithin(serverA, owner, 300L))
                .as("landed write does not later report msg_save_failed").doesNotContain("msg_save_failed");
        editing.close();
    }

    @Test
    @DisplayName("Variant A (latch-ordered): claimTroubled while LANDED write awaits settlement does not overwrite Kept or duplicate put-in")
    void variantA_claimTroubledWhileCompletedWriteAwaitsPassDoesNotOverwriteKeptOrDuplicate() throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).as("precondition: owner edits").isTrue();
        editing.pickUp(SLOT);
        SharedDatabaseServers.returnCursorToInventory(owner);
        assertThat(serverA.awaitUntil("take-out write settled",
                () -> editing.gui.isWriteSettled() && !serverA.claimService.hasKeptWrite(ownerId(), PAGE))).isTrue();
        serverA.manualPassesOnly();

        StorageFaults claimsA = StorageFaults.install(serverA.claimService, "claims")
                .onlyMethods("updateIf").whileHangArmed(serverA::hangArmed);
        faults.add(claimsA);

        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .onlyMethods("transaction", "updateIf").whileHangArmed(serverA::hangArmed);
        faults.add(bagsA);

        java.util.concurrent.CountDownLatch r1Entered = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch r1Release = new java.util.concurrent.CountDownLatch(1);
        claimsA.onceBefore(() -> {
            r1Entered.countDown();
            try {
                r1Release.await(5L, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            throw new com.ultikits.ultitools.exceptions.DataAccessException(
                    com.ultikits.ultitools.exceptions.ErrorCode.DATA_OPERATION_FAILED,
                    "test: R1 failed after holding claim lock",
                    new java.sql.SQLException("test: renewal outage"));
        });

        // P0 starts R1 (holds synchronized(claim)) and exits after one tick without troubling yet.
        serverA.advance(TIMEOUT_MS / 3 + 1);
        java.util.concurrent.Future<?> p0 = serverA.submitManualPass();
        assertThat(r1Entered.await(5L, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        p0.get(5L, java.util.concurrent.TimeUnit.SECONDS);

        // Player puts emerald in while R1 holds synchronized(claim); write1 queues behind R1.
        putIn(editing, OTHER_SLOT, Material.EMERALD);
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("emerald left inventory for bag").isZero();
        assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE)).isTrue();

        // Hold write1 inside bagsA until P1 holds renewer/passLock in R2, then release write1 so it finishes LANDED
        // while P1 is mid-renewClaims (before settleCompletedWrite or attemptKeptWrites can run).
        java.util.concurrent.CountDownLatch write1Entered = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch write1Release = new java.util.concurrent.CountDownLatch(1);
        bagsA.onceBefore(() -> {
            write1Entered.countDown();
            try {
                write1Release.await(5L, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        // Release R1 -> R1 throws and releases synchronized(claim); write1 passes fence() and stops at bagsA before landing.
        r1Release.countDown();
        assertThat(write1Entered.await(5L, java.util.concurrent.TimeUnit.SECONDS)).isTrue();

        // Open a second player's claim so P1 can hold renewer/passLock on other's renewal WITHOUT taking
        // synchronized(ownerClaim), letting write1 commit LANDED while claimTroubled is queued for owner!
        Window otherWin = serverA.openAsOwner(other, PAGE);
        assertThat(otherWin.isEdit()).as("precondition: other edits its own page").isTrue();
        java.util.concurrent.CountDownLatch r2Entered = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch r2Release = new java.util.concurrent.CountDownLatch(1);
        claimsA.onlyFirstArgument(row -> row instanceof RemoteBagEditClaim
                && other.getUniqueId().toString().equals(((RemoteBagEditClaim) row).getPlayerUuid()));
        claimsA.onceBefore(() -> {
            r2Entered.countDown();
            try {
                r2Release.await(5L, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        // Wrap mainThread BEFORE starting P1 so we wait deterministically for owner's claimTroubled to enqueue
        // without calling awaitUntil (which drains mainThreadTasks between polls and races when held iterates
        // other before owner).
        java.util.concurrent.CountDownLatch claimTroubledQueued = new java.util.concurrent.CountDownLatch(1);
        com.ultikits.plugins.remotebag.UltiRemoteBagTestHelper.setField(serverA.claimService, "mainThread",
                (java.util.concurrent.Executor) task -> {
                    serverA.mainThreadTasks.add(task);
                    claimTroubledQueued.countDown();
                });

        // P1 settles R1 (queues claimTroubled), then waits on other's R2 under passLock/renewer.
        com.ultikits.plugins.remotebag.UltiRemoteBagTestHelper.setField(serverA.claimService, "renewTickMillis", 5_000L);
        serverA.advance(TIMEOUT_MS / 3 + 1);
        java.util.concurrent.Future<?> p1 = serverA.submitManualPass();
        assertThat(r2Entered.await(5L, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        assertThat(claimTroubledQueued.await(5L, java.util.concurrent.TimeUnit.SECONDS))
                .as("claimTroubled queued without draining mainThreadTasks").isTrue();
        assertThat(serverA.mainThreadTasks).as("claimTroubled sits queued on mainThread").isNotEmpty();

        // Now write1 commits LANDED and its future completes (inFlight.isDone() == true) while passLock is held!
        java.lang.Object keptMap = com.ultikits.plugins.remotebag.UltiRemoteBagTestHelper
                .getField(serverA.claimService, "kept");
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> entries = (java.util.Map<String, Object>) keptMap;
        Object keptEntry = entries.get(RemoteBagEditClaim.idOf(ownerId(), PAGE));
        assertThat(keptEntry).as("owner's kept entry present").isNotNull();
        @SuppressWarnings("unchecked")
        java.util.concurrent.Future<?> write1Future = (java.util.concurrent.Future<?>) com.ultikits.plugins.remotebag
                .UltiRemoteBagTestHelper.getField(keptEntry, "inFlight");
        write1Release.countDown();
        write1Future.get(5L, java.util.concurrent.TimeUnit.SECONDS);
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD))
                .as("write1 finished LANDED on storagePool before main thread handles claimTroubled").isEqualTo(1);
        assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE))
                .as("kept record still awaits settlement while P1 holds passLock").isTrue();

        // Main thread runs claimTroubled while write1 awaits settlement with inFlight.isDone() == true!
        serverA.runMainThread();
        assertThat(messagesWithin(serverA, owner, 500L))
                .as("trouble notice sent on claimTroubled").contains("bag_storage_trouble_read_only");

        r2Release.countDown();
        p1.get(10L, java.util.concurrent.TimeUnit.SECONDS);
        otherWin.close();
        backgroundPassUntil(serverA, "write1 settles cleanly",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE));
        servers.live().getScheduler().performTicks(4L);
        serverA.runMainThread();
        serverA.claimService.drainReturns();

        org.junit.jupiter.api.Assertions.assertAll("variantA conservation and settlement",
                () -> assertThat(count(owner.getInventory(), Material.EMERALD))
                        .as("already-landed emerald is not refunded again").isZero(),
                () -> assertThat(countIn(owner.getItemOnCursor(), Material.EMERALD))
                        .as("cursor empty after place").isZero(),
                () -> assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD))
                        .as("stored emerald").isEqualTo(1),
                () -> assertThat(servers.total(Material.EMERALD, ownerId(), owner))
                        .as("emerald conserved (1 -> 1)").isEqualTo(1),
                () -> assertThat(servers.total(Material.DIAMOND, ownerId(), owner))
                        .as("diamond conserved (1 -> 1)").isEqualTo(1));
        assertThat(editing.gui.isWriteSettled()).as("container pageWrite settled cleanly without timeout").isTrue();
        assertThat(messagesWithin(serverA, owner, 300L))
                .as("landed write does not later report msg_save_failed").doesNotContain("msg_save_failed");
        editing.close();
    }

    /** A write of {@code items} as the page's container asks for it. */
    private BagEditClaimService.UiWrite submit(PlayerMock holder, ItemStack[] items, RemoteBagService.PageRead base,
                                               String token) {
        return serverA.claimService.submitUiWrite(holder.getUniqueId(), ownerId(), PAGE, items,
                serverA.bagService.serializePage(items), base, token);
    }

    /** The owner's put-in emerald is in a write the database does not take; returns the fault that refuses it. */
    private StorageFaults keepAnEmeraldWrite(Window editing) throws Exception {
        serverA.manualPassesOnly();
        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator");
        faults.add(bagsA);
        bagsA.set(StorageFaults.Mode.THROW);
        putIn(editing, OTHER_SLOT, Material.EMERALD);
        assertThat(serverA.awaitUntil("the write is kept",
                () -> serverA.claimService.isSaveAwaitingRetry(ownerId(), PAGE))).isTrue();
        return bagsA;
    }

    @Test
    @DisplayName("Asked to write other contents while a write is unsettled: not told stored, the extra item goes back once, and the first write still lands")
    void otherContentsDuringAnUnsettledWriteAreNotToldStored() throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        var base = serverA.bagService.readPage(ownerId(), PAGE);
        String token = serverA.claimService.tokenOf(ownerId(), PAGE);
        StorageFaults bagsA = keepAnEmeraldWrite(editing);
        ItemStack[] withGold = diamondAndEmerald();
        withGold[OTHER_SLOT + 1] = new ItemStack(Material.GOLD_INGOT);

        var second = submit(owner, withGold, base, token);

        var answer = second.getStage().toCompletableFuture();
        assertThat(answer.isDone()).as("answered now, not with the first write's success").isTrue();
        assertThat(answer.get().written()).isFalse();
        assertThat(second.getStatus().getVerdict()).isEqualTo(BagEditClaimService.WriteVerdict.ABANDONED);
        assertThat(second.getStatus().isPutInsReturned()).isTrue();
        serverA.claimService.drainReturns();
        bagsA.heal();
        backgroundPassUntil(serverA, "the first write lands",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE));

        editing.close();
        ItemStack[] stored = servers.storedPage(ownerId(), PAGE);
        assertThat(stored).containsExactly(java.util.Arrays.copyOf(diamondAndEmerald(), stored.length));
        assertThat(count(owner.getInventory(), Material.GOLD_INGOT)).as("the extra item came back once").isOne();
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("the stored item did not").isZero();
    }

    @Test
    @DisplayName("Asked to write the same contents while a write is unsettled: both are answered by the one write")
    void theSameContentsDuringAnUnsettledWriteShareItsAnswer() throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        var base = serverA.bagService.readPage(ownerId(), PAGE);
        String token = serverA.claimService.tokenOf(ownerId(), PAGE);
        StorageFaults bagsA = keepAnEmeraldWrite(editing);

        var second = submit(owner, serverA.claimService.keptItems(ownerId(), PAGE), base, token);
        assertThat(second.getStatus()).isSameAs(activeStatusOf(editing));
        bagsA.heal();
        backgroundPassUntil(serverA, "the write lands", () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE));

        assertThat(second.getStage().toCompletableFuture().get(5L, java.util.concurrent.TimeUnit.SECONDS).written())
                .isTrue();
        editing.close();
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isOne();
    }

    @Test
    @DisplayName("A write of a page an earlier session's write still holds stores nothing and gives its items back once")
    void aWriteBehindAnEarlierSessionsWriteGivesItsItemsBack() throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        var base = serverA.bagService.readPage(ownerId(), PAGE);
        String token = serverA.claimService.tokenOf(ownerId(), PAGE);
        keepAnEmeraldWrite(editing);
        var kept = (java.util.Map<?, ?>) UltiRemoteBagTestHelper.getField(serverA.claimService, "kept");
        Object record = kept.values().iterator().next();
        UltiRemoteBagTestHelper.setField(record, "token", "earlier-session");
        ItemStack[] withGold = pageWith(SLOT, new ItemStack(Material.DIAMOND));
        withGold[OTHER_SLOT + 1] = new ItemStack(Material.GOLD_INGOT);
        try {
            var write = submit(owner, withGold, base, token);

            assertThat(write.getStage().toCompletableFuture().isDone()).isTrue();
            assertThat(write.getStage().toCompletableFuture().get().written()).isFalse();
            assertThat(write.getStatus().isPutInsReturned()).isTrue();
            serverA.claimService.drainReturns();
            assertThat(count(owner.getInventory(), Material.GOLD_INGOT)).isOne();
            assertThat(count(serverA.claimService.keptItems(ownerId(), PAGE), Material.EMERALD))
                    .as("the earlier write stands").isOne();
        } finally {
            UltiRemoteBagTestHelper.setField(record, "token", token);
        }
    }

    @Test
    @DisplayName("Stopping while a renewal pass waits for a hung database: the pass gives up its lock before the database answers")
    void shutdownDoesNotWaitForAPassHungOnTheDatabase() throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        StorageFaults bagsA = keepAnEmeraldWrite(editing);
        // Far longer than this test: only the interrupt of the stop can end the pass's wait. A pass waits for the
        // shorter of the two, and it must first wait for the claim's renewal before it reaches the hung write.
        UltiRemoteBagTestHelper.setField(serverA.claimService, "callDeadlineMillis", 60_000L);
        serverA.passesWaitForTheirCalls(60_000L);
        bagsA.set(StorageFaults.Mode.HANG);
        serverA.advance(TIMEOUT_MS / 3 + 1);
        java.util.concurrent.Future<?> pass = serverA.submitManualPass();
        assertThat(bagsA.awaitHung(1)).as("precondition: the pass waits for the database").isTrue();
        var endedWhileHung = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try {
                pass.get(10L, java.util.concurrent.TimeUnit.SECONDS);
                return bagsA.hungCalls() > 0;
            } catch (Exception stillWaiting) {
                return false;
            } finally {
                bagsA.heal();
            }
        });

        serverA.claimService.shutdown();

        assertThat(endedWhileHung.get()).as("the pass ended while its database call was still hung").isTrue();
        servers.awaitStorageCallsSettled();
        editing.close();
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).as("emerald conserved").isOne();
        assertThat(servers.total(Material.DIAMOND, ownerId(), owner)).as("diamond conserved").isOne();
    }

    @Test
    @DisplayName("A container that refuses to turn read-only does not stop the lost claim: the player is told and nothing moves")
    void aContainerThatRefusesReadOnlyStillStopsTheWindow() throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        String token = serverA.claimService.tokenOf(ownerId(), PAGE);
        org.mockito.Mockito.doThrow(new IllegalStateException("unloading"))
                .when(interceptCommits(editing)).setReadOnly(true);
        drainPlayerMessages(owner);

        com.ultikits.plugins.remotebag.gui.RemoteBagContentGUI.claimLost(ownerId(), ownerId(), PAGE, token);

        assertThat(drainPlayerMessages(owner)).containsExactly("bag_claim_lost_read_only");
        assertThat(editing.pickUp(SLOT).isCancelled()).isTrue();
        editing.close();
        assertThat(servers.total(Material.DIAMOND, ownerId(), owner)).isOne();
    }

    private SlotContainer interceptCommits(Window editing) throws Exception {
        Object live = UltiRemoteBagTestHelper.getField(editing.gui, "container");
        SlotContainer proxy = org.mockito.Mockito.mock(SlotContainer.class,
                org.mockito.AdditionalAnswers.delegatesTo(live));
        UltiRemoteBagTestHelper.setField(editing.gui, "container", proxy);
        return proxy;
    }

    @Test
    void synchronousCommitThrowDuringClaimLossReturnsTheNewPutInOnce() throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        String token = serverA.claimService.tokenOf(ownerId(), PAGE);
        SlotContainer proxy = interceptCommits(editing);
        org.mockito.Mockito.doAnswer(call -> {
            com.ultikits.plugins.remotebag.gui.RemoteBagContentGUI.claimLost(ownerId(), ownerId(), PAGE, token);
            throw new IllegalStateException("commit did not start");
        }).when(proxy).commit();
        owner.getInventory().addItem(new ItemStack(Material.EMERALD));
        placeWithoutTickWait(editing, OTHER_SLOT, Material.EMERALD);
        assertThat(count(owner.getInventory(), Material.EMERALD)).isOne();
        editing.close();
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isOne();
    }

    @Test
    void fallbackToolbarSuccessDoesNotHideTheNextCommandFailure() throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        SlotContainer proxy = interceptCommits(editing);
        var first = new java.util.concurrent.CompletableFuture<CommitOutcome>();
        var second = new java.util.concurrent.CompletableFuture<CommitOutcome>();
        org.mockito.Mockito.doReturn(first, second).when(proxy).commit();
        UltiRemoteBagTestHelper.setField(serverA.lockService, "claimService", null);
        try {
            drainPlayerMessages(owner);
            placeWithoutTickWait(editing, OTHER_SLOT, Material.EMERALD);
            clickWithoutTickWait(editing, SharedDatabaseServers.TOOLBAR_SAVE_SLOT);
            first.complete(CommitOutcome.WRITTEN);
            servers.live().getScheduler().performTicks(4L);
            assertThat(drainPlayerMessages(owner)).containsExactly("msg_bag_saved");

            placeWithoutTickWait(editing, OTHER_SLOT + 1, Material.GOLD_INGOT);
            serverA.command().saveBag(owner);
            second.completeExceptionally(new IllegalStateException("store failed"));
            servers.live().getScheduler().performTicks(4L);
            assertThat(drainPlayerMessages(owner)).containsExactly("msg_save_failed");
        } finally {
            UltiRemoteBagTestHelper.setField(serverA.lockService, "claimService", serverA.claimService);
            editing.close();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"take out", "put in"})
    void rejectedSubmissionWaitsForRetry(String change) throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        serverA.manualPassesOnly();
        BagEditClaimService claims = serverA.claimService;
        var base = serverA.bagService.readPage(ownerId(), PAGE);
        Object original = UltiRemoteBagTestHelper.getField(claims, "storage");
        boolean deposit = "put in".equals(change);
        var stopped = java.util.concurrent.Executors.newSingleThreadExecutor();
        stopped.shutdown();
        try {
            UltiRemoteBagTestHelper.setField(claims, "storage", stopped);
            if (deposit) {
                assertThat(submit(owner, diamondAndEmerald(), base, claims.tokenOf(ownerId(), PAGE)).getStatus()
                        .getVerdict()).isEqualTo(BagEditClaimService.WriteVerdict.PENDING);
            } else {
                editing.pickUp(SLOT);
            }
            assertThat(claims.hasKeptWrite(ownerId(), PAGE)).isTrue();
            assertThat(claims.isSaveAwaitingRetry(ownerId(), PAGE)).isTrue();
        } finally {
            UltiRemoteBagTestHelper.setField(claims, "storage", original);
            SharedDatabaseServers.returnCursorToInventory(owner);
        }

        serverA.renewOffMainThread();
        assertThat(serverA.awaitUntil("retry cleared the pending write",
                () -> !claims.hasKeptWrite(ownerId(), PAGE))).isTrue();
        assertThat(servers.storedRowCount(ownerId(), PAGE)).isOne();
        ItemStack[] stored = servers.storedPage(ownerId(), PAGE);
        ItemStack[] expected = deposit ? java.util.Arrays.copyOf(diamondAndEmerald(), stored.length)
                : new ItemStack[stored.length];
        assertThat(stored).containsExactly(expected);
        editing.close();
        assertThat(servers.total(Material.DIAMOND, ownerId(), owner)).isOne();
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isEqualTo(deposit ? 1 : 0);
    }

    @Test
    @DisplayName("Concurrent pass(): two threads running renewDue on the same abandoned kept write settle once and conserve items")
    void twoThreadsRunningRenewDueSettleSameKeptWriteOnceAndConserveItems() throws Exception {
        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .whileHangArmed(serverA::hangArmed);
        faults.add(bagsA);
        StorageFaults claimsA = StorageFaults.install(serverA.claimService, "claims")
                .whileHangArmed(serverA::hangArmed);
        faults.add(claimsA);

        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).as("precondition: owner edits").isTrue();
        editing.pickUp(SLOT);
        SharedDatabaseServers.returnCursorToInventory(owner);
        assertThat(serverA.awaitUntil("take-out write settled",
                () -> editing.gui.isWriteSettled() && !serverA.claimService.hasKeptWrite(ownerId(), PAGE))).isTrue();
        bagsA.set(StorageFaults.Mode.THROW);
        putIn(editing, OTHER_SLOT, Material.EMERALD);
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("emerald left inventory for bag").isZero();
        assertThat(serverA.awaitUntil("the write is kept",
                () -> serverA.claimService.hasKeptWrite(ownerId(), PAGE))).isTrue();
        editing.close();
        serverA.manualPassesOnly();
        serverA.passesWaitForTheirCalls(SharedDatabaseServers.HEALTHY_CALL_DEADLINE_MILLIS);

        // Mark uncertain then detect stolen claim while deferring receipt decision once.
        serverA.advance(TIMEOUT_MS / 3 + 1);
        serverA.renewOffMainThread();
        bagsA.heal();
        stealClaim();

        claimsA.onlyMethods("getById").onlyFirstArgument(id -> !String.valueOf(id).contains(":"));
        claimsA.set(StorageFaults.Mode.THROW);
        serverA.advance(TIMEOUT_MS / 3 + 1);
        serverA.renewOffMainThread();
        claimsA.heal();
        serverA.runMainThread();
        assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE)).isTrue();

        java.util.concurrent.CountDownLatch enteredReceiptRead = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch allowReceiptFinish = new java.util.concurrent.CountDownLatch(1);
        claimsA.onlyMethods("getById").onlyFirstArgument(id -> !String.valueOf(id).contains(":"));
        claimsA.onceBefore(() -> {
            enteredReceiptRead.countDown();
            try {
                allowReceiptFinish.await(5L, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        serverA.advance(TIMEOUT_MS / 3 + 1);
        Thread first = new Thread(serverA.claimService::renewDue, "concurrent-pass-1");
        Thread second = new Thread(serverA.claimService::renewDue, "concurrent-pass-2");
        first.start();
        assertThat(enteredReceiptRead.await(5L, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        second.start();
        long waitParkedUntil = System.currentTimeMillis() + 2_000L;
        while (second.isAlive()
                && second.getState() != Thread.State.WAITING
                && second.getState() != Thread.State.TIMED_WAITING
                && System.currentTimeMillis() < waitParkedUntil) {
            Thread.sleep(2L);
        }
        allowReceiptFinish.countDown();
        first.join(5_000L);
        second.join(5_000L);
        assertThat(first.isAlive()).isFalse();
        assertThat(second.isAlive()).isFalse();

        servers.awaitStorageCallsSettled();
        serverA.runMainThread();

        assertThat(count(owner.getInventory(), Material.EMERALD)).as("emerald returned once").isEqualTo(1);
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD)).as("emerald not stored").isZero();
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).as("emerald conserved (1 -> 1)").isEqualTo(1);
        assertThat(servers.total(Material.DIAMOND, ownerId(), owner)).as("diamond conserved (1 -> 1)").isEqualTo(1);
    }

    @Test
    @DisplayName("Concurrent pass() vs shutdown() flushKept: lingering renewer past 2s awaitTermination serializes with flushKept and refunds once")
    void lingeringRenewalPassAndShutdownFlushKeptRunSeriallyAndConserveItems() throws Exception {
        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .whileHangArmed(serverA::hangArmed);
        faults.add(bagsA);

        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).as("precondition: owner edits").isTrue();
        editing.pickUp(SLOT);
        SharedDatabaseServers.returnCursorToInventory(owner);
        assertThat(serverA.awaitUntil("take-out write settled",
                () -> editing.gui.isWriteSettled() && !serverA.claimService.hasKeptWrite(ownerId(), PAGE))).isTrue();
        serverA.manualPassesOnly();
        bagsA.set(StorageFaults.Mode.THROW);
        putIn(editing, OTHER_SLOT, Material.EMERALD);
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("emerald left inventory for bag").isZero();
        assertThat(serverA.awaitUntil("the write is kept",
                () -> serverA.claimService.isSaveAwaitingRetry(ownerId(), PAGE))).isTrue();
        editing.close();

        // Another server moved the stored page; our DB heals so the next pass sees REFUSED.
        servers.writePageElsewhere(ownerId(), PAGE, pageWith(OTHER_SLOT + 1, new ItemStack(Material.GOLD_INGOT)));
        bagsA.heal();

        var passLock = (java.util.concurrent.locks.ReentrantLock)
                UltiRemoteBagTestHelper.getField(serverA.claimService, "passLock");
        Thread disablingThread = Thread.currentThread();
        var returner = (BagEditClaimService.ItemReturner) UltiRemoteBagTestHelper.getField(serverA.claimService, "returner");
        UltiRemoteBagTestHelper.setField(serverA.claimService, "returner",
                (BagEditClaimService.ItemReturner) (holder, bagOwner, page, items) -> {
                    assertThat(Thread.currentThread()).as("refund runs on the server thread").isSameAs(disablingThread);
                    return returner.giveBack(holder, bagOwner, page, items);
                });
        java.util.concurrent.CountDownLatch enteredRefusal = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger refusalLogCount = new java.util.concurrent.atomic.AtomicInteger();
        serverA.onLog("error", line -> line.contains("log_bag_update_failed"), () -> {
            if (refusalLogCount.incrementAndGet() == 1) {
                assertThat(passLock.isHeldByCurrentThread()).isTrue();
                enteredRefusal.countDown();
                // Keep the pass alive until shutdown actually queues behind it, even after shutdownNow.
                awaitConditionOffMainThread("shutdown waits for the running pass",
                        () -> {
                            Thread.interrupted(); // Clear shutdownNow's interrupt so the wait can park.
                            return passLock.hasQueuedThread(disablingThread);
                        });
            }
        });

        serverA.passesWaitForTheirCalls(SharedDatabaseServers.HEALTHY_CALL_DEADLINE_MILLIS);
        serverA.advance(TIMEOUT_MS / 3 + 1);
        java.util.concurrent.Future<?> lingeringPass = serverA.submitManualPass();
        assertThat(enteredRefusal.await(15L, java.util.concurrent.TimeUnit.SECONDS)).isTrue();

        // Shutdown waits 2s for renewer, times out, and enters flushKept -> must wait on passLock cleanly.
        serverA.claimService.shutdown();
        lingeringPass.get(5L, java.util.concurrent.TimeUnit.SECONDS);

        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).as("emerald conserved (1 -> 1)").isEqualTo(1);
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("emerald returned once").isEqualTo(1);
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD)).as("emerald not stored").isZero();
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.GOLD_INGOT)).as("outside page stands").isEqualTo(1);
        assertThat(servers.total(Material.DIAMOND, ownerId(), owner)).as("diamond conserved (1 -> 1)").isEqualTo(1);
        assertThat(refusalLogCount.get()).as("refusal settled by one pass only").isEqualTo(1);
    }

    @Test
    @DisplayName("Refused conditional write then renewal failure (claimTroubled) while window remains open does not duplicate returned items or keep frozen contents")
    void claimTroubledAfterRefusedWriteDoesNotDuplicateReturnedItems() throws Exception {
        owner.getInventory().addItem(new ItemStack(Material.EMERALD));
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).as("precondition: 1 emerald total").isEqualTo(1);

        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).as("precondition: owner edits").isTrue();

        // Another writer empties the page before this window's change lands.
        servers.writePageElsewhere(ownerId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);

        putIn(editing, OTHER_SLOT, Material.EMERALD);
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("emerald moved into bag slot").isZero();

        assertThat(serverA.awaitUntil("refused write settled and returned",
                () -> editing.gui.isWriteSettled()
                        && !serverA.claimService.hasKeptWrite(ownerId(), PAGE)
                        && count(owner.getInventory(), Material.EMERALD) == 1)).isTrue();
        servers.live().getScheduler().performTicks(4L);
        serverA.runMainThread();
        serverA.claimService.drainReturns();

        assertThat(count(owner.getInventory(), Material.EMERALD))
                .as("precondition: refused put-in was returned to owner").isEqualTo(1);
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD))
                .as("precondition: emerald is not stored").isZero();
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.DIAMOND))
                .as("precondition: external rewrite removed diamond").isZero();

        // Renewal throws while the frozen window is still open, invoking claimTroubled on the main thread.
        serverA.manualPassesOnly();
        StorageFaults claimsA = StorageFaults.install(serverA.claimService, "claims")
                .onlyMethods("getById", "updateIf").whileHangArmed(serverA::hangArmed);
        faults.add(claimsA);
        claimsA.set(StorageFaults.Mode.THROW);

        serverA.advance(TIMEOUT_MS / 3 + 1);
        serverA.renewOffMainThread();
        serverA.runMainThread();
        claimsA.heal();

        // Recovery passes must not persist frozen/refunded items into storage.
        serverA.advance(TIMEOUT_MS / 3 + 1);
        serverA.renewOffMainThread();
        servers.awaitStorageCallsSettled();
        serverA.runMainThread();
        if (serverA.claimService.hasKeptWrite(ownerId(), PAGE)) {
            backgroundPassUntil(serverA, "any kept write settles after recovery",
                    () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE));
        }
        servers.live().getScheduler().performTicks(4L);
        serverA.runMainThread();
        serverA.claimService.drainReturns();
        editing.close();

        org.junit.jupiter.api.Assertions.assertAll("post-refusal claimTroubled must not duplicate or resurrect items",
                () -> assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE))
                        .as("no kept write created from frozen window").isFalse(),
                () -> assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD))
                        .as("already-returned emerald must not be persisted").isZero(),
                () -> assertThat(count(servers.storedPage(ownerId(), PAGE), Material.DIAMOND))
                        .as("externally removed diamond must not be resurrected").isZero(),
                () -> assertThat(count(owner.getInventory(), Material.EMERALD))
                        .as("owner keeps the 1 returned emerald").isEqualTo(1),
                () -> assertThat(servers.total(Material.EMERALD, ownerId(), owner))
                        .as("emerald conserved (1 -> 1)").isEqualTo(1),
                () -> assertThat(servers.total(Material.DIAMOND, ownerId(), owner))
                        .as("diamond count reflects external removal without resurrection").isZero());
    }

    @Test
    @DisplayName("Frozen container after refused write with redraw failure, overdue renewal timeout, toolbar Save, /bag save, disable, and StoreAnswer.unknown(null)")
    void frozenWindowConsumersAndOverdueRenewalAfterRefusalConserveAndEmitNoExceptionTrace() throws Exception {
        java.util.List<java.util.logging.LogRecord> unknownAnswerRecords = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.logging.Logger julRoot = java.util.logging.Logger.getLogger("");
        java.util.logging.Handler capture = new java.util.logging.Handler() {
            @Override
            public void publish(java.util.logging.LogRecord record) {
                if (record != null && record.getMessage() != null
                        && record.getMessage().contains("Store answer unknown")) {
                    unknownAnswerRecords.add(record);
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        julRoot.addHandler(capture);
        try {
            com.ultikits.plugins.remotebag.UltiRemoteBagTestHelper.setFieldIfPresent(
                    serverA.bagService, "claimService", serverA.claimService);
            owner.getInventory().addItem(new ItemStack(Material.EMERALD));
            Window editing = serverA.openAsOwner(owner, PAGE);
            assertThat(editing.isEdit()).isTrue();
            messagesWithin(serverA, owner, 50L);

            servers.writePageElsewhere(ownerId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);

            StorageFaults bagsQuery = StorageFaults.install(serverA.bagService, "dataOperator")
                    .onlyMethods("query").whileHangArmed(serverA::hangArmed);
            faults.add(bagsQuery);
            StorageFaults bagsUpdate = StorageFaults.install(serverA.bagService, "dataOperator")
                    .onlyMethods("updateIf");
            faults.add(bagsUpdate);
            bagsUpdate.onceBefore(() -> bagsQuery.set(StorageFaults.Mode.THROW));

            putIn(editing, OTHER_SLOT, Material.EMERALD);

            assertThat(serverA.awaitUntil("write gate released after refusal",
                    () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE)
                            && editing.gui.isWriteSettled())).isTrue();
            servers.live().getScheduler().performTicks(4L);
            serverA.runMainThread();
            serverA.claimService.drainReturns();
            bagsQuery.heal();

            List<String> afterRefusal = messagesWithin(serverA, owner, 200L);
            assertThat(afterRefusal).contains("msg_save_failed", "msg_bag_redraw_failed");
            assertThat(editing.shown(SharedDatabaseServers.TOOLBAR_SAVE_SLOT).getType())
                    .as("Save toolbar button switched to disabled red pane after failure")
                    .isEqualTo(Material.RED_STAINED_GLASS_PANE);
            assertThat(editing.shown(SharedDatabaseServers.TOOLBAR_SAVE_SLOT + 1).getType())
                    .as("Mode indicator switched to red read-only pane after failure")
                    .isEqualTo(Material.RED_STAINED_GLASS_PANE);

            // StoreAnswer.unknown(null) leaves LogRecord.getThrown() == null (no fake TimeoutException stack trace).
            assertThat(unknownAnswerRecords).isNotEmpty();
            assertThat(unknownAnswerRecords).allSatisfy(record -> assertThat(record.getThrown()).isNull());

            // Disabled toolbar Save and /bag save must neither crash nor resurrect frozen items.
            editing.click(SharedDatabaseServers.TOOLBAR_SAVE_SLOT);
            serverA.command().saveBag(owner);
            servers.live().getScheduler().performTicks(2L);
            List<String> saveMessages = messagesWithin(serverA, owner, 200L);
            assertThat(saveMessages).contains("msg_cannot_save_readonly");

            // Overdue (hanging) renewal reaches claimTroubled -> must not keep frozen window even with stale pageRead.
            serverA.manualPassesOnly();
            StorageFaults claimsA = StorageFaults.install(serverA.claimService, "claims")
                    .onlyMethods("getById", "updateIf").whileHangArmed(serverA::hangArmed);
            faults.add(claimsA);
            claimsA.set(StorageFaults.Mode.HANG);
            try {
                serverA.advance(TIMEOUT_MS / 3 + 1);
                serverA.renewOffMainThread();
                serverA.runMainThread();
            } finally {
                claimsA.heal();
            }
            servers.awaitStorageCallsSettled();

            // Null-snapshot, null-base, idle pending, and claim-lost deferPendingWriteState guards all refuse/handle cleanly.
            RemoteBagService.PageRead validRead = serverA.bagService.readPage(ownerId(), PAGE);
            assertThat(serverA.claimService.keepWindow(
                    owner.getUniqueId(), ownerId(), PAGE, null, validRead, "missing-token")).isFalse();
            assertThat(serverA.claimService.keepWindow(
                    owner.getUniqueId(), ownerId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE], null,
                    "missing-token")).isFalse();
            String activeToken = claim().getHolderToken();
            assertThat(serverA.claimService.deferPendingWriteState(ownerId(), PAGE, activeToken))
                    .as("no pending write with a live claim keeps nothing")
                    .isNotEqualTo(BagEditClaimService.PendingWriteState.CLAIM_LOST);
            assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE)).isFalse();
            serverA.passesWaitForTheirCalls(SharedDatabaseServers.HEALTHY_CALL_DEADLINE_MILLIS);
            stealClaim();
            serverA.advance(TIMEOUT_MS / 3 + 1);
            serverA.renewOffMainThread();
            servers.awaitStorageCallsSettled();
            serverA.runMainThread();
            assertThat(serverA.claimService.deferPendingWriteState(ownerId(), PAGE, activeToken))
                    .as("a lost token").isEqualTo(BagEditClaimService.PendingWriteState.CLAIM_LOST);

            // Shutdown/disable and close must not persist frozen/returned items.
            com.ultikits.plugins.remotebag.gui.RemoteBagContentGUI.keepOpenEditWindowsForDisable();
            servers.awaitStorageCallsSettled();
            serverA.runMainThread();
            serverA.claimService.drainReturns();

            org.junit.jupiter.api.Assertions.assertAll("all frozen consumers conserve items after redraw failure + overdue renewal",
                    () -> assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE)).isFalse(),
                    () -> assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD)).isZero(),
                    () -> assertThat(count(servers.storedPage(ownerId(), PAGE), Material.DIAMOND)).isZero(),
                    () -> assertThat(count(owner.getInventory(), Material.EMERALD)).isEqualTo(1),
                    () -> assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isEqualTo(1),
                    () -> assertThat(servers.total(Material.DIAMOND, ownerId(), owner)).isZero());
        } finally {
            julRoot.removeHandler(capture);
        }
    }

    @Test
    @DisplayName("claimTroubled invoked directly after writeGateReleased already disabled edits remains a no-op")
    void claimTroubledDirectlyAfterWriteGateReleasedIsIgnoredWithoutKeeping() throws Exception {
        owner.getInventory().addItem(new ItemStack(Material.EMERALD));
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        String token = claim().getHolderToken();

        servers.writePageElsewhere(ownerId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        putIn(editing, OTHER_SLOT, Material.EMERALD);

        assertThat(serverA.awaitUntil("refusal completed write gate",
                () -> editing.gui.isWriteSettled() && !serverA.claimService.hasKeptWrite(ownerId(), PAGE))).isTrue();
        com.ultikits.plugins.remotebag.gui.RemoteBagContentGUI.claimTroubled(
                owner.getUniqueId(), ownerId(), PAGE, token);
        serverA.claimService.drainReturns();
        editing.close();

        assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE)).isFalse();
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD)).isZero();
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isEqualTo(1);
    }

    @Test
    @DisplayName("W1 (deterministic gate): claimTroubled after refusal settled on storage thread while container is still COMMITTING creates no Kept and conserves items")
    void w1_claimTroubledWhenRefusalSettledAndContainerStillCommittingDoesNotKeepOrDuplicate() throws Exception {
        owner.getInventory().addItem(new ItemStack(Material.EMERALD));
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        SlotContainer container = (SlotContainer) UltiRemoteBagTestHelper.getField(editing.gui, "container");

        servers.writePageElsewhere(ownerId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        // Dispatch placement without pumping ticks so FrameworkSlotContainer.finishCommit remains queued.
        placeWithoutTickWait(editing, OTHER_SLOT, Material.EMERALD);
        assertThat(container.state()).as("precondition: container entered COMMITTING").isEqualTo(ContainerState.COMMITTING);
        assertThat(editing.gui.isWriteSettled()).as("precondition: writeInFlight is true before writeGateReleased").isFalse();

        // Settle fencedWrite(REFUSED) + settleRefunded on storage/renewer threads before finishCommit runs on scheduler.
        awaitRenewerSettlement(serverA);
        assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE))
                .as("W1 precondition: refusal already settled and removed Kept on storage thread").isFalse();
        assertThat(container.state())
                .as("W1 precondition: finishCommit has not run yet, so container stays COMMITTING")
                .isEqualTo(ContainerState.COMMITTING);
        assertThat(editing.gui.isWriteSettled())
                .as("W1 precondition: writeGateReleased has not run yet").isFalse();

        serverA.manualPassesOnly();
        StorageFaults claimsA = StorageFaults.install(serverA.claimService, "claims")
                .onlyMethods("getById", "updateIf").whileHangArmed(serverA::hangArmed);
        faults.add(claimsA);
        claimsA.set(StorageFaults.Mode.THROW);

        serverA.advance(TIMEOUT_MS / 3 + 1);
        serverA.renewOffMainThread();
        assertThat(serverA.mainThreadTasks).as("W1 precondition: claimTroubled queued on mainThread").isNotEmpty();

        // Run mainThreadTasks (drainReturns + claimTroubled) WITHOUT pumping Bukkit scheduler ticks so container
        // remains COMMITTING and Kept is null throughout claimTroubled.
        drainPlayerMessages(owner);
        serverA.runMainThread();
        assertThat(container.state())
                .as("T3/W1 post-claimTroubled: finishCommit still has not run (container stays COMMITTING)")
                .isEqualTo(ContainerState.COMMITTING);
        List<String> troubleMsgs = drainPlayerMessages(owner);
        assertThat(troubleMsgs)
                .as("T3/W1: refusal already settled (ALREADY_REFUSED), so claimTroubled must not promise kept or claim lost")
                .doesNotContain("bag_storage_trouble_read_only", "bag_claim_lost_read_only")
                .contains("msg_items_returned");
        assertThat((Boolean) UltiRemoteBagTestHelper.getField(editing.gui, "editRightsLost"))
                .as("T3/W1 marks window read-only quietly").isTrue();
        assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE))
                .as("W1 guard created zero Kept record during COMMITTING").isFalse();
        claimsA.heal();

        // Let queued finishCommit + writeGateReleased and recovery passes finish, then close window.
        servers.live().getScheduler().performTicks(4L);
        assertThat(container.state()).as("finishCommit moved container to FAILED").isEqualTo(ContainerState.FAILED);
        List<String> gateMsgs = drainPlayerMessages(owner);
        List<String> allMsgs = new java.util.ArrayList<>(troubleMsgs);
        allMsgs.addAll(gateMsgs);
        assertThat(java.util.Collections.frequency(allMsgs, "msg_save_failed"))
                .as("T3/W1: settled REFUSED reports msg_save_failed exactly once across keptWriteSettled/writeGateReleased")
                .isEqualTo(1);
        serverA.advance(TIMEOUT_MS / 3 + 1);
        serverA.renewOffMainThread();
        servers.awaitStorageCallsSettled();
        serverA.runMainThread();
        serverA.claimService.drainReturns();
        editing.close();

        org.junit.jupiter.api.Assertions.assertAll("W1 conservation and zero resurrection",
                () -> assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE)).isFalse(),
                () -> assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD)).isZero(),
                () -> assertThat(count(servers.storedPage(ownerId(), PAGE), Material.DIAMOND)).isZero(),
                () -> assertThat(count(owner.getInventory(), Material.EMERALD)).isEqualTo(1),
                () -> assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isEqualTo(1),
                () -> assertThat(servers.total(Material.DIAMOND, ownerId(), owner)).isZero());
    }

    @Test
    @DisplayName("W2 (deterministic gate): claimTroubled after finishCommit moved container to FAILED while writeGateReleased is still queued creates no Kept and conserves items")
    void w2_claimTroubledWhenContainerFailedAndWriteGateReleasedQueuedDoesNotKeepOrDuplicate() throws Exception {
        owner.getInventory().addItem(new ItemStack(Material.EMERALD));
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        SlotContainer container = (SlotContainer) UltiRemoteBagTestHelper.getField(editing.gui, "container");

        // Intercept GUI's scheduler.global().execute(...) so finishCommit runs cleanly while writeGateReleased pauses.
        java.util.concurrent.atomic.AtomicBoolean holdGuiGlobal = new java.util.concurrent.atomic.AtomicBoolean(true);
        java.util.Queue<Runnable> heldWriteGateTasks = new java.util.concurrent.ConcurrentLinkedQueue<>();
        Scheduler realScheduler = (Scheduler) UltiRemoteBagTestHelper.getField(editing.gui, "scheduler");
        UltiRemoteBagTestHelper.setField(editing.gui, "scheduler",
                gateGlobalExecute(realScheduler, holdGuiGlobal, heldWriteGateTasks));

        servers.writePageElsewhere(ownerId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        placeWithoutTickWait(editing, OTHER_SLOT, Material.EMERALD);
        awaitRenewerSettlement(serverA);

        // Pump ticks: FrameworkSlotContainer.finishCommit runs and transitions state -> FAILED, queueing writeGateReleased
        // into heldWriteGateTasks without executing it.
        servers.live().getScheduler().performTicks(4L);
        assertThat(container.state()).as("W2 precondition: container state is FAILED").isEqualTo(ContainerState.FAILED);
        assertThat((Boolean) UltiRemoteBagTestHelper.getField(editing.gui, "editRightsLost"))
                .as("W2 precondition: editRightsLost is still false before writeGateReleased runs").isFalse();
        assertThat(heldWriteGateTasks)
                .as("W2 precondition: writeGateReleased is queued in controlled gate").hasSize(1);
        assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE))
                .as("W2 precondition: Kept already settled and removed").isFalse();

        // Renewal fails -> claimTroubled executes on main thread right inside W2.
        serverA.manualPassesOnly();
        StorageFaults claimsA = StorageFaults.install(serverA.claimService, "claims")
                .onlyMethods("getById", "updateIf").whileHangArmed(serverA::hangArmed);
        faults.add(claimsA);
        claimsA.set(StorageFaults.Mode.THROW);

        serverA.advance(TIMEOUT_MS / 3 + 1);
        serverA.renewOffMainThread();
        assertThat(serverA.mainThreadTasks).as("W2 precondition: claimTroubled queued on mainThread").isNotEmpty();

        serverA.runMainThread();
        serverA.claimService.drainReturns();
        servers.live().getScheduler().performTicks(2L);
        assertThat((Boolean) UltiRemoteBagTestHelper.getField(editing.gui, "editRightsLost"))
                .as("W2 guard isFrozenOrEnded marked editRightsLost=true").isTrue();
        assertThat(editing.shown(SharedDatabaseServers.TOOLBAR_SAVE_SLOT).getType())
                .as("W2 guard switched toolbar Save to disabled red pane").isEqualTo(Material.RED_STAINED_GLASS_PANE);
        List<String> w2Msgs = drainPlayerMessages(owner);
        assertThat(w2Msgs)
                .as("W2 guard marks frozen window read-only quietly without false storage-trouble promise")
                .doesNotContain("bag_storage_trouble_read_only", "bag_claim_lost_read_only");
        assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE))
                .as("W2 guard created zero Kept record on FAILED container").isFalse();

        // Release queued writeGateReleased and finish recovery pass.
        claimsA.heal();
        holdGuiGlobal.set(false);
        Runnable gated;
        while ((gated = heldWriteGateTasks.poll()) != null) {
            gated.run();
        }
        servers.live().getScheduler().performTicks(2L);
        List<String> gateMsgs = drainPlayerMessages(owner);
        List<String> allMsgs = new java.util.ArrayList<>(w2Msgs);
        allMsgs.addAll(gateMsgs);
        assertThat(java.util.Collections.frequency(allMsgs, "msg_save_failed"))
                .as("W2 delivers truthful save failure exactly once across keptWriteSettled and writeGateReleased")
                .isEqualTo(1);

        serverA.advance(TIMEOUT_MS / 3 + 1);
        serverA.renewOffMainThread();
        servers.awaitStorageCallsSettled();
        serverA.runMainThread();
        serverA.claimService.drainReturns();
        editing.close();

        org.junit.jupiter.api.Assertions.assertAll("W2 conservation and zero resurrection",
                () -> assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE)).isFalse(),
                () -> assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD)).isZero(),
                () -> assertThat(count(servers.storedPage(ownerId(), PAGE), Material.DIAMOND)).isZero(),
                () -> assertThat(count(owner.getInventory(), Material.EMERALD)).isEqualTo(1),
                () -> assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isEqualTo(1),
                () -> assertThat(servers.total(Material.DIAMOND, ownerId(), owner)).isZero());
    }

    @Test
    @DisplayName("T1 (RED->GREEN): commitTimeout arriving first while Kept stays unsettled sends trouble notice without msg_save_failed or redrawing old stored page")
    void t1_commitTimeoutBeforeRenewalTroubleWithUnsettledKeptSaysTroubleNotFailedAndDoesNotRedrawOldPage() throws Exception {
        owner.getInventory().addItem(new ItemStack(Material.EMERALD));
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        serverA.manualPassesOnly();
        drainPlayerMessages(owner);

        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .whileHangArmed(serverA::hangArmed);
        faults.add(bagsA);
        bagsA.set(StorageFaults.Mode.THROW);

        placeWithoutTickWait(editing, OTHER_SLOT, Material.EMERALD);
        servers.awaitStorageCallsSettled();
        assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE))
                .as("precondition: unsettled Kept created immediately").isTrue();

        // Advance scheduler ticks past commitTimeout (~7s = 140 ticks) BEFORE any renewal trouble runs.
        servers.live().getScheduler().performTicks(160L);
        serverA.runMainThread();

        List<String> afterTimeout = drainPlayerMessages(owner);
        assertThat(afterTimeout)
                .as("T1: framework commitTimeout with kept record still held reports trouble, not failed")
                .contains("bag_storage_trouble_read_only")
                .doesNotContain("msg_save_failed");
        assertThat(editing.shown(OTHER_SLOT))
                .as("T1: kept EMERALD remains visible in window instead of redrawing old stored page")
                .isEqualTo(new ItemStack(Material.EMERALD));
        assertThat(editing.shown(SLOT)).isEqualTo(new ItemStack(Material.DIAMOND));
        assertThat(editing.shown(SharedDatabaseServers.TOOLBAR_SAVE_SLOT).getType())
                .isEqualTo(Material.RED_STAINED_GLASS_PANE);
        assertThat(count(owner.getInventory(), Material.EMERALD)).isZero();

        // Later renewal trouble must stay silent (no duplicate notice).
        StorageFaults claimsA = StorageFaults.install(serverA.claimService, "claims")
                .onlyMethods("getById", "updateIf").whileHangArmed(serverA::hangArmed);
        faults.add(claimsA);
        claimsA.set(StorageFaults.Mode.THROW);
        serverA.advance(TIMEOUT_MS / 3 + 1);
        serverA.renewOffMainThread();
        serverA.runMainThread();
        assertThat(drainPlayerMessages(owner))
                .as("T1: subsequent renewal trouble does not duplicate notice or send msg_save_failed")
                .doesNotContain("bag_storage_trouble_read_only", "msg_save_failed");

        // Recover claims and storage: kept write lands once and conserves items.
        claimsA.heal();
        bagsA.heal();
        servers.awaitStorageCallsSettled();
        backgroundPassUntil(serverA, "T1 kept write lands cleanly",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE));
        serverA.runMainThread();
        serverA.claimService.drainReturns();
        editing.close();

        verify(serverA.logger, times(1)).info(contains("log_bag_save_landed"));
        org.junit.jupiter.api.Assertions.assertAll("T1 conservation and persistence",
                () -> assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD)).isEqualTo(1),
                () -> assertThat(count(servers.storedPage(ownerId(), PAGE), Material.DIAMOND)).isEqualTo(1),
                () -> assertThat(count(owner.getInventory(), Material.EMERALD)).isZero(),
                () -> assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isEqualTo(1),
                () -> assertThat(servers.total(Material.DIAMOND, ownerId(), owner)).isEqualTo(1));
    }

    @Test
    @DisplayName("T2 (RED->GREEN): renewal trouble before commitTimeout with unsettled Kept sends exactly one trouble notice and zero msg_save_failed")
    void t2_renewalTroubleBeforeCommitTimeoutWithUnsettledKeptEmitsSingleTroubleNoticeAndNoSaveFailed() throws Exception {
        owner.getInventory().addItem(new ItemStack(Material.EMERALD));
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        serverA.manualPassesOnly();
        drainPlayerMessages(owner);

        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .whileHangArmed(serverA::hangArmed);
        faults.add(bagsA);
        bagsA.set(StorageFaults.Mode.THROW);

        placeWithoutTickWait(editing, OTHER_SLOT, Material.EMERALD);
        servers.awaitStorageCallsSettled();
        assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE)).isTrue();

        // Renewal trouble hits FIRST while commit is still COMMITTING and Kept is held.
        StorageFaults claimsA = StorageFaults.install(serverA.claimService, "claims")
                .onlyMethods("getById", "updateIf").whileHangArmed(serverA::hangArmed);
        faults.add(claimsA);
        claimsA.set(StorageFaults.Mode.THROW);
        serverA.advance(TIMEOUT_MS / 3 + 1);
        serverA.renewOffMainThread();
        serverA.runMainThread();

        List<String> afterTrouble = drainPlayerMessages(owner);
        assertThat(afterTrouble)
                .as("T2: first renewal failure reports trouble once")
                .containsExactly("bag_storage_trouble_read_only");

        // Framework commitTimeout arrives AFTER renewal trouble while Kept is still held -> silent, no msg_save_failed.
        servers.live().getScheduler().performTicks(160L);
        serverA.runMainThread();
        assertThat(drainPlayerMessages(owner))
                .as("T2: later commitTimeout emits neither duplicate trouble nor false msg_save_failed")
                .doesNotContain("bag_storage_trouble_read_only", "msg_save_failed");
        assertThat(editing.shown(OTHER_SLOT)).isEqualTo(new ItemStack(Material.EMERALD));
        assertThat(count(owner.getInventory(), Material.EMERALD)).isZero();

        claimsA.heal();
        bagsA.heal();
        servers.awaitStorageCallsSettled();
        backgroundPassUntil(serverA, "T2 kept write lands cleanly",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE));
        serverA.runMainThread();
        serverA.claimService.drainReturns();
        editing.close();

        verify(serverA.logger, times(1)).info(contains("log_bag_save_landed"));
        org.junit.jupiter.api.Assertions.assertAll("T2 conservation and persistence",
                () -> assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD)).isEqualTo(1),
                () -> assertThat(count(servers.storedPage(ownerId(), PAGE), Material.DIAMOND)).isEqualTo(1),
                () -> assertThat(count(owner.getInventory(), Material.EMERALD)).isZero(),
                () -> assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isEqualTo(1),
                () -> assertThat(servers.total(Material.DIAMOND, ownerId(), owner)).isEqualTo(1));
    }

    @Test
    @DisplayName("T4 (service safeguard): keepWindow after settleRefunded refuses same token and never re-creates Kept or duplicates items")
    void t4_keepWindowAfterRefundedWriteRefusesSameTokenAndDoesNotDuplicate() throws Exception {
        owner.getInventory().addItem(new ItemStack(Material.EMERALD));
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        String token = claim().getHolderToken();

        servers.writePageElsewhere(ownerId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        putIn(editing, OTHER_SLOT, Material.EMERALD);

        assertThat(serverA.awaitUntil("refusal settled and returned emerald",
                () -> editing.gui.isWriteSettled()
                        && !serverA.claimService.hasKeptWrite(ownerId(), PAGE)
                        && count(owner.getInventory(), Material.EMERALD) == 1)).isTrue();
        serverA.claimService.drainReturns();

        RemoteBagService.PageRead currentStored = serverA.bagService.readPage(ownerId(), PAGE);
        assertThat(serverA.claimService.keepWindow(
                owner.getUniqueId(), ownerId(), PAGE,
                pageWith(OTHER_SLOT, new ItemStack(Material.EMERALD)), currentStored, token))
                .as("T4: keepWindow rejects creating a new Kept for a session token settled by refund").isFalse();
        assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE)).isFalse();

        serverA.advance(TIMEOUT_MS / 3 + 1);
        serverA.renewOffMainThread();
        servers.awaitStorageCallsSettled();
        serverA.runMainThread();
        serverA.claimService.drainReturns();
        editing.close();

        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD)).isZero();
        assertThat(count(owner.getInventory(), Material.EMERALD)).isEqualTo(1);
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isEqualTo(1);
    }

    @Test
    @DisplayName("P2 (RED->GREEN): commitTimeout followed by background refusal with zero put-ins notifies msg_save_failed once without overwriting frozen window")
    void p2_commitTimeoutThenBackgroundRefusalWithNoPutInsNotifiesSaveFailedOnceWithoutOverwritingFrozenWindow() throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        serverA.manualPassesOnly();
        drainPlayerMessages(owner);

        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .whileHangArmed(serverA::hangArmed);
        faults.add(bagsA);
        bagsA.set(StorageFaults.Mode.THROW);

        // Take out the page's diamond: putIn is empty, so later refusal emits zero msg_items_returned.
        editing.pickUp(SLOT);
        SharedDatabaseServers.returnCursorToInventory(owner);
        servers.awaitStorageCallsSettled();
        assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE)).isTrue();

        // Timeout freezes container (FAILED) and tells trouble notice first.
        servers.live().getScheduler().performTicks(160L);
        serverA.runMainThread();
        assertThat(drainPlayerMessages(owner))
                .as("P2: commitTimeout reports trouble first and keeps SLOT empty")
                .containsExactly("bag_storage_trouble_read_only");
        assertThat(editing.shown(SLOT)).isNull();

        // External writer changes stored page -> background retry gets REFUSED -> settles via settleRefunded (empty putIn).
        servers.writePageElsewhere(ownerId(), PAGE, pageWith(OTHER_SLOT, new ItemStack(Material.GOLD_INGOT)));
        bagsA.heal();
        backgroundPassUntil(serverA, "P2 refused kept write settles",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE));
        serverA.runMainThread();
        serverA.claimService.drainReturns();

        List<String> afterSettlement = drainPlayerMessages(owner);
        assertThat(afterSettlement)
                .as("P2: frozen window receives msg_save_failed exactly once when refusal settles with empty put-ins")
                .contains("msg_save_failed")
                .doesNotContain("msg_items_returned", "msg_bag_saved");
        assertThat(java.util.Collections.frequency(afterSettlement, "msg_save_failed"))
                .as("P2: msg_save_failed delivered exactly once")
                .isEqualTo(1);
        assertThat(editing.shown(SLOT)).as("frozen window is not redrawn/modified").isNull();
        assertThat(editing.shown(OTHER_SLOT)).as("frozen window does not show external GOLD_INGOT").isNull();

        editing.close();
        org.junit.jupiter.api.Assertions.assertAll("P2 conservation",
                () -> assertThat(count(servers.storedPage(ownerId(), PAGE), Material.GOLD_INGOT)).isEqualTo(1),
                () -> assertThat(count(servers.storedPage(ownerId(), PAGE), Material.DIAMOND)).isZero(),
                () -> assertThat(count(owner.getInventory(), Material.DIAMOND)).isEqualTo(1),
                () -> assertThat(servers.total(Material.DIAMOND, ownerId(), owner)).isEqualTo(1),
                () -> assertThat(servers.total(Material.GOLD_INGOT, ownerId(), owner)).isEqualTo(1));
    }

    @Test
    @DisplayName("P3-1 (RED->GREEN): claimTroubled after landed write removed Kept before writeGateReleased(WRITTEN) notifies renewal trouble and confirms saved without msg_save_failed")
    void p3_1_claimTroubledAfterLandedRemovedKeptBeforeWriteGateReleasedExplainsTroubleAndConfirmsSaved() throws Exception {
        owner.getInventory().addItem(new ItemStack(Material.EMERALD));
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        SlotContainer container = (SlotContainer) UltiRemoteBagTestHelper.getField(editing.gui, "container");
        serverA.manualPassesOnly();
        drainPlayerMessages(owner);

        // Write lands cleanly and settleCompletedWrite removes Kept BEFORE Bukkit ticks execute finishCommit/writeGateReleased.
        placeWithoutTickWait(editing, OTHER_SLOT, Material.EMERALD);
        BagEditClaimService.WriteStatus writeStatus = activeStatusOf(editing);
        assertThat(writeStatus).isNotNull();
        awaitConditionThenFlushRenewer(serverA, "P3-1 write settles LANDED and keptWriteSettled is queued",
                () -> writeStatus.getVerdict() == BagEditClaimService.WriteVerdict.LANDED
                        && !serverA.claimService.hasKeptWrite(ownerId(), PAGE));
        assertThat(mainThreadQueue(serverA)).isNotEmpty();
        assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE))
                .as("P3-1 precondition: landed write already removed Kept").isFalse();
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD)).isEqualTo(1);
        assertThat(container.state())
                .as("P3-1 precondition: container still COMMITTING before finishCommit").isEqualTo(ContainerState.COMMITTING);
        assertThat(editing.gui.isWriteSettled())
                .as("P3-1 precondition: writeGateReleased has not run yet").isFalse();

        // Renewal fails -> claimTroubled executes on main thread BEFORE finishCommit/writeGateReleased.
        StorageFaults claimsA = StorageFaults.install(serverA.claimService, "claims")
                .onlyMethods("getById", "updateIf").whileHangArmed(serverA::hangArmed);
        faults.add(claimsA);
        claimsA.set(StorageFaults.Mode.THROW);

        serverA.advance(TIMEOUT_MS / 3 + 1);
        serverA.renewOffMainThread();
        drainPlayerMessages(owner);
        serverA.runMainThread();

        List<String> troubleMsgs = drainPlayerMessages(owner);
        assertThat(troubleMsgs)
                .as("P3-1: renewal trouble while ALREADY_LANDED must explain trouble and turn read-only, followed by saved without failure")
                .containsExactly("bag_storage_trouble_read_only", "msg_bag_saved");
        assertThat((Boolean) UltiRemoteBagTestHelper.getField(editing.gui, "editRightsLost"))
                .as("P3-1 marked editRightsLost=true").isTrue();

        // Queued finishCommit + writeGateReleased(WRITTEN) runs -> already reported for writeId, zero duplicate or msg_save_failed.
        claimsA.heal();
        servers.live().getScheduler().performTicks(4L);
        serverA.runMainThread();
        assertThat(editing.shown(SharedDatabaseServers.TOOLBAR_SAVE_SLOT).getType())
                .as("P3-1 switched toolbar Save to disabled red pane").isEqualTo(Material.RED_STAINED_GLASS_PANE);
        List<String> gateMsgs = drainPlayerMessages(owner);
        assertThat(gateMsgs)
                .as("P3-1: subsequent writeGateReleased(WRITTEN) emits no duplicate msg_bag_saved or msg_save_failed")
                .doesNotContain("msg_bag_saved", "msg_save_failed");

        editing.close();
        org.junit.jupiter.api.Assertions.assertAll("P3-1 conservation",
                () -> assertThat(count(servers.storedPage(ownerId(), PAGE), Material.EMERALD)).isEqualTo(1),
                () -> assertThat(count(servers.storedPage(ownerId(), PAGE), Material.DIAMOND)).isEqualTo(1),
                () -> assertThat(count(owner.getInventory(), Material.EMERALD)).isZero(),
                () -> assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isEqualTo(1),
                () -> assertThat(servers.total(Material.DIAMOND, ownerId(), owner)).isEqualTo(1));
    }

    @Test
    @DisplayName("Matrix Row 3 Col 2 (RED->GREEN): delayed kept write landing while window stays frozen after commitTimeout sends msg_bag_saved once without overwriting display")
    void delayedKeptLandedWhileFrozenWindowOpenNotifiesBagSavedOnceWithoutOverwritingFrozenDisplay() throws Exception {
        owner.getInventory().addItem(new ItemStack(Material.EMERALD));
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        serverA.manualPassesOnly();
        drainPlayerMessages(owner);

        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .whileHangArmed(serverA::hangArmed);
        faults.add(bagsA);
        bagsA.set(StorageFaults.Mode.THROW);

        placeWithoutTickWait(editing, OTHER_SLOT, Material.EMERALD);
        servers.awaitStorageCallsSettled();
        servers.live().getScheduler().performTicks(160L);
        serverA.runMainThread();
        assertThat(drainPlayerMessages(owner)).containsExactly("bag_storage_trouble_read_only");

        bagsA.heal();
        backgroundPassUntil(serverA, "delayed kept write lands",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE));
        serverA.runMainThread();

        List<String> afterLanded = drainPlayerMessages(owner);
        assertThat(afterLanded)
                .as("Row 3 Col 2: frozen window receives msg_bag_saved exactly once on delayed landing")
                .containsExactly("msg_bag_saved");
        assertThat(editing.shown(OTHER_SLOT)).isEqualTo(new ItemStack(Material.EMERALD));
        assertThat(editing.shown(SLOT)).isEqualTo(new ItemStack(Material.DIAMOND));

        editing.close();
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isEqualTo(1);
        assertThat(servers.total(Material.DIAMOND, ownerId(), owner)).isEqualTo(1);
    }

    @Test
    @DisplayName("Matrix Row 4 Col 2 (RED->GREEN): commitTimeout followed by background refusal with put-in notifies both msg_items_returned and msg_save_failed once without overwriting frozen window")
    void commitTimeoutThenRefusalWithPutInNotifiesSaveFailedAndItemsReturnedWithoutOverwritingFrozenWindow() throws Exception {
        owner.getInventory().addItem(new ItemStack(Material.EMERALD));
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        serverA.manualPassesOnly();
        drainPlayerMessages(owner);

        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .whileHangArmed(serverA::hangArmed);
        faults.add(bagsA);
        bagsA.set(StorageFaults.Mode.THROW);

        placeWithoutTickWait(editing, OTHER_SLOT, Material.EMERALD);
        servers.awaitStorageCallsSettled();
        servers.live().getScheduler().performTicks(160L);
        serverA.runMainThread();
        assertThat(drainPlayerMessages(owner)).containsExactly("bag_storage_trouble_read_only");

        servers.writePageElsewhere(ownerId(), PAGE, pageWith(SLOT + 1, new ItemStack(Material.GOLD_INGOT)));
        bagsA.heal();
        backgroundPassUntil(serverA, "refused put-in settles after timeout",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE));
        serverA.runMainThread();
        serverA.claimService.drainReturns();

        List<String> afterRefusal = drainPlayerMessages(owner);
        assertThat(afterRefusal)
                .as("Row 4 Col 2: frozen window gets both msg_items_returned and msg_save_failed once")
                .containsExactlyInAnyOrder("msg_items_returned", "msg_save_failed");
        assertThat(editing.shown(OTHER_SLOT)).as("frozen view not overwritten").isEqualTo(new ItemStack(Material.EMERALD));
        assertThat(editing.shown(SLOT + 1)).as("frozen view does not gain GOLD_INGOT").isNull();
        assertThat(count(owner.getInventory(), Material.EMERALD)).isEqualTo(1);

        editing.close();
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isEqualTo(1);
    }

    @Test
    @DisplayName("Matrix Row 6 Col 2 (RED->GREEN): claim lost and abandoned without landing after commitTimeout freezes notifies msg_save_failed once on still-open frozen window")
    void abandonedAfterTimeoutAndClaimLostWithoutLandingNotifiesSaveFailedOnceOnFrozenWindow() throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        serverA.manualPassesOnly();
        drainPlayerMessages(owner);

        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .whileHangArmed(serverA::hangArmed);
        faults.add(bagsA);
        bagsA.set(StorageFaults.Mode.THROW);

        editing.pickUp(SLOT);
        SharedDatabaseServers.returnCursorToInventory(owner);
        servers.awaitStorageCallsSettled();
        servers.live().getScheduler().performTicks(160L);
        serverA.runMainThread();
        assertThat(drainPlayerMessages(owner)).containsExactly("bag_storage_trouble_read_only");

        // Another server takes over after a full timeout -> serverA's claim is lost -> settleAbandoned refunds (empty putIn).
        Window look = serverB.openAsAdmin(admin, ownerId(), PAGE);
        if (look.gui != null) {
            look.close();
        }
        serverB.advance(TIMEOUT_MS + 1);
        Window taken = serverB.openAsAdmin(admin, ownerId(), PAGE);
        assertThat(taken.isEdit()).isTrue();
        taken.close();

        bagsA.heal();
        backgroundPassUntil(serverA, "abandoned kept write settles after claim lost",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE));
        serverA.runMainThread();
        serverA.claimService.drainReturns();

        assertThat((java.util.Set<?>) UltiRemoteBagTestHelper.getField(serverA.claimService, "refundedTokens"))
                .as("no refund marker outlives the lost claim").isEmpty();
        List<String> afterAbandoned = drainPlayerMessages(owner);
        assertThat(afterAbandoned)
                .as("Row 6 Col 2: still-open frozen window is notified msg_save_failed once when abandoned without landing")
                .containsExactly("msg_save_failed");
        assertThat(editing.shown(SLOT)).as("frozen view stays untouched").isNull();

        editing.close();
        assertThat(count(owner.getInventory(), Material.DIAMOND)).isEqualTo(1);
        assertThat(count(servers.storedPage(ownerId(), PAGE), Material.DIAMOND)).isEqualTo(1);
    }

    @Test
    @DisplayName("Matrix Row 5 Col 1/3: immediate refusal with empty put-ins notifies msg_save_failed once both while open and on immediate close without msg_items_returned")
    void immediateRefusalWithNoPutInsNotifiesSaveFailedWithoutItemsReturned() throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        drainPlayerMessages(owner);

        // Row 5 Col 1 (open window): external writer changes page -> take-out gets REFUSED immediately (empty putIn).
        servers.writePageElsewhere(ownerId(), PAGE, pageWith(OTHER_SLOT, new ItemStack(Material.GOLD_INGOT)));
        editing.pickUp(SLOT);
        SharedDatabaseServers.returnCursorToInventory(owner);
        assertThat(serverA.awaitUntil("immediate refusal settles",
                () -> editing.gui.isWriteSettled() && !serverA.claimService.hasKeptWrite(ownerId(), PAGE))).isTrue();
        serverA.runMainThread();
        serverA.claimService.drainReturns();

        List<String> openMsgs = drainPlayerMessages(owner);
        assertThat(openMsgs)
                .as("Row 5 Col 1: immediate refusal with no put-ins notifies msg_save_failed once without msg_items_returned")
                .containsExactly("msg_save_failed");
        editing.close();

        // Row 5 Col 3 (closing within 2s on immediate refusal with no put-ins): emits msg_save_failed once without double send.
        servers.writePageElsewhere(ownerId(), PAGE, pageWith(SLOT, new ItemStack(Material.DIAMOND)));
        Window closing = serverA.openAsOwner(owner, PAGE);
        assertThat(closing.isEdit()).isTrue();
        drainPlayerMessages(owner);
        servers.writePageElsewhere(ownerId(), PAGE, pageWith(OTHER_SLOT, new ItemStack(Material.GOLD_INGOT)));
        closing.pickUp(SLOT);
        SharedDatabaseServers.returnCursorToInventory(owner);
        owner.closeInventory();
        List<String> closeMsgs = new java.util.ArrayList<>();
        serverA.awaitUntil("the refusal is told after the close", () -> {
            closeMsgs.addAll(drainPlayerMessages(owner));
            return closeMsgs.contains("msg_save_failed");
        });
        // Whatever else the refusal hands to the main thread arrives as well before the messages are counted.
        servers.awaitStorageCallsSettled();
        serverA.awaitBackgroundStepsQueued();
        serverA.runMainThread();
        servers.live().getScheduler().performTicks(4L);
        serverA.claimService.drainReturns();

        closeMsgs.addAll(drainPlayerMessages(owner));
        assertThat(java.util.Collections.frequency(closeMsgs, "msg_save_failed"))
                .as("Row 5 Col 3: closing with refusal delivers msg_save_failed once")
                .isEqualTo(1);
        assertThat(closeMsgs).doesNotContain("msg_items_returned");
    }

    @Test
    @DisplayName("Matrix Row 6 Col 2 (receipt landed): claim lost after commitTimeout when receipt shows write landed notifies msg_bag_saved once")
    void abandonedAfterTimeoutAndClaimLostWhenReceiptLandedNotifiesBagSavedOnce() throws Exception {
        owner.getInventory().addItem(new ItemStack(Material.EMERALD));
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        serverA.manualPassesOnly();
        drainPlayerMessages(owner);

        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .onlyMethods("transaction", "updateIf")
                .whileHangArmed(serverA::hangArmed);
        faults.add(bagsA);
        bagsA.set(StorageFaults.Mode.COMMIT_THEN_THROW);

        placeWithoutTickWait(editing, OTHER_SLOT, Material.EMERALD);
        servers.awaitStorageCallsSettled();
        assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE)).isTrue();

        servers.live().getScheduler().performTicks(160L);
        serverA.runMainThread();
        assertThat(drainPlayerMessages(owner)).containsExactly("bag_storage_trouble_read_only");

        bagsA.onlyMethods();
        bagsA.set(StorageFaults.Mode.THROW);
        StorageFaults claimsA = StorageFaults.install(serverA.claimService, "claims")
                .whileHangArmed(serverA::hangArmed);
        faults.add(claimsA);
        claimsA.set(StorageFaults.Mode.THROW);

        Window look = serverB.openAsAdmin(admin, ownerId(), PAGE);
        if (look.gui != null) {
            look.close();
        }
        serverB.advance(TIMEOUT_MS + 1);
        Window taken = serverB.openAsAdmin(admin, ownerId(), PAGE);
        assertThat(taken.isEdit()).isTrue();
        taken.close();

        bagsA.heal();
        claimsA.heal();
        backgroundPassUntil(serverA, "abandoned landed write settles via receipt",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE));
        serverA.runMainThread();
        serverA.claimService.drainReturns();

        assertThat(drainPlayerMessages(owner))
                .as("Row 6 Col 2 (landed receipt): still-open frozen window gets msg_bag_saved once")
                .containsExactly("msg_bag_saved");
        assertThat(count(owner.getInventory(), Material.EMERALD)).isZero();

        editing.close();
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isEqualTo(1);
    }

    @Test
    @DisplayName("claim state queries handle null arguments and mismatched session tokens cleanly")
    void claimStateQueriesHandleNullAndForeignTokenSafely() throws Exception {
        assertThat(serverA.claimService.holdsUnsettledWrite(null, PAGE, "tok")).isFalse();
        assertThat(serverA.claimService.holdsUnsettledWrite(ownerId(), PAGE, null)).isFalse();
        assertThat(serverA.claimService.holdsUnsettledWrite(ownerId(), PAGE, "missing")).isFalse();
        assertThat(serverA.claimService.deferPendingWriteState(ownerId(), PAGE, "missing"))
                .isEqualTo(BagEditClaimService.PendingWriteState.CLAIM_LOST);

        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        String activeToken = claim().getHolderToken();
        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .whileHangArmed(serverA::hangArmed);
        faults.add(bagsA);
        bagsA.set(StorageFaults.Mode.THROW);

        editing.pickUp(SLOT);
        SharedDatabaseServers.returnCursorToInventory(owner);
        servers.awaitStorageCallsSettled();
        assertThat(serverA.claimService.holdsUnsettledWrite(ownerId(), PAGE, activeToken)).isTrue();
        assertThat(serverA.claimService.holdsUnsettledWrite(ownerId(), PAGE, "other-token")).isFalse();
        assertThat(serverA.claimService.deferPendingWriteState(ownerId(), PAGE, "other-token"))
                .isEqualTo(BagEditClaimService.PendingWriteState.CLAIM_LOST);

        bagsA.heal();
        backgroundPassUntil(serverA, "kept write lands for cleanup",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE));
        editing.close();
    }

    @Test
    @DisplayName("P2-1 order A (RED->GREEN): commitTimeout transitions container FAILED and LANDED settles before writeGateReleased runs — writeGateFirst sends msg_bag_saved once without msg_save_failed")
    void p2_1_commitTimeoutThenLandedBeforeWriteGateReleased_writeGateFirst_sendsBagSavedNotFailed() throws Exception {
        owner.getInventory().addItem(new ItemStack(Material.EMERALD));
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        SlotContainer container = (SlotContainer) UltiRemoteBagTestHelper.getField(editing.gui, "container");
        serverA.manualPassesOnly();
        drainPlayerMessages(owner);

        java.util.concurrent.atomic.AtomicBoolean holdGuiGlobal = new java.util.concurrent.atomic.AtomicBoolean(true);
        java.util.Queue<Runnable> heldWriteGateTasks = new java.util.concurrent.ConcurrentLinkedQueue<>();
        Scheduler realScheduler = (Scheduler) UltiRemoteBagTestHelper.getField(editing.gui, "scheduler");
        UltiRemoteBagTestHelper.setField(editing.gui, "scheduler",
                gateGlobalExecute(realScheduler, holdGuiGlobal, heldWriteGateTasks));

        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .whileHangArmed(serverA::hangArmed);
        faults.add(bagsA);
        bagsA.set(StorageFaults.Mode.THROW);

        placeWithoutTickWait(editing, OTHER_SLOT, Material.EMERALD);
        BagEditClaimService.WriteStatus p2aStatus = activeStatusOf(editing);
        assertThat(p2aStatus).isNotNull();
        awaitConditionOffMainThread("P2-1 order A kept write registered before commitTimeout",
                () -> serverA.claimService.hasKeptWrite(ownerId(), PAGE));
        assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE)).isTrue();

        // Timeout fires: container moves to FAILED, while writeGateReleased(UNKNOWN) pauses in heldWriteGateTasks.
        servers.live().getScheduler().performTicks(160L);
        assertThat(container.state()).isEqualTo(ContainerState.FAILED);
        assertThat(heldWriteGateTasks).hasSize(1);

        // DB heals and LANDED settles off main thread BEFORE paused writeGateReleased executes; keptWriteSettled waits in mainThreadTasks.
        bagsA.heal();
        backgroundPassOffMainThreadUntil(serverA, "kept write lands after timeout",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE)
                        && p2aStatus.getVerdict() == BagEditClaimService.WriteVerdict.LANDED
                        && !mainThreadQueue(serverA).isEmpty());
        drainPlayerMessages(owner);

        // Arrival order A: writeGateReleased(UNKNOWN) runs FIRST, then queued keptWriteSettled runs SECOND.
        holdGuiGlobal.set(false);
        Runnable gated;
        while ((gated = heldWriteGateTasks.poll()) != null) {
            gated.run();
        }
        List<String> writeGateMsgs = drainPlayerMessages(owner);
        assertThat(writeGateMsgs)
                .as("P2-1 (writeGate first): writeGateReleased(UNKNOWN) observes LANDED and emits msg_bag_saved immediately without msg_save_failed")
                .containsExactly("msg_bag_saved");

        serverA.runMainThread();
        List<String> settledMsgs = drainPlayerMessages(owner);
        assertThat(settledMsgs)
                .as("P2-1 (writeGate first): subsequent keptWriteSettled does not duplicate msg_bag_saved or emit msg_save_failed")
                .doesNotContain("msg_save_failed", "msg_bag_saved", "msg_items_returned");
        assertThat(editing.shown(OTHER_SLOT)).isEqualTo(new ItemStack(Material.EMERALD));

        editing.close();
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isEqualTo(1);
    }

    @Test
    @DisplayName("P2-1 order B (RED->GREEN): commitTimeout transitions container FAILED and LANDED settles before writeGateReleased runs — settlementFirst sends msg_bag_saved once without msg_save_failed")
    void p2_1_commitTimeoutThenLandedBeforeWriteGateReleased_settlementFirst_sendsBagSavedNotFailed() throws Exception {
        owner.getInventory().addItem(new ItemStack(Material.EMERALD));
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        SlotContainer container = (SlotContainer) UltiRemoteBagTestHelper.getField(editing.gui, "container");
        serverA.manualPassesOnly();
        drainPlayerMessages(owner);

        java.util.concurrent.atomic.AtomicBoolean holdGuiGlobal = new java.util.concurrent.atomic.AtomicBoolean(true);
        java.util.Queue<Runnable> heldWriteGateTasks = new java.util.concurrent.ConcurrentLinkedQueue<>();
        Scheduler realScheduler = (Scheduler) UltiRemoteBagTestHelper.getField(editing.gui, "scheduler");
        UltiRemoteBagTestHelper.setField(editing.gui, "scheduler",
                gateGlobalExecute(realScheduler, holdGuiGlobal, heldWriteGateTasks));

        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .whileHangArmed(serverA::hangArmed);
        faults.add(bagsA);
        bagsA.set(StorageFaults.Mode.THROW);

        placeWithoutTickWait(editing, OTHER_SLOT, Material.EMERALD);
        BagEditClaimService.WriteStatus p2bStatus = activeStatusOf(editing);
        assertThat(p2bStatus).isNotNull();
        awaitConditionOffMainThread("P2-1 order B kept write registered before commitTimeout",
                () -> serverA.claimService.hasKeptWrite(ownerId(), PAGE));
        servers.live().getScheduler().performTicks(160L);
        assertThat(container.state()).isEqualTo(ContainerState.FAILED);
        assertThat(heldWriteGateTasks).hasSize(1);

        bagsA.heal();
        backgroundPassOffMainThreadUntil(serverA, "kept write lands after timeout",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE)
                        && p2bStatus.getVerdict() == BagEditClaimService.WriteVerdict.LANDED
                        && !mainThreadQueue(serverA).isEmpty());
        drainPlayerMessages(owner);

        // Arrival order B: keptWriteSettled(LANDED) runs FIRST while writeGateReleased(UNKNOWN) still sits queued.
        serverA.runMainThread();
        assertThat(drainPlayerMessages(owner))
                .as("P2-1 (settlement first): keptWriteSettled sends msg_bag_saved immediately")
                .containsExactly("msg_bag_saved");

        holdGuiGlobal.set(false);
        Runnable gated;
        while ((gated = heldWriteGateTasks.poll()) != null) {
            gated.run();
        }
        serverA.runMainThread();
        assertThat(drainPlayerMessages(owner))
                .as("P2-1 (settlement first): released writeGateReleased does not duplicate or report msg_save_failed")
                .doesNotContain("msg_save_failed", "msg_bag_saved");

        editing.close();
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isEqualTo(1);
    }

    @Test
    @DisplayName("P2-2 ABANDONED (RED->GREEN): claimLost on editable window before settleAbandoned with zero put-ins notifies both bag_claim_lost_read_only and msg_save_failed once")
    void p2_2_claimLostOnEditableWindowBeforeSettleAbandonedWithNoPutInsStillSendsMsgSaveFailedOnce() throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        serverA.manualPassesOnly();
        drainPlayerMessages(owner);

        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .whileHangArmed(serverA::hangArmed);
        faults.add(bagsA);
        bagsA.set(StorageFaults.Mode.THROW);

        // Take-out fails on DB -> kept(uncertain=true), empty putIns, container stays COMMITTING (window still editable).
        editing.pickUp(SLOT);
        SharedDatabaseServers.returnCursorToInventory(owner);
        awaitConditionOffMainThread("P2-2 ABANDONED: first attempt finished before observing the claim counter",
                () -> serverA.claimService.isSaveAwaitingRetry(ownerId(), PAGE));

        // External server takes over after full timeout -> hold receipt read so claimLost executes on main thread first.
        Window look = serverB.openAsAdmin(admin, ownerId(), PAGE);
        if (look.gui != null) {
            look.close();
        }
        serverB.advance(TIMEOUT_MS + 1);
        Window taken = serverB.openAsAdmin(admin, ownerId(), PAGE);
        assertThat(taken.isEdit()).isTrue();
        taken.close();

        StorageFaults claimsA = StorageFaults.install(serverA.claimService, "claims")
                .onlyMethods("getById").onlyFirstArgument(id -> !String.valueOf(id).contains(":"))
                .whileHangArmed(serverA::hangArmed);
        faults.add(claimsA);
        claimsA.set(StorageFaults.Mode.THROW);

        serverA.advance(TIMEOUT_MS / 3 + 1);
        serverA.renewOffMainThread();
        serverA.runMainThread();
        assertThat(drainPlayerMessages(owner))
                .as("P2-2 step 1: claimLost emits edit-rights notice bag_claim_lost_read_only once")
                .containsExactly("bag_claim_lost_read_only");

        // Now settleAbandoned decides write was NOT stored -> msg_save_failed must still reach player (zero putIns!).
        claimsA.heal();
        bagsA.heal();
        backgroundPassUntil(serverA, "abandoned take-out settles after claimLost",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE));
        serverA.runMainThread();
        servers.live().getScheduler().performTicks(4L);
        serverA.claimService.drainReturns();

        List<String> afterAbandoned = drainPlayerMessages(owner);
        assertThat(afterAbandoned)
                .as("P2-2 step 2: settlement outcome msg_save_failed delivered even after bag_claim_lost_read_only and with zero putIns")
                .contains("msg_save_failed")
                .doesNotContain("msg_items_returned", "bag_claim_lost_read_only", "msg_bag_saved");
        assertThat(java.util.Collections.frequency(afterAbandoned, "msg_save_failed")).isEqualTo(1);

        editing.close();
    }

    @Test
    @DisplayName("P2-2 LANDED (RED->GREEN): claimLost on editable window before settleAbandoned finds receipt LANDED notifies bag_claim_lost_read_only and msg_bag_saved once")
    void p2_2_claimLostOnEditableWindowBeforeSettleAbandonedWithReceiptLandedSendsBagSavedOnce() throws Exception {
        owner.getInventory().addItem(new ItemStack(Material.EMERALD));
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        serverA.manualPassesOnly();
        drainPlayerMessages(owner);

        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .onlyMethods("transaction", "updateIf")
                .whileHangArmed(serverA::hangArmed);
        faults.add(bagsA);
        bagsA.set(StorageFaults.Mode.COMMIT_THEN_THROW);

        placeWithoutTickWait(editing, OTHER_SLOT, Material.EMERALD);
        awaitConditionOffMainThread("P2-2 LANDED: first attempt finished before observing the claim counter",
                () -> serverA.claimService.isSaveAwaitingRetry(ownerId(), PAGE));

        Window look = serverB.openAsAdmin(admin, ownerId(), PAGE);
        if (look.gui != null) {
            look.close();
        }
        serverB.advance(TIMEOUT_MS + 1);
        Window taken = serverB.openAsAdmin(admin, ownerId(), PAGE);
        assertThat(taken.isEdit()).isTrue();
        taken.close();

        bagsA.onlyMethods();
        bagsA.set(StorageFaults.Mode.THROW);
        StorageFaults claimsA = StorageFaults.install(serverA.claimService, "claims")
                .onlyMethods("getById").onlyFirstArgument(id -> !String.valueOf(id).contains(":"))
                .whileHangArmed(serverA::hangArmed);
        faults.add(claimsA);
        claimsA.set(StorageFaults.Mode.THROW);

        serverA.advance(TIMEOUT_MS / 3 + 1);
        serverA.renewOffMainThread();
        serverA.runMainThread();
        assertThat(drainPlayerMessages(owner))
                .as("P2-2 LANDED step 1: claimLost emits bag_claim_lost_read_only once")
                .containsExactly("bag_claim_lost_read_only");

        claimsA.heal();
        bagsA.heal();
        backgroundPassUntil(serverA, "abandoned landed write settles via receipt after claimLost",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE));
        serverA.runMainThread();
        servers.live().getScheduler().performTicks(4L);
        serverA.claimService.drainReturns();

        List<String> afterLanded = drainPlayerMessages(owner);
        assertThat(afterLanded)
                .as("P2-2 LANDED step 2: receipt LANDED delivers msg_bag_saved once without msg_save_failed")
                .containsExactly("msg_bag_saved");

        editing.close();
        assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isEqualTo(1);
    }

    @Test
    @DisplayName("Matrix order parity (RED->GREEN): commitTimeout then REFUSED settles before writeGateReleased runs delivers msg_save_failed once regardless of callback order")
    void commitTimeoutThenRefusalSettledBeforeWriteGateReleasedDeliversSaveFailedOnceInBothOrders() throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        SlotContainer container = (SlotContainer) UltiRemoteBagTestHelper.getField(editing.gui, "container");
        serverA.manualPassesOnly();
        drainPlayerMessages(owner);

        java.util.concurrent.atomic.AtomicBoolean holdGuiGlobal = new java.util.concurrent.atomic.AtomicBoolean(true);
        java.util.Queue<Runnable> heldWriteGateTasks = new java.util.concurrent.ConcurrentLinkedQueue<>();
        Scheduler realScheduler = (Scheduler) UltiRemoteBagTestHelper.getField(editing.gui, "scheduler");
        UltiRemoteBagTestHelper.setField(editing.gui, "scheduler",
                gateGlobalExecute(realScheduler, holdGuiGlobal, heldWriteGateTasks));

        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .whileHangArmed(serverA::hangArmed);
        faults.add(bagsA);
        bagsA.set(StorageFaults.Mode.THROW);

        editing.pickUp(SLOT);
        SharedDatabaseServers.returnCursorToInventory(owner);
        BagEditClaimService.WriteStatus parityAStatus = activeStatusOf(editing);
        assertThat(parityAStatus).isNotNull();
        awaitConditionOffMainThread("REFUSED parity A kept write registered",
                () -> serverA.claimService.hasKeptWrite(ownerId(), PAGE));
        servers.live().getScheduler().performTicks(160L);
        assertThat(container.state()).isEqualTo(ContainerState.FAILED);
        assertThat(heldWriteGateTasks).hasSize(1);

        servers.writePageElsewhere(ownerId(), PAGE, pageWith(OTHER_SLOT, new ItemStack(Material.GOLD_INGOT)));
        bagsA.heal();
        backgroundPassOffMainThreadUntil(serverA, "refused write settles after timeout",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE)
                        && parityAStatus.getVerdict() == BagEditClaimService.WriteVerdict.REFUSED
                        && !mainThreadQueue(serverA).isEmpty());
        drainPlayerMessages(owner);

        // settlementFirst BEFORE paused writeGateReleased(UNKNOWN): emits msg_save_failed once immediately, then writeGate ignores dup.
        serverA.runMainThread();
        assertThat(drainPlayerMessages(owner))
                .as("REFUSED settlementFirst sends msg_save_failed immediately")
                .containsExactly("msg_save_failed");

        holdGuiGlobal.set(false);
        Runnable gated;
        while ((gated = heldWriteGateTasks.poll()) != null) {
            gated.run();
        }
        serverA.runMainThread();
        assertThat(drainPlayerMessages(owner))
                .as("released writeGateReleased does not send a second msg_save_failed")
                .doesNotContain("msg_save_failed");

        editing.close();
        assertThat(count(owner.getInventory(), Material.DIAMOND)).isEqualTo(1);
    }

    @Test
    @DisplayName("Matrix order parity B (RED->GREEN): commitTimeout then REFUSED settles before writeGateReleased runs — writeGateFirst delivers msg_save_failed once")
    void commitTimeoutThenRefusalSettledBeforeWriteGateReleased_writeGateFirst_deliversSaveFailedOnce() throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        SlotContainer container = (SlotContainer) UltiRemoteBagTestHelper.getField(editing.gui, "container");
        serverA.manualPassesOnly();
        drainPlayerMessages(owner);

        java.util.concurrent.atomic.AtomicBoolean holdGuiGlobal = new java.util.concurrent.atomic.AtomicBoolean(true);
        java.util.Queue<Runnable> heldWriteGateTasks = new java.util.concurrent.ConcurrentLinkedQueue<>();
        Scheduler realScheduler = (Scheduler) UltiRemoteBagTestHelper.getField(editing.gui, "scheduler");
        UltiRemoteBagTestHelper.setField(editing.gui, "scheduler",
                gateGlobalExecute(realScheduler, holdGuiGlobal, heldWriteGateTasks));

        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .whileHangArmed(serverA::hangArmed);
        faults.add(bagsA);
        bagsA.set(StorageFaults.Mode.THROW);

        editing.pickUp(SLOT);
        SharedDatabaseServers.returnCursorToInventory(owner);
        BagEditClaimService.WriteStatus parityBStatus = activeStatusOf(editing);
        assertThat(parityBStatus).isNotNull();
        awaitConditionOffMainThread("REFUSED parity B kept write registered",
                () -> serverA.claimService.hasKeptWrite(ownerId(), PAGE));
        servers.live().getScheduler().performTicks(160L);
        assertThat(container.state()).isEqualTo(ContainerState.FAILED);
        assertThat(heldWriteGateTasks).hasSize(1);

        servers.writePageElsewhere(ownerId(), PAGE, pageWith(OTHER_SLOT, new ItemStack(Material.GOLD_INGOT)));
        bagsA.heal();
        backgroundPassOffMainThreadUntil(serverA, "refused write settles after timeout",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE)
                        && parityBStatus.getVerdict() == BagEditClaimService.WriteVerdict.REFUSED
                        && !mainThreadQueue(serverA).isEmpty());
        drainPlayerMessages(owner);

        // writeGateFirst BEFORE queued keptWriteSettled: emits msg_save_failed once immediately, then keptWriteSettled ignores dup.
        holdGuiGlobal.set(false);
        Runnable gated;
        while ((gated = heldWriteGateTasks.poll()) != null) {
            gated.run();
        }
        assertThat(drainPlayerMessages(owner))
                .as("REFUSED writeGateFirst sends msg_save_failed immediately")
                .containsExactly("msg_save_failed");

        serverA.runMainThread();
        assertThat(drainPlayerMessages(owner))
                .as("subsequent keptWriteSettled does not send a second msg_save_failed")
                .doesNotContain("msg_save_failed");

        editing.close();
        assertThat(count(owner.getInventory(), Material.DIAMOND)).isEqualTo(1);
    }

    @Test
    @DisplayName("P3-1 NPE guard (RED->GREEN): deferPendingWriteState with held claim, no kept write, and null token does not throw NPE")
    void deferPendingWriteStateWithHeldClaimNoKeptWriteAndNullTokenDoesNotThrowNpe() {
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        assertThat(serverA.claimService.hasKeptWrite(ownerId(), PAGE)).isFalse();

        assertThat(serverA.claimService.deferPendingWriteState(ownerId(), PAGE, null))
                .isEqualTo(BagEditClaimService.PendingWriteState.ALREADY_LANDED);

        editing.close();
    }

    @Test
    @DisplayName("Single verdict invariant: WriteStatus tracks PENDING -> LANDED/REFUSED/ABANDONED + putInsReturned accurately and cannot mutate once resolved")
    void writeStatusTracksTerminalVerdictsAndPutInsReturnedOnce() throws Exception {
        // 1. Missing claim at write start -> ABANDONED with putInsReturned=true when items added.
        BagEditClaimService.UiWrite missingWrite = serverA.claimService.submitUiWrite(
                owner.getUniqueId(), ownerId(), PAGE,
                pageWith(OTHER_SLOT, new ItemStack(Material.EMERALD)),
                serverA.bagService.serializePage(pageWith(OTHER_SLOT, new ItemStack(Material.EMERALD))),
                serverA.bagService.readPage(ownerId(), PAGE),
                "missing-claim-token");
        assertThat(missingWrite.getStatus().getVerdict()).isEqualTo(BagEditClaimService.WriteVerdict.ABANDONED);
        assertThat(missingWrite.getStatus().isResolved()).isTrue();
        assertThat(missingWrite.getStatus().isPutInsReturned()).isTrue();
        assertThat(missingWrite.getStage().toCompletableFuture().get().written()).isFalse();
        serverA.claimService.drainReturns();

        // 2. Active window write -> PENDING while hanging, then LANDED with putInsReturned=false.
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        serverA.manualPassesOnly();
        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .whileHangArmed(serverA::hangArmed);
        faults.add(bagsA);
        bagsA.set(StorageFaults.Mode.THROW);

        editing.pickUp(SLOT);
        SharedDatabaseServers.returnCursorToInventory(owner);
        awaitConditionOffMainThread("WriteStatus test kept write registered",
                () -> serverA.claimService.hasKeptWrite(ownerId(), PAGE));
        BagEditClaimService.WriteStatus status = (BagEditClaimService.WriteStatus)
                UltiRemoteBagTestHelper.getField(editing.gui, "activeWriteStatus");
        assertThat(status).isNotNull();
        assertThat(status.getVerdict()).isEqualTo(BagEditClaimService.WriteVerdict.PENDING);
        assertThat(status.isResolved()).isFalse();

        // 3. Refusal with zero put-ins -> REFUSED + putInsReturned=false.
        servers.writePageElsewhere(ownerId(), PAGE, pageWith(OTHER_SLOT, new ItemStack(Material.GOLD_INGOT)));
        bagsA.heal();
        backgroundPassOffMainThreadUntil(serverA, "refused write settles",
                () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE)
                        && status.getVerdict() == BagEditClaimService.WriteVerdict.REFUSED);
        assertThat(status.getVerdict()).isEqualTo(BagEditClaimService.WriteVerdict.REFUSED);
        assertThat(status.isPutInsReturned()).isFalse();

        editing.close();
    }

    @ParameterizedTest(name = "consumer={0}")
    @ValueSource(strings = {"bagSave", "toolbarSave", "closeWait"})
    @DisplayName("P2-1 (RED->GREEN): commitTimeout while write lands between checks never fails on /bag save, toolbar Save, or close wait")
    void p2_1_commitTimeoutWhileWriteLandsBetweenChecksNeverFailsAcrossBagSaveToolbarAndClose(String consumer)
            throws Exception {
        // Check each interactive consumer independently: /bag save, toolbar Save, and close wait (awaitContainerEnd).
        servers.writePageElsewhere(ownerId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        owner.getInventory().clear();
        owner.getInventory().addItem(new ItemStack(Material.EMERALD));

        BagEditClaimService realClaims = serverA.claimService;
        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .onlyMethods("updateIf");
        faults.add(bagsA);
        try {
            // Window opens with generous 5000ms deadline -> container commitTimeout = 7000ms (140 ticks).
            // Opening also initializes realClaims.storage so the spy shares the tracked executor.
            Window editing = serverA.openAsOwner(owner, PAGE);
            assertThat(editing.isEdit()).as(consumer + ": owner edits").isTrue();
            serverA.manualPassesOnly();
            BagEditClaimService spiedClaims = org.mockito.Mockito.spy(realClaims);
            UltiRemoteBagTestHelper.setField(serverA.lockService, "claimService", spiedClaims);
            UltiRemoteBagTestHelper.setFieldIfPresent(spiedClaims, "callDeadlineMillis", 10_000L);
            drainPlayerMessages(owner);

            bagsA.set(StorageFaults.Mode.HANG);
            placeWithoutTickWait(editing, OTHER_SLOT, Material.EMERALD);
            BagEditClaimService.WriteStatus writeStatus = activeStatusOf(editing);
            java.util.concurrent.CompletableFuture<?> inFlight = inFlightCommitOf(editing);
            assertThat(writeStatus).isNotNull();
            assertThat(inFlight).isNotNull();
            // Advance 6000ms (120 ticks) so commitTimeout (~7000ms) will fire BEFORE awaitStageWithin's 2000ms timer.
            servers.live().getScheduler().performTicks(120L);

            if ("bagSave".equals(consumer)) {
                serverA.command().saveBag(owner);
            } else if ("toolbarSave".equals(consumer)) {
                clickWithoutTickWait(editing, SharedDatabaseServers.TOOLBAR_SAVE_SLOT);
            } else {
                owner.closeInventory();
            }

            // Deterministically simulate DB landing right between status.isResolved() and hasKeptWrite().
            java.util.concurrent.atomic.AtomicInteger hasKeptCalls = new java.util.concurrent.atomic.AtomicInteger();
            java.util.concurrent.atomic.AtomicReference<Throwable> hookError = new java.util.concurrent.atomic.AtomicReference<>();
            org.mockito.Mockito.doAnswer(invocation -> {
                hasKeptCalls.incrementAndGet();
                try {
                    bagsA.heal();
                    awaitConditionOffMainThread(consumer + ": settle inside hasKeptWrite hook", () -> {
                        if (realClaims.isSaveAwaitingRetry(ownerId(), PAGE)) {
                            try {
                                serverA.renewOffMainThread();
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                return false;
                            }
                        }
                        return writeStatus.getVerdict() == BagEditClaimService.WriteVerdict.LANDED
                                && !realClaims.hasKeptWrite(ownerId(), PAGE);
                    });
                    Object keptNow = invocation.callRealMethod();
                    if (!Boolean.FALSE.equals(keptNow)) {
                        throw new AssertionError(consumer + ": expected Kept=false inside hasKeptWrite hook, got " + keptNow);
                    }
                    return keptNow;
                } catch (Throwable t) {
                    hookError.compareAndSet(null, t);
                    throw t;
                }
            }).when(spiedClaims).hasKeptWrite(ownerId(), PAGE);

            // Advance past commitTimeout (30 more ticks -> total 7500ms > 7000ms) before 2s WAIT_FOR_WRITE_MILLIS.
            servers.live().getScheduler().performTicks(30L);
            if (hookError.get() != null) {
                throw new AssertionError("hasKeptWrite hook failed", hookError.get());
            }
            if ("bagSave".equals(consumer)) {
                assertThat(drainPlayerMessages(owner))
                        .filteredOn(message -> !message.equals("bag_storage_trouble_read_only"))
                        .containsExactly("msg_save_pending");
            }
            bagsA.heal();
            awaitConditionThenFlushRenewer(serverA, consumer + ": healed write settles LANDED with zero kept", () -> {
                if (realClaims.isSaveAwaitingRetry(ownerId(), PAGE)) {
                    try {
                        serverA.advance(TIMEOUT_MS / 3 + 1);
                        serverA.renewOffMainThread();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return false;
                    }
                }
                return writeStatus.getVerdict() == BagEditClaimService.WriteVerdict.LANDED
                        && !serverA.claimService.hasKeptWrite(ownerId(), PAGE);
            });
            servers.live().getScheduler().performTicks(4L);
            serverA.runMainThread();

            List<String> msgs = drainPlayerMessages(owner);
            assertThat(hasKeptCalls.get())
                    .as(consumer + ": fixed path consults WriteStatus verdict directly without hasKeptWrite fallback")
                    .isZero();
            assertThat(msgs)
                    .as(consumer + ": landed write must never report msg_save_failed (saw " + msgs + ")")
                    .doesNotContain("msg_save_failed");
            if ("bagSave".equals(consumer)) {
                assertThat(msgs)
                        .as("bagSave: reports save confirmation without failure")
                        .containsAnyOf("bag_saved_manually", "msg_bag_saved");
                editing.close();
            } else if ("toolbarSave".equals(consumer)) {
                assertThat(msgs).as("toolbarSave: confirms saved when landed").contains("msg_bag_saved");
                editing.close();
            }
            assertThat(servers.total(Material.EMERALD, ownerId(), owner))
                    .as(consumer + ": emerald conserved (1 -> 1)").isEqualTo(1);
        } finally {
            bagsA.heal();
            UltiRemoteBagTestHelper.setField(serverA.lockService, "claimService", realClaims);
            serverA.healthyCallsGetAGenerousDeadline();
        }
    }

    @ParameterizedTest(name = "delayedPastTwoSeconds={0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("P2-2 (RED->GREEN): clicking toolbar Save then closing window before write settles still delivers msg_bag_saved when online without refreshing closed window")
    void p2_2_toolbarSaveThenCloseBeforeWriteLandsStillDeliversBagSavedWithoutRefreshing(boolean delayedPastTwoSeconds)
            throws Exception {
        // Case false: < 2s commit settles after close; Case true: > 2s kept retry settles after close.
        servers.writePageElsewhere(ownerId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        owner.getInventory().clear();
        owner.getInventory().addItem(new ItemStack(Material.EMERALD));

        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        serverA.manualPassesOnly();
        drainPlayerMessages(owner);

        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .onlyMethods("updateIf");
        faults.add(bagsA);
        try {
            bagsA.set(delayedPastTwoSeconds ? StorageFaults.Mode.THROW : StorageFaults.Mode.HANG);
            placeWithoutTickWait(editing, OTHER_SLOT, Material.EMERALD);
            BagEditClaimService.WriteStatus p22Status = activeStatusOf(editing);
            java.util.concurrent.CompletableFuture<?> p22InFlight = inFlightCommitOf(editing);
            assertThat(p22Status).isNotNull();
            assertThat(p22InFlight).isNotNull();
            if (delayedPastTwoSeconds) {
                awaitConditionOffMainThread("delayed >2s Save write kept and awaiting retry",
                        () -> serverA.claimService.isSaveAwaitingRetry(ownerId(), PAGE));
            }
            clickWithoutTickWait(editing, SharedDatabaseServers.TOOLBAR_SAVE_SLOT);
            // Let the framework's UI pump deliver the toolbar Save click before closing the window.
            servers.live().getScheduler().performTicks(1L);
            owner.closeInventory();
            servers.live().getScheduler().performTicks(delayedPastTwoSeconds ? 45L : 1L);
            serverA.runMainThread();

            bagsA.heal();
            if (delayedPastTwoSeconds) {
                backgroundPassOffMainThreadUntil(serverA, "delayed kept retry lands after close",
                        () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE)
                                && p22Status.getVerdict() == BagEditClaimService.WriteVerdict.LANDED
                                && !mainThreadQueue(serverA).isEmpty());
                serverA.runMainThread();
            } else {
                awaitConditionThenFlushRenewer(serverA, "fast <2s Save write resolves LANDED",
                        () -> p22Status.getVerdict() == BagEditClaimService.WriteVerdict.LANDED);
                awaitTicksUntil("fast <2s Save commit stage finishes after heal", p22InFlight::isDone);
                servers.live().getScheduler().performTicks(2L);
                serverA.runMainThread();
            }

            List<String> msgs = drainPlayerMessages(owner);
            assertThat(msgs)
                    .as((delayedPastTwoSeconds ? "delayed >2s" : "fast <2s")
                            + " Save before close must still deliver msg_bag_saved while online")
                    .contains("msg_bag_saved")
                    .doesNotContain("msg_save_failed");
            assertThat(java.util.Collections.frequency(msgs, "msg_bag_saved")).isEqualTo(1);
            assertThat(com.ultikits.plugins.remotebag.gui.RemoteBagContentGUI.isPageOpenBy(
                    ownerId(), PAGE, owner.getUniqueId())).isFalse();
            assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isEqualTo(1);
        } finally {
            bagsA.heal();
        }
    }

    @Test
    @DisplayName("P2-2 control (GREEN): closing dirty window without clicking Save stays silent when delayed kept write lands after close")
    void p2_2_closeWithoutSaveDoesNotEmitBagSavedWhenDelayedWriteLandsAfterClose() throws Exception {
        servers.writePageElsewhere(ownerId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        owner.getInventory().clear();
        owner.getInventory().addItem(new ItemStack(Material.EMERALD));

        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        serverA.manualPassesOnly();
        drainPlayerMessages(owner);

        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .onlyMethods("updateIf").whileHangArmed(serverA::hangArmed);
        faults.add(bagsA);
        try {
            bagsA.set(StorageFaults.Mode.THROW);
            placeWithoutTickWait(editing, OTHER_SLOT, Material.EMERALD);
            BagEditClaimService.WriteStatus controlStatus = activeStatusOf(editing);
            assertThat(controlStatus).isNotNull();
            awaitConditionOffMainThread("unrequested close write kept and awaiting retry",
                    () -> serverA.claimService.isSaveAwaitingRetry(ownerId(), PAGE));
            owner.closeInventory();
            servers.live().getScheduler().performTicks(45L);
            serverA.runMainThread();
            drainPlayerMessages(owner);

            bagsA.heal();
            backgroundPassOffMainThreadUntil(serverA, "unrequested close kept retry lands",
                    () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE)
                            && controlStatus.getVerdict() == BagEditClaimService.WriteVerdict.LANDED
                            && !mainThreadQueue(serverA).isEmpty());
            serverA.runMainThread();

            List<String> afterLanded = drainPlayerMessages(owner);
            assertThat(afterLanded)
                    .as("normal close without Save must stay silent when delayed kept write lands")
                    .doesNotContain("msg_bag_saved", "msg_save_failed");
            assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isEqualTo(1);
        } finally {
            bagsA.heal();
        }
    }

    @Test
    @DisplayName("P3 (RED->GREEN): /bag save replying msg_save_pending due to another pending page does not suppress toolbar msg_bag_saved on current page")
    void p3_concurrentBagSaveWithAnotherPagePendingDoesNotSwallowToolbarBagSaved() throws Exception {
        int otherPage = 2;
        serverA.manualPassesOnly();
        servers.seedPage(ownerId(), otherPage, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        assertThat(serverA.claimService.claim(ownerId(), otherPage, owner.getUniqueId()))
                .isEqualTo(Outcome.CLAIMED);
        String otherToken = serverA.claimService.tokenOf(ownerId(), otherPage);
        assertThat(serverA.claimService.keepWindowWithStatus(
                owner.getUniqueId(), ownerId(), otherPage,
                new ItemStack[SharedDatabaseServers.PAGE_SIZE],
                serverA.bagService.readPage(ownerId(), otherPage), otherToken)).isNotNull();
        assertThat(serverA.lockService.hasSavePending(ownerId())).isTrue();

        owner.getInventory().addItem(new ItemStack(Material.EMERALD));
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        drainPlayerMessages(owner);

        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .onlyMethods("updateIf");
        faults.add(bagsA);
        try {
            bagsA.set(StorageFaults.Mode.HANG);
            placeWithoutTickWait(editing, OTHER_SLOT, Material.EMERALD);
            BagEditClaimService.WriteStatus p3Status = activeStatusOf(editing);
            assertThat(p3Status).isNotNull();
            clickWithoutTickWait(editing, SharedDatabaseServers.TOOLBAR_SAVE_SLOT);

            // Page 1 lands cleanly while inFlightCommit ticks haven't run yet; page 2 remains pending.
            bagsA.heal();
            awaitConditionThenFlushRenewer(serverA, "P3 page 1 resolves LANDED while page 2 stays pending",
                    () -> p3Status.getVerdict() == BagEditClaimService.WriteVerdict.LANDED);
            serverA.command().saveBag(owner);
            awaitTicksUntil("P3 page 1 write gate finishes", () -> editing.gui.isWriteSettled());
            servers.live().getScheduler().performTicks(2L);
            serverA.runMainThread();

            List<String> msgs = drainPlayerMessages(owner);
            assertThat(msgs)
                    .as("/bag save answers msg_save_pending for whole bag while toolbar Save still confirms msg_bag_saved for current page")
                    .contains("msg_save_pending", "msg_bag_saved")
                    .doesNotContain("bag_saved_manually", "msg_save_failed");
            editing.close();
        } finally {
            bagsA.heal();
            backgroundPassUntil(serverA, "clean up kept page 2",
                    () -> !serverA.claimService.hasKeptWrite(ownerId(), otherPage));
            serverA.claimService.release(ownerId(), otherPage, otherToken);
        }
    }

    @Test
    @DisplayName("P2-2 refusal: clicking toolbar Save then closing before delayed refusal still delivers msg_save_failed once when online")
    void p2_2_toolbarSaveThenCloseBeforeRefusalStillDeliversSaveFailedWithoutRefreshing() throws Exception {
        servers.writePageElsewhere(ownerId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        owner.getInventory().clear();
        owner.getInventory().addItem(new ItemStack(Material.EMERALD));

        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        serverA.manualPassesOnly();
        drainPlayerMessages(owner);

        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .onlyMethods("updateIf").whileHangArmed(serverA::hangArmed);
        faults.add(bagsA);
        try {
            bagsA.set(StorageFaults.Mode.THROW);
            placeWithoutTickWait(editing, OTHER_SLOT, Material.EMERALD);
            BagEditClaimService.WriteStatus refusalCloseStatus = activeStatusOf(editing);
            assertThat(refusalCloseStatus).isNotNull();
            awaitConditionOffMainThread("P2-2 refusal write kept and awaiting retry",
                    () -> serverA.claimService.isSaveAwaitingRetry(ownerId(), PAGE));
            clickWithoutTickWait(editing, SharedDatabaseServers.TOOLBAR_SAVE_SLOT);
            servers.live().getScheduler().performTicks(1L);
            owner.closeInventory();
            servers.live().getScheduler().performTicks(45L);
            serverA.runMainThread();
            drainPlayerMessages(owner);

            // Another server modifies the page cleanly while serverA's kept write retries, forcing REFUSED settlement.
            servers.writePageElsewhere(ownerId(), PAGE, pageWith(SLOT, new ItemStack(Material.DIAMOND)));
            bagsA.heal();
            backgroundPassOffMainThreadUntil(serverA, "delayed kept retry refused after close",
                    () -> !serverA.claimService.hasKeptWrite(ownerId(), PAGE)
                            && refusalCloseStatus.getVerdict() == BagEditClaimService.WriteVerdict.REFUSED
                            && !mainThreadQueue(serverA).isEmpty());
            serverA.claimService.drainReturns();
            servers.live().getScheduler().performTicks(4L);
            serverA.runMainThread();

            List<String> afterRefusal = drainPlayerMessages(owner);
            assertThat(afterRefusal)
                    .as("Save requested before close still delivers msg_save_failed once after refusal settles")
                    .contains("msg_save_failed")
                    .doesNotContain("msg_bag_saved");
            assertThat(java.util.Collections.frequency(afterRefusal, "msg_save_failed")).isEqualTo(1);
            assertThat(com.ultikits.plugins.remotebag.gui.RemoteBagContentGUI.isPageOpenBy(
                    ownerId(), PAGE, owner.getUniqueId())).isFalse();
            assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isEqualTo(1);
        } finally {
            bagsA.heal();
        }
    }

    @Test
    @DisplayName("P3 symmetric: toolbar Save reporting msg_bag_saved first does not suppress /bag save bag_saved_manually reply")
    void p3_toolbarBagSavedFirstDoesNotSwallowBagSaveReply() throws Exception {
        owner.getInventory().addItem(new ItemStack(Material.EMERALD));
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        drainPlayerMessages(owner);

        // Hold writeGateReleased so activeWriteStatus (LANDED) remains attached on window after toolbar Save answers.
        java.util.concurrent.atomic.AtomicBoolean holdGuiGlobal = new java.util.concurrent.atomic.AtomicBoolean(true);
        java.util.Queue<Runnable> held = new java.util.concurrent.ConcurrentLinkedQueue<>();
        Scheduler realScheduler = (Scheduler) UltiRemoteBagTestHelper.getField(editing.gui, "scheduler");
        UltiRemoteBagTestHelper.setField(editing.gui, "scheduler", gateGlobalExecute(realScheduler, holdGuiGlobal, held));

        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .onlyMethods("updateIf");
        faults.add(bagsA);
        try {
            bagsA.set(StorageFaults.Mode.HANG);
            placeWithoutTickWait(editing, OTHER_SLOT, Material.EMERALD);
            BagEditClaimService.WriteStatus symStatus = activeStatusOf(editing);
            assertThat(symStatus).isNotNull();
            clickWithoutTickWait(editing, SharedDatabaseServers.TOOLBAR_SAVE_SLOT);
            servers.live().getScheduler().performTicks(1L);

            bagsA.heal();
            awaitConditionThenFlushRenewer(serverA, "P3 symmetric write settles LANDED",
                    () -> symStatus.getVerdict() == BagEditClaimService.WriteVerdict.LANDED);
            // Pump finishCommit so saveButtonClicked's awaitStageWithin delivers msg_bag_saved synchronously while
            // writeGateReleased (clearing activeWriteStatus) stays paused in held.
            awaitTicksUntil("P3 symmetric finishCommit queues writeGateReleased into held", () -> !held.isEmpty());
            assertThat(held).hasSize(1);
            List<String> toolbarMsgs = drainPlayerMessages(owner);
            assertThat(toolbarMsgs).containsExactly("msg_bag_saved");

            // activeWriteStatus still has the SAME writeId (already in reportedOutcomeWriteIds); /bag save must still answer.
            serverA.command().saveBag(owner);
            List<String> commandMsgs = drainPlayerMessages(owner);
            assertThat(commandMsgs)
                    .as("/bag save still confirms bag_saved_manually for the same writeId after toolbar Save reported msg_bag_saved")
                    .containsExactly("bag_saved_manually");

            holdGuiGlobal.set(false);
            Runnable release;
            while ((release = held.poll()) != null) {
                release.run();
            }
            servers.live().getScheduler().performTicks(4L);
            serverA.runMainThread();
            editing.close();
        } finally {
            holdGuiGlobal.set(false);
            bagsA.heal();
        }
    }

    @ParameterizedTest(name = "order={0}")
    @ValueSource(strings = {"commandFirst", "windowFirst"})
    @DisplayName("P2 (RED->GREEN): /bag save observing pending write later REFUSED with put-in reports msg_save_failed and msg_items_returned once")
    void p2_bagSaveWhilePendingWhenWriteRefusedDeliversSaveFailedOnce(String order) throws Exception {
        servers.writePageElsewhere(ownerId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        owner.getInventory().clear();
        owner.getInventory().addItem(new ItemStack(Material.EMERALD));

        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).isTrue();
        serverA.runMainThread();
        drainPlayerMessages(owner);

        // Bump stored page with distinct contents concurrently so updateIf refuses with net put-in [EMERALD].
        servers.writePageElsewhere(ownerId(), PAGE, pageWith(SLOT, new ItemStack(Material.DIAMOND)));

        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .onlyMethods("updateIf");
        faults.add(bagsA);
        try {
            bagsA.set(StorageFaults.Mode.HANG);
            placeWithoutTickWait(editing, OTHER_SLOT, Material.EMERALD);
            BagEditClaimService.WriteStatus writeStatus = activeStatusOf(editing);
            java.util.concurrent.CompletableFuture<?> inFlight = inFlightCommitOf(editing);
            assertThat(writeStatus).isNotNull();
            assertThat(inFlight).isNotNull();
            serverA.command().saveBag(owner);

            bagsA.heal();
            // Do not advance either callback group until REFUSED settlement, refund submission,
            // and keptWriteSettled main-thread queueing are all durably observable.
            awaitConditionThenFlushRenewer(serverA,
                    order + ": write resolves REFUSED, kept clears, and settlement finishes",
                    () -> writeStatus.getVerdict() == BagEditClaimService.WriteVerdict.REFUSED
                            && writeStatus.isPutInsReturned()
                            && !serverA.claimService.hasKeptWrite(ownerId(), PAGE));
            assertThat(mainThreadQueue(serverA))
                    .as(order + ": keptWriteSettled is queued on server main thread after REFUSED").isNotEmpty();

            if ("windowFirst".equals(order)) {
                serverA.runMainThread();
                assertThat(inFlight.isDone())
                        .as("windowFirst: /bag save callback still pending before scheduler ticks run").isFalse();
                awaitTicksUntil("windowFirst: finishCommit completes /bag save callback", inFlight::isDone);
                servers.live().getScheduler().performTicks(2L);
            } else {
                awaitTicksUntil("commandFirst: finishCommit completes /bag save callback", inFlight::isDone);
                servers.live().getScheduler().performTicks(2L);
                assertThat(mainThreadQueue(serverA))
                        .as("commandFirst: queued keptWriteSettled still pending before runMainThread").isNotEmpty();
                serverA.runMainThread();
            }
            serverA.claimService.drainReturns();
            servers.live().getScheduler().performTicks(2L);
            serverA.runMainThread();

            List<String> msgs = drainPlayerMessages(owner);
            assertThat(java.util.Collections.frequency(msgs, "msg_save_failed"))
                    .as(order + ": msg_save_failed must be delivered exactly once across command and window (saw " + msgs + ")")
                    .isEqualTo(1);
            assertThat(java.util.Collections.frequency(msgs, "msg_items_returned"))
                    .as(order + ": put-in EMERALD must be refunded once (saw " + msgs + ")")
                    .isEqualTo(1);
            assertThat(msgs).doesNotContain("msg_bag_saved", "bag_saved_manually");
            editing.close();
            assertThat(servers.total(Material.EMERALD, ownerId(), owner)).isEqualTo(1);
        } finally {
            bagsA.heal();
        }
    }

    private static BagEditClaimService.WriteStatus activeStatusOf(Window window) {
        try {
            return (BagEditClaimService.WriteStatus)
                    UltiRemoteBagTestHelper.getField(window.gui, "activeWriteStatus");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static java.util.concurrent.CompletableFuture<?> inFlightCommitOf(Window window) {
        try {
            return (java.util.concurrent.CompletableFuture<?>)
                    UltiRemoteBagTestHelper.getField(window.gui, "inFlightCommit");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static java.util.Queue<Runnable> mainThreadQueue(Server server) {
        try {
            return (java.util.Queue<Runnable>)
                    UltiRemoteBagTestHelper.getField(server, "mainThreadTasks");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void awaitConditionThenFlushRenewer(Server server, String what,
                                                       java.util.function.BooleanSupplier condition) {
        awaitConditionOffMainThread(what, condition);
        try {
            java.util.concurrent.ScheduledExecutorService renewer =
                    (java.util.concurrent.ScheduledExecutorService) UltiRemoteBagTestHelper.getField(
                            server.claimService, "renewer");
            if (renewer != null && !renewer.isShutdown()) {
                renewer.submit(() -> {}).get(10L, java.util.concurrent.TimeUnit.SECONDS);
            }
        } catch (Exception e) {
            throw new IllegalStateException("renewer barrier failed while awaiting: " + what, e);
        }
    }

    private static void awaitConditionOffMainThread(String what, java.util.function.BooleanSupplier condition) {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10L);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            java.util.concurrent.locks.LockSupport.parkNanos(500_000L);
        }
        assertThat(condition.getAsBoolean()).as(what).isTrue();
    }

    private void awaitTicksUntil(String what, java.util.function.BooleanSupplier condition) {
        for (int tick = 0; tick < 40 && !condition.getAsBoolean(); tick++) {
            servers.live().getScheduler().performTicks(1L);
        }
        assertThat(condition.getAsBoolean()).as(what).isTrue();
    }

    private void awaitRenewerSettlement(Server server) throws Exception {
        servers.awaitStorageCallsSettled();
        java.util.concurrent.ScheduledExecutorService renewer =
                (java.util.concurrent.ScheduledExecutorService) UltiRemoteBagTestHelper.getField(server.claimService, "renewer");
        if (renewer != null && !renewer.isShutdown()) {
            renewer.submit(() -> {}).get(5L, java.util.concurrent.TimeUnit.SECONDS);
        }
    }

    private static void placeWithoutTickWait(Window window, int slot, Material material) {
        window.viewer.getInventory().removeItem(new ItemStack(material));
        window.viewer.setItemOnCursor(new ItemStack(material));
        org.bukkit.inventory.InventoryView view = window.view();
        org.bukkit.event.inventory.InventoryType.SlotType slotType = slot < view.getTopInventory().getSize()
                ? org.bukkit.event.inventory.InventoryType.SlotType.CONTAINER
                : org.bukkit.event.inventory.InventoryType.SlotType.QUICKBAR;
        org.bukkit.event.inventory.InventoryClickEvent event = new org.bukkit.event.inventory.InventoryClickEvent(
                view, slotType, slot,
                org.bukkit.event.inventory.ClickType.LEFT,
                org.bukkit.event.inventory.InventoryAction.PLACE_ALL);
        org.bukkit.Bukkit.getPluginManager().callEvent(event);
    }

    private static void clickWithoutTickWait(Window window, int slot) {
        org.bukkit.inventory.InventoryView view = window.view();
        org.bukkit.event.inventory.InventoryType.SlotType slotType = slot < view.getTopInventory().getSize()
                ? org.bukkit.event.inventory.InventoryType.SlotType.CONTAINER
                : org.bukkit.event.inventory.InventoryType.SlotType.QUICKBAR;
        org.bukkit.event.inventory.InventoryClickEvent event = new org.bukkit.event.inventory.InventoryClickEvent(
                view, slotType, slot,
                org.bukkit.event.inventory.ClickType.LEFT,
                org.bukkit.event.inventory.InventoryAction.PICKUP_ALL);
        org.bukkit.Bukkit.getPluginManager().callEvent(event);
    }

    private static List<String> drainPlayerMessages(PlayerMock player) {
        List<String> all = new java.util.ArrayList<>();
        String next;
        while ((next = player.nextMessage()) != null) {
            all.add(org.bukkit.ChatColor.stripColor(next));
        }
        return all;
    }

    private static Scheduler gateGlobalExecute(Scheduler delegate, java.util.concurrent.atomic.AtomicBoolean hold,
                                               java.util.Queue<Runnable> held) {
        TaskContext realGlobal = delegate.global();
        TaskContext gatedGlobal = new TaskContext() {
            @Override
            public TaskHandle run(Runnable task) {
                return realGlobal.run(task);
            }

            @Override
            public TaskHandle runLater(java.time.Duration delay, Runnable task) {
                return realGlobal.runLater(delay, task);
            }

            @Override
            public TaskHandle runRepeating(java.time.Duration delay, java.time.Duration period,
                                           java.util.function.Consumer<? super TaskHandle> task) {
                return realGlobal.runRepeating(delay, period, task);
            }

            @Override
            public <T> java.util.concurrent.CompletableFuture<T> supply(java.util.function.Supplier<? extends T> task) {
                return realGlobal.supply(task);
            }

            @Override
            public boolean isCurrentThread() {
                return realGlobal.isCurrentThread();
            }

            @Override
            public void execute(Runnable command) {
                if (hold.get()) {
                    held.add(command);
                } else {
                    realGlobal.execute(command);
                }
            }
        };
        return new Scheduler() {
            @Override
            public String owner() {
                return delegate.owner();
            }

            @Override
            public TaskContext global() {
                return gatedGlobal;
            }

            @Override
            public TaskContext region(org.bukkit.Location location) {
                return delegate.region(location);
            }

            @Override
            public TaskContext region(org.bukkit.World world, int chunkX, int chunkZ) {
                return delegate.region(world, chunkX, chunkZ);
            }

            @Override
            public TaskContext entity(org.bukkit.entity.Entity entity) {
                return delegate.entity(entity);
            }

            @Override
            public TaskContext async() {
                return delegate.async();
            }
        };
    }
}

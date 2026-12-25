package com.ultikits.plugins.remotebag.commands;

import com.ultikits.plugins.remotebag.UltiRemoteBag;
import com.ultikits.plugins.remotebag.gui.RemoteBagContentGUI;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.FrameworkLive;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.Server;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.Window;
import com.ultikits.plugins.remotebag.testsupport.StorageFaults;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.ui.UiService;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.count;
import static com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.pageWith;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code /bag save} against a content page that is still open (UltiRemoteBag#22), on 7.x
 * write-on-change semantics.
 *
 * <p>6.x's {@code /bag save} had a page copy to flush; 7.x has none -- every change reached the
 * database when the gesture made it, so the command's whole job is to report the truth about the
 * sender's own open page: it waits for that page's one in-flight write, it never writes anything
 * from a cache (UltiRemoteBag#54), and it answers about the SENDER's bag -- not about another
 * player's page that happens to be open on this server, and not about the page of somebody else's
 * bag the sender is looking at as an administrator (the owner-vs-viewer distinction of PR #34's
 * P2). Cases 8/9/10 of the 6.x file (empty cache, cached-page control, no-page-open-never-writes-
 * the-cache) are pinned in {@link BagCommandTest} and are not repeated here.
 *
 * <p>Every assertion reads the row the store holds or the exact bytes of the stored page; messages
 * are read from the player's real inbox through the identity {@link com.ultikits.plugins.remotebag.text.BagText}
 * channel of the harness, which answers with the 6.x message names the assertions have always used.
 */
@DisplayName("/bag save with a content page still open, on 7.x write-on-change (UltiRemoteBag#22)")
@UltiToolsTest(UltiRemoteBag.class)
class BagSaveOpenPageTest {

    private static final int PAGE = 1;
    private static final int CONTENT_SLOT = 0;

    private static final AtomicInteger NAME_SEQ = new AtomicInteger();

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

    @BeforeEach
    void setUp(ServerMock server) throws Exception {
        servers = SharedDatabaseServers.start(new FrameworkLive(server, ui, scheduler), dir);
        serverA = servers.newServer("A");
        serverB = servers.newServer("B");
        serverA.healthyCallsGetAGenerousDeadline();
        serverB.healthyCallsGetAGenerousDeadline();
        owner = servers.live().addPlayer("Owner" + NAME_SEQ.incrementAndGet());
        admin = servers.live().addPlayer("Admin" + NAME_SEQ.incrementAndGet());
    }

    @AfterEach
    void tearDown() throws Exception {
        servers.kickAllPlayers();
        try {
            assertThat(serverA.stopClaimService()).as("server A pools ended").isTrue();
            assertThat(serverB.stopClaimService()).as("server B pools ended").isTrue();
        } finally {
            servers.stop();
        }
    }

    @Test
    @DisplayName("An item placed into the open page is already stored when /bag save is asked, and the page stays open")
    void theOpenPagesItemIsStoredByTheGestureNotByTheCommand() {
        servers.seedPage(owner.getUniqueId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).as("precondition: the owner edits").isTrue();
        putIn(editing, CONTENT_SLOT, Material.DIAMOND);

        serverA.command().saveBag(owner);

        assertThat(servers.storedPage(owner.getUniqueId(), PAGE)[CONTENT_SLOT])
                .as("the diamond reached the stored row (by its own write, before the command ran)")
                .isEqualTo(new ItemStack(Material.DIAMOND));
        assertThat(editing.isClosed()).as("the page was not closed to achieve this").isFalse();
        assertThat(messages(owner)).as("a clean edit page is answered as saved")
                .contains("bag_saved_manually");
        editing.close();
    }

    @Test
    @DisplayName("/bag save on a settled page writes the row again no more than zero times")
    void saveOnASettledPageWritesNothingAgain() {
        servers.seedPage(owner.getUniqueId(), PAGE, pageWith(9, new ItemStack(Material.EMERALD)));
        Window editing = serverA.openAsOwner(owner, PAGE);
        putIn(editing, CONTENT_SLOT, Material.DIAMOND);
        long writtenByGesture = servers.storedRow(owner.getUniqueId(), PAGE).getLastUpdated();

        serverA.command().saveBag(owner);

        assertThat(servers.storedRow(owner.getUniqueId(), PAGE).getLastUpdated())
                .as("the 6.x second save-path update is gone: the command performs no write of its own")
                .isEqualTo(writtenByGesture);
        editing.close();
    }

    @Test
    @DisplayName("The stored page deserializes back into the same slot from the row itself")
    void theStoredPageSurvivesAnIndependentReadBack() {
        servers.seedPage(owner.getUniqueId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        Window editing = serverA.openAsOwner(owner, PAGE);
        putIn(editing, CONTENT_SLOT, Material.DIAMOND);
        editing.close();

        // The harness's storedPage reads and deserializes the row itself, not a service cache.
        assertThat(servers.storedPage(owner.getUniqueId(), PAGE)[CONTENT_SLOT])
                .as("the diamond came back out of storage in the same slot")
                .isEqualTo(new ItemStack(Material.DIAMOND));
    }

    @Test
    @DisplayName("A read-only page open on the same player is not written back by /bag save")
    void savingDoesNotFlushAReadOnlyPage() throws Exception {
        servers.seedPage(owner.getUniqueId(), PAGE, pageWith(9, new ItemStack(Material.EMERALD)));
        // Page 1 is being edited on server B: on A the same player opens it read-only.
        Window bEditing = serverB.openAsOwner(owner, PAGE);
        assertThat(bEditing.isEdit()).as("precondition: B edits").isTrue();
        Window readOnlyOnA = serverA.openAsOwner(owner, PAGE);
        assertThat(readOnlyOnA.isReadOnly()).as("precondition: read-only on A").isTrue();
        String storedBefore = servers.storedRow(owner.getUniqueId(), PAGE).getContents();
        long updatedBefore = servers.storedRow(owner.getUniqueId(), PAGE).getLastUpdated();

        serverA.command().saveBag(owner);

        assertThat(servers.storedRow(owner.getUniqueId(), PAGE).getContents())
                .as("a read-only page's contents must not be persisted").isEqualTo(storedBefore);
        assertThat(servers.storedRow(owner.getUniqueId(), PAGE).getLastUpdated())
                .as("and no write touched the row at all").isEqualTo(updatedBefore);
        readOnlyOnA.close();
        bEditing.close();
    }

    @Test
    @DisplayName("Another player's open page is untouched when this player runs /bag save")
    void savingDoesNotFlushAnotherPlayersOpenPage() throws Exception {
        servers.seedPage(admin.getUniqueId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        // The ADMIN has their own page open in edit on this server; the OWNER runs /bag save.
        Window adminsPage = serverA.openAsOwner(admin, PAGE);
        putIn(adminsPage, CONTENT_SLOT, Material.DIAMOND);
        String storedBefore = servers.storedRow(admin.getUniqueId(), PAGE).getContents();

        serverA.command().saveBag(owner);

        assertThat(servers.storedRow(admin.getUniqueId(), PAGE).getContents())
                .as("running /bag save as one player must not write another player's open page")
                .isEqualTo(storedBefore);
        adminsPage.close();
    }

    @Test
    @DisplayName("Another player's bag, opened by this sender as an admin, is not reported or written by /bag save")
    void savingDoesNotFlushAnotherPlayersBagOpenedByThisViewer() throws Exception {
        // The /bag see path constructs the page with the ADMIN as its viewer and the TARGET as its
        // owner; comparing the sender against the page's viewer is tautologically true, and comparing
        // it against the page's OWNER is what the "save my bag" semantics require (PR #34 P2).
        servers.seedPage(admin.getUniqueId(), PAGE, pageWith(9, new ItemStack(Material.EMERALD)));
        servers.seedPage(owner.getUniqueId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);

        Window targetsPage = serverA.openAsAdmin(admin, owner.getUniqueId(), PAGE);
        assertThat(targetsPage.isEdit()).as("precondition: the admin holds the target's page").isTrue();
        long targetRowBefore = servers.storedRow(owner.getUniqueId(), PAGE).getLastUpdated();

        serverA.command().saveBag(admin);

        assertThat(servers.storedRow(owner.getUniqueId(), PAGE).getLastUpdated())
                .as("/bag save must not write the bag of the player whose page the sender is viewing")
                .isEqualTo(targetRowBefore);
        assertThat(messages(admin)).as("and the answer is about the sender's own bag, which holds nothing")
                .contains("msg_nothing_to_save");
        assertThat(servers.storedRow(admin.getUniqueId(), PAGE).getContents())
                .as("control: the sender's own stored page is untouched by the same command")
                .doesNotContain("minecraft:diamond");
        targetsPage.close();
    }

    @Test
    @DisplayName("An admin's open view of the sender's own bag is not flushed by the sender's /bag save")
    void savingDoesNotFlushSomebodyElsesViewOfTheSendersBag() throws Exception {
        // The page's OWNER is the sender here, so an owner-only check would pass; only the fact that
        // the page is not the SENDER's open page keeps it out. An implementation that scanned for
        // "any open content page of this bag" would persist one player's page at another player's
        // command, at an arbitrary moment.
        servers.seedPage(owner.getUniqueId(), PAGE, pageWith(9, new ItemStack(Material.EMERALD)));
        Window adminsViewOfOurBag = serverA.openAsAdmin(admin, owner.getUniqueId(), PAGE);
        assertThat(adminsViewOfOurBag.isEdit()).as("precondition: admin holds the sender's page").isTrue();
        String storedBefore = servers.storedRow(owner.getUniqueId(), PAGE).getContents();
        long updatedBefore = servers.storedRow(owner.getUniqueId(), PAGE).getLastUpdated();

        serverA.command().saveBag(owner);

        assertThat(servers.storedRow(owner.getUniqueId(), PAGE).getContents())
                .as("the sender's own stored page is what is stored")
                .isEqualTo(storedBefore);
        assertThat(servers.storedRow(owner.getUniqueId(), PAGE).getLastUpdated())
                .as("no write was performed from the admin's open view")
                .isEqualTo(updatedBefore);
        adminsViewOfOurBag.close();
    }

    @Test
    @DisplayName("P2-1/P2-2: /bag save immediately after placing an item with 1000ms poll interval does not block main thread and reports saved")
    void immediateBagSaveWhileWriteIsInFlightDoesNotBlockAndReportsSaved() throws Exception {
        serverA.useProductionRenewalTick();
        servers.seedPage(owner.getUniqueId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        owner.getInventory().addItem(new ItemStack(Material.DIAMOND));
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).as("precondition: the owner edits").isTrue();
        messages(owner);

        long t0 = System.nanoTime();
        placeWithoutTickWait(editing, CONTENT_SLOT, Material.DIAMOND);
        serverA.command().saveBag(owner);
        long mainThreadMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0);

        assertThat(mainThreadMillis).as("/bag save must never block main thread for 2s").isLessThan(500L);

        assertThat(pumpUntilWithin(800L, () -> editing.gui.isWriteSettled()
                && count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND) == 1
                && !serverA.claimService.hasKeptWrite(owner.getUniqueId(), PAGE)))
                .as("write settles by completion callback before the 1000ms renewal poll").isTrue();
        servers.live().getScheduler().performTicks(2L);
        serverA.runMainThread();

        List<String> said = messages(owner);
        assertThat(said).as("reports saved once write settles").contains("bag_saved_manually");
        assertThat(said).as("must not falsely report pending when DB succeeded").doesNotContain("msg_save_pending");
        assertThat(count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND)).isEqualTo(1);
        assertThat(count(owner.getInventory(), Material.DIAMOND)).isZero();
        assertThat(servers.total(Material.DIAMOND, owner.getUniqueId(), owner))
                .as("diamond conserved (1 -> 1)").isEqualTo(1);
        editing.close();
    }

    @Test
    @DisplayName("P2-1/P2-2: toolbar Save immediately after placing an item with 1000ms poll interval does not block main thread and reports saved")
    void immediateToolbarSaveWhileWriteIsInFlightDoesNotBlockAndReportsSaved() throws Exception {
        serverA.useProductionRenewalTick();
        servers.seedPage(owner.getUniqueId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        owner.getInventory().addItem(new ItemStack(Material.DIAMOND));
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).as("precondition: the owner edits").isTrue();
        messages(owner);

        long t0 = System.nanoTime();
        placeWithoutTickWait(editing, CONTENT_SLOT, Material.DIAMOND);
        clickWithoutTickWait(editing, SharedDatabaseServers.TOOLBAR_SAVE_SLOT);
        servers.live().getScheduler().performTicks(2L);
        long mainThreadMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0);

        assertThat(mainThreadMillis).as("toolbar Save must never block main thread for 2s").isLessThan(500L);

        assertThat(pumpUntilWithin(800L, () -> editing.gui.isWriteSettled()
                && count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND) == 1))
                .as("write settles by completion callback before the 1000ms renewal poll").isTrue();
        servers.live().getScheduler().performTicks(2L);
        serverA.runMainThread();

        List<String> said = messages(owner);
        assertThat(said).as("toolbar Save reports saved once write settles").contains("msg_bag_saved");
        assertThat(said).as("must not report read-only or pending").doesNotContain("message.saving_read_only", "msg_save_pending");
        assertThat(count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND)).isEqualTo(1);
        assertThat(servers.total(Material.DIAMOND, owner.getUniqueId(), owner))
                .as("diamond conserved (1 -> 1)").isEqualTo(1);
        editing.close();
    }

    @Test
    @DisplayName("P2-1/P2-2: closing immediately after placing an item with 1000ms poll interval does not block main thread, settles and conserves")
    void immediateCloseAfterPlacingItemDoesNotBlockAndSettlesWithinPollInterval() throws Exception {
        serverA.useProductionRenewalTick();
        servers.seedPage(owner.getUniqueId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        owner.getInventory().addItem(new ItemStack(Material.DIAMOND));
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.isEdit()).as("precondition: the owner edits").isTrue();
        messages(owner);

        long t0 = System.nanoTime();
        placeWithoutTickWait(editing, CONTENT_SLOT, Material.DIAMOND);
        owner.closeInventory();
        servers.live().getScheduler().performTicks(2L);
        long mainThreadMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0);

        assertThat(mainThreadMillis).as("close must never block main thread for 2s").isLessThan(500L);

        assertThat(pumpUntilWithin(800L, () -> {
            com.ultikits.plugins.remotebag.entity.RemoteBagEditClaim claim =
                    servers.claimRow(owner.getUniqueId(), PAGE);
            boolean released = claim == null || claim.getHolderToken() == null || claim.getHolderToken().isEmpty();
            return count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND) == 1
                    && !serverA.claimService.hasKeptWrite(owner.getUniqueId(), PAGE)
                    && released;
        })).as("close-time write and claim release settle before the 1000ms renewal poll").isTrue();
        servers.live().getScheduler().performTicks(2L);
        serverA.runMainThread();

        List<String> said = messages(owner);
        assertThat(said).as("healthy close must not falsely report pending or failed")
                .doesNotContain("msg_save_pending", "msg_save_failed");
        assertThat(count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND)).isEqualTo(1);
        assertThat(count(owner.getInventory(), Material.DIAMOND)).isZero();
        assertThat(servers.total(Material.DIAMOND, owner.getUniqueId(), owner))
                .as("diamond conserved (1 -> 1)").isEqualTo(1);
    }

    @Test
    @DisplayName("P2-1 control: hung database still never blocks main thread on /bag save or close, then settles when DB recovers")
    void hungDatabaseNeverBlocksMainThreadOnBagSaveOrClose() throws Exception {
        serverA.useProductionRenewalTick();
        servers.seedPage(owner.getUniqueId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        com.ultikits.plugins.remotebag.testsupport.StorageFaults bagsA =
                com.ultikits.plugins.remotebag.testsupport.StorageFaults.install(serverA.bagService, "dataOperator")
                        .whileHangArmed(serverA::hangArmed);
        try {
            owner.getInventory().addItem(new ItemStack(Material.DIAMOND));
            Window editing = serverA.openAsOwner(owner, PAGE);
            messages(owner);

            bagsA.set(com.ultikits.plugins.remotebag.testsupport.StorageFaults.Mode.HANG);
            long t0 = System.nanoTime();
            placeWithoutTickWait(editing, CONTENT_SLOT, Material.DIAMOND);
            serverA.command().saveBag(owner);
            long saveMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0);
            assertThat(saveMillis).as("/bag save under hung DB does not freeze main thread").isLessThan(500L);

            servers.live().getScheduler().performTicks(45L);
            serverA.runMainThread();
            assertThat(messages(owner)).as("once 2s elapsed with DB still hung, /bag save truthfully reports pending")
                    .contains("msg_save_pending").doesNotContain("bag_saved_manually");

            long tClose = System.nanoTime();
            owner.closeInventory();
            servers.live().getScheduler().performTicks(2L);
            long closeMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - tClose);
            assertThat(closeMillis).as("close under hung DB does not freeze main thread").isLessThan(500L);

            servers.live().getScheduler().performTicks(40L);
            serverA.runMainThread();
            assertThat(messages(owner)).as("close has its own pending notice").containsExactly("msg_save_pending");

            bagsA.heal();
            servers.awaitStorageCallsSettled();
            assertThat(serverA.awaitUntil("hung write settles after DB heals",
                    () -> !serverA.claimService.hasKeptWrite(owner.getUniqueId(), PAGE)
                            && count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND) == 1))
                    .isTrue();
            assertThat(servers.total(Material.DIAMOND, owner.getUniqueId(), owner))
                    .as("diamond conserved (1 -> 1)").isEqualTo(1);
        } finally {
            bagsA.heal();
        }
    }

    @Test
    void pendingTimerWinsBeforeTheRealSaveResult() throws Exception {
        servers.seedPage(owner.getUniqueId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        Window editing = serverA.openAsOwner(owner, PAGE);
        var fault = com.ultikits.plugins.remotebag.testsupport.StorageFaults.install(serverA.bagService, "dataOperator")
                .onlyMethods("updateIf").whileHangArmed(serverA::hangArmed);
        owner.getInventory().addItem(new ItemStack(Material.DIAMOND));
        messages(owner);
        try {
            fault.set(com.ultikits.plugins.remotebag.testsupport.StorageFaults.Mode.HANG);
            placeWithoutTickWait(editing, CONTENT_SLOT, Material.DIAMOND);
            assertThat(fault.awaitHung(1)).isTrue();
            serverA.command().saveBag(owner);
            servers.live().getScheduler().performTicks(39L);
            assertThat(messages(owner)).isEmpty();
            servers.live().getScheduler().performTicks(2L);
            assertThat(messages(owner)).containsExactly("msg_save_pending");
        } finally {
            fault.heal();
        }
        assertThat(serverA.awaitUntil("late save lands", editing.gui::isWriteSettled)).isTrue();
        servers.live().getScheduler().performTicks(4L);
        assertThat(messages(owner)).doesNotContain("bag_saved_manually", "msg_save_failed", "msg_save_pending");
        assertThat(count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND)).isOne();
        editing.close();
    }

    // ==================== Harness helpers ====================

    /** Another server changes the stored page behind {@code window}, whose next change (a put-in emerald) is refused. */
    private void putInAndBeRefused(Window window) {
        servers.writePageElsewhere(window.ownerUuid, window.page, pageWith(9, new ItemStack(Material.GOLD_INGOT)));
        placeWithoutTickWait(window, CONTENT_SLOT, Material.EMERALD);
        assertThat(serverA.awaitUntil("the put-in is refused and returned",
                () -> window.gui.isWriteSettled()
                        && count(window.viewer.getInventory(), Material.EMERALD) == 1)).isTrue();
        serverA.runMainThread();
        messages(window.viewer);
    }

    private List<String> saveReply(PlayerMock player) {
        messages(player);
        serverA.command().saveBag(player);
        return messages(player);
    }

    @Test
    @DisplayName("After a refused change /bag save names the refusal, window open or closed, until that page is opened again")
    void saveNamesARefusedChangeUntilThePageIsOpenedAgain() {
        servers.seedPage(owner.getUniqueId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        Window editing = serverA.openAsOwner(owner, PAGE);
        putInAndBeRefused(editing);

        assertThat(saveReply(owner)).as("frozen window still open").containsExactly("msg_last_save_refused");
        editing.close();
        assertThat(saveReply(owner)).as("window closed").containsExactly("msg_last_save_refused");
        Window reopened = serverA.openAsOwner(owner, PAGE);
        assertThat(saveReply(owner)).as("the player has seen the stored page").containsExactly("bag_saved_manually");
        reopened.close();
        assertThat(saveReply(owner)).as("and stays seen").doesNotContain("msg_last_save_refused").hasSize(1);
    }

    @Test
    @DisplayName("A change refused only after its window closed is still named by /bag save")
    void saveNamesAChangeRefusedAfterTheWindowClosed() throws Exception {
        servers.seedPage(owner.getUniqueId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        Window editing = serverA.openAsOwner(owner, PAGE);
        servers.writePageElsewhere(owner.getUniqueId(), PAGE, pageWith(9, new ItemStack(Material.GOLD_INGOT)));
        StorageFaults bags = StorageFaults.install(serverA.bagService, "dataOperator").onlyMethods("updateIf");
        try {
            bags.set(StorageFaults.Mode.HANG);
            placeWithoutTickWait(editing, CONTENT_SLOT, Material.EMERALD);
            assertThat(bags.awaitHung(1)).isTrue();
            editing.close();
        } finally {
            bags.heal();
        }
        assertThat(serverA.awaitUntil("the put-in is refused and returned",
                () -> count(owner.getInventory(), Material.EMERALD) == 1)).isTrue();
        // The items go back first; the refusal is noted for the player in a later main-thread task.
        serverA.awaitBackgroundStepsQueued();
        serverA.runMainThread();

        assertThat(saveReply(owner)).containsExactly("msg_last_save_refused");
    }

    @Test
    @DisplayName("The notice of a refusal arriving after the page was opened again does not outlive the next stored change")
    void aLateRefusalNoticeEndsWithTheNextStoredChange() throws Exception {
        servers.seedPage(owner.getUniqueId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        Window editing = serverA.openAsOwner(owner, PAGE);
        servers.writePageElsewhere(owner.getUniqueId(), PAGE, pageWith(9, new ItemStack(Material.GOLD_INGOT)));
        StorageFaults bags = StorageFaults.install(serverA.bagService, "dataOperator").onlyMethods("updateIf");
        try {
            bags.set(StorageFaults.Mode.HANG);
            placeWithoutTickWait(editing, CONTENT_SLOT, Material.EMERALD);
            assertThat(bags.awaitHung(1)).isTrue();
            editing.close();
        } finally {
            bags.heal();
        }
        // The refusal is decided in the background; its notice still waits for the main thread.
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (serverA.claimService.hasKeptWrite(owner.getUniqueId(), PAGE) && System.nanoTime() < until) {
            Thread.sleep(5L);
        }
        // A queued task alone proves nothing: the items' return is queued before the notice.
        serverA.awaitBackgroundStepsQueued();
        assertThat(serverA.mainThreadTasks).as("precondition: the notice is queued").isNotEmpty();
        Window reopened = serverA.openAsOwner(owner, PAGE);
        assertThat(reopened.isEdit()).as("precondition: opened again before the notice").isTrue();
        serverA.runMainThread();
        assertThat(RemoteBagContentGUI.refusedPages(owner.getUniqueId())).as("precondition: the notice came late")
                .containsExactly(PAGE);

        putIn(reopened, CONTENT_SLOT, Material.DIAMOND);
        reopened.close();

        assertThat(saveReply(owner)).doesNotContain("msg_last_save_refused").hasSize(1);
    }

    @Test
    @DisplayName("Refused changes on two pages are both named, and opening one of them leaves the other named")
    void saveNamesEveryPageWithARefusedChange() {
        for (int page : new int[] {PAGE, PAGE + 1}) {
            servers.seedPage(owner.getUniqueId(), page, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
            Window editing = serverA.openAsOwner(owner, page);
            putInAndBeRefused(editing);
            editing.close();
            owner.getInventory().clear();
        }
        assertThat(saveReply(owner)).containsExactly("msg_last_save_refused", "msg_last_save_refused");

        serverA.openAsOwner(owner, PAGE + 1).close();

        assertThat(saveReply(owner)).containsExactly("msg_last_save_refused");
        assertThat(RemoteBagContentGUI.refusedPages(owner.getUniqueId())).containsExactly(PAGE);
    }

    @Test
    @DisplayName("A refused change to somebody else's bag is not the sender's: neither the administrator's nor the owner's /bag save names it")
    void saveDoesNotNameARefusalOnSomebodyElsesBag() {
        servers.seedPage(owner.getUniqueId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        Window editing = serverA.openAsAdmin(admin, owner.getUniqueId(), PAGE);
        putInAndBeRefused(editing);
        editing.close();

        assertThat(saveReply(admin)).doesNotContain("msg_last_save_refused").hasSize(1);
        assertThat(saveReply(owner)).doesNotContain("msg_last_save_refused").hasSize(1);
    }

    @Test
    @DisplayName("A remembered refusal ends with the player's session")
    void aRefusalIsForgottenOnQuit() {
        servers.seedPage(owner.getUniqueId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        Window editing = serverA.openAsOwner(owner, PAGE);
        putInAndBeRefused(editing);
        assertThat(RemoteBagContentGUI.refusedPages(owner.getUniqueId())).containsExactly(PAGE);

        serverA.quit(owner);

        assertThat(RemoteBagContentGUI.refusedPages(owner.getUniqueId())).isEmpty();
    }

    private void placeWithoutTickWait(Window window, int slot, Material material) {
        window.viewer.getInventory().removeItem(new ItemStack(material));
        window.viewer.setItemOnCursor(new ItemStack(material));
        clickWithoutTickWait(window, slot, InventoryAction.PLACE_ALL);
    }

    private void clickWithoutTickWait(Window window, int rawSlot) {
        clickWithoutTickWait(window, rawSlot, InventoryAction.PICKUP_ALL);
    }

    private void clickWithoutTickWait(Window window, int rawSlot, InventoryAction action) {
        InventoryView view = window.viewer.getOpenInventory();
        InventoryType.SlotType slotType = rawSlot < view.getTopInventory().getSize()
                ? InventoryType.SlotType.CONTAINER
                : InventoryType.SlotType.QUICKBAR;
        InventoryClickEvent event = new InventoryClickEvent(view, slotType, rawSlot, ClickType.LEFT, action);
        Bukkit.getPluginManager().callEvent(event);
    }

    private boolean pumpUntilWithin(long maxMillis, java.util.function.BooleanSupplier condition)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(maxMillis);
        while (System.nanoTime() < deadline) {
            servers.live().getScheduler().performTicks(1L);
            serverA.runMainThread();
            if (condition.getAsBoolean()) {
                return true;
            }
            Thread.sleep(5L);
        }
        return condition.getAsBoolean();
    }

    /** Moves one emerald/diamond from the viewer's inventory into a content slot and awaits its write. */
    private void putIn(Window window, int slot, Material material) {
        // The physical pick-up modelled (MockBukkit's setItemOnCursor does not remove from the
        // inventory), then the place, then the wait for that gesture's write to settle.
        window.viewer.getInventory().removeItem(new ItemStack(material));
        window.viewer.setItemOnCursor(new ItemStack(material));
        window.place(slot);
        assertThat(serverA.awaitUntil("the placed " + material + " is stored",
                () -> count(servers.storedPage(window.ownerUuid, window.page), material) == 1
                        && window.gui.isWriteSettled()))
                .as("the gesture wrote the page").isTrue();
        // The window learns first that its write settled; what /bag save answers follows in a later main-thread task.
        serverA.awaitBackgroundStepsQueued();
        serverA.runMainThread();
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
}

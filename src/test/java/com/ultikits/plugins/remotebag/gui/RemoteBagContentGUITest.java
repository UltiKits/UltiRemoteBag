package com.ultikits.plugins.remotebag.gui;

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
import java.util.concurrent.atomic.AtomicInteger;

import static com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.count;
import static com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.pageWith;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * What the 7.x content window shows in its toolbar and title, and what its buttons answer --
 * on the framework's own window (the {@link SharedDatabaseServers} harness), reading the screen
 * the player reads.
 *
 * <p>The 6.x file was white-box ({@code buildTitle}, {@code setupToolbar}, {@code loadBagContents},
 * {@code onClose}, {@code saveCurrentContents} by reflection). On 7.x those seams are the
 * framework's; what the module owns -- the grid it draws, the buttons' answers, close-time
 * settlement -- is asserted here through the screen and the store. The rest of the 6.x file maps
 * as follows (the pi5 report lists it per case): title colour/format internals are retired with
 * the 6.x text pipeline (the observable part, edit title vs read-only title, is a case below);
 * {@code onClose}'s save-and-release and read-only-release contracts are pinned by
 * {@code BagStorageFailureTest} (F2/F3, {@code assertClaimReleased}) and
 * {@code RemoteBagSharedDatabaseTest#quittingSavesAndDropsTheOwnersEntry}; {@code saveCurrentContents}
 * is 6.x's save path, replaced by write-on-change and pinned by the same suites; the constructor,
 * {@code loadBagContents} and {@code setupContent} plumbing cases are exercised by every case here
 * (their content-loading facts by {@code RemoteBagDeserializationTest} and the read-back asserts);
 * and the two open-sound cases are pinned by {@code SoundUtilTest} (the window's open sound is one
 * unconditional call whose config semantics that suite owns).
 */
@DisplayName("The 7.x content window: title, toolbar, and what its buttons answer")
@UltiToolsTest(UltiRemoteBag.class)
class RemoteBagContentGUITest {

    private static final int PAGE = 1;
    private static final int TOOLBAR = 45;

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
        servers.seedPage(owner.getUniqueId(), PAGE, pageWith(0, new ItemStack(Material.DIAMOND)));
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
    @DisplayName("The window titles differ between edit and read-only, and both name the page")
    void titlesDifferByMode() {
        Window editing = serverA.openAsOwner(owner, PAGE);
        String editTitle = title(editing);
        editing.close();
        Window bEditing = serverB.openAsOwner(owner, PAGE);
        Window view = serverA.openAsOwner(owner, PAGE);
        String readOnlyTitle = title(view);
        view.close();
        bEditing.close();

        assertThat(editTitle).as("the edit window carries the edit title").contains("bag_name");
        assertThat(readOnlyTitle).as("the read-only window says so on the title bar").contains("bag_readonly");
        assertThat(readOnlyTitle).isNotEqualTo(editTitle);
    }

    @Test
    @DisplayName("The edit toolbar: back, save, an edit mode light, close -- and no refresh, no dead arrows")
    void editToolbarLayout() {
        Window editing = serverA.openAsOwner(owner, PAGE);
        try {
            assertThat(shown(editing, TOOLBAR).getType())
                    .as("back").isEqualTo(Material.YELLOW_STAINED_GLASS_PANE);
            assertThat(shown(editing, TOOLBAR + 1).getType())
                    .as("no previous screen exists on a one-screen page").isEqualTo(Material.GRAY_STAINED_GLASS_PANE);
            assertThat(shown(editing, TOOLBAR + 3).getType())
                    .as("refresh belongs to read-only windows").isEqualTo(Material.GRAY_STAINED_GLASS_PANE);
            assertThat(shown(editing, SharedDatabaseServers.TOOLBAR_SAVE_SLOT).getType())
                    .as("save (edit mode)").isEqualTo(Material.EMERALD);
            assertThat(shown(editing, TOOLBAR + 5).getType())
                    .as("mode light: editing").isEqualTo(Material.LIME_STAINED_GLASS_PANE);
            assertThat(shown(editing, TOOLBAR + 7).getType())
                    .as("no next screen exists on a one-screen page").isEqualTo(Material.GRAY_STAINED_GLASS_PANE);
            assertThat(shown(editing, TOOLBAR + 8).getType())
                    .as("close").isEqualTo(Material.RED_STAINED_GLASS_PANE);
        } finally {
            editing.close();
        }
    }

    @Test
    @DisplayName("The read-only toolbar: a disabled save where the save was, a refresh, a read-only mode light")
    void readOnlyToolbarLayout() {
        Window bEditing = serverB.openAsOwner(owner, PAGE);
        Window view = serverA.openAsOwner(owner, PAGE);
        try {
            assertThat(view.isReadOnly()).as("precondition: read-only").isTrue();
            assertThat(shown(view, SharedDatabaseServers.TOOLBAR_SAVE_SLOT).getType())
                    .as("the disabled save is a different icon, in place").isEqualTo(Material.RED_STAINED_GLASS_PANE);
            assertThat(shown(view, TOOLBAR + 3).getType())
                    .as("refresh").isEqualTo(Material.SUNFLOWER);
            assertThat(shown(view, TOOLBAR + 5).getType())
                    .as("mode light: read-only").isEqualTo(Material.RED_STAINED_GLASS_PANE);
        } finally {
            view.close();
            bEditing.close();
        }
    }

    @Test
    @DisplayName("Save on a page with no unsent change says there is nothing to save")
    void saveOnACleanPageSaysNothingToSave() {
        Window editing = serverA.openAsOwner(owner, PAGE);
        try {
            editing.save();
            assertThat(messages(owner)).as("the button answers about the page the player is looking at")
                    .contains("msg_nothing_to_save");
        } finally {
            editing.close();
        }
    }

    @Test
    @DisplayName("Clicking the disabled save in a read-only window says why, and writes nothing")
    void disabledSaveExplainsItself() throws Exception {
        Window bEditing = serverB.openAsOwner(owner, PAGE);
        Window view = serverA.openAsOwner(owner, PAGE);
        String storedBefore = servers.storedRow(owner.getUniqueId(), PAGE).getContents();
        try {
            view.click(SharedDatabaseServers.TOOLBAR_SAVE_SLOT);
            assertThat(messages(owner)).contains("msg_cannot_save_readonly");
            assertThat(servers.storedRow(owner.getUniqueId(), PAGE).getContents())
                    .as("a read-only window writes nothing, even from its buttons").isEqualTo(storedBefore);
        } finally {
            view.close();
            bEditing.close();
        }
    }

    @Test
    @DisplayName("The close button settles the page and gives up its claim")
    void closeButtonSettlesAndReleases() throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        org.bukkit.event.inventory.InventoryClickEvent pe = editing.pickUp(0);
        System.err.println("DBG cursor=" + owner.getItemOnCursor() + " cancelled=" + pe.isCancelled()
                + " shown0=" + editing.shown(0) + " stored0=" + servers.storedPage(owner.getUniqueId(), PAGE)[0]);
        SharedDatabaseServers.returnCursorToInventory(owner);
        assertThat(serverA.awaitUntil("the take-out is written",
                () -> count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND) == 0)).isTrue();

        editing.click(SharedDatabaseServers.TOOLBAR_SAVE_SLOT + 4); // column 8: close

        assertThat(editing.isClosed()).as("the window is closed").isTrue();
        assertThat(serverA.awaitUntil("the claim is released",
                () -> {
                    com.ultikits.plugins.remotebag.entity.RemoteBagEditClaim row = servers.claimRow(owner.getUniqueId(), PAGE);
                    return row == null || row.getHolderToken() == null || row.getHolderToken().isEmpty();
                })).isTrue();
    }

    @Test
    @DisplayName("A read-only close writes nothing and leaves the editing server's page alone")
    void readOnlyCloseWritesNothing() throws Exception {
        Window bEditing = serverB.openAsOwner(owner, PAGE);
        // B takes the diamond out; A is watching its read-only copy of the older page.
        bEditing.pickUp(0);
        SharedDatabaseServers.returnCursorToInventory(owner);
        assertThat(serverB.awaitUntil("B's take-out is written",
                () -> count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND) == 0)).isTrue();
        admin.addAttachment(org.mockbukkit.mockbukkit.MockBukkit.createMockPlugin("PermsCR" + NAME_SEQ.get()), "ultibag.admin", true);
        Window aView = serverA.openAsAdmin(admin, owner.getUniqueId(), PAGE);
        assertThat(aView.isReadOnly()).as("precondition: A is read-only (B edits)").isTrue();
        String storedBefore = servers.storedRow(owner.getUniqueId(), PAGE).getContents();

        aView.click(SharedDatabaseServers.TOOLBAR_SAVE_SLOT + 4); // close

        assertThat(aView.isClosed()).as("the read-only window closed").isTrue();
        assertThat(servers.storedRow(owner.getUniqueId(), PAGE).getContents())
                .as("the view wrote nothing back").isEqualTo(storedBefore);
        aView.close();
        bEditing.close();
    }

    @Test
    @DisplayName("The back button gives up the page and shows the bag list")
    void backButtonShowsTheBagList(com.ultikits.ultitools.testkit.ui.TestDialogs dialogs) {
        owner.addAttachment(org.mockbukkit.mockbukkit.MockBukkit.createMockPlugin("Use" + NAME_SEQ.get()),
                "ultibag.use", true);
        Window editing = serverA.openAsOwner(owner, PAGE);

        editing.click(TOOLBAR); // back

        assertThat(editing.isClosed()).as("the content window is closed").isTrue();
        assertThat(serverA.awaitUntil("bag list", () -> dialogs.layout(owner)
                .filter(layout -> layout.targets().stream().anyMatch(t -> t.clickable() && "bag-1".equals(t.key())))
                .isPresent())).isTrue();
        assertThat(dialogs.layout(owner).orElseThrow().clickKey("bag-1")).isEqualTo(new RemoteBagMainGUI.Open(1));
        assertThat(serverA.lockService.isLocked(owner.getUniqueId(), PAGE)).isFalse();
        dialogs.close(owner);
        owner.closeInventory();
        servers.live().getScheduler().performTicks(2L);
    }

    @Test
    @DisplayName("A normal UI write emits no WARN or kept-landed log, keeps editing window matching storage, and refreshes another read-only view")
    void normalEditWriteDoesNotWarnOrLogKeptAndRefreshesReadOnlyWindow() throws Exception {
        Window editing = serverA.openAsOwner(owner, PAGE);
        Window readOnlyView = serverA.openAsAdmin(admin, owner.getUniqueId(), PAGE);
        assertThat(editing.isEdit()).isTrue();
        assertThat(readOnlyView.isReadOnly()).isTrue();
        assertThat(readOnlyView.shown(0).getType()).isEqualTo(Material.DIAMOND);
        try {
            owner.getInventory().addItem(new ItemStack(Material.EMERALD));
            owner.getInventory().removeItem(new ItemStack(Material.EMERALD));
            owner.setItemOnCursor(new ItemStack(Material.EMERALD));
            InventoryView view = owner.getOpenInventory();
            Bukkit.getPluginManager().callEvent(new InventoryClickEvent(
                    view, InventoryType.SlotType.CONTAINER, 1, ClickType.LEFT, InventoryAction.PLACE_ALL));

            // Wait until keptWriteSettled is queued on serverA.mainThreadTasks (after claimSettled &
            // finishRemovedKept), then drain mainThreadTasks BEFORE pumping ticks for writeGateReleased,
            // hitting the exact COMMITTING state window that caused WARN noise on every healthy write.
            long deadline = System.currentTimeMillis() + 10_000L;
            while (serverA.mainThreadTasks.isEmpty() && System.currentTimeMillis() < deadline) {
                Thread.sleep(5L);
            }
            assertThat(serverA.mainThreadTasks).as("keptWriteSettled was queued").isNotEmpty();
            serverA.runMainThread();
            assertThat(serverA.awaitUntil("editing write gate settles",
                    () -> editing.gui.isWriteSettled()
                            && !serverA.claimService.hasKeptWrite(owner.getUniqueId(), PAGE))).isTrue();
            serverA.runMainThread();

            assertThat(editing.gui.isWriteSettled()).isTrue();
            assertThat(count(servers.storedPage(owner.getUniqueId(), PAGE), Material.EMERALD)).isEqualTo(1);
            assertThat(servers.storedRow(owner.getUniqueId(), PAGE).getContents().toLowerCase(java.util.Locale.ROOT))
                    .as("stored YAML omits empty container slots and contains no air entries")
                    .doesNotContain("air");
            assertThat(shown(editing, 1).getType()).isEqualTo(Material.EMERALD);
            assertThat(shown(readOnlyView, 1).getType())
                    .as("the other read-only window on this server is refreshed with the stored emerald")
                    .isEqualTo(Material.EMERALD);
            verify(serverA.logger, never()).warn(any(Throwable.class), anyString());
            verify(serverA.logger, never()).warn(contains("log_bag_update_failed"));
            verify(serverA.logger, never()).info(contains("log_bag_save_landed"));
        } finally {
            readOnlyView.close();
            editing.close();
        }
    }

    @Test
    @DisplayName("A kept write that failed and retried to land still logs both pending and kept-landed")
    void realKeptWriteAfterFailureStillLogsPendingAndLanded() throws Exception {
        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .whileHangArmed(serverA::hangArmed);
        try {
            Window editing = serverA.openAsOwner(owner, PAGE);
            bagsA.set(StorageFaults.Mode.THROW);
            owner.setItemOnCursor(new ItemStack(Material.EMERALD));
            editing.place(1);

            assertThat(serverA.awaitUntil("failed write enters kept retry queue",
                    () -> serverA.claimService.isSaveAwaitingRetry(owner.getUniqueId(), PAGE))).isTrue();

            bagsA.heal();
            assertThat(serverA.awaitUntil("kept write lands on retry pass",
                    () -> !serverA.claimService.hasKeptWrite(owner.getUniqueId(), PAGE)
                            && count(servers.storedPage(owner.getUniqueId(), PAGE), Material.EMERALD) == 1)).isTrue();
            servers.live().getScheduler().performTicks(2L);
            serverA.runMainThread();

            verify(serverA.logger, atLeastOnce()).warn(any(Throwable.class), contains("log_bag_save_pending"));
            verify(serverA.logger, atLeastOnce()).info(contains("log_bag_save_landed"));
            verify(serverA.logger, never()).warn(any(Throwable.class), contains("log_bag_update_failed"));
            editing.close();
        } finally {
            bagsA.heal();
        }
    }

    // ==================== Harness ====================

    private static ItemStack shown(Window window, int slot) {
        return window.shown(slot);
    }

    private static String title(Window window) {
        return window.view().getTitle();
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

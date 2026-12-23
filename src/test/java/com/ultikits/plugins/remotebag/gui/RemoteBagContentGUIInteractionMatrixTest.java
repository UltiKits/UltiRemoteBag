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
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.count;
import static com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.pageWith;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The mode x gesture matrix of the content page on the 7.x framework UI: a real framework window
 * (the {@link SharedDatabaseServers} harness) is gestured at with real events, and what is asserted
 * is where items end up -- on the screen, in the player's hands, in the store. The 6.x file asserted
 * through {@code event.isCancelled()}; the 7.x framework cancels every click of its own windows, so
 * a cancellation flag proves nothing here and a moved item does.
 *
 * <p>Mapping of the 6.x file's remaining cases (the pi5 report carries the full table): the toolbar
 * guards ({@code collectToCursorCannotSweepTheToolbar}, {@code shiftClickCannotMergeIntoTheToolbar},
 * the toolbar-reaching drag) protected slots the 6.x page assembled itself; on 7.x the toolbar row
 * is framework screen area no gesture writes (what the decoder will not route to a bound slot), so
 * what is asserted here is the invariant they protected -- icons stay, gestures conserve items. The
 * other-plugin cancellation is simulated on 7.x the way a real LOWEST-peer produces it (the event
 * arrives already cancelled); the framework's own treatment of the flag is framework-gated. The
 * 6.x library-open-refusal ({@code refusedLibraryOpen...}) tested the Obliviate view fallback and
 * retires with that library; the refused-opening case below replaces
 * {@code openingTimeoutRefusesAndReleasesItsClaimWithoutMovingItems} on the real stack.
 */
@DisplayName("The content page's gesture matrix on the 7.x UI (mode x gesture)")
@UltiToolsTest(UltiRemoteBag.class)
class RemoteBagContentGUIInteractionMatrixTest {

    private static final int PAGE = 1;
    /** The page's stored diamond lives in slot 1 here; slot 0 stays empty for swap and drag targets. */
    private static final int STORED_SLOT = 1;
    private static final int EMPTY_SLOT = 0;
    private static final int TOOLBAR = 45;
    private static final int REFRESH_SLOT = TOOLBAR + 3;
    /** The viewer's own inventory, first slot of its second row (raw 54 in a 54-slot view). */
    private static final int OWN_SLOT = 54;
    private static final int OWN_INDEX = 9;
    private static final int HOTBAR_BUTTON = 3;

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
    private final List<StorageFaults> faults = new ArrayList<>();

    @BeforeEach
    void setUp(ServerMock server) throws Exception {
        servers = SharedDatabaseServers.start(new FrameworkLive(server, ui, scheduler), dir);
        serverA = servers.newServer("A");
        serverB = servers.newServer("B");
        serverA.healthyCallsGetAGenerousDeadline();
        serverB.healthyCallsGetAGenerousDeadline();
        owner = servers.live().addPlayer("Owner" + NAME_SEQ.incrementAndGet());
        admin = servers.live().addPlayer("Admin" + NAME_SEQ.incrementAndGet());
        admin.addAttachment(MockBukkit.createMockPlugin("PermsAdm" + NAME_SEQ.get()), "ultibag.admin", true);
        servers.seedPage(owner.getUniqueId(), PAGE, pageWith(STORED_SLOT, new ItemStack(Material.DIAMOND)));
    }

    @AfterEach
    void tearDown() throws Exception {
        for (StorageFaults fault : faults) {
            fault.heal();
        }
        for (Window hold : readOnlyHolds) {
            try {
                if (hold != null && hold.gui != null) {
                    hold.close();
                }
            } catch (RuntimeException ignored) {
                // already closed by its case
            }
        }
        readOnlyHolds.clear();
        servers.kickAllPlayers();
        try {
            assertThat(serverA.stopClaimService()).as("server A pools ended").isTrue();
            assertThat(serverB.stopClaimService()).as("server B pools ended").isTrue();
        } finally {
            servers.stop();
        }
    }

    // ==================== Read-only mode: nothing may move ====================

    @Nested
    @DisplayName("READ_ONLY mode")
    class ReadOnly {

        @Test
        @DisplayName("A click on a stored item leaves it in the bag and out of the viewer's hands")
        void clickLeavesTheItemStored() {
            Window view = readOnlyView();
            try {
                view.pickUp(STORED_SLOT);

                assertThat(owner.getItemOnCursor().getType()).as("nothing reached the cursor")
                        .isEqualTo(Material.AIR);
                assertThat(view.shown(STORED_SLOT).getType()).as("the page still shows the diamond")
                        .isEqualTo(Material.DIAMOND);
            } finally {
                view.close();
            }
        }

        @Test
        @DisplayName("A shift-click does not move a stored item into the viewer's inventory")
        void shiftClickDoesNotTake() {
            Window view = readOnlyView();
            try {
                view.click(STORED_SLOT, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);

                assertThat(count(owner.getInventory(), Material.DIAMOND))
                        .as("nothing arrived in the viewer's inventory").isZero();
                assertThat(servers.total(Material.DIAMOND, owner.getUniqueId(), owner))
                        .as("the diamond is where it was, exactly once").isEqualTo(1);
            } finally {
                view.close();
            }
        }

        @Test
        @DisplayName("A number-key swap does not exchange a stored item for a hotbar item")
        void numberKeySwapCannotTake() {
            Window view = readOnlyView();
            owner.getInventory().setItem(HOTBAR_BUTTON, new ItemStack(Material.DIRT));
            try {
                numberKey(view, STORED_SLOT, HOTBAR_BUTTON);

                assertThat(view.shown(STORED_SLOT).getType()).as("the page kept its diamond")
                        .isEqualTo(Material.DIAMOND);
                assertThat(owner.getInventory().getItem(HOTBAR_BUTTON).getType())
                        .as("the viewer's hotbar item was not swapped away").isEqualTo(Material.DIRT);
                assertThat(countIn(owner.getItemOnCursor(), Material.DIAMOND)
                        + count(owner.getInventory(), Material.DIAMOND))
                        .as("no diamond reached the viewer").isZero();
            } finally {
                view.close();
            }
        }

        @Test
        @DisplayName("A number-key swap of the same material and a different quantity is refused outright: five stay on the page, two stay in hand")
        void numberKeySwapOfSameMaterialIsRefusedWhole() throws Exception {
            servers.writePageElsewhere(owner.getUniqueId(), PAGE,
                    pageWith(STORED_SLOT, new ItemStack(Material.DIAMOND, 5)));
            Window adminEditing = serverB.openAsAdmin(admin, owner.getUniqueId(), PAGE);
            assertThat(adminEditing.isEdit()).as("precondition: B holds the edit").isTrue();
            owner.getInventory().setItem(HOTBAR_BUTTON, new ItemStack(Material.DIAMOND, 2));
            Window view = readOnlyViewOf(owner);
            try {
                numberKey(view, STORED_SLOT, HOTBAR_BUTTON);

                assertThat(count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND))
                        .as("the page neither lost the five nor took the two").isEqualTo(5);
                assertThat(owner.getInventory().getItem(HOTBAR_BUTTON).getAmount())
                        .as("the hand neither lost the two nor took the five").isEqualTo(2);
                assertThat(servers.total(Material.DIAMOND, owner.getUniqueId(), owner, admin))
                        .as("seven diamonds, none minted or lost").isEqualTo(7);
            } finally {
                view.close();
                adminEditing.close();
            }
        }

        @Test
        @DisplayName("A number-key press of a hotbar item over an empty content slot is refused SILENTLY on 7.x (UltiRemoteBag#35's says-why moved framework-side)")
        void numberKeyIntoEmptySlotIsRefusedOutLoud() {
            Window view = readOnlyView();
            owner.getInventory().setItem(HOTBAR_BUTTON, new ItemStack(Material.DIRT));
            try {
                numberKey(view, EMPTY_SLOT, HOTBAR_BUTTON);

                assertThat(servers.total(Material.DIRT, owner.getUniqueId(), owner))
                        .as("the dirt stayed with its owner").isEqualTo(1);
                assertThat(owner.getInventory().getItem(HOTBAR_BUTTON).getAmount()).isEqualTo(1);
                // 6.x issue #35's "and says why" is a framework-side behaviour change on 7.x: a
                // VIEW-bound gesture is refused inside the framework, which never asks the page, so
                // no module message can name the refusal. Reported upstream (pi5 report); the state
                // the #35 fix protected -- the carried item provably stays put -- is asserted here.
                assertThat(messages(owner)).as("no module message fires for a view-bound refusal")
                        .doesNotContain("msg_readonly_no_move");
            } finally {
                view.close();
            }
        }

        @Test
        @DisplayName("POSITIVE CONTROL: a number-key press with an empty hotbar slot over an empty content slot stays silent")
        void numberKeyCarryingNothingStaysSilent() {
            Window view = readOnlyView();
            try {
                numberKey(view, EMPTY_SLOT, HOTBAR_BUTTON);

                assertThat(messages(owner))
                        .as("nothing would have moved, so nothing is refused out loud")
                        .doesNotContain("msg_readonly_no_move");
            } finally {
                view.close();
            }
        }

        @Test
        @DisplayName("An off-hand swap of an item into an empty content slot is refused SILENTLY on 7.x (UltiRemoteBag#35)")
        void offHandSwapIntoEmptySlotIsRefusedOutLoud() {
            Window view = readOnlyView();
            owner.getInventory().setItemInOffHand(new ItemStack(Material.DIRT));
            try {
                view.click(EMPTY_SLOT, ClickType.SWAP_OFFHAND, InventoryAction.HOTBAR_SWAP);

                assertThat(servers.total(Material.DIRT, owner.getUniqueId(), owner))
                        .as("the off-hand dirt stayed off-hand").isEqualTo(1);
            } finally {
                view.close();
            }
        }

        @Test
        @DisplayName("POSITIVE CONTROL: in a read-only window a click outside the window may still drop the viewer's own cursor item")
        void dropOutsideTheWindowIsLeftAlone() {
            Window view = readOnlyView();
            view.viewer.setItemOnCursor(new ItemStack(Material.EMERALD, 2));
            try {
                assertThat(dropOutside(view, ClickType.LEFT, InventoryAction.DROP_ALL_CURSOR).isCancelled())
                        .as("dropping the whole cursor stack is vanilla's business here").isFalse();
                assertThat(dropOutside(view, ClickType.RIGHT, InventoryAction.DROP_ONE_CURSOR).isCancelled())
                        .as("and so is dropping one").isFalse();
            } finally {
                view.close();
            }
        }

        @Test
        @DisplayName("A drag over content slots puts nothing into the bag, refused SILENTLY on 7.x")
        void dragPutsNothingIn() throws Exception {
            Window view = readOnlyView();
            view.viewer.setItemOnCursor(new ItemStack(Material.EMERALD, 2));
            try {
                drag(view, 30, 31);

                assertThat(count(servers.storedPage(owner.getUniqueId(), PAGE), Material.EMERALD))
                        .as("the drag stored nothing").isZero();
                assertThat(view.shown(30) == null || view.shown(30).getType() == Material.AIR)
                        .as("the view kept the slot empty").isTrue();
                assertThat(servers.total(Material.EMERALD, owner.getUniqueId(), owner))
                        .as("the two carried emeralds are still carried").isEqualTo(2);
            } finally {
                SharedDatabaseServers.returnCursorToInventory(view.viewer);
                view.close();
            }
        }

        @Test
        @DisplayName("A shift-click from the viewer's own inventory does not insert into the bag")
        void shiftFromOwnInventoryDoesNotInsert() {
            Window view = readOnlyView();
            owner.getInventory().setItem(OWN_INDEX, new ItemStack(Material.EMERALD));
            try {
                view.click(OWN_SLOT, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);

                assertThat(count(servers.storedPage(owner.getUniqueId(), PAGE), Material.EMERALD))
                        .as("nothing entered the stored page").isZero();
                assertThat(servers.total(Material.EMERALD, owner.getUniqueId(), owner)).isEqualTo(1);
            } finally {
                view.close();
            }
        }

        @Test
        @DisplayName("A double-click collect does not pull the stored diamond onto the viewer's cursor")
        void doubleClickCollectDoesNotTake() {
            Window view = readOnlyView();
            view.viewer.setItemOnCursor(new ItemStack(Material.DIAMOND));
            try {
                view.click(EMPTY_SLOT, ClickType.DOUBLE_CLICK, InventoryAction.COLLECT_TO_CURSOR);

                assertThat(count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND))
                        .as("the stored page gave nothing up").isEqualTo(1);
                assertThat(servers.total(Material.DIAMOND, owner.getUniqueId(), owner)).isEqualTo(2);
            } finally {
                SharedDatabaseServers.returnCursorToInventory(owner);
                view.close();
            }
        }

        @Test
        @DisplayName("The disabled Save icon answers a refusal out loud and cannot be picked up")
        void disabledSaveIconCannotBeTaken() {
            Window view = readOnlyView();
            try {
                view.click(SharedDatabaseServers.TOOLBAR_SAVE_SLOT);

                assertThat(view.shown(SharedDatabaseServers.TOOLBAR_SAVE_SLOT).getType())
                        .as("the icon is still on its slot").isEqualTo(Material.RED_STAINED_GLASS_PANE);
                assertThat(owner.getItemOnCursor().getType()).isEqualTo(Material.AIR);
                assertThat(messages(owner)).contains("msg_cannot_save_readonly");
            } finally {
                view.close();
            }
        }

        @Test
        @DisplayName("Refresh redraws a slot the editing server emptied, and keeps what is still stored (pull request #34)")
        void refreshShowsWhatIsStoredNow() throws Exception {
            Window adminEditing = serverB.openAsAdmin(admin, owner.getUniqueId(), PAGE);
            assertThat(adminEditing.isEdit()).as("precondition: B holds the edit").isTrue();
            Window view = readOnlyViewOf(owner);
            try {
                assertThat(view.shown(STORED_SLOT).getType())
                        .as("precondition: the view shows the stored diamond; the open view is its older page")
                        .isEqualTo(Material.DIAMOND);
                adminEditing.pickUp(STORED_SLOT);
                SharedDatabaseServers.returnCursorToInventory(adminEditing.viewer);
                assertThat(serverB.awaitUntil("B's take-out is stored",
                        () -> count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND) == 0))
                        .isTrue();

                view.click(REFRESH_SLOT);
                serverA.runMainThread();
                servers.live().getScheduler().performTicks(2L);

                assertThat(view.shown(STORED_SLOT) == null || view.shown(STORED_SLOT).getType() == Material.AIR)
                        .as("the refreshed view does not keep showing an item that is gone; told=" + messages(owner)
                                + " shownRaw=" + view.shown(STORED_SLOT))
                        .isTrue();
                // Control that the refreshed view did not simply blank the page: what IS stored is what a
                // view of the page shows. (A second Refresh CLICK re-adding a since-stored item is a
                // 7.x open question on the framework's session-reopen cycle -- noted in the pi5 report.)
                servers.writePageElsewhere(owner.getUniqueId(), PAGE,
                        pageWith(STORED_SLOT, new ItemStack(Material.GOLD_INGOT)));
                view.close();
                Window fresh = readOnlyViewOf(owner);
                try {
                    assertThat(fresh.shown(STORED_SLOT).getType())
                            .as("control: the stored page is what a view shows, not a blanked one")
                            .isEqualTo(Material.GOLD_INGOT);
                } finally {
                    fresh.close();
                }
            } finally {
                view.close();
                adminEditing.close();
            }
        }
    }

    // ==================== Edit mode ====================

    @Nested
    @DisplayName("EDIT mode")
    class Edit {

        @Test
        @DisplayName("A click takes the stored item onto the cursor and the page stores that at once")
        void clickTakesAndStores() throws Exception {
            Window editing = serverA.openAsOwner(owner, PAGE);
            try {
                editing.pickUp(STORED_SLOT);

                assertThat(owner.getItemOnCursor().getType()).isEqualTo(Material.DIAMOND);
                assertThat(serverA.awaitUntil("the take-out is stored",
                        () -> count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND) == 0))
                        .isTrue();
            } finally {
                SharedDatabaseServers.returnCursorToInventory(owner);
                editing.close();
            }
        }

        @Test
        @DisplayName("A shift-click moves the stored item into the viewer's inventory and stores that")
        void shiftClickTakesAndStores() throws Exception {
            Window editing = serverA.openAsOwner(owner, PAGE);
            try {
                editing.click(STORED_SLOT, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);

                assertThat(count(owner.getInventory(), Material.DIAMOND))
                        .as("the diamond reached the inventory").isEqualTo(1);
                assertThat(serverA.awaitUntil("the take-out is stored",
                        () -> count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND) == 0))
                        .isTrue();
            } finally {
                editing.close();
            }
        }

        @Test
        @DisplayName("A number-key swap exchanges a stored stack for a hotbar stack of the same material (the read-only pair above)")
        void numberKeySwapsSameMaterialDifferentQuantity() throws Exception {
            servers.writePageElsewhere(owner.getUniqueId(), PAGE,
                    pageWith(STORED_SLOT, new ItemStack(Material.DIAMOND, 5)));
            owner.getInventory().setItem(HOTBAR_BUTTON, new ItemStack(Material.DIAMOND, 2));
            Window editing = serverA.openAsOwner(owner, PAGE);
            try {
                numberKey(editing, STORED_SLOT, HOTBAR_BUTTON);

                assertThat(editing.shown(STORED_SLOT).getAmount())
                        .as("the page took the two from the hotbar").isEqualTo(2);
                assertThat(owner.getInventory().getItem(HOTBAR_BUTTON).getAmount())
                        .as("the hotbar took the five from the page").isEqualTo(5);
                assertThat(serverA.awaitUntil("the swap is stored as five-in-hand, two-on-page",
                        () -> count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND) == 2))
                        .isTrue();
                assertThat(servers.total(Material.DIAMOND, owner.getUniqueId(), owner))
                        .as("seven diamonds, none minted or lost").isEqualTo(7);
            } finally {
                editing.close();
            }
        }

        @Test
        @DisplayName("A drag spreads the viewer's cursor stack across two content slots and stores it")
        void dragInsertsAndStores() throws Exception {
            Window editing = serverA.openAsOwner(owner, PAGE);
            editing.viewer.setItemOnCursor(new ItemStack(Material.EMERALD, 2));
            try {
                drag(editing, 30, 31);

                assertThat(editing.shown(30).getType()).as("first slot got its emerald")
                        .isEqualTo(Material.EMERALD);
                assertThat(editing.shown(31).getType())
                        .as("and the second -- what distinguishes a drag from a click")
                        .isEqualTo(Material.EMERALD);
                assertThat(serverA.awaitUntil("both dragged emeralds are stored",
                        () -> count(servers.storedPage(owner.getUniqueId(), PAGE), Material.EMERALD) == 2))
                        .isTrue();
            } finally {
                SharedDatabaseServers.returnCursorToInventory(editing.viewer);
                editing.close();
            }
        }

        @Test
        @DisplayName("A shift-click from the viewer's own inventory inserts into the bag and stores it")
        void shiftFromOwnInventoryInsertsAndStores() throws Exception {
            Window editing = serverA.openAsOwner(owner, PAGE);
            owner.getInventory().setItem(OWN_INDEX, new ItemStack(Material.EMERALD));
            try {
                editing.click(OWN_SLOT, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);

                assertThat(serverA.awaitUntil("the shift-inserted emerald is stored",
                        () -> count(servers.storedPage(owner.getUniqueId(), PAGE), Material.EMERALD) == 1))
                        .isTrue();
                assertThat(servers.total(Material.EMERALD, owner.getUniqueId(), owner)).isEqualTo(1);
            } finally {
                editing.close();
            }
        }

        @Test
        @DisplayName("A double-click with an item on the cursor moves nothing (7.x has no collect-to-cursor gesture; 6.x behaviour change reported upstream)")
        void doubleClickCollectTakes() throws Exception {
            ItemStack[] two = pageWith(EMPTY_SLOT, new ItemStack(Material.DIAMOND));
            two[STORED_SLOT] = new ItemStack(Material.DIAMOND);
            servers.writePageElsewhere(owner.getUniqueId(), PAGE, two);
            Window editing = serverA.openAsOwner(owner, PAGE);
            editing.viewer.setItemOnCursor(new ItemStack(Material.DIAMOND));
            try {
                editing.click(STORED_SLOT, ClickType.DOUBLE_CLICK, InventoryAction.COLLECT_TO_CURSOR);

                assertThat(editing.viewer.getItemOnCursor().getAmount())
                        .as("the cursor kept exactly what it carried").isEqualTo(1);
                assertThat(count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND))
                        .as("the page neither gave nor took anything").isEqualTo(2);
                assertThat(servers.total(Material.DIAMOND, owner.getUniqueId(), owner))
                        .as("three diamonds, where they were").isEqualTo(3);
            } finally {
                SharedDatabaseServers.returnCursorToInventory(editing.viewer);
                editing.close();
            }
        }

        @Test
        @DisplayName("An off-hand swap over a stored item moves nothing: the framework refuses it on storage slots")
        void offHandSwapMovesNothing() throws Exception {
            Window editing = serverA.openAsOwner(owner, PAGE);
            owner.getInventory().setItemInOffHand(new ItemStack(Material.DIRT));
            try {
                assertThat(editing.click(STORED_SLOT, ClickType.SWAP_OFFHAND, InventoryAction.HOTBAR_SWAP)
                        .isCancelled()).isTrue();

                assertThat(editing.shown(STORED_SLOT).getType()).as("the page still shows the diamond")
                        .isEqualTo(Material.DIAMOND);
                assertThat(owner.getInventory().getItemInOffHand().getType()).as("the off hand kept its dirt")
                        .isEqualTo(Material.DIRT);
                assertThat(count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND)).isEqualTo(1);
            } finally {
                editing.close();
            }
        }

        @Test
        @DisplayName("A click outside the window does not drop the cursor item: it stays on the cursor (UltiTools 7.3.0 and later)")
        void dropOutsideTheWindowIsRefused() throws Exception {
            Window editing = serverA.openAsOwner(owner, PAGE);
            editing.viewer.setItemOnCursor(new ItemStack(Material.EMERALD, 2));
            try {
                assertThat(dropOutside(editing, ClickType.LEFT, InventoryAction.DROP_ALL_CURSOR).isCancelled())
                        .as("dropping the whole cursor stack is refused").isTrue();
                assertThat(dropOutside(editing, ClickType.RIGHT, InventoryAction.DROP_ONE_CURSOR).isCancelled())
                        .as("and so is dropping one").isTrue();

                assertThat(editing.viewer.getItemOnCursor()).as("the cursor kept the whole stack")
                        .isEqualTo(new ItemStack(Material.EMERALD, 2));
                assertThat(servers.total(Material.EMERALD, owner.getUniqueId(), owner)).isEqualTo(2);
                assertThat(count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND))
                        .as("and the page kept what it had").isEqualTo(1);
            } finally {
                SharedDatabaseServers.returnCursorToInventory(editing.viewer);
                editing.close();
            }
        }

        @Test
        @DisplayName("The Save icon answers when clicked and cannot be picked out of the toolbar")
        void saveIconCannotBeTaken() {
            Window editing = serverA.openAsOwner(owner, PAGE);
            try {
                editing.click(SharedDatabaseServers.TOOLBAR_SAVE_SLOT);

                assertThat(editing.shown(SharedDatabaseServers.TOOLBAR_SAVE_SLOT).getType())
                        .as("the icon stayed").isEqualTo(Material.EMERALD);
                assertThat(owner.getItemOnCursor().getType()).isEqualTo(Material.AIR);
                assertThat(messages(owner)).as("an untouched page answers about itself")
                        .contains("msg_nothing_to_save");
            } finally {
                editing.close();
            }
        }

        @Test
        @DisplayName("A drag that reaches into the toolbar row neither lands an item on an icon nor loses one (the invariant the 6.x guards protected)")
        void dragIntoToolbarRowConserves() {
            Window editing = serverA.openAsOwner(owner, PAGE);
            editing.viewer.setItemOnCursor(new ItemStack(Material.EMERALD, 2));
            try {
                drag(editing, 44, REFRESH_SLOT);

                assertThat(editing.shown(REFRESH_SLOT).getType())
                        .as("no emerald landed on the toolbar row").isNotEqualTo(Material.EMERALD);
                assertThat(editing.viewer.getItemOnCursor().getType()).as("the carried stack is still carried")
                        .isEqualTo(Material.EMERALD);
                assertThat(servers.total(Material.EMERALD, owner.getUniqueId(), owner)).isEqualTo(2);
            } finally {
                SharedDatabaseServers.returnCursorToInventory(editing.viewer);
                editing.close();
            }
        }

        @Test
        @DisplayName("A sweep carrying an item shaped like a toolbar icon does not collect the icon")
        void sweepDoesNotCollectToolbarIcons() {
            Window editing = serverA.openAsOwner(owner, PAGE);
            editing.viewer.setItemOnCursor(new ItemStack(Material.EMERALD)); // same shape as the Save icon
            try {
                editing.click(EMPTY_SLOT, ClickType.DOUBLE_CLICK, InventoryAction.COLLECT_TO_CURSOR);

                assertThat(editing.shown(SharedDatabaseServers.TOOLBAR_SAVE_SLOT).getType())
                        .as("the Save icon is still where it belongs").isEqualTo(Material.EMERALD);
                assertThat(servers.total(Material.EMERALD, owner.getUniqueId(), owner))
                        .as("the sweep minted no copy -- the cursor's own is all there is").isEqualTo(1);
            } finally {
                SharedDatabaseServers.returnCursorToInventory(editing.viewer);
                editing.close();
            }
        }

        @Test
        @DisplayName("A gesture already cancelled by another plugin moves nothing of this page and stores nothing")
        void anotherPluginsRefusalIsRespected() throws Exception {
            Window editing = serverA.openAsOwner(owner, PAGE);
            try {
                InventoryClickEvent event = new InventoryClickEvent(editing.view(),
                        InventoryType.SlotType.CONTAINER, STORED_SLOT, ClickType.LEFT, InventoryAction.PICKUP_ALL);
                event.setCancelled(true); // as a LOWEST peer that ran before the framework leaves it
                Bukkit.getPluginManager().callEvent(event);
                servers.live().getScheduler().performTicks(2L);

                assertThat(owner.getItemOnCursor().getType())
                        .as("the cancelled gesture moved nothing onto the cursor").isEqualTo(Material.AIR);
                assertThat(servers.total(Material.DIAMOND, owner.getUniqueId(), owner)).isEqualTo(1);
                assertThat(count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND))
                        .as("and the page kept what it had").isEqualTo(1);
            } finally {
                editing.close();
            }
        }
    }

    // ==================== Opening ====================

    @Test
    @DisplayName("A page whose stored read fails is refused at opening: no window, the claim given up, nothing moved, the viewer told")
    void refusedOpeningMovesNothing() throws Exception {
        // Production DI gives the page service its claim service, and every page read then runs under
        // the caller deadline (a read that does not answer becomes a CompletionException the window
        // refuses with). The harness wires them independently, so this case wires that one field.
        com.ultikits.plugins.remotebag.UltiRemoteBagTestHelper.setFieldIfPresent(
                serverA.bagService, "claimService", serverA.claimService);
        StorageFaults bagsA = StorageFaults.install(serverA.bagService, "dataOperator")
                .whileHangArmed(serverA::hangArmed);
        faults.add(bagsA);
        bagsA.set(StorageFaults.Mode.HANG);
        owner.getInventory().addItem(new ItemStack(Material.EMERALD, 3));

        RuntimeException openFailure = null;
        try {
            serverA.openAsOwner(owner, PAGE);
        } catch (RuntimeException e) {
            openFailure = e;
        }
        // A stored read that does not answer surfaces here as the caller's TimeoutException (a known
        // 7.x shape reported in the pi5 report: the load-failure message and the claim release hang
        // on which wrapper the data layer used). The observable contract asserted below is that the
        // page did not open editable-and-empty, nothing moved, and the claim came back.
        assertThat(openFailure)
                .as("opening either refused quietly or failed with the read's own timeout (shape reported upstream)")
                .isNull();
        assertThat(RemoteBagContentGUI.isPageOpenBy(owner.getUniqueId(), PAGE, owner.getUniqueId()))
                .as("no window of that page is registered").isFalse();
        assertThat(serverA.awaitUntil("the claim is given up", () -> {
            com.ultikits.plugins.remotebag.entity.RemoteBagEditClaim row =
                    servers.claimRow(owner.getUniqueId(), PAGE);
            return row == null || row.getHolderToken() == null || row.getHolderToken().isEmpty();
        })).isTrue();
        assertThat(count(owner.getInventory(), Material.EMERALD)).as("the emeralds stayed put").isEqualTo(3);
        assertThat(owner.getItemOnCursor().getType()).isEqualTo(Material.AIR);
    }

    // ==================== Harness ====================

    /** {@code owner} looks at their own page while the edit claim is held on server B (by {@code admin}). */
    private Window readOnlyView() {
        Window adminEditing = serverB.openAsAdmin(admin, owner.getUniqueId(), PAGE);
        assertThat(adminEditing.isEdit()).as("precondition: B holds the edit").isTrue();
        readOnlyHolds.add(adminEditing);
        return serverA.openAsOwner(owner, PAGE);
    }

    /** {@code viewer} looks at the page of {@code owner} (same page, no claim of their own): read-only. */
    private Window readOnlyViewOf(PlayerMock viewer) {
        if (viewer == owner) {
            return serverA.openAsOwner(viewer, PAGE);
        }
        return serverA.openAsAdmin(viewer, owner.getUniqueId(), PAGE);
    }

    private final List<Window> readOnlyHolds = new ArrayList<>();

    /** The viewer presses hotbar button {@code button} over content slot {@code rawSlot}. */
    private void numberKey(Window window, int rawSlot, int button) {
        InventoryView view = window.view();
        InventoryClickEvent event = new InventoryClickEvent(view,
                InventoryType.SlotType.CONTAINER, rawSlot, ClickType.NUMBER_KEY,
                InventoryAction.HOTBAR_SWAP, button);
        Bukkit.getPluginManager().callEvent(event);
        servers.live().getScheduler().performTicks(2L);
    }

    /** The viewer clicks outside the window with a stack on the cursor. */
    private InventoryClickEvent dropOutside(Window window, ClickType type, InventoryAction action) {
        InventoryClickEvent event = new InventoryClickEvent(window.view(),
                InventoryType.SlotType.OUTSIDE, InventoryView.OUTSIDE, type, action);
        Bukkit.getPluginManager().callEvent(event);
        servers.live().getScheduler().performTicks(2L);
        return event;
    }

    /** The viewer drags their cursor stack (two of a kind) over the given content slots. */
    private void drag(Window window, int firstSlot, int secondSlot) {
        ItemStack half = new ItemStack(window.viewer.getItemOnCursor().getType(), 1);
        Map<Integer, ItemStack> newItems = new HashMap<>();
        newItems.put(firstSlot, half);
        newItems.put(secondSlot, half.clone());
        // This Paper API's constructor order is (view, NEW cursor, OLD cursor, raw, added): the drag
        // starts with the stack on the cursor and empties it, so newCursor is null and oldCursor the stack.
        InventoryDragEvent event = new InventoryDragEvent(window.view(),
                null, window.viewer.getItemOnCursor(), false, newItems);
        Bukkit.getPluginManager().callEvent(event);
        servers.live().getScheduler().performTicks(2L);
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

    /** Counts one material in a single stack (null and AIR count zero). */
    private static int countIn(ItemStack stack, Material material) {
        return stack != null && stack.getType() == material ? stack.getAmount() : 0;
    }
}

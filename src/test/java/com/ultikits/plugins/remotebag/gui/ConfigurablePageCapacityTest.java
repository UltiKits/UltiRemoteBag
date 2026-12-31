package com.ultikits.plugins.remotebag.gui;

import com.ultikits.plugins.remotebag.UltiRemoteBag;
import com.ultikits.plugins.remotebag.config.RemoteBagConfig;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.FrameworkLive;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.Server;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.Window;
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


import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.count;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Configurable bag capacity and lossless overflow (UltiRemoteBag#38) on the 7.x container window.
 *
 * <p>The 7.x window keeps 6.x's contract: the container always addresses all 54 slots, the shown
 * window is {@code min(content_rows*9, 45)} content slots plus the toolbar row per screen, and a
 * page that stores an item beyond the configured capacity retains its whole row (and says so)
 * until that row is emptied -- shrinking never truncates. What 6.x checked against the GUI
 * library's inventory, this checks against the framework's own window: the shown items, the
 * physical top-inventory size, and the stored row.
 *
 * <p>Of the 6.x file's eight cases, "default remains 45 and old public constants remain
 * compatible" is pinned in {@code PageCapacityConfigTest} (capacity math, invalid values) and the
 * framework's own constants, and "both screens are saved together without releasing the session"
 * is pinned by {@code BagStorageFailureTest}'s three all-content-screens cases; they are not
 * repeated here. The main-menu denominator case lives with the main menu, in
 * {@code RemoteBagMainGUITest}.
 */
@DisplayName("Configurable bag capacity and lossless overflow, on the 7.x window (#38)")
@UltiToolsTest(UltiRemoteBag.class)
class ConfigurablePageCapacityTest {

    private static final int PAGE = 1;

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
    private RemoteBagConfig config;
    private PlayerMock owner;
    private PlayerMock admin;

    @BeforeEach
    void setUp(ServerMock server) throws Exception {
        servers = SharedDatabaseServers.start(new FrameworkLive(server, ui, scheduler), dir);
        serverA = servers.newServer("A");
        serverB = servers.newServer("B");
        serverA.healthyCallsGetAGenerousDeadline();
        serverB.healthyCallsGetAGenerousDeadline();
        config = servers.config();
        setCapacityRows(5);
        owner = servers.live().addPlayer("Owner" + NAME_SEQ.incrementAndGet());
        admin = servers.live().addPlayer("Admin" + NAME_SEQ.incrementAndGet());
    }

    @AfterEach
    void tearDown() throws Exception {
        servers.kickAllPlayers();
        setCapacityRows(5);
        try {
            assertThat(serverA.stopClaimService()).as("server A pools ended").isTrue();
            assertThat(serverB.stopClaimService()).as("server B pools ended").isTrue();
        } finally {
            servers.stop();
        }
    }

    @Test
    @DisplayName("Configured capacity controls the shown content slots and the physical window height")
    void configuredCapacityControlsTheWindow() {
        setCapacityRows(1);
        servers.seedPage(owner.getUniqueId(), PAGE, emptyPage());
        Window small = serverA.openAsOwner(owner, PAGE);
        try {
            assertThat(small.isEdit()).as("precondition: the owner edits").isTrue();
            assertThat(small.view().getTopInventory().getSize())
                    .as("one content row plus the toolbar row").isEqualTo(18);
            // The 6.x toolbar followed the window's real size; so does the 7.x grid: save is the
            // last column of THIS window's last row.
            assertThat(small.shown(17).getType())
                    .as("save icon at the small window's toolbar row").isEqualTo(Material.EMERALD);
            assertThat(small.shown(9).getType())
                    .as("back icon at the small window's toolbar row").isEqualTo(Material.ARROW);
            assertThat(small.shown(11).getType())
                    .as("close icon at the small window's toolbar row").isEqualTo(Material.BARRIER);
            // The ninth slot of the row is the last content slot: the row after it is the toolbar,
            // and nothing binds past the configured capacity.
            owner.setItemOnCursor(new ItemStack(Material.DIAMOND));
            small.place(8);
            assertThat(serverA.awaitUntil("the diamond in the last content slot is stored",
                    () -> count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND) == 1)).isTrue();
        } finally {
            small.close();
        }
    }

    @Test
    @DisplayName("Shrinking retains a stored slot 53, exposes it on the second screen, and shrinks only after it is emptied")
    void shrinkingRetainsTheOverflowRow() {
        setCapacityRows(5);
        ItemStack[] page = emptyPage();
        page[53] = new ItemStack(Material.EMERALD);
        servers.seedPage(owner.getUniqueId(), PAGE, page);

        Window editing = serverA.openAsOwner(owner, PAGE);
        try {
            assertThat(messages(owner)).as("the retained row is stated to the player")
                    .contains("msg_capacity_retained");
            assertThat(editing.view().getTopInventory().getSize())
                    .as("the configured five rows of content; the retained row is the second screen").isEqualTo(54);
            assertThat(editing.shown(45).getType()).isEqualTo(Material.OAK_DOOR);
            assertThat(editing.shown(50).getType()).isEqualTo(Material.ARROW);
            nextScreen(editing);
            assertThat(editing.shown(48).getType()).isEqualTo(Material.ARROW);
            editing.click(48);
            assertThat(editing.shown(50).getType()).isEqualTo(Material.ARROW);
            nextScreen(editing);
            assertThat(editing.shown(8))
                    .as("slot 53 is shown on the second screen, at its real index").isEqualTo(new ItemStack(Material.EMERALD));

            editing.pickUp(8);
            SharedDatabaseServers.returnCursorToInventory(owner);
            assertThat(serverA.awaitUntil("taking the emerald out is written",
                    () -> count(servers.storedPage(owner.getUniqueId(), PAGE), Material.EMERALD) == 0)).isTrue();
        } finally {
            editing.close();
        }

        Window after = serverA.openAsOwner(owner, PAGE);
        try {
            // The 7.x window is (configured rows + 1 toolbar row) tall whatever is stored; what the
            // retained row adds is the SECOND content screen. Shrinking means that screen goes away.
            assertThat(after.view().getTopInventory().getItem(50).getType())
                    .as("the Next-screen button is gone once the retained row is empty")
                    .isEqualTo(Material.GRAY_STAINED_GLASS_PANE);
        } finally {
            after.close();
        }
    }

    @Test
    @DisplayName("Last-screen unused slots accept no items and give up no filler icons")
    void unusedTailSlotsAreInert() {
        setCapacityRows(5);
        ItemStack[] page = emptyPage();
        page[45] = new ItemStack(Material.DIAMOND); // only the first slot of the retained row is filled
        servers.seedPage(owner.getUniqueId(), PAGE, page);

        Window editing = serverA.openAsOwner(owner, PAGE);
        try {
            nextScreen(editing);
            owner.setItemOnCursor(new ItemStack(Material.GOLD_INGOT));
            editing.place(9); // the first tail slot on this screen: displayed filler past the page's last row
            assertThat(editing.shown(9).getType())
                    .as("a tail slot accepts no item -- it still shows its filler").isEqualTo(Material.GRAY_STAINED_GLASS_PANE);
            assertThat(owner.getItemOnCursor().getType())
                    .as("a refused gesture never moves the item: the gold stayed on the cursor")
                    .isEqualTo(Material.GOLD_INGOT);
            owner.setItemOnCursor(null);

            editing.pickUp(10); // a filler glass on the same screen
            assertThat(owner.getItemOnCursor().getType() == Material.AIR ? null : owner.getItemOnCursor())
                    .as("the filler icon is decoration: it never lands on the cursor").isNull();
            assertThat(editing.shown(10).getType())
                    .as("and it stays in its slot").isEqualTo(Material.GRAY_STAINED_GLASS_PANE);
        } finally {
            editing.close();
        }
    }

    @Test
    @DisplayName("A read-only window still exposes the retained overflow, and still refuses every move")
    void readOnlyNavigationExposesOverflowAndRefusesMovement() {
        setCapacityRows(5);
        ItemStack[] page = emptyPage();
        page[53] = new ItemStack(Material.EMERALD);
        servers.seedPage(owner.getUniqueId(), PAGE, page);
        // Server B holds the edit; the owner on A sees a read-only copy.
        Window bEditing = serverB.openAsOwner(owner, PAGE);
        assertThat(bEditing.isEdit()).as("precondition: B edits").isTrue();

        Window view = serverA.openAsOwner(owner, PAGE);
        try {
            assertThat(view.isReadOnly()).as("precondition: read-only on A").isTrue();
            nextScreen(view);
            assertThat(view.shown(8))
                    .as("the read-only window shows the overflow row too").isEqualTo(new ItemStack(Material.EMERALD));
            view.pickUp(8);
            assertThat(owner.getItemOnCursor().getType() == Material.AIR ? null : owner.getItemOnCursor())
                    .as("and nothing leaves it").isNull();
            assertThat(servers.storedPage(owner.getUniqueId(), PAGE)[53])
                    .as("the row is untouched in the store").isEqualTo(new ItemStack(Material.EMERALD));
        } finally {
            view.close();
            bEditing.close();
        }
    }

    @Test
    @DisplayName("A capacity reload cannot resize or truncate an already-open editing window")
    void reloadLeavesAnOpenWindowAlone() {
        setCapacityRows(5);
        servers.seedPage(owner.getUniqueId(), PAGE, emptyPage());
        Window editing = serverA.openAsOwner(owner, PAGE);
        try {
            // /ul reload UltiRemoteBag re-binds the configuration bean in place; the open window
            // captured its layout at open (design: an open window's layout is fixed to next open).
            setCapacityRows(1);

            assertThat(editing.view().getTopInventory().getSize())
                    .as("the open window keeps its size").isEqualTo(54);
            owner.setItemOnCursor(new ItemStack(Material.DIAMOND));
            editing.place(40); // a slot the NEW capacity would not show
            assertThat(serverA.awaitUntil("the deep-slot place is written",
                    () -> count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND) == 1)).isTrue();
            assertThat(editing.shown(40)).isEqualTo(new ItemStack(Material.DIAMOND));
        } finally {
            editing.close();
        }

        Window after = serverA.openAsOwner(owner, PAGE);
        try {
            assertThat(after.view().getTopInventory().getSize())
                    .as("a newly opened window does follow the new capacity -- until its own retained-row rule").isEqualTo(18);
        } finally {
            after.close();
        }
    }

    // ==================== Harness helpers ====================

    private void setCapacityRows(int rows) {
        config.setContentRows(rows);
    }

    private static ItemStack[] emptyPage() {
        return new ItemStack[RemoteBagConfig.MAX_ADDRESSABLE_SLOTS];
    }

    /** Clicks this window's Next-screen button (toolbar column 5 of its last row). */
    private void nextScreen(Window window) {
        int lastRow = window.view().getTopInventory().getSize() / 9 - 1;
        window.click(lastRow * 9 + 5);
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

package com.ultikits.plugins.remotebag.commands;

import com.ultikits.plugins.remotebag.UltiRemoteBag;
import com.ultikits.plugins.remotebag.entity.BagLockInfo;
import com.ultikits.plugins.remotebag.enums.AccessMode;
import com.ultikits.plugins.remotebag.enums.LockType;
import com.ultikits.plugins.remotebag.gui.RemoteBagContentGUI;
import com.ultikits.plugins.remotebag.service.RemoteBagService;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.FrameworkLive;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.Server;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.Window;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.ui.UiService;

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
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Re-running {@code /bag <page>} or {@code /bag see <player> <page>} on a page the sender already
 * holds in edit mode (UltiRemoteBag#41), on the 7.x UI stack.
 *
 * <p>6.x pinned this with the GUI library's own listener; 7.x moved the hazard: the framework ends
 * a player's open session only when the new window is shown, which is AFTER the lock service has
 * answered "own lock, keep editing". {@code BagCommand} therefore closes the sender's open page
 * (settling its write and releasing its lock) before it asks. Everything here is real: the command,
 * the lock service, the claim service over a shared store, and framework windows opened, clicked
 * and closed through real events (the {@link SharedDatabaseServers} harness). The page the viewer
 * is looking at is read with {@link RemoteBagContentGUI#isPageOpenBy} and the access mode with
 * {@code BagLockService#getCurrentAccessMode} -- the 7.x answers to 6.x's
 * {@code InventoryAPI.getInstance().getPlayersCurrentGui(v)}.
 */
@DisplayName("Re-opening a page you already hold keeps its lock (UltiRemoteBag#41)")
@UltiToolsTest(UltiRemoteBag.class)
class BagReopenKeepsLockTest {

    private static final int PAGE = 1;
    private static final int CONTENT_SLOT = 0;

    /** Unique names per case: {@code Bukkit.getPlayerExact} answers with the earliest player that ever used a name. */
    private static final AtomicInteger NAME_SEQ = new AtomicInteger();

    @Autowired
    private UiService ui;
    @Autowired
    private Scheduler scheduler;

    @TempDir
    Path dir;

    private SharedDatabaseServers servers;
    private Server serverA;
    private PlayerMock owner;
    private PlayerMock admin;

    @BeforeEach
    void setUp(ServerMock server) throws Exception {
        servers = SharedDatabaseServers.start(new FrameworkLive(server, ui, scheduler), dir);
        serverA = servers.newServer("A");
        serverA.healthyCallsGetAGenerousDeadline();
        owner = servers.live().addPlayer("Owner" + NAME_SEQ.incrementAndGet());
        admin = servers.live().addPlayer("Admin" + NAME_SEQ.incrementAndGet());
        admin.setOp(true);
        // /bag see resolves its target through getOfflinePlayer(name).hasPlayedBefore().
        server.getPlayerList().setFirstPlayed(owner.getUniqueId(), 1L);
        // The owner's page 1 exists and is empty.
        servers.seedPage(owner.getUniqueId(), PAGE, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
    }

    @AfterEach
    void tearDown() throws Exception {
        servers.kickAllPlayers();
        try {
            assertThat(serverA.stopClaimService()).as("server A storage pools ended").isTrue();
        } finally {
            servers.stop();
        }
    }

    private BagCommand command() {
        return serverA.command();
    }

    /** Runs a command and lets the framework's window-open dispatch reach the viewer (two lane ticks). */
    private void run(Runnable command) {
        command.run();
        servers.live().getScheduler().performTicks(2L);
    }

    @Test
    @DisplayName("Control: the first /bag 1 takes the owner's lock")
    void firstOpenTakesTheOwnersLock() {
        run(() -> command().openPage(owner, PAGE));

        assertOwnerHoldsTheLock("control: this harness's first open does lock the page");
        assertThat(RemoteBagContentGUI.isPageOpenBy(owner.getUniqueId(), PAGE, owner.getUniqueId()))
                .as("control: the page is open").isTrue();
    }

    @Test
    @DisplayName("After the owner re-runs /bag 1 on the open page, the owner still holds the lock")
    void ownerRerunKeepsTheLock() {
        run(() -> command().openPage(owner, PAGE));
        assertOwnerHoldsTheLock("precondition: the first open locked the page");

        run(() -> command().openPage(owner, PAGE));

        assertOwnerHoldsTheLock("the re-run must leave page 1 locked by its owner");
        assertThat(RemoteBagContentGUI.isPageOpenBy(owner.getUniqueId(), PAGE, owner.getUniqueId()))
                .as("the owner is looking at page 1 again").isTrue();
        assertThat(serverA.lockService.getCurrentAccessMode(owner.getUniqueId(), PAGE, owner.getUniqueId()))
                .as("in edit mode").isEqualTo(AccessMode.EDIT);
    }

    @Test
    @DisplayName("After the owner re-runs /bag 1, an administrator's /bag see opens read-only")
    void ownerRerunLeavesTheAdminReadOnly() {
        run(() -> command().openPage(owner, PAGE));
        run(() -> command().openPage(owner, PAGE));

        run(() -> command().seePlayerBagPage(admin, owner.getName(), PAGE));

        assertThat(RemoteBagContentGUI.isPageOpenBy(owner.getUniqueId(), PAGE, admin.getUniqueId()))
                .as("the administrator's page opened").isTrue();
        assertThat(serverA.lockService.getCurrentAccessMode(owner.getUniqueId(), PAGE, admin.getUniqueId()))
                .as("a second editor on the owner's open page is exactly the defect")
                .isEqualTo(AccessMode.READ_ONLY);
        assertOwnerHoldsTheLock("and the administrator's open did not take the lock");
    }

    @Test
    @DisplayName("Mirror: after an administrator re-runs /bag see on a page they hold, the owner is blocked")
    void adminRerunKeepsTheAdminLock() {
        run(() -> command().seePlayerBagPage(admin, owner.getName(), PAGE));
        assertAdminHoldsTheLock("precondition: the administrator took the edit lock");

        run(() -> command().seePlayerBagPage(admin, owner.getName(), PAGE));

        assertAdminHoldsTheLock("the re-run must leave page 1 locked by the administrator");
        assertThat(serverA.lockService.getCurrentAccessMode(owner.getUniqueId(), PAGE, admin.getUniqueId()))
                .as("still editing").isEqualTo(AccessMode.EDIT);

        assertThat(serverA.lockService.ownerOpen(owner.getUniqueId(), PAGE, owner).isSuccess())
                .as("the owner must wait while the administrator edits, not become a second editor")
                .isFalse();
    }

    @Test
    @DisplayName("An item placed into the page before the re-run is in the stored page and in the re-opened page")
    void anEditBeforeTheRerunIsKept() {
        run(() -> command().openPage(owner, PAGE));
        placeFromCursorIntoContentSlot(owner, PAGE, CONTENT_SLOT, new ItemStack(Material.DIAMOND));
        assertThat(serverA.awaitUntil("the placed diamond is stored",
                () -> servers.storedPage(owner.getUniqueId(), PAGE)[CONTENT_SLOT] != null))
                .as("write-on-change stores the diamond before anything else happens").isTrue();

        run(() -> command().openPage(owner, PAGE));

        assertThat(servers.storedPage(owner.getUniqueId(), PAGE)[CONTENT_SLOT])
                .as("the edit was written before the re-run decided the lock")
                .isEqualTo(new ItemStack(Material.DIAMOND));
        Window reopened = serverA.openAsOwner(owner, PAGE);
        try {
            assertThat(reopened.shown(CONTENT_SLOT))
                    .as("and the re-opened page shows it")
                    .isEqualTo(new ItemStack(Material.DIAMOND));
        } finally {
            reopened.close();
        }
    }

    @Test
    @DisplayName("A re-open the lock then refuses still settles the page that was open")
    void refusedReopenKeepsTheOpenPagesEdit() throws Exception {
        owner.addAttachment(MockBukkit.createMockPlugin("Perms"), "ultibag.pages.2", true);
        servers.seedPage(owner.getUniqueId(), 2, new ItemStack[SharedDatabaseServers.PAGE_SIZE]);
        // An administrator holds page 1's edit lock (they have it open), so the owner's /bag 1 is refused.
        run(() -> command().seePlayerBagPage(admin, owner.getName(), PAGE));
        assertAdminHoldsTheLock("precondition: the administrator holds page 1");
        run(() -> command().openPage(owner, 2));
        placeFromCursorIntoContentSlot(owner, 2, CONTENT_SLOT, new ItemStack(Material.EMERALD));
        assertThat(serverA.awaitUntil("page 2's emerald is stored",
                () -> servers.storedPage(owner.getUniqueId(), 2)[CONTENT_SLOT] != null)).isTrue();

        run(() -> command().openPage(owner, PAGE));

        assertThat(servers.storedPage(owner.getUniqueId(), 2)[CONTENT_SLOT])
                .as("closing page 2 before the refused lock decision settled it")
                .isEqualTo(new ItemStack(Material.EMERALD));
        assertThat(serverA.lockService.getLockInfo(owner.getUniqueId(), 2))
                .as("and released page 2's lock").isEmpty();
        assertAdminHoldsTheLock("the refusal left the administrator's lock alone");
    }

    @Test
    @DisplayName("An administrator re-running /bag see on a page they view read-only is still a read-only viewer")
    @SuppressWarnings("unchecked")
    void readOnlyAdminRerunStaysARegisteredViewer() throws Exception {
        run(() -> command().openPage(owner, PAGE));
        run(() -> command().seePlayerBagPage(admin, owner.getName(), PAGE));
        assertThat(serverA.lockService.getCurrentAccessMode(owner.getUniqueId(), PAGE, admin.getUniqueId()))
                .as("precondition: read-only").isEqualTo(AccessMode.READ_ONLY);

        run(() -> command().seePlayerBagPage(admin, owner.getName(), PAGE));

        java.util.Map<String, Set<UUID>> sessions =
                (java.util.Map<String, Set<UUID>>) com.ultikits.plugins.remotebag.UltiRemoteBagTestHelper
                        .getField(serverA.lockService, "readOnlySessions");
        assertThat(sessions.get(owner.getUniqueId() + ":" + PAGE))
                .as("the re-run must not drop the administrator from the owner's read-only viewers,"
                        + " or they stop receiving the owner's notices")
                .contains(admin.getUniqueId());
    }

    // ==================== Harness helpers ====================

    /** Moves an item from the player's inventory onto the cursor and places it into a content slot. */
    private void placeFromCursorIntoContentSlot(PlayerMock player, int page, int slot, ItemStack item) {
        assertThat(RemoteBagContentGUI.isPageOpenBy(player.getUniqueId(), page, player.getUniqueId()))
                .as("precondition: the player's own page " + page + " is open before the place").isTrue();
        assertThat(player.getOpenInventory().getTopInventory().getSize())
                .as("precondition: a chest window is on screen").isGreaterThan(9);
        player.getInventory().removeItem(item);
        player.setItemOnCursor(item);
        InventoryView view = player.getOpenInventory();
        InventoryClickEvent event = new InventoryClickEvent(view, InventoryType.SlotType.CONTAINER,
                slot, ClickType.LEFT, InventoryAction.PLACE_ALL);
        org.bukkit.Bukkit.getPluginManager().callEvent(event);
        servers.live().getScheduler().performTicks(2L);
    }

    private void assertOwnerHoldsTheLock(String why) {
        Optional<BagLockInfo> lock = serverA.lockService.getLockInfo(owner.getUniqueId(), PAGE);
        assertThat(lock).as(why).isPresent();
        assertThat(lock.get().getHolderUuid()).as(why).isEqualTo(owner.getUniqueId());
        assertThat(lock.get().getLockType()).as(why).isEqualTo(LockType.OWNER);
    }

    private void assertAdminHoldsTheLock(String why) {
        Optional<BagLockInfo> lock = serverA.lockService.getLockInfo(owner.getUniqueId(), PAGE);
        assertThat(lock).as(why).isPresent();
        assertThat(lock.get().getHolderUuid()).as(why).isEqualTo(admin.getUniqueId());
        assertThat(lock.get().getLockType()).as(why).isEqualTo(LockType.ADMIN);
    }
}

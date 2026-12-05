package com.ultikits.plugins.remotebag.service;

import com.ultikits.plugins.remotebag.UltiRemoteBag;
import com.ultikits.plugins.remotebag.entity.BagLockInfo;
import com.ultikits.plugins.remotebag.gui.RemoteBagContentGUI;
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
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.count;
import static com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.pageWith;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * A bag lock is not reclaimed while its page is open, and the items of both parties survive the
 * scenario in which it used to be (found reviewing UltiKits/UltiRemoteBag#34), on the 7.x stack.
 *
 * <p>6.x expired a lock purely on wall-clock age; an owner who went AFK with the page open lost
 * edit authority while still looking at it, and the two stale-snapshot losses and duplications of
 * the head of this file's history followed. 7.x keeps the same rule -- presence, not activity, holds
 * the lock ({@code BagLockService#isReclaimable} asks {@link RemoteBagContentGUI#isPageOpenBy}) --
 * and adds the cross-server claim: while the owner's page is open here, an administrator's open is
 * read-only, so no second snapshot of the page exists to go stale.
 *
 * <p>As in 6.x, the assertions total every item in existence after each scenario and name the one
 * place each must be; "the lock did not expire" is the mechanism, not the verdict. The control case
 * (owner's page closed) proves this harness really does hand the page to the administrator and
 * really does persist the administrator's edit, so the "nothing moved" assertions elsewhere cannot
 * pass because the harness is inert.
 */
@DisplayName("A lock is not reclaimed while its page is open (UltiRemoteBag#34)")
@UltiToolsTest(UltiRemoteBag.class)
class OwnerPresenceLockHandoverTest {

    private static final int PAGE = 1;
    private static final int OWNER_SLOT = 0;
    private static final int ADMIN_TARGET_SLOT = 5;
    private static final int LOCK_TIMEOUT_SECONDS = 300;

    /** Unique names per case (one MockBukkit server for the whole class). */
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
        servers.seedPage(owner.getUniqueId(), PAGE, pageWith(OWNER_SLOT, new ItemStack(Material.DIAMOND)));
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

    @Test
    @DisplayName("An administrator's item stays theirs while an AFK owner's page outlives the timeout")
    void theAdministratorsItemIsNotDestroyedByThePresentOwnersStaleSnapshot() {
        admin.getInventory().setItem(0, new ItemStack(Material.EMERALD));
        assertThat(servers.total(Material.DIAMOND, owner.getUniqueId(), owner, admin))
                .as("precondition: exactly one diamond exists").isEqualTo(1);
        assertThat(servers.total(Material.EMERALD, owner.getUniqueId(), owner, admin))
                .as("precondition: exactly one emerald exists").isEqualTo(1);

        // 1. The owner opens page 1 and goes AFK with it open.
        Window ownersPage = serverA.openAsOwner(owner, PAGE);
        assertThat(ownersPage.isEdit()).as("precondition: the owner edits").isTrue();
        // 2. The configured timeout elapses with no clicks at all. Presence, not activity, is what
        //    keeps the lock: refreshing a timestamp on interaction would not survive this step.
        ageTheLocalLockPastItsTimeout(PAGE);

        // 3. The administrator opens the same page: 7.x answers read-only (a second snapshot of the
        //    page is exactly what 6.x destroyed the administrator's item with).
        Window adminsPage = serverA.openAsAdmin(admin, owner.getUniqueId(), PAGE);
        assertThat(adminsPage.isReadOnly())
                .as("a present owner keeps exclusive edit authority")
                .isTrue();

        // 4. The administrator's emerald cannot enter the page: a refused gesture never moves the item.
        adminsPage.viewer.setItemOnCursor(adminsPage.viewer.getInventory().getItem(0));
        adminsPage.viewer.getInventory().setItem(0, null);
        adminsPage.place(ADMIN_TARGET_SLOT);
        assertThat(adminsPage.shown(ADMIN_TARGET_SLOT))
                .as("the emerald did not enter the page").isNull();

        adminsPage.close();
        ownersPage.close();

        assertThat(servers.total(Material.DIAMOND, owner.getUniqueId(), owner, admin))
                .as("the owner's diamond still exists exactly once")
                .isEqualTo(1);
        assertThat(servers.total(Material.EMERALD, owner.getUniqueId(), owner, admin))
                .as("the administrator's emerald still exists exactly once -- it was destroyed here "
                        + "before the lock stopped expiring under a present holder")
                .isEqualTo(1);
        assertThat(count(admin.getInventory(), Material.EMERALD))
                .as("and the one place it is, is the administrator's own inventory")
                .isEqualTo(1);
        assertThat(count(servers.storedPage(owner.getUniqueId(), PAGE), Material.EMERALD))
                .as("the owner's stored page did not absorb the administrator's emerald").isZero();
        assertThat(count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND))
                .as("the owner's own item is still where it was").isEqualTo(1);
    }

    @Test
    @DisplayName("An item cannot leave the page for a read-only administrator while the owner is present")
    void theOwnersStaleSnapshotDoesNotDuplicateAnItemTheAdministratorRemoved() {
        Window ownersPage = serverA.openAsOwner(owner, PAGE);
        ageTheLocalLockPastItsTimeout(PAGE);

        Window adminsPage = serverA.openAsAdmin(admin, owner.getUniqueId(), PAGE);
        assertThat(adminsPage.isReadOnly()).as("precondition: read-only while the owner views").isTrue();

        // The mirror of the case above in 6.x: the administrator TOOK the diamond and saved the
        // emptied page, and the owner's stale snapshot put it back while the administrator kept it.
        // 7.x: a read-only viewer cannot take an item out at all, so no second version ever exists.
        adminsPage.pickUp(OWNER_SLOT);
        assertThat(admin.getItemOnCursor().getType() == Material.AIR
                        ? null : admin.getItemOnCursor().getType())
                .as("nothing left the page onto the cursor").isNull();
        adminsPage.close();
        ownersPage.close();

        assertThat(servers.total(Material.DIAMOND, owner.getUniqueId(), owner, admin))
                .as("the diamond exists exactly once").isEqualTo(1);
        assertThat(count(servers.storedPage(owner.getUniqueId(), PAGE), Material.DIAMOND))
                .as("and the one place it is, is still the owner's page").isEqualTo(1);
    }

    @Test
    @DisplayName("Control: with the owner's page closed, the administrator gets edit mode and the edit persists")
    void theAdministratorsEditIsPersistedWhenTheOwnerIsGone() {
        admin.getInventory().setItem(0, new ItemStack(Material.EMERALD));

        Window ownersPage = serverA.openAsOwner(owner, PAGE);
        ageTheLocalLockPastItsTimeout(PAGE);
        // The one difference from the first case: the owner is no longer looking at the page. Closing
        // it also releases the lock, which is the ordinary path; ageing it first means the assertion
        // below would still hold if it had not.
        ownersPage.close();

        Window adminsPage = serverA.openAsAdmin(admin, owner.getUniqueId(), PAGE);
        assertThat(adminsPage.isEdit())
                .as("control: with nobody holding the page, an administrator does get edit mode").isTrue();

        adminsPage.viewer.setItemOnCursor(adminsPage.viewer.getInventory().getItem(0));
        adminsPage.viewer.getInventory().setItem(0, null);
        adminsPage.place(ADMIN_TARGET_SLOT);
        assertThat(serverA.awaitUntil("the administrator's emerald is stored",
                () -> count(servers.storedPage(owner.getUniqueId(), PAGE), Material.EMERALD) == 1))
                .as("control: this harness really can move an item into a page and persist it, so a "
                        + "'nothing moved' assertion elsewhere is not passing because the harness is inert")
                .isTrue();
        adminsPage.close();

        assertThat(servers.total(Material.EMERALD, owner.getUniqueId(), owner, admin)).isEqualTo(1);
        assertThat(servers.total(Material.DIAMOND, owner.getUniqueId(), owner, admin)).isEqualTo(1);
    }

    @Test
    @DisplayName("A second page of the same bag is still reclaimed while the first one is open")
    void aLockOnAPageNobodyIsLookingAtStillExpires() {
        // Presence is per page, so holding page 1 open must not make page 2's lock immortal -- the
        // property that keeps the fix from turning one open page into a server-wide lock leak.
        serverA.openAsOwner(owner, PAGE);
        serverA.lockService.ownerOpen(owner.getUniqueId(), 2, owner);
        ageTheLocalLockPastItsTimeout(PAGE);
        ageTheLocalLockPastItsTimeout(2);

        assertThat(serverA.lockService.canUpgradeToEdit(owner.getUniqueId(), PAGE))
                .as("page 1 is open, so its lock is not reclaimable").isFalse();
        assertThat(serverA.lockService.canUpgradeToEdit(owner.getUniqueId(), 2))
                .as("page 2 is not open, so its lock times out as before").isTrue();
    }

    @Test
    @DisplayName("Quitting releases the lock even though the page was open when the player left")
    void quittingReleasesTheLockOfAnOpenPage() {
        serverA.openAsOwner(owner, PAGE);
        ageTheLocalLockPastItsTimeout(PAGE);
        assertThat(serverA.lockService.canUpgradeToEdit(owner.getUniqueId(), PAGE))
                .as("precondition: while the owner is present the lock is held").isFalse();

        // What the module's PlayerQuitEvent listener does, with the player then really off the
        // server: once the player is offline, the presence probe cannot find their page either, so
        // the timeout would reclaim the lock on its own even if this call were missed.
        serverA.quit(owner);

        assertThat(serverA.lockService.isLocked(owner.getUniqueId(), PAGE))
                .as("a quit must not leave an immortal lock behind").isFalse();
    }

    @Test
    @DisplayName("A lock whose holder is offline is reclaimed, so a crash cannot leave it immortal")
    void anOfflineHoldersLockIsReclaimed() {
        // The page is shown and then the holder disappears without a clean close -- a crash, a
        // dropped connection. The presence probe asks the live registry and the open session, so
        // there is nothing left for it to find and no separate backstop needed.
        serverA.openAsOwner(owner, PAGE);
        ageTheLocalLockPastItsTimeout(PAGE);
        owner.disconnect();
        servers.live().getScheduler().performTicks(2L);

        assertThat(RemoteBagContentGUI.isPageOpenBy(owner.getUniqueId(), PAGE, owner.getUniqueId()))
                .as("an offline holder is not present, whatever the page registry still says").isFalse();
        assertThat(serverA.lockService.canUpgradeToEdit(owner.getUniqueId(), PAGE))
                .as("so the timeout reclaims the lock as it always did").isTrue();
    }

    // ==================== Harness ====================

    private void ageTheLocalLockPastItsTimeout(int pageNum) {
        try {
            @SuppressWarnings("unchecked")
            Map<String, BagLockInfo> locks = (Map<String, BagLockInfo>)
                    com.ultikits.plugins.remotebag.UltiRemoteBagTestHelper.getField(serverA.lockService, "locks");
            String key = owner.getUniqueId() + ":" + pageNum;
            BagLockInfo current = locks.get(key);
            assertThat(current).as("precondition: a lock exists to age").isNotNull();
            locks.put(key, BagLockInfo.builder()
                    .holderUuid(current.getHolderUuid())
                    .holderName(current.getHolderName())
                    .lockType(current.getLockType())
                    .acquiredAt(System.currentTimeMillis() - (LOCK_TIMEOUT_SECONDS * 1000L + 1000L))
                    .build());
        } catch (Exception e) {
            throw new IllegalStateException("could not age the lock", e);
        }
    }
}

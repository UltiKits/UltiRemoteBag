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

import org.bukkit.Material;
import org.bukkit.event.inventory.InventoryCloseEvent;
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

/** {@code sound.close} plays once when a player closes a bag page, and at no other time (UltiKits/UltiRemoteBag#120). */
@DisplayName("The close sound: once per page the player closes")
@UltiToolsTest(UltiRemoteBag.class)
class RemoteBagCloseSoundTest {

    private static final int PAGE = 1;
    private static final int BACK = 45;
    private static final int REFRESH = BACK + 3;
    private static final int NEXT = BACK + 7;
    private static final int CLOSE = BACK + 8;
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

    @BeforeEach
    void setUp(ServerMock server) throws Exception {
        servers = SharedDatabaseServers.start(new FrameworkLive(server, ui, scheduler), dir);
        serverA = servers.newServer("A");
        serverB = servers.newServer("B");
        serverA.healthyCallsGetAGenerousDeadline();
        serverB.healthyCallsGetAGenerousDeadline();
        owner = servers.live().addPlayer("Closer" + NAME_SEQ.incrementAndGet());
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
    @DisplayName("A change, then Escape without Save: one close sound, and the change is stored")
    void escapeAfterAChange() {
        Window editing = serverA.openAsOwner(owner, PAGE);
        putEmerald(editing);

        escape();

        assertThat(editing.isClosed()).isTrue();
        assertThat(closeSounds()).isEqualTo(1);
        assertThat(count(servers.storedPage(owner.getUniqueId(), PAGE), Material.EMERALD)).isEqualTo(1);
    }

    @Test
    @DisplayName("The Close button: one close sound")
    void closeButton() {
        Window editing = serverA.openAsOwner(owner, PAGE);

        editing.click(CLOSE);

        assertThat(editing.isClosed()).isTrue();
        assertThat(closeSounds()).isEqualTo(1);
    }

    @Test
    @DisplayName("A read-only page the player closes: one close sound")
    void readOnlyPage() {
        Window editing = serverB.openAsAdmin(servers.live().addPlayer("Editor" + NAME_SEQ.incrementAndGet()),
                owner.getUniqueId(), PAGE);
        Window view = serverA.openAsOwner(owner, PAGE);
        assertThat(view.isReadOnly()).as("precondition: read-only").isTrue();

        escape();

        assertThat(closeSounds()).isEqualTo(1);
        editing.close();
    }

    @Test
    @DisplayName("Save says the bag is saved and leaves the page open without the close sound; closing plays it once")
    void saveThenClose() throws Exception {
        StorageFaults bags = StorageFaults.install(serverA.bagService, "dataOperator").whileHangArmed(serverA::hangArmed);
        Window editing = serverA.openAsOwner(owner, PAGE);
        try {
            bags.set(StorageFaults.Mode.HANG);
            owner.setItemOnCursor(new ItemStack(Material.EMERALD));
            editing.place(1);
            editing.save();
        } finally {
            bags.heal();
        }
        assertThat(serverA.awaitUntil("the write lands", editing.gui::isWriteSettled)).isTrue();

        assertThat(messagesUntil("msg_bag_saved")).containsOnlyOnce("msg_bag_saved");
        assertThat(editing.isClosed()).as("Save does not close the page").isFalse();
        assertThat(closeSounds()).as("the page is still open").isZero();

        escape();
        assertThat(closeSounds()).isEqualTo(1);
    }

    @Test
    @DisplayName("Save, close, and only then the write lands: still one close sound")
    void saveLandsAfterTheClose() throws Exception {
        StorageFaults bags = StorageFaults.install(serverA.bagService, "dataOperator").whileHangArmed(serverA::hangArmed);
        try {
            Window editing = serverA.openAsOwner(owner, PAGE);
            bags.set(StorageFaults.Mode.THROW);
            owner.setItemOnCursor(new ItemStack(Material.EMERALD));
            editing.place(1);
            assertThat(serverA.awaitUntil("the write waits for its retry",
                    () -> serverA.claimService.isSaveAwaitingRetry(owner.getUniqueId(), PAGE))).isTrue();
            editing.save();
            escape();
            assertThat(closeSounds()).isEqualTo(1);
            messages();

            bags.heal();
            assertThat(serverA.awaitUntil("the kept write lands",
                    () -> !serverA.claimService.hasKeptWrite(owner.getUniqueId(), PAGE))).isTrue();

            assertThat(messagesUntil("msg_bag_saved")).as("the late outcome is still told, once")
                    .containsOnlyOnce("msg_bag_saved");
            assertThat(closeSounds()).isEqualTo(1);
        } finally {
            bags.heal();
        }
    }

    @Test
    @DisplayName("Turning screens, Back to the list, and closing the list: no close sound")
    void switchingWindows() {
        servers.config().setContentRows(6);
        Window editing = serverA.openAsOwner(owner, PAGE);
        assertThat(editing.shown(0).getType()).isEqualTo(Material.DIAMOND);
        editing.click(NEXT);
        assertThat(editing.isClosed()).as("another screen of the same page").isFalse();
        assertThat(editing.shown(0).getType()).as("the second screen is shown").isEqualTo(Material.AIR);
        assertThat(closeSounds()).isZero();

        editing.click(BACK);
        assertThat(editing.isClosed()).as("the list replaced the page").isTrue();
        assertThat(closeSounds()).isZero();

        escape();
        assertThat(closeSounds()).as("the list has no close sound").isZero();
    }

    @Test
    @DisplayName("Refresh that reopens the page for editing: no close sound")
    void refreshIntoEditMode() {
        Window editing = serverA.openAsOwner(owner, PAGE);
        PlayerMock other = servers.live().addPlayer("Viewer" + NAME_SEQ.incrementAndGet());
        Window view = serverA.openAsAdmin(other, owner.getUniqueId(), PAGE);
        assertThat(view.isReadOnly()).as("precondition: read-only").isTrue();
        editing.close();

        view.click(REFRESH);

        assertThat(view.shown(BACK + 4).getType()).as("the page is editable now").isEqualTo(Material.EMERALD);
        assertThat(closeSounds(other)).isZero();
    }

    @Test
    @DisplayName("Closed by the module, another plugin, a quit or the module's unload: no close sound")
    void notClosedByThePlayer() {
        serverA.openAsOwner(owner, PAGE);
        RemoteBagContentGUI.closeOpenWindow(owner);
        servers.live().getScheduler().performTicks(2L);
        assertThat(closeSounds()).as("closed by the module to open something else").isZero();

        serverA.openAsOwner(owner, PAGE);
        owner.closeInventory(InventoryCloseEvent.Reason.PLUGIN);
        servers.live().getScheduler().performTicks(2L);
        assertThat(closeSounds()).as("closed by a plugin").isZero();

        serverA.openAsOwner(owner, PAGE);
        RemoteBagContentGUI.keepOpenEditWindowsForDisable();
        escape();
        assertThat(closeSounds()).as("the module is being unloaded").isZero();

        serverA.openAsOwner(owner, PAGE);
        owner.disconnect();
        servers.live().getScheduler().performTicks(2L);
        assertThat(closeSounds()).as("the player left").isZero();
    }

    @Test
    @DisplayName("Another server takes the page over: no close sound until the player closes the page")
    void claimLost() {
        Window editing = serverA.openAsOwner(owner, PAGE);
        String token = servers.claimRow(owner.getUniqueId(), PAGE).getHolderToken();

        RemoteBagContentGUI.claimLost(owner.getUniqueId(), owner.getUniqueId(), PAGE, token);

        assertThat(editing.isClosed()).isFalse();
        assertThat(messages()).contains("bag_claim_lost_read_only");
        assertThat(closeSounds()).isZero();
        escape();
        assertThat(closeSounds()).isEqualTo(1);
    }

    @Test
    @DisplayName("sound.enabled: false keeps the close silent")
    void soundsOff() {
        servers.config().setSoundEnabled(false);
        serverA.openAsOwner(owner, PAGE);
        escape();
        assertThat(closeSounds()).isZero();

        servers.config().setSoundEnabled(true);
        serverA.openAsOwner(owner, PAGE);
        escape();
        assertThat(closeSounds()).as("control: the same steps with sounds on").isEqualTo(1);
    }

    /** Puts an emerald into slot 1 and waits until it is stored. */
    private void putEmerald(Window editing) {
        owner.setItemOnCursor(new ItemStack(Material.EMERALD));
        editing.place(1);
        assertThat(serverA.awaitUntil("the emerald is stored", () -> editing.gui.isWriteSettled()
                && count(servers.storedPage(owner.getUniqueId(), PAGE), Material.EMERALD) == 1)).isTrue();
    }

    /** The player closes the window themselves. */
    private void escape() {
        owner.closeInventory(InventoryCloseEvent.Reason.PLAYER);
        servers.live().getScheduler().performTicks(2L);
    }

    private long closeSounds() {
        return closeSounds(owner);
    }

    private static long closeSounds(PlayerMock player) {
        return player.getHeardSounds().stream().filter(heard -> heard.getSound().contains("chest.close")).count();
    }

    /**
     * Everything the owner is told until {@code expected} arrives (at most twenty seconds), and what still follows
     * once the background thread has nothing left to hand to the main thread. The outcome of a write reaches the
     * main thread a moment after the write stops being kept, so seeing the latter is not enough to read the messages.
     */
    private List<String> messagesUntil(String expected) {
        List<String> told = new ArrayList<>();
        serverA.awaitUntil("the player is told " + expected, () -> {
            told.addAll(messages());
            return told.contains(expected);
        });
        serverA.awaitBackgroundStepsQueued();
        serverA.runMainThread();
        servers.live().getScheduler().performTicks(4L);
        told.addAll(messages());
        return told;
    }

    private List<String> messages() {
        List<String> all = new ArrayList<>();
        String next;
        while ((next = owner.nextMessage()) != null) {
            all.add(org.bukkit.ChatColor.stripColor(next));
        }
        return all;
    }
}

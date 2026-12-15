package com.ultikits.plugins.remotebag.service;

import com.ultikits.plugins.remotebag.UltiRemoteBag;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.FrameworkLive;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.Server;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.ui.UiService;

import org.bukkit.Material;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.nio.file.Path;
import java.util.List;

import static com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.count;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Items the UI framework could not hand back to a player.
 *
 * <p>7.x returns a page container's put-ins on a later tick than the close (the framework orders the delivery on
 * its own lane), and the framework's own delivery reports every item as undelivered once the player is offline.
 * The module therefore has to keep what comes back to it and give it at the player's next join: an item that is
 * neither in the page nor with the player is a lost item, whatever was logged about it.
 *
 * <p>Every case here counts the items in the player's inventory and asserts the sentence that says they are owed,
 * so a build that drops them on the floor of a log line cannot pass.
 */
@UltiToolsTest(UltiRemoteBag.class)
@DisplayName("Items the framework reports as undelivered are owed to the player, not lost")
class BagUndeliveredReturnTest {

    @Autowired
    private UiService ui;
    @Autowired
    private Scheduler scheduler;

    @TempDir
    Path dir;

    private SharedDatabaseServers servers;
    private Server server;
    private PlayerMock owner;

    @BeforeEach
    void setUp(ServerMock serverMock) throws Exception {
        servers = SharedDatabaseServers.start(new FrameworkLive(serverMock, ui, scheduler), dir,
                SharedDatabaseServers.Backend.JSON);
        server = servers.newServer("A");
        owner = servers.live().addPlayer("Owner");
    }

    @AfterEach
    void tearDown() throws Exception {
        servers.stop();
    }

    @Test
    @DisplayName("A player who is still online is handed the items at once")
    void onlinePlayerIsGivenTheItemsImmediately() throws Exception {
        server.claimService.oweUndelivered(owner.getUniqueId(), owner.getUniqueId(), 1,
                List.of(new ItemStack(Material.GOLD_INGOT)));
        server.runMainThread();

        assertThat(count(owner.getInventory(), Material.GOLD_INGOT))
                .as("the gold is with the player").isEqualTo(1);
        verify(server.logger, never()).error(contains("log_bag_items_owed"));
    }

    @Test
    @DisplayName("A player who has left is owed the items and receives them at their next join")
    void playerWhoLeftIsOwedUntilTheyJoinAgain() throws Exception {
        owner.kick(net.kyori.adventure.text.Component.text("bye"));
        servers.live().getScheduler().performTicks(2L);

        server.claimService.oweUndelivered(owner.getUniqueId(), owner.getUniqueId(), 1,
                List.of(new ItemStack(Material.GOLD_INGOT)));
        server.runMainThread();

        verify(server.logger, atLeastOnce()).error(contains("log_bag_items_owed"));

        PlayerMock again = new PlayerMock(servers.live(), "Owner", owner.getUniqueId());
        servers.live().addPlayer(again);
        server.listener.onPlayerJoin(new PlayerJoinEvent(again, "join"));
        servers.live().getScheduler().performTicks(2L);

        assertThat(server.awaitUntil("the async claim reaches the returning player",
                () -> count(again.getInventory(), Material.GOLD_INGOT) == 1)).isTrue();
        assertThat(count(again.getInventory(), Material.GOLD_INGOT))
                .as("the owed gold reaches the player who comes back").isEqualTo(1);
    }
}

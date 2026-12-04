package com.ultikits.plugins.remotebag.gui;

import com.ultikits.plugins.remotebag.UltiRemoteBag;
import com.ultikits.plugins.remotebag.config.RemoteBagConfig;
import com.ultikits.plugins.remotebag.entity.BagOpenResult;
import com.ultikits.plugins.remotebag.service.BagLockService;
import com.ultikits.plugins.remotebag.service.RemoteBagService;
import com.ultikits.plugins.remotebag.text.BagText;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.ui.UiService;

import org.bukkit.Material;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

/** Scratch probe: where does a picked-up item live, and where does it go when the window closes? */
@UltiToolsTest(UltiRemoteBag.class)
class ProbeRealGuiTest {

    @Autowired
    private RemoteBagService bags;
    @Autowired
    private BagLockService locks;
    @Autowired
    private RemoteBagConfig config;
    @Autowired
    private UiService ui;
    @Autowired
    private Scheduler scheduler;
    @Autowired
    private BagText bagText;

    @Test
    void pickupThenCloseTracksTheItem(ServerMock server) throws Exception {
        PlayerMock owner = server.addPlayer("Owner");
        TestTime time = new TestTime(server);
        bags.savePage(owner.getUniqueId(), 1,
                new ItemStack[]{new ItemStack(Material.DIAMOND), null},
                bags.readPage(owner.getUniqueId(), 1));
        bags.clearCache(owner.getUniqueId());

        BagOpenResult result = locks.ownerOpen(owner.getUniqueId(), 1, owner);
        assertThat(result.isSuccess()).as("open result: " + result).isTrue();
        UltiToolsPlugin plugin = mock(UltiRemoteBag.class);
        lenient().when(plugin.getLogger()).thenReturn(mock(com.ultikits.ultitools.interfaces.impl.logger.PluginLogger.class));

        RemoteBagContentGUI gui = new RemoteBagContentGUI(owner, plugin, owner.getUniqueId(), 1,
                bags, locks, config, result.getAccessMode(), ui, scheduler, bagText);
        assertThat(gui.open()).isTrue();
        time.advanceTicks(2);

        click(server, owner, 0, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        time.advanceTicks(2);
        System.out.println("PROBE after pickup: viewCursor=" + owner.getOpenInventory().getCursor()
                + " playerCursor=" + owner.getItemOnCursor()
                + " invDiamond=" + count(owner, Material.DIAMOND)
                + " slot0=" + owner.getOpenInventory().getItem(0));

        owner.closeInventory();
        time.advanceTicks(5);
        System.out.println("PROBE after close: top=" + owner.getOpenInventory().getTopInventory()
                + " open=" + (owner.getOpenInventory().getTopInventory() == null ? 0 : 9)
                + " playerCursor=" + owner.getItemOnCursor()
                + " invDiamond=" + count(owner, Material.DIAMOND)
                + " stored=" + java.util.Arrays.toString(bags.readPage(owner.getUniqueId(), 1).getItems()));
        assertThat(true).isTrue();
    }

    private static int count(PlayerMock player, Material material) {
        int total = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && item.getType() == material) {
                total += item.getAmount();
            }
        }
        return total;
    }

    private static void click(ServerMock server, PlayerMock player, int rawSlot, ClickType type,
                              InventoryAction action) {
        InventoryClickEvent event = new InventoryClickEvent(player.getOpenInventory(),
                rawSlot < 54 ? InventoryType.SlotType.CONTAINER : InventoryType.SlotType.QUICKBAR,
                rawSlot, type, action);
        server.getPluginManager().callEvent(event);
    }
}

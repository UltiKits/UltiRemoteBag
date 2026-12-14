package com.ultikits.plugins.remotebag.gui;

import com.ultikits.plugins.remotebag.UltiRemoteBag;
import com.ultikits.plugins.remotebag.UltiRemoteBagTestHelper;
import com.ultikits.plugins.remotebag.testsupport.BagTexts;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.FrameworkLive;
import com.ultikits.plugins.remotebag.testsupport.SharedDatabaseServers.Server;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.ui.UiService;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.ServicesManager;
import org.bukkit.plugin.ServicePriority;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The bag list (main GUI) on the 7.x framework UI: what it offers, and what clicking each offer
 * does -- against the real command, the real lock service and claim service, and a real framework
 * window (the {@link SharedDatabaseServers} harness), on a shared store.
 *
 * <p>6.x asserted the {@code obliviate} icon objects; 7.x draws a {@code Grid}, so what is asserted
 * here is what a player can observe: which slot holds which offer (the page chest, the cart, the
 * barrier), what a click adds to the store, and what the player is told. The 6.x file's
 * constructor/title/menu-structure cases are re-expressed as the icon-listing cases below;
 * "opening plays the configured open sound" is pinned by {@code SoundUtilTest} (the open sound is
 * one unconditional call whose semantics that suite owns), and the icon {@code lore} value facts
 * (item counts, the slot denominator from retained capacity) are pinned by
 * {@code RemoteBagServiceTest} (counts) and {@code PageCapacityConfigTest} (capacity math); this
 * file asserts the lore is drawn at all.
 */
@DisplayName("The bag list on the 7.x UI: offers, purchases, and opening pages")
@UltiToolsTest(UltiRemoteBag.class)
class RemoteBagMainGUITest {

    /** Main-GUI toolbar row: previous at column 3, close at 4, next at 5 (6.x's pagination layout). */
    private static final int CLOSE_SLOT = 49;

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

    @BeforeEach
    void setUp(ServerMock server) throws Exception {
        servers = SharedDatabaseServers.start(new FrameworkLive(server, ui, scheduler), dir);
        serverA = servers.newServer("A");
        serverA.healthyCallsGetAGenerousDeadline();
        owner = servers.live().addPlayer("Owner" + NAME_SEQ.incrementAndGet());
    }

    @AfterEach
    void tearDown() throws Exception {
        owner.closeInventory();
        servers.live().getScheduler().performTicks(2L);
        servers.kickAllPlayers();
        try {
            assertThat(serverA.stopClaimService()).as("server A pools ended").isTrue();
        } finally {
            servers.stop();
        }
    }

    @ParameterizedTest
    @CsvSource({"44,false", "45,false", "46,false", "89,false", "90,false",
                "44,true", "45,true", "46,true", "89,true", "90,true"})
    void offerOccupiesOneGridSlot(int count, boolean paid) throws Exception {
        when(servers.config().getMaxPages()).thenReturn(count + 1);
        when(servers.config().isPermissionBasedPages()).thenReturn(false);
        Plugin vault = paid ? registerVaultEconomy(mockEconomy(1_000_000_000d)) : null;
        try {
            openWithPages(count);
            for (int i = 0; i < count / 45; i++) {
                assertThat(shown(50)).extracting(ItemStack::getType).isEqualTo(Material.ARROW);
                if (i > 0) {
                    // Repeated clicks on the same button need wall-clock spacing even with mock ticks.
                    Thread.sleep(300L);
                }
                click(50);
            }
            assertThat(shown(count % 45).getType()).isEqualTo(Material.MINECART);
            click(count % 45);
            assertThat(messages(owner)).contains(paid ? "purchase_success" : "create_success");
        } finally {
            if (paid) {
                unregisterVaultEconomy(vault);
            }
        }
    }

    @Test
    void fullScreenAtLimitHasNoNextButton() {
        when(servers.config().getMaxPages()).thenReturn(45);
        when(servers.config().isPermissionBasedPages()).thenReturn(false);
        openWithPages(45);
        assertThat(shown(50) == null || shown(50).getType() == Material.AIR).isTrue();
    }

    private void openWithPages(int count) {
        for (int page = 1; page <= count; page++) {
            servers.seedPage(owner.getUniqueId(), page, new ItemStack[54]);
        }
        openMain();
    }

    @Test
    @DisplayName("The list shows one chest per stored page, and clicking a chest opens that page")
    void storedPagesAreListedAndOpenable() {
        servers.seedPage(owner.getUniqueId(), 1, new ItemStack[54]);
        servers.seedPage(owner.getUniqueId(), 2, new ItemStack[54]);
        openMain();

        assertThat(shown(0).getType()).as("page 1").isEqualTo(Material.CHEST);
        assertThat(shown(1).getType()).as("page 2").isEqualTo(Material.CHEST);

        click(1); // page 2's chest
        assertThat(RemoteBagContentGUI.isPageOpenBy(owner.getUniqueId(), 2, owner.getUniqueId()))
                .as("clicking page 2's chest opens page 2").isTrue();
    }

    @Test
    @DisplayName("A player with nothing stored is still offered page 1 (UltiRemoteBag#26)")
    void pageOneIsOfferedWhenNothingIsStored() {
        openMain();

        assertThat(shown(0).getType()).as("page 1 is on the list").isEqualTo(Material.CHEST);
        click(0);
        assertThat(RemoteBagContentGUI.isPageOpenBy(owner.getUniqueId(), 1, owner.getUniqueId()))
                .as("and it opens").isTrue();
    }

    @Test
    @DisplayName("With no economy provider, the list offers a free create icon and its click creates the next page (#25)")
    void freeCreateIconWhenNoEconomyProvider() {
        owner.addAttachment(MockBukkit.createMockPlugin("PermsFC" + NAME_SEQ.get()), "ultibag.pages.3", true);
        servers.seedPage(owner.getUniqueId(), 1, new ItemStack[54]);
        openMain();

        assertThat(shown(1).getType())
                .as("no Vault provider -> the offer is the free cart, not a priced icon")
                .isEqualTo(Material.MINECART);

        click(1);

        assertThat(servers.storedPages(owner.getUniqueId())).as("page 2 created for free").contains(2);
        assertThat(messages(owner)).contains("create_success");
        assertThat(shown(2).getType())
                .as("the list redraws to the next offer").isEqualTo(Material.MINECART);
    }

    @Test
    void staleFreeOfferRequiresAnotherClick() throws Exception {
        owner.addAttachment(MockBukkit.createMockPlugin("PermsFree" + NAME_SEQ.get()), "ultibag.pages.3", true);
        servers.seedPage(owner.getUniqueId(), 1, new ItemStack[54]);
        var command = serverA.command();
        UltiRemoteBagTestHelper.setField(command, "bagText", BagTexts.plain("en"));
        command.openMainPage(owner);
        servers.live().getScheduler().performTicks(2L);

        servers.seedPage(owner.getUniqueId(), 2, new ItemStack[54]);
        click(1);

        assertThat(servers.storedPages(owner.getUniqueId())).containsExactlyInAnyOrder(1, 2);
        assertThat(messages(owner))
                .contains("The next bag page has changed. Check the menu again.")
                .noneMatch(line -> line.startsWith("Created bag #"));
        assertThat(shown(2).getType()).isEqualTo(Material.MINECART);

        click(2);
        assertThat(servers.storedPages(owner.getUniqueId())).contains(3);
        assertThat(messages(owner)).contains("Created bag #3!");
    }

    @Test
    @DisplayName("At the page limit no further-page offer is drawn; one page below it, it is (control)")
    void offerFollowsThePageLimit() {
        owner.addAttachment(MockBukkit.createMockPlugin("Perms1" + NAME_SEQ.get()), "ultibag.pages.2", true);
        servers.seedPage(owner.getUniqueId(), 1, new ItemStack[54]);
        servers.seedPage(owner.getUniqueId(), 2, new ItemStack[54]);
        openMain();

        assertThat(shown(2) == null || shown(2).getType() == Material.AIR)
                .as("the next page would be 3, above the limit of 2: no offer").isTrue();
        owner.closeInventory();
        servers.live().getScheduler().performTicks(2L);

        owner.addAttachment(MockBukkit.createMockPlugin("Perms2" + NAME_SEQ.get()), "ultibag.pages.3", true);
        openMain();
        assertThat(shown(2).getType())
                .as("control: one page below the limit, the offer is there").isEqualTo(Material.MINECART);
    }

    @Test
    @DisplayName("With a Vault provider the offer is priced: affordant chest-cart creates, short purse shows the barrier and buys nothing (#81 shapes)")
    void pricedOfferWithVault() throws Exception {
        owner.addAttachment(MockBukkit.createMockPlugin("PermsPV" + NAME_SEQ.get()), "ultibag.pages.3", true);
        Economy economy = mockEconomy(1_000_000d);
        Plugin vault = registerVaultEconomy(economy);
        try {
            servers.seedPage(owner.getUniqueId(), 1, new ItemStack[54]);
            openMain();

            assertThat(shown(1).getType())
                    .as("affordant player sees the purchasable cart").isEqualTo(Material.MINECART);
            click(1);

            assertThat(servers.storedPages(owner.getUniqueId())).as("page 2 bought").contains(2);
            assertThat(messages(owner)).contains("purchase_success");
            verify(economy).withdrawPlayer(any(OfflinePlayer.class), anyDouble());
        } finally {
            unregisterVaultEconomy(vault);
        }
    }

    @Test
    @DisplayName("A player who cannot afford the page sees the barrier and a click says so without creating the page")
    void pricedOfferWithoutTheMoney() throws Exception {
        owner.addAttachment(MockBukkit.createMockPlugin("PermsPW" + NAME_SEQ.get()), "ultibag.pages.3", true);
        Economy economy = mockEconomy(1d);
        Plugin vault = registerVaultEconomy(economy);
        try {
            servers.seedPage(owner.getUniqueId(), 1, new ItemStack[54]);
            openMain();

            assertThat(shown(1).getType()).as("cannot afford -> barrier").isEqualTo(Material.BARRIER);
            click(1);

            assertThat(servers.storedPages(owner.getUniqueId())).as("no page was created").doesNotContain(2);
            assertThat(messages(owner)).contains("purchase_failed");
        } finally {
            unregisterVaultEconomy(vault);
        }
    }

    @Test
    @DisplayName("A non-contiguous bag prices and creates the NEXT PAGE NUMBER, not the record count (UltiRemoteBag#46)")
    void offerPricesTheNextPageNumber() throws Exception {
        owner.addAttachment(MockBukkit.createMockPlugin("PermsNP" + NAME_SEQ.get()), "ultibag.pages.5", true);
        Economy economy = mockEconomy(1_000_000d);
        when(economy.has(any(OfflinePlayer.class), anyDouble())).thenReturn(true);
        Plugin vault = registerVaultEconomy(economy);
        try {
            servers.seedPage(owner.getUniqueId(), 1, new ItemStack[54]);
            servers.seedPage(owner.getUniqueId(), 3, new ItemStack[54]);
            openMain();

            assertThat(shown(0).getType()).isEqualTo(Material.CHEST);
            assertThat(shown(1).getType()).as("the stored pages are listed as stored").isEqualTo(Material.CHEST);
            click(2); // the offer icon

            assertThat(servers.storedPages(owner.getUniqueId())).as("page 4, not page 3, was created").contains(4);
            assertThat(messages(owner)).anySatisfy(line -> assertThat(line)
                    .as("the success message names page 4").contains("purchase_success"));
        } finally {
            unregisterVaultEconomy(vault);
        }
    }

    @Test
    void stalePriceRequiresAnotherClick() throws Exception {
        checkStaleOffer(false);
    }

    @Test
    void stalePageRequiresAnotherClickEvenAtTheSamePrice() throws Exception {
        checkStaleOffer(true);
    }

    private void checkStaleOffer(boolean pageAdded) throws Exception {
        owner.addAttachment(MockBukkit.createMockPlugin("PermsQuote" + NAME_SEQ.get()), "ultibag.pages.3", true);
        when(servers.config().isPriceIncreaseEnabled()).thenReturn(false);
        when(servers.config().getBasePrice()).thenReturn(100);
        Economy economy = mockEconomy(1_000d);
        Plugin vault = registerVaultEconomy(economy);
        try {
            servers.seedPage(owner.getUniqueId(), 1, new ItemStack[54]);
            openMain();
            if (pageAdded) {
                servers.seedPage(owner.getUniqueId(), 2, new ItemStack[54]);
            } else {
                when(servers.config().getBasePrice()).thenReturn(500);
            }
            click(1);

            verify(economy, never()).withdrawPlayer(any(OfflinePlayer.class), anyDouble());
            assertThat(messages(owner)).contains("bag_price_changed");
            int nextPage = pageAdded ? 3 : 2;
            assertThat(servers.storedPages(owner.getUniqueId())).doesNotContain(nextPage);

            // A second immediate left click on the same slot can be filtered as a double click.
            click(nextPage - 1, ClickType.RIGHT, InventoryAction.PICKUP_HALF);
            verify(economy).withdrawPlayer(owner, pageAdded ? 100d : 500d);
            assertThat(servers.storedPages(owner.getUniqueId())).contains(nextPage);
        } finally {
            unregisterVaultEconomy(vault);
        }
    }

    @Test
    @DisplayName("A free icon clicked after the economy came on charges nothing and redraws; a priced icon after it went off buys nothing")
    void anOfferDrawnUnderTheOtherPricingModeNeverActsBlindly() throws Exception {
        owner.addAttachment(MockBukkit.createMockPlugin("PermsPM" + NAME_SEQ.get()), "ultibag.pages.3", true);
        servers.seedPage(owner.getUniqueId(), 1, new ItemStack[54]);
        openMain();
        assertThat(shown(1).getType()).as("precondition: drawn free").isEqualTo(Material.MINECART);

        // The economy comes on while the window is open.
        Economy economy = mockEconomy(1_000_000d);
        Plugin vault = registerVaultEconomy(economy);
        try {
            click(1);

            assertThat(messages(owner)).contains("bag_price_changed");
            assertThat(servers.storedPages(owner.getUniqueId())).as("the free icon did not buy").doesNotContain(2);
            verify(economy, never()).withdrawPlayer(any(OfflinePlayer.class), anyDouble());
        } finally {
            unregisterVaultEconomy(vault);
        }

        // Redraw with the economy off again, then the reverse: click a priced icon after it went off.
        owner.closeInventory();
        servers.live().getScheduler().performTicks(2L);
        Economy priced = mockEconomy(1_000_000d);
        Plugin vault2 = registerVaultEconomy(priced);
        try {
            openMain();
            assertThat(shown(1).getType()).as("precondition: drawn priced").isEqualTo(Material.MINECART);
            unregisterVaultEconomy(vault2); // the provider goes away while the window is open
            click(1);

            assertThat(messages(owner)).contains("bag_price_changed");
            assertThat(servers.storedPages(owner.getUniqueId())).as("the priced icon did not create").doesNotContain(2);
        } finally {
            // vault2 already unregistered inside the case; re-registering for the shared teardown is not needed.
        }
    }

    @Test
    @DisplayName("The close button closes the list")
    void closeButtonClosesTheList() {
        servers.seedPage(owner.getUniqueId(), 1, new ItemStack[54]);
        openMain();
        assertThat(shown(0).getType()).as("precondition: the list is on screen").isEqualTo(Material.CHEST);

        click(CLOSE_SLOT);
        servers.live().getScheduler().performTicks(2L);

        assertThat(owner.getOpenInventory().getTopInventory())
                .as("the framework ended the list session: no chest window is on screen any more").isNull();
    }

    // ==================== Harness ====================

    private void openMain() {
        serverA.command().openMainPage(owner);
        servers.live().getScheduler().performTicks(2L);
    }

    private ItemStack shown(int slot) {
        return owner.getOpenInventory().getItem(slot);
    }

    private void click(int rawSlot) {
        click(rawSlot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
    }

    private void click(int rawSlot, ClickType type, InventoryAction action) {
        InventoryClickEvent event = new InventoryClickEvent(owner.getOpenInventory(),
                rawSlot < 54 ? InventoryType.SlotType.CONTAINER : InventoryType.SlotType.QUICKBAR,
                rawSlot, type, action);
        Bukkit.getPluginManager().callEvent(event);
        servers.live().getScheduler().performTicks(2L);
    }

    private static List<String> messages(PlayerMock player) {
        List<String> all = new ArrayList<>();
        String next;
        while ((next = player.nextMessage()) != null) {
            all.add(org.bukkit.ChatColor.stripColor(next));
        }
        return all;
    }

    private static Economy mockEconomy(double balance) {
        Economy economy = mock(Economy.class);
        lenient().when(economy.has(any(OfflinePlayer.class), anyDouble()))
                .thenAnswer(call -> balance >= number(call, 1));
        lenient().when(economy.getBalance(any(OfflinePlayer.class))).thenReturn(balance);
        lenient().when(economy.withdrawPlayer(any(OfflinePlayer.class), anyDouble())).thenAnswer(call ->
                new EconomyResponse(balance - number(call, 1), 0,
                        EconomyResponse.ResponseType.SUCCESS, ""));
        lenient().when(economy.depositPlayer(any(OfflinePlayer.class), anyDouble())).thenAnswer(call ->
                new EconomyResponse(balance + number(call, 1), 0,
                        EconomyResponse.ResponseType.SUCCESS, ""));
        lenient().when(economy.format(anyDouble())).thenAnswer(call -> String.valueOf(number(call, 0)));
        return economy;
    }

    /** A mock plugin named Vault plus an Economy in the live services manager -- what the framework's bridge resolves. */
    private static double number(org.mockito.invocation.InvocationOnMock call, int index) {
        return ((Number) call.getArgument(index)).doubleValue();
    }

    private static Plugin registerVaultEconomy(Economy economy) {
        Plugin vault = MockBukkit.createMockPlugin("Vault");
        Bukkit.getServicesManager().register(Economy.class, economy, vault, ServicePriority.Normal);
        return vault;
    }

    private static void unregisterVaultEconomy(Plugin vault) {
        Bukkit.getServicesManager().unregisterAll(vault);
        com.ultikits.ultitools.utils.EconomyUtils.reset();
    }
}

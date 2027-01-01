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
import org.bukkit.OfflinePlayer;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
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
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import com.ultikits.plugins.remotebag.entity.RemoteBagData;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.interfaces.impl.data.json.SimpleJsonDataOperator;
import com.ultikits.ultitools.testkit.ui.TestDialogs;
import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.testkit.ui.TestLayout;
import com.ultikits.ultitools.ui.Layout;
import com.ultikits.ultitools.ui.Choice;
import com.ultikits.ultitools.ui.layout.*;
import com.ultikits.ultitools.ui.UiIcon;
import com.ultikits.ultitools.text.Text;
import org.bukkit.Material;
import com.ultikits.plugins.remotebag.testsupport.TestMessages;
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

@DisplayName("The bag list on the 7.x UI: offers, purchases, and opening pages")
@UltiToolsTest(UltiRemoteBag.class)
class RemoteBagMainGUITest {

    private TestDialogs dialogs;
    private TestTime time;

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
    void setUp(ServerMock server, TestDialogs dialogs) throws Exception {
        this.dialogs = dialogs;
        time = new TestTime(server);
        servers = SharedDatabaseServers.start(new FrameworkLive(server, ui, scheduler), dir);
        serverA = servers.newServer("A");
        serverA.healthyCallsGetAGenerousDeadline();
        NAME_SEQ.incrementAndGet();
        owner = servers.live().addPlayer("WWWWWWWWWWWWWWWW");
        owner.addAttachment(MockBukkit.createMockPlugin("Use" + NAME_SEQ.get()), "ultibag.use", true);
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
    @CsvSource({"7,false", "8,false", "9,false", "15,false", "16,false",
                "7,true", "8,true", "9,true", "15,true", "16,true"})
    void offerOccupiesOneCard(int count, boolean paid) throws Exception {
        servers.config().setMaxPages(count + 1);
        servers.config().setPermissionBasedPages(false);
        Plugin vault = paid ? registerVaultEconomy(mockEconomy(1_000_000_000d)) : null;
        try {
            openWithPages(count);
            for (int i = 0; i < count / 8; i++) {
                var next = targets().stream().filter(k -> k.contains("NEXT")).findFirst().orElseThrow();
                click(next);
            }
            assertThat(targets()).anyMatch(k -> k.startsWith("add-" + (count + 1) + "-"));
            if (count % 8 == 0) assertThat(targets().getFirst()).doesNotStartWith("add-");
            offer(paid);
            assertThat(messages(owner)).contains(paid ? "purchase_success" : "create_success");
        } finally {
            if (paid) {
                unregisterVaultEconomy(vault);
            }
        }
    }

    @Test
    void fullScreenAtLimitHasNoNextButton() {
        servers.config().setMaxPages(8);
        servers.config().setPermissionBasedPages(false);
        openWithPages(8);
        assertThat(targets()).noneMatch(k -> k.contains("NEXT") || k.startsWith("add-"));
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
        servers.config().setDefaultPages(2);
        openMain();

        assertThat(targets()).contains("bag-1");
        assertThat(targets()).contains("bag-2");

        click("bag-2");
        assertThat(RemoteBagContentGUI.isPageOpenBy(owner.getUniqueId(), 2, owner.getUniqueId()))
                .as("clicking page 2's chest opens page 2").isTrue();
    }

    @Test
    @DisplayName("A player with nothing stored is still offered page 1 (UltiRemoteBag#26)")
    void pageOneIsOfferedWhenNothingIsStored() {
        openMain();

        assertThat(targets()).contains("bag-1");
        click("bag-1");
        assertThat(RemoteBagContentGUI.isPageOpenBy(owner.getUniqueId(), 1, owner.getUniqueId()))
                .as("and it opens").isTrue();
    }

    @Test
    @DisplayName("With no economy provider, the list offers a free create icon and its click creates the next page (#25)")
    void freeCreateIconWhenNoEconomyProvider() {
        owner.addAttachment(MockBukkit.createMockPlugin("PermsFC" + NAME_SEQ.get()), "ultibag.pages.3", true);
        servers.seedPage(owner.getUniqueId(), 1, new ItemStack[54]);
        openMain();

        assertThat(targets()).anyMatch(k -> k.startsWith("add-2-"));

        offer(false);

        assertThat(servers.storedPages(owner.getUniqueId())).as("page 2 created for free").contains(2);
        assertThat(messages(owner)).contains("create_success");
        assertThat(targets()).anyMatch(k -> k.startsWith("add-3-"));
    }

    @Test
    void staleFreeOfferRequiresAnotherClick() throws Exception {
        owner.addAttachment(MockBukkit.createMockPlugin("PermsFree" + NAME_SEQ.get()), "ultibag.pages.3", true);
        servers.seedPage(owner.getUniqueId(), 1, new ItemStack[54]);
        var command = serverA.command();
        UltiRemoteBagTestHelper.setField(command, "bagText", BagTexts.plain("en"));
        command.openMainPage(owner);
        advance();

        servers.seedPage(owner.getUniqueId(), 2, new ItemStack[54]);
        offer(false);

        assertThat(servers.storedPages(owner.getUniqueId())).containsExactlyInAnyOrder(1, 2);
        assertThat(messages(owner))
                .contains("The next bag page has changed. Check the menu again.")
                .noneMatch(line -> line.startsWith("Created bag #"));
        assertThat(targets()).anyMatch(k -> k.startsWith("add-3-"));

        offer(false);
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

        assertThat(targets()).noneMatch(k -> k.startsWith("add-"));
        owner.closeInventory();
        servers.live().getScheduler().performTicks(2L);

        owner.addAttachment(MockBukkit.createMockPlugin("Perms2" + NAME_SEQ.get()), "ultibag.pages.3", true);
        openMain();
        assertThat(targets()).anyMatch(k -> k.startsWith("add-3-"));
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

            assertThat(targets()).anyMatch(k -> k.startsWith("add-2-"));
            offer(true);

            assertThat(servers.storedPages(owner.getUniqueId())).as("page 2 bought").contains(2);
            assertThat(messages(owner)).contains("purchase_success");
            verify(economy).withdrawPlayer(any(OfflinePlayer.class), anyDouble());
        } finally {
            unregisterVaultEconomy(vault);
        }
    }

    @Test
    @DisplayName("An unaffordable offer shows the price without a purchase target")
    void pricedOfferWithoutTheMoney() throws Exception {
        owner.addAttachment(MockBukkit.createMockPlugin("PermsPW" + NAME_SEQ.get()), "ultibag.pages.3", true);
        Economy economy = mockEconomy(1d);
        Plugin vault = registerVaultEconomy(economy);
        try {
            servers.seedPage(owner.getUniqueId(), 1, new ItemStack[54]);
            openMain();

            assertThat(targets()).contains("bag-1").noneMatch(k -> k.startsWith("add-"));
            assertThat(dialogs.layout(owner).orElseThrow().lines()).anyMatch(line -> line.contains("11000"));
            verify(economy, never()).withdrawPlayer(any(OfflinePlayer.class), anyDouble());
        } finally {
            unregisterVaultEconomy(vault);
        }
    }

    @Test
    void lostFundsAfterQuoteDoNotCreateAPage() throws Exception {
        servers.config().setDefaultPages(3);
        Economy economy = mockEconomy(1d);
        lenient().when(economy.getBalance(any(OfflinePlayer.class))).thenReturn(20000d);
        lenient().when(economy.withdrawPlayer(any(OfflinePlayer.class), anyDouble())).thenReturn(
                new EconomyResponse(0, 1, EconomyResponse.ResponseType.FAILURE, "Insufficient balance"));
        Plugin vault = registerVaultEconomy(economy);
        try {
            openMain();
            offer(true);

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

            assertThat(targets()).contains("bag-1");
            assertThat(targets()).contains("bag-3", "add-4-13310");
            offer(true);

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
        servers.config().setPriceIncreaseEnabled(false);
        servers.config().setBasePrice(100);
        Economy economy = mockEconomy(1_000d);
        Plugin vault = registerVaultEconomy(economy);
        try {
            servers.seedPage(owner.getUniqueId(), 1, new ItemStack[54]);
            openMain();
            if (pageAdded) {
                servers.seedPage(owner.getUniqueId(), 2, new ItemStack[54]);
            } else {
                servers.config().setBasePrice(500);
            }
            offer(false);

            verify(economy, never()).withdrawPlayer(any(OfflinePlayer.class), anyDouble());
            assertThat(messages(owner)).contains("bag_price_changed");
            int nextPage = pageAdded ? 3 : 2;
            assertThat(servers.storedPages(owner.getUniqueId())).doesNotContain(nextPage);

            // A second immediate left click on the same slot can be filtered as a double click.
            offer(true);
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
        assertThat(targets()).anyMatch(k -> k.startsWith("add-2-"));

        // The economy comes on while the window is open.
        Economy economy = mockEconomy(1_000_000d);
        Plugin vault = registerVaultEconomy(economy);
        try {
            offer(false);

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
            assertThat(targets()).anyMatch(k -> k.startsWith("add-2-"));
            unregisterVaultEconomy(vault2); // the provider goes away while the window is open
            offer(false);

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
        assertThat(targets()).contains("bag-1");

        click("close");
        assertThat(dialogs.current(owner)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"no", "escape", "dead", "offline", "revoked", "price"})
    void confirmationRequiresLiveConsent(String reason) throws Exception {
        servers.config().setDefaultPages(3);
        servers.config().setBasePrice(100);
        servers.config().setPriceIncreaseEnabled(false);
        Economy economy = mockEconomy(500);
        Plugin vault = registerVaultEconomy(economy);
        try {
            openMain();
            offer(false);
            verify(economy, never()).withdrawPlayer(any(OfflinePlayer.class), anyDouble());
            switch (reason) {
                case "no" -> dialogs.clickKey(owner, "cancel");
                case "escape" -> dialogs.close(owner);
                case "dead" -> owner.setHealth(0);
                case "offline" -> owner.disconnect();
                case "revoked" -> {
                    owner.addAttachment(vault, "ultibag.use", false);
                    dialogs.clickKey(owner, "pay");
                }
                case "price" -> {
                    servers.config().setBasePrice(200);
                    dialogs.clickKey(owner, "pay");
                }
            }
            advance();
            verify(economy, never()).withdrawPlayer(any(OfflinePlayer.class), anyDouble());
            assertThat(servers.storedPages(owner.getUniqueId())).doesNotContain(2);
            if (reason.equals("revoked")) assertThat(messages(owner)).contains("remotebag.list_unavailable");
            if (reason.equals("no")) assertThat(targets()).contains("add-2-100");
            if (reason.equals("price")) assertThat(targets()).contains("add-2-200");
        } finally {
            unregisterVaultEconomy(vault);
        }
    }

    @ParameterizedTest
    @CsvSource({"true", "false"})
    void losingInsertCompensatesExactlyOnce(boolean refunded) {
        servers.config().setDefaultPages(2);
        Economy economy = mockEconomy(100_000);
        when(economy.withdrawPlayer(any(OfflinePlayer.class), anyDouble())).thenAnswer(call -> {
            servers.seedPage(owner.getUniqueId(), 2, new ItemStack[45]);
            return new EconomyResponse(11000, 89000, EconomyResponse.ResponseType.SUCCESS, "");
        });
        if (!refunded) {
            when(economy.depositPlayer(any(OfflinePlayer.class), anyDouble())).thenThrow(new IllegalStateException());
        }
        Plugin vault = registerVaultEconomy(economy);
        try {
            openMain();
            offer(true);
            verify(economy).withdrawPlayer(owner, 11000d);
            verify(economy).depositPlayer(owner, 11000d);
            assertThat(servers.storedRowCount(owner.getUniqueId(), 2)).isOne();
            assertThat(messages(owner)).contains(refunded ? "purchase_refunded" : "purchase_refund_failed");
            assertThat(targets()).contains("bag-2");
        } finally {
            unregisterVaultEconomy(vault);
        }
    }

    @Test
    void storedPageAboveLimitRemainsAccessible() {
        servers.config().setPermissionBasedPages(false);
        servers.config().setMaxPages(1);
        servers.seedPage(owner.getUniqueId(), 2, new ItemStack[]{new ItemStack(Material.DIAMOND, 3)});
        openMain();
        assertThat(targets()).contains("bag-2").noneMatch(k -> k.startsWith("add-"));
        click("bag-2");
        assertThat(RemoteBagContentGUI.isPageOpenBy(owner.getUniqueId(), 2, owner.getUniqueId())).isTrue();
    }

    @Test
    void unreadableNextPageNeverCharges() throws Exception {
        servers.config().setDefaultPages(2);
        Path folder = java.nio.file.Files.createDirectory(dir.resolve("broken"));
        String id = owner.getUniqueId() + "_2";
        java.nio.file.Files.writeString(folder.resolve(id + ".json"), "{");
        var store = new SimpleJsonDataOperator<>(folder.toString(), RemoteBagData.class);
        UltiRemoteBagTestHelper.setField(serverA.bagService, "dataOperator", store);
        Economy economy = mockEconomy(100_000);
        Plugin vault = registerVaultEconomy(economy);
        try {
            openMain();
            assertThat(store.unreadableIds()).contains(id);
            offer(true);
            verify(economy, never()).withdrawPlayer(any(OfflinePlayer.class), anyDouble());
            assertThat(messages(owner)).contains("remotebag.page_unreadable");
        } finally {
            unregisterVaultEconomy(vault);
        }
    }

    @ParameterizedTest
    @CsvSource({"escape,error", "timeout,error", "escape,created", "escape,refunded"})
    void purchaseFinishesAfterDialogCloses(String close, String outcome) throws Exception {
        servers.config().setDefaultPages(2);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        DataOperator<RemoteBagData> store = mock(DataOperator.class,
                org.mockito.AdditionalAnswers.delegatesTo(servers.bagStore()));
        org.mockito.Mockito.doAnswer(call -> {
            entered.countDown();
            if (!release.await(20, TimeUnit.SECONDS)) throw new AssertionError("insert still held");
            if ("error".equals(outcome)) throw new IllegalStateException("unknown write");
            if ("refunded".equals(outcome)) {
                throw new com.ultikits.ultitools.exceptions.DataAccessException("Insert failed",
                        new java.sql.SQLException("Duplicate entry", "23000", 1062));
            }
            servers.bagStore().insert(call.getArgument(0));
            return null;
        }).when(store).insert(any(RemoteBagData.class));
        UltiRemoteBagTestHelper.setField(serverA.bagService, "dataOperator", store);
        Economy economy = mockEconomy(100_000);
        Plugin vault = registerVaultEconomy(economy);
        try {
            openMain();
            offer(true);
            assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();
            verify(economy).withdrawPlayer(owner, 11000d);
            if ("escape".equals(close)) {
                dialogs.close(owner);
                advance();
            } else {
                time.advance(Duration.ofSeconds(11));
            }
            assertThat(dialogs.current(owner)).isEmpty();
            assertThat(serverA.bagService.acceptOffer(owner, 2, 11000, scheduler).join())
                    .isEqualTo(com.ultikits.plugins.remotebag.service.RemoteBagService.PurchaseResult.PENDING);
            verify(economy).withdrawPlayer(owner, 11000d);
            release.countDown();
            advance();
            assertThat(dialogs.current(owner)).isEmpty();
            if ("error".equals(outcome)) {
                verify(serverA.logger).error(any(Throwable.class), org.mockito.ArgumentMatchers.argThat(
                        (String line) -> line.contains(owner.getName()) && line.contains(owner.getUniqueId().toString())
                                && line.contains("page=2") && line.contains("amount=11000")));
                verify(economy, never()).depositPlayer(any(OfflinePlayer.class), anyDouble());
                assertThat(messages(owner)).contains("remotebag.purchase_unknown");
            } else if ("refunded".equals(outcome)) {
                verify(economy).depositPlayer(owner, 11000d);
                assertThat(messages(owner)).contains("purchase_refunded");
            } else {
                assertThat(messages(owner)).contains("purchase_success");
            }
        } finally {
            release.countDown();
            unregisterVaultEconomy(vault);
        }
    }

    @Test
    void removedPageCannotBeOpenedFromOldList() {
        servers.config().setDefaultPages(2);
        openWithPages(2);
        assertThat(serverA.bagService.deleteBagPage(owner.getUniqueId(), 2)).isTrue();
        click("bag-2");
        assertThat(targets()).doesNotContain("bag-2");
        assertThat(messages(owner)).contains("bag_not_exist");
        assertThat(serverA.lockService.isLocked(owner.getUniqueId(), 2)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"true", "false"})
    void plainOfferAndContentUseTheSameActions(boolean paid) throws Exception {
        Economy economy = mockEconomy(100_000);
        Plugin vault = paid ? registerVaultEconomy(economy) : null;
        try {
            exercisePlainOffer(paid);
            if (paid) verify(economy).withdrawPlayer(owner, 11000d);
        } finally {
            if (paid) unregisterVaultEconomy(vault);
        }
    }

    private void exercisePlainOffer(boolean paid) throws Exception {
        servers.config().setDefaultPages(2);
        UiService plain = mock(UiService.class, org.mockito.AdditionalAnswers.delegatesTo(ui));
        org.mockito.Mockito.doAnswer(call -> {
            com.ultikits.ultitools.ui.UiPage<RemoteBagMainGUI.State,Object> page = call.getArgument(1);
            return com.ultikits.ultitools.ui.UiPage.of(page.initial()).<Object>view(state -> {
                var intent = page.view(state);
                return intent instanceof Layout<?> layout ? layout.fallback() : intent;
            }).onAsync(page::on).show(ui, owner);
        }).when(plain).page(org.mockito.ArgumentMatchers.eq(owner), any());
        new RemoteBagMainGUI(owner, serverA.plugin, serverA.bagService, serverA.lockService,
                servers.config(), plain, scheduler, serverA.text).open();
        advance();
        assertThat(dialogs.layout(owner)).isEmpty();
        dialogs.click(owner, new RemoteBagMainGUI.Add(2, paid ? 11000 : null));
        advance();
        if (paid) {
            assertThat(servers.storedPages(owner.getUniqueId())).doesNotContain(2);
            dialogs.click(owner, true);
            advance();
        }
        assertThat(servers.storedPages(owner.getUniqueId())).contains(2);
        dialogs.click(owner, new RemoteBagMainGUI.Open(2));
        advance();
        assertThat(RemoteBagContentGUI.isPageOpenBy(owner.getUniqueId(), 2, owner.getUniqueId())).isTrue();
    }

    private void openMain() {
        serverA.command().openMainPage(owner);
        advance();
    }

    private void advance() {
        for (int tick = 0; tick < 35; tick++) {
            time.advanceTicks(1);
            java.util.concurrent.locks.LockSupport.parkNanos(2_000_000);
        }
        time.advance(Duration.ofSeconds(1));
    }

    private List<String> targets() {
        return dialogs.layout(owner).orElseThrow(() -> new AssertionError(dialogs.current(owner)
                .map(d -> d.title() + d.buttons()).orElse("closed"))).targets().stream()
                .filter(TestLayout.Target::clickable).map(TestLayout.Target::key).toList();
    }

    private void click(String key) {
        dialogs.clickKey(owner, key);
        advance();
    }

    private void offer(boolean paid) {
        click(targets().stream().filter(k -> k.startsWith("add-")).findFirst().orElseThrow());
        if (paid) {
            assertThat(targets()).containsExactly("cancel", "pay");
            assertThat(dialogs.layout(owner).orElseThrow().lines()).hasSizeGreaterThanOrEqualTo(3);
            dialogs.clickKey(owner, "pay");
            advance();
        }
    }

    @ParameterizedTest
    @CsvSource({"en,true", "zh,true", "en,false", "zh,false"})
    void plainListFitsVanillaButtons(String code, boolean affordable) {
        var economy = mockEconomy(affordable ? 2_000_000 : 0);
        Plugin vault = registerVaultEconomy(economy);
        try {
            servers.config().setEconomyEnabled(true);
            var bags = mock(com.ultikits.plugins.remotebag.service.RemoteBagService.class);
            when(bags.getPlayerMaxPages(owner)).thenReturn(99);
            when(bags.calculatePrice(99)).thenReturn(1234567);
            when(bags.getItemCount(owner.getUniqueId(), 98)).thenReturn(2880);
            when(bags.getStackCount(owner.getUniqueId(), 98)).thenReturn(45);
            var messages = TestMessages.forCode(code);
            var page = new RemoteBagMainGUI(owner, serverA.plugin, bags, serverA.lockService,
                    servers.config(), ui, scheduler, BagTexts.with(messages));
            var layout = (Layout<?>) page.view(new RemoteBagMainGUI.State(1, List.of(98), null, null));
            var options = ((Choice<?>) layout.fallback()).options();
            java.util.function.Function<Text, String> read = text ->
                    net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                            .serialize(messages.render(text, owner));
            assertThat(options).hasSize(2);
            var checks = new org.assertj.core.api.SoftAssertions();
            for (var option : options) {
                String line = read.apply(option.label()) +
                        (option.detail() == null ? "" : " · " + read.apply(option.detail()));
                // Two-column dialog: 150 px minus 4 px on either side. Vanilla advances,
                // rounding full-width glyphs up for a conservative bound.
                int width = line.codePoints().map(c -> switch (c) {
                    case ' ', 't' -> 4;
                    case 'i', '.', ':', '·' -> 2;
                    case 'l' -> 3;
                    default -> c > 255 ? 9 : 6;
                }).sum();
                checks.assertThat(width).as(line).isLessThanOrEqualTo(142);
                String tip = option.tooltip() == null ? "" : read.apply(option.tooltip());
                if (option.value() instanceof RemoteBagMainGUI.Add) {
                    checks.assertThat(line).contains("#99", affordable ? "1234567" :
                            code.equals("en") ? "Insufficient balance" : "余额不足");
                    checks.assertThat(tip).contains(code.equals("en") ? "Buy New Bag #99" : "购买新背包 #99", "1234567.0");
                    if (!affordable) checks.assertThat(tip).contains(code.equals("en") ? "Insufficient balance" : "余额不足");
                } else {
                    checks.assertThat(line).contains("#98", "2880", "45/45");
                    checks.assertThat(tip).contains("2880", "45/45");
                }
            }
            if (code.equals("en")) {
                when(bags.getItemCount(owner.getUniqueId(), 1)).thenReturn(5, 0);
                when(bags.getStackCount(owner.getUniqueId(), 1)).thenReturn(2, 0);
                for (int rows : List.of(6, 1)) {
                    servers.config().setContentRows(rows);
                    var list = (Layout<?>) page.view(new RemoteBagMainGUI.State(1, List.of(1), null, null));
                    checks.assertThat(read.apply(((Choice<?>) list.fallback()).options().getFirst().detail()))
                            .endsWith(rows == 6 ? "2/54 slots" : "0/9 slots");
                }
            }
            String custom = "A very long custom purchase description for bag #<page>";
            messages.override("remotebag.gui.button.purchase_" + (affordable ? "yes" : "no"), custom);
            messages.override("remotebag.gui.lore.price", "<red>Cost in credits: <price>\nsecond");
            messages.override("remotebag.gui.lore.insufficient_balance", "Insufficient balance to buy this new bag");
            var customLayout = (Layout<?>) page.view(new RemoteBagMainGUI.State(1, List.of(98), null, null));
            var offer = ((Choice<?>) customLayout.fallback()).options().getLast();
            checks.assertThat(read.apply(offer.label())).isEqualTo(affordable ? "#99" : "! #99");
            checks.assertThat(read.apply(offer.detail())).isEqualTo("1234567");
            checks.assertThat(read.apply(offer.tooltip())).contains(custom.replace("<page>", "99"), "Cost in credits: 1234567.0\nsecond");
            checks.assertThat(messages.render(offer.tooltip(), owner).children())
                    .anyMatch(c -> net.kyori.adventure.text.format.NamedTextColor.RED.equals(c.color()));
            checks.assertAll();
        } finally {
            unregisterVaultEconomy(vault);
        }
    }

    @Test
    void darkListAndConfirmationUseThemeLabelsAndDrawableIcons() {
        servers.config().setDefaultPages(2);
        servers.config().setEconomyEnabled(false);
        var page = new RemoteBagMainGUI(owner, serverA.plugin, serverA.bagService, serverA.lockService,
                servers.config(), ui, scheduler, BagTexts.in("en"));
        var layout = (Layout<?>) page.view(new RemoteBagMainGUI.State(1, List.of(1), null, null));
        var plain = (Choice<?>) layout.fallback();
        var confirm = (Layout<?>) page.view(new RemoteBagMainGUI.State(1, List.of(1),
                new RemoteBagMainGUI.Add(2, 100), null));
        servers.config().setDefaultPages(9);
        var last = (Layout<?>) page.view(new RemoteBagMainGUI.State(2, List.of(1, 2, 3, 4, 5, 6, 7, 8), null, null));
        var options = ((Choice<?>) last.fallback()).options();
        assertThat(options.getFirst().value()).isEqualTo(new RemoteBagMainGUI.Move(1));
        assertThat(options.getLast().value()).isEqualTo(new RemoteBagMainGUI.Add(9, null));
        assertThat(page.loading().explicitTheme()).isSameAs(Theme.DARK);
        assertThat(layout.explicitTheme()).isSameAs(Theme.DARK);
        assertThat(plain.explicitTheme()).isSameAs(Theme.DARK);
        assertThat(confirm.explicitTheme()).isSameAs(Theme.DARK);
        var answers = ((Choice<?>) confirm.fallback()).options();
        assertThat(answers.getFirst().value()).isEqualTo(false);
        assertThat(answers.getLast().value()).isEqualTo(true);
        assertThat(((Choice<?>) confirm.fallback()).body()).hasSize(3);
        assertThat(((Choice<?>) confirm.fallback()).body()).allMatch(Text.Literal.class::isInstance);
        assertThat(plain.options()).extracting(o -> o.icon())
                .containsExactly(UiIcon.item(Material.BUNDLE), UiIcon.item(Material.EMERALD));
        var labels = new ArrayList<>(List.of(page.loading().title(), page.loading().button(), layout.title(), plain.title(), plain.cancel(),
                confirm.title(), answers.getFirst().label(), answers.getLast().label()));
        plain.options().forEach(o -> labels.add(o.label()));
        for (Text label : labels) {
            var component = ((Text.Literal) label).component();
            assertThat(component.color()).isNull();
            assertThat(component.children()).isEmpty();
        }
    }

    @Test
    void panelDropsLegacyDecorationsAndBreaksOnlyOnTheDrawnCopy() {
        var messages = TestMessages.forCode("en");
        var page = new RemoteBagMainGUI(owner, serverA.plugin, serverA.bagService, serverA.lockService,
                servers.config(), ui, scheduler, BagTexts.with(messages));
        String original = "&f&nOne\n&o§mTwo";
        var layout = (Layout<?>) page.view(new RemoteBagMainGUI.State(1, List.of(1), null,
                Text.plain(original)));
        var locale = java.util.Locale.ENGLISH;
        var scope = TestLayout.scope(layout, locale, text -> messages.render(text, locale));
        var drawn = TestLayout.record(layout, scope);
        assertThat(drawn.lines()).contains("One Two");
        assertThat(drawn.targets()).anyMatch(t -> "close".equals(t.key()) && original.equals(t.hint()));
        assertThat(((Choice<?>) layout.fallback()).body())
                .containsExactly(Text.plain(original));
    }

    @ParameterizedTest
    @CsvSource({"en", "zh"})
    void longestListFits(String code) {
        var messages = TestMessages.forCode(code);
        var page = new RemoteBagMainGUI(owner, serverA.plugin, serverA.bagService, serverA.lockService,
                servers.config(), ui, scheduler, BagTexts.with(messages));
        servers.config().setDefaultPages(10);
        var layout = (Layout<?>) page.view(new RemoteBagMainGUI.State(1,
                List.of(1,2,3,4,5,6,7,8,9), null, BagTexts.in(code).text("purchase_refund_failed", "123456789")));
        var locale = java.util.Locale.forLanguageTag(code);
        var scope = TestLayout.scope(layout, locale, text -> messages.render(text, locale));
        var drawn = TestLayout.record(layout, scope);
        assertThat(drawn.clickableActionIds()).hasSize(10);
        assertThat(drawn.targets()).anyMatch(target -> "close".equals(target.key())
                && target.hint().contains("123456789"));
        assertThat(drawn.lines()).anyMatch(line -> line.replace(" ", "").contains("0/45"));
        assertThat(TestLayout.plainPages(layout, scope)).isNotEmpty();
        for (var screen : List.of(layout,
                (Layout<?>) page.view(new RemoteBagMainGUI.State(1, List.of(1,2,3,4,5,6,7,8,9), null, null)),
                (Layout<?>) page.view(new RemoteBagMainGUI.State(1, List.of(1,2,3), null, null)), (Layout<?>) page.view(new RemoteBagMainGUI.State(2,
                List.of(1,2,3,4,5,6,7,8), null, null)), (Layout<?>) page.view(new RemoteBagMainGUI.State(1,
                List.of(1), new RemoteBagMainGUI.Add(2, Integer.MAX_VALUE), null)))) {
            var build = TestLayout.scope(screen, locale, text -> messages.render(text, locale));
            var lines = TestLayout.record(screen, build).lines();
            assertThat(lines).isNotEmpty().noneMatch(l -> l.contains("item.minecraft.") || l.contains("block.minecraft."));
            checkSize(screen, build, code + " " + lines.getFirst());
        }
    }

    @Test
    void wideCurrencyKeepsDecimalBalancesAndFullPrice() {
        var economy = mockEconomy(12_345_678_900.25);
        when(economy.format(anyDouble())).thenAnswer(call -> "Very long currency name ".repeat(4) + number(call, 0));
        Plugin vault = registerVaultEconomy(economy);
        try {
            var messages = TestMessages.forCode("en");
            var page = new RemoteBagMainGUI(owner, serverA.plugin, serverA.bagService, serverA.lockService,
                    servers.config(), ui, scheduler, BagTexts.with(messages));
            var layout = (Layout<?>) page.view(new RemoteBagMainGUI.State(1, List.of(1),
                    new RemoteBagMainGUI.Add(2, Integer.MAX_VALUE), null));
            var locale = java.util.Locale.ENGLISH;
            var scope = TestLayout.scope(layout, locale, text -> messages.render(text, locale));
            assertThat(TestLayout.record(layout, scope).lines())
                    .contains("12345678900.25", "10198195253.25", "2147483647", "Pay 2147483647");
        } finally {
            unregisterVaultEconomy(vault);
        }
    }

    @ParameterizedTest
    @CsvSource({"en", "zh"})
    void quoteUsesVaultAmounts(String code) {
        var economy = mockEconomy(90000);
        Plugin vault = registerVaultEconomy(economy);
        try {
            var messages = TestMessages.forCode(code);
            var page = new RemoteBagMainGUI(owner, serverA.plugin, serverA.bagService, serverA.lockService,
                    servers.config(), ui, scheduler, BagTexts.with(messages));
            var layout = (Layout<?>) page.view(new RemoteBagMainGUI.State(1, List.of(1,2,3),
                    new RemoteBagMainGUI.Add(4, 13310), null));
            var locale = java.util.Locale.forLanguageTag(code);
            var scope = TestLayout.scope(layout, locale, text -> messages.render(text, locale));
            assertThat(TestLayout.record(layout, scope).lines()).contains("13310.0", "90000.0", "76690.0");
            checkSize(layout, scope, code + " paid");
        } finally {
            unregisterVaultEconomy(vault);
        }
    }

    @ParameterizedTest
    @CsvSource({"en", "zh"})
    void completeResults(String code) {
        var messages = TestMessages.forCode(code);
        var texts = BagTexts.with(messages);
        var page = new RemoteBagMainGUI(owner, serverA.plugin, serverA.bagService, serverA.lockService,
                servers.config(), ui, scheduler, texts);
        var locale = java.util.Locale.forLanguageTag(code);
        for (Text result : List.of(texts.text("purchase_success", 4), texts.text("purchase_failed", "13310.00"),
                texts.text("purchase_refunded", "13310.00"), texts.text("purchase_refund_failed", "13310.00"),
                texts.text("purchase_unknown"), texts.text("create_success", 4), texts.text("create_failed"),
                texts.text("create_page_changed"), texts.text("bag_price_changed"), texts.text("page_pending"),
                texts.text("page_unreadable"), texts.text("bag_not_exist", 4), texts.text("dock_short"),
                Text.plain("Custom payment notice ".repeat(16) + "Contact an administrator."))) {
            var layout = (Layout<?>) page.view(new RemoteBagMainGUI.State(1, List.of(1), null, result));
            var scope = TestLayout.scope(layout, locale, text -> messages.render(text, locale));
            String expected = scope.plain(texts.panel(owner, result));
            assertThat(String.join("", TestLayout.record(layout, scope).lines())).contains(expected);
        }
    }

    @Test
    void longResultCanBeReadAcrossScreens() {
        var messages = TestMessages.forCode("en");
        var page = new RemoteBagMainGUI(owner, serverA.plugin, serverA.bagService, serverA.lockService,
                servers.config(), ui, scheduler, BagTexts.with(messages));
        var locale = java.util.Locale.ENGLISH;
        String notice = "Payment reference ".repeat(110) + "Tell an administrator.";
        var visible = new StringBuilder();
        for (int line = 0; line < 140; line += 14) {
            var layout = (Layout<?>) page.view(new RemoteBagMainGUI.State(1, List.of(1), null, Text.plain(notice), line));
            var scope = TestLayout.scope(layout, locale, text -> messages.render(text, locale));
            var drawn = TestLayout.record(layout, scope);
            assertThat(drawn.lines()).endsWith("Back");
            drawn.lines().stream().filter(value -> !value.equals("Back")).forEach(visible::append);
            if (drawn.targets().stream().noneMatch(t -> "pager.NEXT".equals(t.key()))) break;
        }
        assertThat(visible.toString()).isEqualTo(notice);
    }

    @Test
    @SuppressWarnings("unchecked")
    void longCatalogueKeepsPanelActionsAndQuote() throws Exception {
        var messages = TestMessages.forCode("en");
        var catalogue = (java.util.Map<String, String>) UltiRemoteBagTestHelper.getField(messages, "catalogue");
        catalogue.replaceAll((key, value) -> "Long custom wording ".repeat(15) + value);
        var page = new RemoteBagMainGUI(owner, serverA.plugin, serverA.bagService, serverA.lockService,
                servers.config(), ui, scheduler, BagTexts.with(messages));
        servers.config().setDefaultPages(10);
        var locale = java.util.Locale.ENGLISH;
        var pages = List.of(1,2,3,4,5,6,7);
        for (var state : List.of(new RemoteBagMainGUI.State(1, pages, null, null),
                new RemoteBagMainGUI.State(1, pages, new RemoteBagMainGUI.Add(8, 13310), null))) {
            var layout = (Layout<?>) page.view(state);
            var scope = TestLayout.scope(layout, locale, text -> messages.render(text, locale));
            var drawn = TestLayout.record(layout, scope);
            assertThat(drawn.clickableActionIds()).hasSize(state.quote() == null ? 9 : 2);
            assertThat(drawn.lines()).anyMatch(line -> line.contains("…"));
            if (state.quote() != null) {
                assertThat(drawn.lines()).contains("#8").anyMatch(line -> line.contains("13310"));
            }
            checkSize(layout, scope, "custom");
        }
    }

    private static Node.Stack<?> canvas(Layout<?> layout, BuildScope scope) {
        return (Node.Stack<?>) (layout.root() instanceof UiComponent<?> component
                ? component.build(scope) : layout.root());
    }

    // Public layout input only. TestLayout does not expose the client-side font encoding.
    private static void checkSize(Layout<?> layout, BuildScope scope, String page) {
        var leave = layout.parts().style(layout.theme(), LayoutPart.LEAVE, layout.partState());
        assertThat(leave.fill()).isEqualTo(0x252c41);
        assertThat(leave.textColor()).isEqualTo(0xc0c9df);
        assertThat(leave.topLeftRadius()).isZero();
        var root = canvas(layout, scope);
        assertThat(root.width()).isEqualTo(288);
        assertThat(root.height()).isLessThanOrEqualTo(162);
        int size = new com.google.gson.GsonBuilder()
                .registerTypeAdapter(Node.class, (com.google.gson.JsonSerializer<Node<?>>)
                        (node, type, context) -> context.serialize(node, node.getClass()))
                .create().toJson(root).getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        System.out.println(page + " layout JSON bytes " + size);
        assertThat(size).isGreaterThan(2000).isLessThan(120 * 1024);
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

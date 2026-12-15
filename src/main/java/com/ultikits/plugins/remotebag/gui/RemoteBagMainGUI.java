package com.ultikits.plugins.remotebag.gui;

import com.ultikits.plugins.remotebag.config.RemoteBagConfig;
import com.ultikits.plugins.remotebag.entity.BagOpenResult;
import com.ultikits.plugins.remotebag.service.BagLockService;
import com.ultikits.plugins.remotebag.service.RemoteBagService;
import com.ultikits.plugins.remotebag.text.BagText;
import com.ultikits.plugins.remotebag.util.SoundUtil;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.item.ItemSpec;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.Grid;
import com.ultikits.ultitools.ui.GridItem;
import com.ultikits.ultitools.ui.GridSession;
import com.ultikits.ultitools.ui.GridSlot;
import com.ultikits.ultitools.ui.UiService;
import com.ultikits.ultitools.utils.EconomyUtils;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * The bag list: every page this player has, and the next page they may buy or create (UltiTools-API 7.1.0).
 *
 * <p>A list of pages, not of items: each icon says what its page holds and opens that page, which is where the
 * items themselves live. Nothing here writes a bag; opening a page is the lock service's decision, and the price
 * of the next page is the bag service's, both taken from what is stored now so a page another server added in the
 * meantime is shown, priced and created as the same page (UltiKits/UltiRemoteBag#46, #54).
 *
 * <p>Layout is 6.x's: page icons in the five upper rows, and the last row carries the previous/next-page buttons
 * (columns 3 and 5, as the 6.x base class placed them) and a close button in the middle.
 *
 * @author wisdomme
 * @version 3.0.0
 */
public final class RemoteBagMainGUI {

    /** Page icon slots: the five rows above the navigation row, as 6.x's pagination used them. */
    private static final int ICON_SLOTS = 45;
    private static final int ROWS = 6;
    private static final int PREVIOUS_COLUMN = 3;
    private static final int CLOSE_COLUMN = 4;
    private static final int NEXT_COLUMN = 5;
    /** How many page icons one screen holds. */
    private static final int PAGES_PER_SCREEN = ICON_SLOTS;

    private final UltiToolsPlugin plugin;
    private final RemoteBagService bagService;
    private final BagLockService lockService;
    private final RemoteBagConfig config;
    private final BagText bagText;
    private final UiService ui;
    private final Scheduler scheduler;
    private final Player player;
    /** The pages offered to their owner: every stored page, and page 1, which is every player's default page. */
    private final List<Integer> bagPages;
    private int screen;
    private GridSession session;

    public RemoteBagMainGUI(Player player, UltiToolsPlugin plugin, RemoteBagService bagService,
                            BagLockService lockService, RemoteBagConfig config, UiService ui, Scheduler scheduler,
                            BagText bagText) {
        this.player = player;
        this.plugin = plugin;
        this.bagService = bagService;
        this.lockService = lockService;
        this.config = config;
        this.ui = ui;
        this.scheduler = scheduler;
        this.bagText = bagText;
        // Read what is stored now, so a page another server sharing the database added or changed is shown as it
        // is (UltiKits/UltiRemoteBag#54). The owner is offered page 1 even before anything is stored (#26).
        bagService.refreshBag(player.getUniqueId());
        this.bagPages = RemoteBagService.pagesOfferedToOwner(bagService.getPlayerBagPages(player.getUniqueId()));
    }

    /**
     * Shows the list.
     *
     * @return the open session, or {@code null} when the list could not be shown to this player
     */
    public GridSession open() {
        session = ui.show(player, grid());
        if (!session.isOpen()) {
            return null;
        }
        SoundUtil.playOpenSound(player, config);
        return session;
    }

    /** This screen: the page icons of this screen, the next-page offer, and the navigation row. */
    private Grid grid() {
        Grid.Builder grid = Grid.builder(bagText.text("gui_main_title", player.getName()), ROWS);
        int from = screen * PAGES_PER_SCREEN;
        int slot = 0;
        for (int index = from; index < Math.min(from + PAGES_PER_SCREEN, bagPages.size()); index++, slot++) {
            grid.set(GridSlot.ofIndex(slot), pageIcon(bagPages.get(index)));
        }
        // Below the page limit, offer the next page: bought when the economy is on and a provider is present,
        // free otherwise. The free icon is the only way to reach the service's free path; before it existed, a
        // server with the economy off had no way to add a page at all (UltiKits/UltiRemoteBag#25). The page the
        // icon offers is the next page NUMBER, which is the number the service checks against the limit (#46).
        if (from + slot == bagPages.size() && slot < ICON_SLOTS && hasOffer()) {
            grid.set(GridSlot.ofIndex(slot), pagesArePaid() ? purchaseIcon() : freeCreateIcon());
            slot++;
        }
        for (; slot < ICON_SLOTS; slot++) {
            // A slot with neither an icon nor a binding is simply empty, as the 6.x list left it.
            grid.clear(GridSlot.ofIndex(slot));
        }
        for (int column = 0; column < Grid.COLUMNS; column++) {
            if (column != PREVIOUS_COLUMN && column != CLOSE_COLUMN && column != NEXT_COLUMN) {
                grid.set(ROWS - 1, column, glass(Material.GRAY_STAINED_GLASS_PANE), null);
            }
        }
        if (screen > 0) {
            grid.set(GridSlot.of(ROWS - 1, PREVIOUS_COLUMN), GridItem.of(
                    ItemSpec.builder(Material.ARROW).name(bagText.text("btn_content_previous")).build(),
                    click -> moveScreen(-1)));
        }
        if (screen + 1 < screens()) {
            grid.set(GridSlot.of(ROWS - 1, NEXT_COLUMN), GridItem.of(
                    ItemSpec.builder(Material.ARROW).name(bagText.text("btn_content_next")).build(),
                    click -> moveScreen(1)));
        }
        grid.set(GridSlot.of(ROWS - 1, CLOSE_COLUMN), GridItem.of(
                ItemSpec.builder(Material.RED_STAINED_GLASS_PANE).name(bagText.text("gui_close")).build(),
                click -> session.close()));
        return grid.build();
    }

    /** One page: what it holds, and the open that the lock service may still turn into read-only or refuse. */
    private GridItem pageIcon(int pageNum) {
        int itemCount = bagService.getItemCount(player.getUniqueId(), pageNum);
        int stackCount = bagService.getStackCount(player.getUniqueId(), pageNum);
        // Retained overflow is real capacity too: the editor exposes every occupied row.
        int maxSlots = RemoteBagConfig.effectiveCapacity(config.getPageCapacity(),
                bagService.getBagPage(player.getUniqueId(), pageNum));
        ItemSpec icon = ItemSpec.builder(Material.CHEST)
                .name(bagText.text("bag_name", String.valueOf(pageNum)))
                .lore(List.of(bagText.text("lore_item_count", String.valueOf(itemCount)),
                        bagText.text("lore_slot_usage", String.valueOf(stackCount), String.valueOf(maxSlots)),
                        Text.plain(" "),
                        bagText.text("lore_click_open"))).build();
        return GridItem.of(icon, click -> openPage(pageNum));
    }

    /** Opens one page as its owner: edit mode when the page is this player's to edit, read-only when it is not. */
    private void openPage(int pageNum) {
        RemoteBagContentGUI.closeOpenWindow(player);
        BagOpenResult result = lockService.ownerOpen(player.getUniqueId(), pageNum, player);
        if (!result.isSuccess()) {
            SoundUtil.playErrorSound(player, config);
            result.sendTo(bagText, player);
            return;
        }
        if (result.isReadOnlyMode()) {
            // Being edited on another server, or held by somebody this player may not push aside: say why.
            result.sendTo(bagText, player);
        }
        new RemoteBagContentGUI(player, plugin, player.getUniqueId(), pageNum, bagService, lockService, config,
                result.getAccessMode(), ui, scheduler, bagText).open();
    }

    /** The icon that buys the next page, in the colour that says whether the balance covers the price. */
    private GridItem purchaseIcon() {
        int nextBagNum = RemoteBagService.nextPageNumber(bagPages);
        int price = bagService.calculatePrice(nextBagNum);
        double balance = EconomyUtils.getBalance(player);
        boolean canAfford = balance >= price;
        ItemSpec icon = ItemSpec.builder(canAfford ? Material.MINECART : Material.BARRIER)
                .name(bagText.text(canAfford ? "gui.button.purchase_yes" : "gui.button.purchase_no"))
                .lore(List.of(bagText.text("bag_name", String.valueOf(nextBagNum)),
                        bagText.text("lore_price", EconomyUtils.format(price)),
                        bagText.text("lore_balance", EconomyUtils.format(balance)),
                        Text.plain(" "),
                        bagText.text(canAfford ? "lore_click_purchase" : "lore_insufficient_balance"))).build();
        return GridItem.of(icon, click -> {
            RemoteBagService.PurchaseResult result = bagService.purchasePage(player,
                    new RemoteBagService.PaidOffer(nextBagNum, price));
            switch (result) {
                case OFFER_CHANGED -> {
                    SoundUtil.playErrorSound(player, config);
                    bagText.send(player, "bag_price_changed");
                    redrawFromCache();
                }
                case CREATED -> {
                    SoundUtil.playPurchaseSound(player, config);
                    bagText.send(player, "purchase_success", String.valueOf(nextBagNum));
                    redraw();
                }
                case REFUNDED, REFUND_FAILED -> {
                    // Another server created this page first; the payment was given back, or the operator was
                    // told that giving it back failed (UltiKits/UltiRemoteBag#81). Show the page that now exists.
                    SoundUtil.playErrorSound(player, config);
                    bagText.send(player, result == RemoteBagService.PurchaseResult.REFUNDED
                                    ? "purchase_refunded" : "purchase_refund_failed",
                            EconomyUtils.format(price));
                    redraw();
                }
                default -> {
                    SoundUtil.playErrorSound(player, config);
                    bagText.send(player, "purchase_failed", EconomyUtils.format(price));
                }
            }
        });
    }

    /** The icon that adds the next page for free, shown while pages cost nothing (UltiKits/UltiRemoteBag#25). */
    private GridItem freeCreateIcon() {
        int nextBagNum = RemoteBagService.nextPageNumber(bagPages);
        ItemSpec icon = ItemSpec.builder(Material.MINECART)
                .name(bagText.text("create_button"))
                .lore(List.of(Text.plain(" "), bagText.text("lore_click_create"))).build();
        return GridItem.of(icon, click -> {
            switch (bagService.createFreePage(player, nextBagNum)) {
                case PRICE_CHANGED -> refreshAfterPriceChange();
                case PAGE_CHANGED -> {
                    SoundUtil.playErrorSound(player, config);
                    bagText.send(player, "create_page_changed");
                    showPages(RemoteBagService.pagesOfferedToOwner(bagService.getPlayerBagPages(player.getUniqueId())));
                }
                case CREATED -> {
                    SoundUtil.playPurchaseSound(player, config);
                    bagText.send(player, "create_success", String.valueOf(nextBagNum));
                    redraw();
                }
                case NOT_CREATED -> {
                    SoundUtil.playErrorSound(player, config);
                    bagText.send(player, "create_failed");
                }
            }
        });
    }

    /** Whether a new page costs money right now: the economy is enabled and a provider is present. */
    private boolean pagesArePaid() {
        return config.isEconomyEnabled() && EconomyUtils.isAvailable();
    }

    /**
     * Answers a click on a next-page icon drawn under the other pricing mode: the click must not act in a mode the
     * icon did not show (a "free" icon that charges, or a priced one that does not), so it does nothing, says why
     * and redraws from what is stored now.
     */
    private void refreshAfterPriceChange() {
        SoundUtil.playErrorSound(player, config);
        bagText.send(player, "bag_price_changed");
        new RemoteBagMainGUI(player, plugin, bagService, lockService, config, ui, scheduler, bagText).open();
    }

    /** Re-reads the player's pages and redraws this window in place, on the screen the new list needs. */
    private void redraw() {
        bagService.refreshBag(player.getUniqueId());
        redrawFromCache();
    }

    /** A rejected paid offer already refreshed the bag during purchase. */
    private void redrawFromCache() {
        List<Integer> stored = RemoteBagService.pagesOfferedToOwner(bagService.getPlayerBagPages(player.getUniqueId()));
        showPages(stored);
    }

    private void showPages(List<Integer> stored) {
        bagPages.clear();
        bagPages.addAll(stored);
        screen = Math.min(screen, screens() - 1);
        if (session != null && session.isOpen()) {
            session.update(grid());
        }
    }

    /** One screen of the list earlier or later; the buttons only exist where that screen does. */
    private void moveScreen(int direction) {
        int next = screen + direction;
        if (next < 0 || next >= screens()) {
            return;
        }
        screen = next;
        if (session != null && session.isOpen()) {
            session.update(grid());
        }
    }

    private boolean hasOffer() {
        return RemoteBagService.nextPageNumber(bagPages) <= bagService.getPlayerMaxPages(player);
    }

    private int screens() {
        int entries = bagPages.size() + (hasOffer() ? 1 : 0);
        return Math.max(1, (entries + PAGES_PER_SCREEN - 1) / PAGES_PER_SCREEN);
    }

    private static ItemSpec glass(Material colour) {
        return ItemSpec.builder(colour).name(Text.plain(" ")).build();
    }
}

package com.ultikits.plugins.remotebag.gui;

import com.ultikits.plugins.remotebag.config.RemoteBagConfig;
import com.ultikits.plugins.remotebag.entity.BagOpenResult;
import com.ultikits.plugins.remotebag.service.BagLockService;
import com.ultikits.plugins.remotebag.service.RemoteBagService;
import com.ultikits.plugins.remotebag.text.BagText;
import com.ultikits.plugins.remotebag.util.SoundUtil;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.*;
import com.ultikits.ultitools.ui.layout.*;
import com.ultikits.ultitools.utils.EconomyUtils;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.Map;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static com.ultikits.ultitools.ui.layout.Node.*;
import static java.util.concurrent.CompletableFuture.completedFuture;

/** The owner's page selector. The content window still owns the edit lock. */
public final class RemoteBagMainGUI {
    // The content window calls open() before closing itself. Remember only its page number,
    // never the player or the contents, and ignore it on a fresh command.
    private static final Map<Player, Integer> RETURN_PAGE = Collections.synchronizedMap(new WeakHashMap<>());
    private static final int SIZE = 8;
    private final Player player;
    private final UUID owner;
    private final World world;
    private final UltiToolsPlugin plugin;
    private final RemoteBagService bagService;
    private final BagLockService lockService;
    private final RemoteBagConfig config;
    private final UiService ui;
    private final Scheduler scheduler;
    private final BagText bagText;
    private UiSession<Ack> session;

    record Move(int screen) {}
    record Open(int page) {}
    record Add(int page, Integer price) {}
    record State(int screen, List<Integer> pages, Add quote, Text status) {}

    public RemoteBagMainGUI(Player player, UltiToolsPlugin plugin, RemoteBagService bagService,
                            BagLockService lockService, RemoteBagConfig config, UiService ui, Scheduler scheduler,
                            BagText bagText) {
        this.player = player;
        this.owner = player.getUniqueId();
        this.world = player.getWorld();
        this.plugin = plugin;
        this.bagService = bagService;
        this.lockService = lockService;
        this.config = config;
        this.ui = ui;
        this.scheduler = scheduler;
        this.bagText = bagText;
    }

    private boolean active() {
        return session.isOpen() && player.isOnline() && !player.isDead() && player.getWorld() == world
                && player.hasPermission("ultibag.use");
    }

    Notice loading() {
        return Notice.builder(bagText.panel(player, bagText.text("list_loading"))).theme(Theme.DARK)
                .button(bagText.panel(player, bagText.text("gui_close"))).build();
    }

    private boolean canAct() {
        if (active()) return true;
        if (session.isOpen() && player.isOnline()) bagText.send(player, "list_unavailable");
        return false;
    }

    public void open() {
        Integer last = RETURN_PAGE.remove(player);
        boolean returning = last != null && RemoteBagContentGUI.isPageOpenBy(owner, last, owner);
        RemoteBagContentGUI.closeOpenWindow(player);
        session = ui.show(player, loading());
        refresh().whenCompleteAsync((pages, failure) -> {
            if (!active()) {
                session.close();
            } else if (failure != null) {
                session.close();
                bagText.send(player, "list_error");
            } else {
                int screen = returning ? 1 + pages.indexOf(last) / SIZE : 1;
                session = UiPage.of(new State(screen, pages, null, null)).<Object>view(this::view)
                        .onAsync(this::act).show(ui, player);
                if (session.isOpen()) SoundUtil.playOpenSound(player, config);
            }
        }, scheduler.entity(player));
    }

    private CompletableFuture<List<Integer>> refresh() {
        return scheduler.async().supply(() -> bagService.readRows(owner)).thenApplyAsync(rows -> {
            if (!active()) return List.of();
            bagService.cacheRows(owner, rows);
            return List.copyOf(RemoteBagService.pagesOfferedToOwner(bagService.getPlayerBagPages(owner)));
        }, scheduler.entity(player));
    }

    private boolean paid() {
        return config.isEconomyEnabled() && EconomyUtils.isAvailable();
    }

    UiIntent<?> view(State state) {
        if (state.quote != null) {
            Text purchase = bagText.panel(player, bagText.text("purchase_button"));
            return Confirm.builder(purchase).theme(Theme.DARK)
                    .addBody(bagText.text("bag_name", state.quote.page))
                    .addBody(bagText.text("lore_price", EconomyUtils.format(state.quote.price)))
                    .addBody(bagText.text("lore_balance", EconomyUtils.format(EconomyUtils.getBalance(player))))
                    .yes(purchase).yesTone(Tone.DANGER)
                    .no(bagText.panel(player, bagText.text("btn_back"))).build();
        }
        int count = state.pages.size();
        int next = RemoteBagService.nextPageNumber(state.pages);
        boolean offer = next > 0 && next <= bagService.getPlayerMaxPages(player);
        int screens = (count + (offer ? 1 : 0) + SIZE - 1) / SIZE;
        int current = Math.min(state.screen, screens);
        Text title = bagText.panel(player, bagText.text("gui_main_title", player.getName()));
        Text close = bagText.panel(player, bagText.text("gui_close"));
        Text status = state.status == null ? bagText.text("list_count", count) : state.status;
        var plain = Choice.<Object>builder(title).theme(Theme.DARK).columns(2).addBody(status).cancel(close);
        List<Node<Object>> cards = new ArrayList<>();
        for (int i = (current - 1) * SIZE; i < Math.min(current * SIZE, count); i++) {
            int page = state.pages.get(i);
            int capacity = RemoteBagConfig.effectiveCapacity(config.getPageCapacity(), bagService.getBagPage(owner, page));
            Text usage = bagText.text("list_usage", bagService.getItemCount(owner, page),
                    bagService.getStackCount(owner, page), capacity);
            cards.add(card(plain, new Open(page), "bag-" + page, Material.BUNDLE,
                    bagText.text("bag_name", page), usage));
        }
        // On an offer-only screen the first action must still be safe.
        boolean offerOnly = cards.isEmpty() && current > 1;
        if (current > 1) plain.option(new Move(current - 1), bagText.panel(player, bagText.text("btn_content_previous")));
        if (offer && current == screens) {
            Integer price = paid() ? bagService.calculatePrice(next) : null;
            boolean shortfall = price != null && EconomyUtils.getBalance(player) < price;
            Text label = price == null ? bagText.text("create_button") :
                    bagText.text(shortfall ? "gui.button.purchase_no" : "gui.button.purchase_yes", next);
            Text detail = price == null ? bagText.text("list_free") : shortfall ?
                    bagText.text("lore_insufficient_balance") : bagText.text("lore_price", EconomyUtils.format(price));
            cards.add(card(plain, new Add(next, price), "add-" + next + "-" + price,
                    shortfall ? Material.BARRIER : Material.EMERALD, label, detail));
        }
        if (current < screens) plain.option(new Move(current + 1), bagText.panel(player, bagText.text("btn_content_next")));
        Node<Object> heading = state.status == null ? Badge.of(bagText.panel(player, status), Tone.INFO)
                : Node.<Object>text(bagText.panel(player, status)).overflow(Overflow.ELLIPSIS);
        var exit = Controls.<Object>button(close, new Move(0)).key("close").hint(status);
        Node<Object> body = grid(2, 3, cards);
        Node<Object> footer = exit;
        if (screens > 1) {
            var pager = Controls.<Object>pages(current, screens, Move::new);
            if (offerOnly) body = column(2, pager, body);
            else footer = row(3, fill(pager), exit);
        }
        return Layout.<Object>builder(title).theme(Theme.DARK).appearance(Layout.Appearance.PANEL)
                .root(column(2, heading, body)).footer(footer)
                .fallback(plain.build()).build();
    }

    private Node<Object> card(Choice.Builder<Object> plain, Object action, String key,
                              Material material, Text label, Text detail) {
        UiIcon icon = UiIcon.item(material);
        Text name = bagText.panel(player, label);
        plain.option(ChoiceOption.builder(action, name).detail(detail).tooltip(detail).icon(icon).build());
        return target(name, action, box(Style.builder().height(24).padding(1)
                .fill(Theme.DARK.surface()).border(Theme.DARK.border()).build(),
                row(3, icon(icon, 16), fill(column(1, text(name).overflow(Overflow.ELLIPSIS),
                        text(bagText.panel(player, detail)).overflow(Overflow.ELLIPSIS)))))).key(key).hint(detail);
    }

    private CompletableFuture<Optional<State>> act(State state, Object action) {
        if (!canAct()) return completedFuture(UiPage.end());
        if (action instanceof Move move) {
            return completedFuture(move.screen == 0 ? UiPage.end() :
                    UiPage.next(new State(move.screen, state.pages, null, null)));
        }
        if (state.quote != null && !Boolean.TRUE.equals(action)) {
            return completedFuture(UiPage.next(new State(state.screen, state.pages, null, null)));
        }
        return refresh().thenCompose(pages -> {
            if (!canAct()) return completedFuture(UiPage.end());
            if (action instanceof Open open) return completedFuture(openPage(state.screen, pages, open.page));
            Add add = state.quote != null ? state.quote : (Add) action;
            if (add.page != RemoteBagService.nextPageNumber(pages) || add.page > bagService.getPlayerMaxPages(player)
                    || paid() != (add.price != null) || add.price != null && add.price != bagService.calculatePrice(add.page)) {
                String key = add.price == null && !paid() ? "create_page_changed" : "bag_price_changed";
                return completedFuture(feedback(state.screen, pages, false, key));
            }
            if (add.price != null && state.quote == null) {
                return completedFuture(UiPage.next(new State(state.screen, pages, add, null)));
            }
            return bagService.acceptOffer(player, add.page, add.price, scheduler)
                    .thenComposeAsync(result -> {
                        if (!player.isOnline()) return completedFuture(UiPage.end());
                        Optional<State> response = respond(state.screen, pages, add, result);
                        if (!active()) return completedFuture(UiPage.end());
                        return refresh().thenApply(updated -> active()
                                ? UiPage.next(new State(state.screen, updated, null, response.orElseThrow().status))
                                : UiPage.end());
                    }, scheduler.entity(player));
        });
    }

    private Optional<State> respond(int screen, List<Integer> pages, Add add, RemoteBagService.PurchaseResult result) {
        String amount = add.price == null ? "" : RemoteBagService.formatAmount(add.price);
        return switch (result) {
            case CREATED -> feedback(screen, pages, true,
                    add.price == null ? "create_success" : "purchase_success", add.page);
            case REFUNDED -> feedback(screen, pages, false, "purchase_refunded", amount);
            case REFUND_FAILED -> feedback(screen, pages, false, "purchase_refund_failed", amount);
            case UNKNOWN -> feedback(screen, pages, false, add.price == null ? "create_failed" : "purchase_unknown");
            case UNREADABLE -> feedback(screen, pages, false, "page_unreadable");
            case PENDING -> feedback(screen, pages, false, "page_pending");
            case OFFER_CHANGED -> feedback(screen, pages, false, "bag_price_changed");
            case NOT_CREATED -> add.price == null ? feedback(screen, pages, false, "create_failed")
                    : feedback(screen, pages, false, "purchase_failed", amount);
        };
    }

    private Optional<State> feedback(int screen, List<Integer> pages, boolean success, String key, Object... args) {
        if (success) SoundUtil.playPurchaseSound(player, config);
        else SoundUtil.playErrorSound(player, config);
        bagText.send(player, key, args);
        return UiPage.next(new State(screen, pages, null, bagText.text(key, args)));
    }

    private Optional<State> openPage(int screen, List<Integer> pages, int page) {
        if (!pages.contains(page)) return feedback(screen, pages, false, "bag_not_exist", page);
        RemoteBagContentGUI.closeOpenWindow(player);
        BagOpenResult result = lockService.ownerOpen(owner, page, player);
        if (!result.isSuccess()) {
            return feedback(screen, pages, false, result.getNotice().messageKey(), result.getExistingLock().getHolderName());
        }
        if (result.isReadOnlyMode()) result.sendTo(bagText, player);
        if (new RemoteBagContentGUI(player, plugin, owner, page, bagService, lockService, config,
                result.getAccessMode(), ui, scheduler, bagText).open()) {
            RETURN_PAGE.put(player, page);
        }
        return UiPage.end();
    }
}

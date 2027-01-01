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
import static com.ultikits.ultitools.ui.layout.FontSize.*;
import static com.ultikits.plugins.remotebag.gui.DockPanel.*;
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
    record ReadResult(int line) {}
    record State(int screen, List<Integer> pages, Add quote, Text status, int line) {
        State(int screen, List<Integer> pages, Add quote, Text status) {
            this(screen, pages, quote, status, 0);
        }
    }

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
        Notice notice = loading();
        Text heading = label("dock_title");
        session = ui.show(player, DockPanel.page(notice.title(), notice, scope -> {
            var p = new DockPanel<Ack>(scope, 288, 72);
            p.header(heading, notice.title());
            p.button(0, 54, 98, notice.button(), false, "close", Ack.ACK, notice.title());
            return p.canvas.build();
        }));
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

    private Text label(String key, Object... args) {
        return bagText.panel(player, bagText.text(key, args));
    }

    private Text money(double amount) {
        return bagText.panel(player, Text.plain(EconomyUtils.format(amount)));
    }

    private Layout<Object> confirmation(Add quote) {
        double balance = EconomyUtils.getBalance(player);
        Text purchase = label("purchase_button");
        String formatted = RemoteBagService.formatAmount(quote.price);
        Text price = bagText.panel(player, Text.plain(formatted));
        Text before = money(balance), after = money(balance - quote.price);
        Text bag = label("bag_name", quote.page), slots = label("dock_new", config.getPageCapacity());
        Text cancel = label("dock_cancel"), pay = label("dock_pay", formatted);
        Text numericPay = label("dock_pay", quote.price);
        Text title = label("dock_purchase"), current = label("dock_balance"), remaining = label("dock_after");
        var plain = Choice.<Object>builder(purchase).theme(Theme.DARK).columns(2)
                .addBody(bag)
                .addBody(label("lore_price", formatted))
                .addBody(label("lore_balance", EconomyUtils.format(balance)))
                .option(false, label("btn_back")).option(true, purchase).build();
        return DockPanel.page(purchase, plain, scope -> {
            var p = new DockPanel<Object>(scope, 288, 144);
            Text object = scope.width(bag, MEDIUM, true) > 100 ? Text.plain("#" + quote.page) : bag;
            p.header(title, object);
            p.tile(0, 31, 288, 40, 0x223a41);
            p.tile(8, 40, 22, 22, 0x0e1321);
            p.rect(10, 61, 18, 1, 0x4d5970);
            p.canvas.at(11, 43, icon(UiIcon.item(Material.BUNDLE), 16));
            p.label(39, 45, object, MEDIUM, WHITE, true);
            p.label(39, 54, p.fit(slots, 114, SMALL, false), SMALL, MUTED, false);
            Text cost = scope.width(price, SMALL, true) > 130 ? Text.plain(quote.price.toString()) : price;
            p.right(275, 45, cost, scope.width(cost, TITLE, true) > 130 ? SMALL : TITLE, GOLD, true);
            p.label(10, 81, p.fit(current, 125, BODY, false), BODY, MUTED, false);
            p.balance(81, before, balance, BODY, WHITE, false);
            p.label(10, 99, p.fit(remaining, 125, BODY, false), BODY, MUTED, false);
            p.balance(99, after, balance - quote.price, MEDIUM, MINT, true);
            p.button(0, 126, 141, cancel, false, "cancel", false, cancel);
            Text payment = scope.width(pay, SMALL, true) > 135 ? numericPay : pay;
            p.button(147, 126, 141, scope.width(payment, SMALL, true) > 135 ? cost : payment,
                    true, "pay", true, pay);
            return p.canvas.build();
        });
    }

    // Two columns use vanilla 150 px buttons. Allow four pixels of padding per side.
    // Bound the advances of the shipped labels, including the separator added by Choice.
    private static boolean fits(String name, String detail) {
        return (name + " · " + detail).codePoints().map(c -> switch (c) {
            case ' ', 't' -> 4;
            case 'i', '.', ':', '·' -> 2;
            case 'l' -> 3;
            default -> c > 255 ? 9 : 6;
        }).sum() <= 142;
    }

    private ChoiceOption<Object> paidOption(Add action, Text name, Text price, boolean shortfall) {
        String number = "#" + action.page;
        String amount = action.price.toString();
        String title = number;
        Text hint;
        if (shortfall) {
            Text warning = bagText.text("lore_insufficient_balance");
            hint = bagText.tooltip(player, name, price, warning);
            String message = bagText.panelLine(player, warning);
            if (fits(number, message)) amount = message;
            else title = "! " + number;
        } else {
            hint = bagText.tooltip(player, name, price);
            title = bagText.panelLine(player, name);
            if (!title.contains(Integer.toString(action.page)) || !fits(title, amount)) title = number;
        }
        var option = ChoiceOption.builder((Object) action, Text.plain(title)).tooltip(hint)
                .icon(UiIcon.item(shortfall ? Material.BARRIER : Material.EMERALD));
        if (fits(title, amount)) option.detail(Text.plain(amount));
        return option.build();
    }

    UiIntent<?> view(State state) {
        if (state.quote != null) return confirmation(state.quote);
        int count = state.pages.size();
        int next = RemoteBagService.nextPageNumber(state.pages);
        boolean offer = next > 0 && next <= bagService.getPlayerMaxPages(player);
        int screens = (count + (offer ? 1 : 0) + SIZE - 1) / SIZE;
        int current = Math.min(state.screen, screens);
        int start = (current - 1) * SIZE;
        boolean offerOnly = start == count;
        boolean compact = count - start + (offer ? 1 : 0) > 4;
        int width = compact ? 142 : 288;
        Text title = label("gui_main_title", player.getName()), close = label("gui_close");
        Text status = state.status == null ? bagText.text(count == 1 ? "list_count_one" : "list_count", count) : state.status;
        var plain = Choice.<Object>builder(title).theme(Theme.DARK).columns(2)
                .addBody(status instanceof Text.Literal ? status : bagText.panel(player, status)).cancel(close);
        List<UiComponent<Object>> cards = new ArrayList<>();
        for (int i = start; i < Math.min(current * SIZE, count); i++) {
            int page = state.pages.get(i);
            int capacity = RemoteBagConfig.effectiveCapacity(config.getPageCapacity(), bagService.getBagPage(owner, page));
            int items = bagService.getItemCount(owner, page), used = bagService.getStackCount(owner, page);
            Text usage = bagText.text(items == 1 ? "list_usage_one" : "list_usage", items, used, capacity);
            Text name = label("bag_name", page), quantity = label(items == 1 ? "dock_items_one" : "dock_items", items);
            Text free = used == capacity ? label("dock_full") : label("dock_free", capacity - used);
            var action = new Open(page);
            String counts = bagText.panelLine(player, usage);
            if (!fits(bagText.panelLine(player, name), counts)) counts = items + " · " + used + "/" + capacity;
            plain.option(ChoiceOption.builder((Object) action, name).detail(Text.plain(counts)).tooltip(usage)
                    .icon(UiIcon.item(Material.BUNDLE)).build());
            cards.add(scope -> {
                var c = new DockPanel<Object>(scope, width, 24);
                c.tile(0, 0, width, 24, CARD);
                c.canvas.at(compact ? 3 : 7, 4, icon(UiIcon.item(Material.BUNDLE), 16));
                int left = compact ? 21 : 31, right = compact ? 138 : 266;
                boolean tight = compact && scope.width(name, BODY, true) > 42;
                FontSize size = tight ? SMALL : BODY;
                Text object = scope.width(name, size, true) > (compact ? 75 : 80) ? Text.plain("#" + page) : name;
                c.label(left, 4, object, size, WHITE, true);
                c.label(left, 13, c.fit(quantity, 76, SMALL, false), SMALL, MUTED, false);
                if (!tight && (!compact || scope.width(quantity, SMALL, false) <= 42)) {
                    c.capacity(compact, used, capacity);
                }
                c.right(right, 4, Text.plain(used + " / " + capacity), compact ? SMALL : BODY, WHITE, false);
                c.right(right, 13, c.fit(free, compact ? 36 : 55, SMALL, false), SMALL, used == capacity ? GOLD : MUTED, false);
                if (!compact) c.arrow(276, 8, true, MINT);
                return target(object, (Object) action, c.canvas.build()).key("bag-" + page).hint(usage);
            });
        }
        Text previous = label("btn_content_previous"), forward = label("btn_content_next");
        if (current > 1) plain.option(new Move(current - 1), previous);
        if (offer && current == screens) {
            Integer price = paid() ? bagService.calculatePrice(next) : null;
            boolean shortfall = price != null && EconomyUtils.getBalance(player) < price;
            Text detail = price == null ? bagText.text("list_free") : bagText.text("lore_price", EconomyUtils.format(price));
            var action = new Add(next, price);
            if (price == null) {
                plain.option(ChoiceOption.builder((Object) action, label("create_button"))
                        .detail(bagText.panel(player, detail)).tooltip(detail).icon(UiIcon.item(Material.EMERALD)).build());
            } else {
                Text name = bagText.text(shortfall ? "gui.button.purchase_no" : "gui.button.purchase_yes", next);
                plain.option(paidOption(action, name, detail, shortfall));
            }
            Text amount = price == null ? label("list_free") : money(price);
            Text description = shortfall ? label("dock_short") : label("dock_new", config.getPageCapacity());
            Text heading = label(price == null ? "dock_create" : "dock_buy", next);
            cards.add(scope -> {
                var c = new DockPanel<Object>(scope, width, offerOnly ? 33 : 23);
                c.tile(0, 0, width, offerOnly ? 33 : 23, shortfall ? 0x423040 : 0x1f4044);
                c.canvas.at(compact ? 2 : 7, offerOnly ? 8 : 4, icon(UiIcon.item(Material.EMERALD), 16));
                int left = compact ? 20 : 31;
                FontSize size = compact ? SMALL : BODY;
                Text offerName = scope.width(heading, size, true) > (compact ? 58 : 130)
                        ? Text.plain("#" + next) : heading;
                c.label(left, 4, offerName, size, WHITE, true);
                c.label(left, offerOnly ? 22 : 13, c.fit(description, width - left - 15, SMALL, false), SMALL, shortfall ? RED : MINT, false);
                int edge = width - (compact ? 10 : 20);
                int room = edge - left - scope.width(offerName, size, true) - 3;
                Text shown = price != null && scope.width(amount, SMALL, true) > room
                        ? Text.plain(price.toString()) : amount;
                c.right(edge, 4, price == null ? c.fit(shown, room, SMALL, true) : shown, compact || scope.width(shown, MEDIUM, true) > room ? SMALL : MEDIUM,
                        shortfall ? MUTED : GOLD, true);
                if (shortfall) {
                    c.lock(width - (compact ? 7 : 13));
                    return c.canvas.build();
                }
                c.arrow(width - (compact ? 6 : 13), 7, true, MINT);
                return target(offerName, (Object) action, c.canvas.build()).key("add-" + next + "-" + price).hint(detail);
            });
        }
        if (current < screens) plain.option(new Move(current + 1), forward);
        Text heading = label("dock_title"), saved = label("dock_saved"), owned = label(count == 1 ? "dock_owned_one" : "dock_owned", count);
        Text back = label("btn_back");
        Text info = state.status == null ? owned : bagText.panel(player, status);
        return DockPanel.page(title, plain.build(), scope -> {
            int height = offerOnly ? 108 : 162;
            var p = new DockPanel<Object>(scope, 288, height);
            if (state.status != null && scope.width(info, BODY, false) > 175) {
                var lines = p.wrap(info);
                if (lines.size() > 3) {
                    var result = new DockPanel<Object>(scope, 288, 162);
                    int first = state.line < lines.size() ? state.line : 0;
                    int end = Math.min(first + 14, lines.size());
                    result.feedback(lines.subList(first, end));
                    result.button(0, 144, 98, back, false, "back", new Move(current), back);
                    if (first > 0) result.pageKey(140, false, previous, new ReadResult(first - 14));
                    if (end < lines.size()) result.pageKey(140, true, forward, new ReadResult(end));
                    return result.canvas.build();
                }
                p.feedback(lines);
            } else p.header(heading, info);
            if (screens > 1) {
                p.pageKey(height - 22, false, previous, current > 1 ? new Move(current - 1) : null);
                Text index = Text.plain(current + " / " + screens);
                p.label(235 - scope.width(index, BODY, false) / 2, height - 18, index, BODY, WHITE, false);
                p.pageKey(height - 22, true, forward, current < screens ? new Move(current + 1) : null);
            } else p.right(282, height - 18, p.fit(saved, 173, SMALL, false), SMALL, MUTED, false);
            for (int i = 0; i < cards.size(); i++) {
                p.canvas.at(compact ? i % 2 * 146 : 0, offerOnly ? 41 : 32 + (compact ? i / 2 : i) * 27,
                        cards.get(i).build(scope));
            }
            p.button(0, height - 18, 98, close, false, "close", new Move(0), status);
            return p.canvas.build();
        });
    }

    private CompletableFuture<Optional<State>> act(State state, Object action) {
        if (!canAct()) return completedFuture(UiPage.end());
        if (action instanceof ReadResult read) {
            return completedFuture(UiPage.next(new State(state.screen, state.pages, null, state.status, read.line)));
        }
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

package com.ultikits.plugins.remotebag.gui;

import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.*;
import com.ultikits.ultitools.ui.layout.*;
import org.bukkit.Material;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static com.ultikits.ultitools.ui.layout.FontSize.*;

/** Coordinates are panel pixels. Text baselines share the nine-pixel grid. */
final class DockPanel<A> {
    static final int INK = 0x151929, CARD = 0x252c41, WHITE = 0xfff9ee, MUTED = 0xc0c9df,
        MINT = 0x8bead5, GOLD = 0xffdb87, RED = 0xffa39b;
    private static final Node<?> LANDSCAPE = landscape();
    final Canvas.Builder<A> canvas;
    final BuildScope scope;

    DockPanel(BuildScope scope, int width, int height) {
        this.scope = scope;
        canvas = Canvas.builder(width, height);
    }

    static <A> Layout<A> page(Text title, UiIntent<A> plain, UiComponent<A> drawing) {
        return Layout.<A>builder(title).theme(Theme.DARK).noTitle()
            .style(LayoutPart.PLATE, (style, state) -> style.fill(INK).border(0x57647d))
            .style(LayoutPart.LEAVE, (style, state) -> style.fill(CARD).textColor(MUTED)
                .border(0x0d1120).borderWidth(1).radius(0).bold(false))
            .fallback(plain).root(drawing).build();
    }

    void rect(int x, int y, int w, int h, int color) {
        canvas.at(x, y, Shape.rectangle().width(w).height(h).fill(color).build());
    }

    void tile(int x, int y, int w, int h, int color) {
        canvas.at(x, y, Shape.rectangle().width(w).height(h).radius(1).fill(color).build());
    }

    // Measure before positioning. A custom translation must never move a node outside its canvas.
    Text fit(Text text, int width, FontSize size, boolean bold) {
        if (scope.width(text, size, bold) <= width) return text;
        String value = scope.plain(text);
        int low = 0, high = value.codePointCount(0, value.length());
        while (low < high) {
            int mid = (low + high + 1) / 2;
            Text candidate = Text.plain(value.substring(0, value.offsetByCodePoints(0, mid)) + "…");
            if (scope.width(candidate, size, bold) <= width) low = mid;
            else high = mid - 1;
        }
        return Text.plain(value.substring(0, value.offsetByCodePoints(0, low)) + "…");
    }

    void label(int x, int y, Text text, FontSize size, int color, boolean bold) {
        canvas.at(x, y, Node.<A>text(text).size(size).color(color).bold(bold));
    }

    void balance(int y, Text formatted, double amount, FontSize size, int color, boolean bold) {
        Text value = formatted;
        if (Double.isFinite(amount) && (scope.width(formatted, size, bold) > 140
                || scope.plain(formatted).equals(Double.toString(amount)) && Double.toString(amount).contains("E"))) {
            value = Text.plain(BigDecimal.valueOf(amount).toPlainString());
        }
        if (scope.width(value, size, bold) > 140) size = SMALL;
        right(277, y, fit(value, 140, size, bold), size, color, bold);
    }

    void right(int edge, int y, Text text, FontSize size, int color, boolean bold) {
        label(edge - scope.width(text, size, bold), y, text, size, color, bold);
    }

    @SuppressWarnings("unchecked") // Immutable decoration has no actions.
    void header(Text title, Text info) {
        tile(0, 0, 288, 26, 0x1c424d);
        FontSize size = scope.width(info, BODY, false) + scope.width(title, TITLE, true) > 250 ? SMALL : BODY;
        info = fit(info, 175, size, false);
        int end = 281 - scope.width(info, size, false);
        if (end >= 185 && scope.width(title, TITLE, true) <= 80) {
            canvas.at(108, 0, (Node<A>) LANDSCAPE);
        }
        rect(1, 25, 286, 1, MINT);
        rect(1, 24, 38, 1, MINT);
        canvas.at(6, 5, Node.icon(UiIcon.item(Material.BUNDLE), 16));
        label(27, 9, fit(title, end - 31, TITLE, true), TITLE, WHITE, true);
        label(end, 9, info, size, MINT, false);
    }

    void button(int x, int y, int width, Text title, boolean primary, String key, A action, Text hint) {
        var b = new DockPanel<A>(scope, width, 18);
        b.tile(0, 0, width, 18, 0x0d1120);
        b.tile(0, 0, width, 16, primary ? MINT : 0x38435c);
        b.rect(2, 0, width - 4, 1, primary ? 0xa4fffb : 0x57647d);
        b.rect(1, 15, width - 2, 1, primary ? 0x63a698 : 0x283041);
        var size = scope.width(title, BODY, primary) > width - 6 ? SMALL : BODY;
        Text visible = fit(title, width - 6, size, primary);
        b.label((width - scope.width(visible, size, primary)) / 2, 5, visible, size, primary ? INK : WHITE, primary);
        canvas.at(x, y - 5, Node.target(visible, action, b.canvas.build()).key(key).hint(hint));
    }

    List<Text> wrap(Text text) {
        String value = scope.plain(text);
        var lines = new ArrayList<Text>();
        for (int start = 0; start < value.length();) {
            int end = start;
            while (end < value.length()) {
                int next = value.offsetByCodePoints(end, 1);
                if (scope.width(Text.plain(value.substring(start, next)), SMALL, false) > 274) break;
                end = next;
            }
            if (end < value.length()) {
                int space = value.lastIndexOf(' ', end - 1);
                if (space > start && value.charAt(end) < 128 && value.charAt(end - 1) < 128) end = space + 1;
                else if (Character.getType(value.codePointAt(end)) == Character.OTHER_PUNCTUATION)
                    end = value.offsetByCodePoints(end, -1);
            }
            lines.add(Text.plain(value.substring(start, end)));
            start = end;
        }
        return lines;
    }

    void feedback(List<Text> lines) {
        tile(0, 0, 288, 2 + 9 * lines.size(), 0x1c424d);
        for (int i = 0; i < lines.size(); i++) label(7, 1 + i * 9, lines.get(i), SMALL, WHITE, false);
    }

    void capacity(boolean compact, int used, int total) {
        int step = compact ? 4 : 10, x = compact ? 65 : 117, slots = total / 9;
        int color = used == total ? GOLD : MINT;
        rect(x, 9, step * 9, 5, 0x111727);
        for (int i = 0; i < 9; i++) {
            int filled = Math.clamp(used - i * slots, 0, slots);
            int width = (filled * (step - 1) + slots - 1) / slots;
            rect(x + i * step, 9, step - 1, 5, filled == slots ? color : 0x4e5c72);
            if (filled > 0 && filled < slots) rect(x + i * step, 9, width, 5, color);
        }
    }

    void lock(int x) {
        rect(x + 1, 7, 3, 1, RED);
        rect(x, 8, 1, 2, RED);
        rect(x + 4, 8, 1, 2, RED);
        rect(x, 10, 5, 3, RED);
        rect(x + 2, 11, 1, 1, INK);
    }

    void arrow(int x, int y, boolean next, int color) {
        int tail = x + (next ? 0 : 2);
        rect(tail, y, 1, 2, color);
        rect(tail, y + 3, 1, 2, color);
        rect(x + 1, y + 1, 1, 3, color);
        rect(x + (next ? 2 : 0), y + 2, 1, 1, color);
    }

    void pageKey(int y, boolean next, Text label, A action) {
        var b = new DockPanel<A>(scope, 27, 16);
        b.tile(0, 0, 27, 16, action == null ? CARD : 0x30394f);
        b.arrow(12, 6, next, action == null ? 0xafbcd4 : MINT);
        Node<A> button = b.canvas.build();
        if (action != null) button = Node.target(fit(label, 140, BODY, false), action, button)
                .key(next ? "pager.NEXT" : "pager.PREVIOUS").hint(label);
        canvas.at(next ? 261 : 182, y, button);
    }

    private static Node<?> landscape() {
        var p = new DockPanel<Void>(null, 76, 25);
        p.rect(5, 14, 66, 11, 0x276071);
        p.rect(11, 17, 54, 8, 0x37978d);
        p.rect(17, 20, 42, 5, 0x80d8b2);
        for (int i = 0; i < 7; i++) {
            p.rect(3 + (i * 17 + 7) % 70, 2 + i * 7 % 16, i % 2 + 1, 1, i % 2 == 0 ? 0x37978d : MINT);
        }
        p.tile(36, 3, 8, 8, 0xffedba);
        p.rect(0, 20, 76, 5, INK);
        p.rect(17, 22, 47, 3, 0x276071);
        for (int x = 11; x <= 50; x += 13) {
            p.rect(x, 17, 2, 8, INK);
            p.rect(x, 16, 2, 1, 0x80d8b2);
        }
        p.rect(12, 12, 13, 7, INK);
        p.rect(21, 7, 2, 4, INK);
        for (int j = 0; j < 4; j++) p.rect(10 + 2*j, 11 - j*2, 17 - 4*j, 2, INK);
        p.rect(14, 14, 2, 3, 0xffee9a);
        p.rect(21, 14, 2, 3, 0xffee9a);
        for (int x : new int[]{42, 51, 47}) {
            int y = x == 47 ? 4 : 12;
            p.rect(x, y, 9, 8, INK);
            p.rect(x + 1, y + 1, 7, 6, 0xb47747);
            p.rect(x + 2, y + 2, 5, 4, 0x774a37);
            p.rect(x + 4, y + 1, 1, 6, GOLD);
        }
        for (int x : new int[]{65, 70}) {
            int h = x == 65 ? 10 : 16, step = (h - 3) / 3;
            p.rect(x - 1, 25 - h, 2, h, INK);
            for (int k = 1; k <= 3; k++) p.rect(x - k, 27 - h + (k - 1) * step, 2*k, step, INK);
        }
        return p.canvas.build();
    }
}

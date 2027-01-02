package com.ultikits.plugins.remotebag.service;

import com.ultikits.plugins.remotebag.service.RemoteBagService.PageRead;
import org.bukkit.inventory.ItemStack;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.Tag;

import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.function.IntFunction;

/**
 * Whether what a window would show can be stored, asked before an item moves; one per window, main thread only.
 * <p>
 * It answers for exactly the text {@link RemoteBagService#encodePage} writes, whose size is the sum of its header and its
 * slots. A shift-click asks about up to 45 slots in one tick, so only the slot asked about is encoded; a slot is read
 * from the window again once a change of it was allowed, whether or not the change was made.
 */
public final class PageRoom {

    /** What every page that holds an item starts with. */
    private static final String HEADER = "items:\n";

    private final RemoteBagService pages;
    private final IntFunction<ItemStack> window;
    /** The size of each slot's text, of the page they make, and the slots to read again before the next answer. */
    private final int[] sizes = new int[RemoteBagService.MAX_PAGE_SLOTS];
    private int pageSize = HEADER.length();
    private final BitSet stale = new BitSet();
    /** The item measured last, and the size of its text in a slot with a one-digit number. */
    private ItemStack lastItem;
    private int lastSize;
    /** The stored page compared with, the slots that still hold what it has, and those measured last with their size. */
    private PageRead stored;
    private BitSet unchanged;
    private BitSet measured;
    private int measuredSize;

    /** For a window that holds in each slot what {@code window} gives. */
    public PageRoom(RemoteBagService pages, IntFunction<ItemStack> window) {
        this.pages = pages;
        this.window = window;
        stale.set(0, sizes.length);
    }

    /**
     * Whether the page can be stored with {@code after} in {@code slot} ({@code null} for nothing). The caller allows
     * the change if so.
     *
     * @param read what the window read, or what its last save wrote
     */
    public boolean holds(int slot, ItemStack after, PageRead read) {
        int room = pages.roomFor(read);
        boolean fits = room == Integer.MAX_VALUE;
        if (!fits) {
            for (int each = stale.nextSetBit(0); each >= 0; each = stale.nextSetBit(each + 1)) {
                ItemStack item = window.apply(each);
                pageSize -= sizes[each];
                sizes[each] = sizeOf(each, item);
                pageSize += sizes[each];
                if (unchanged != null) {
                    unchanged.set(each, isStored(each, item, stored));
                }
            }
            stale.clear();
            int size = pageSize - sizes[slot] + sizeOf(slot, after);
            fits = size <= room || size - savedByStoredText(slot, after, read) <= room;
        }
        if (fits) {
            stale.set(slot);
        }
        return fits;
    }

    private int sizeOf(int slot, ItemStack item) {
        if (RemoteBagService.isEmptySlot(item)) {
            return 0;
        }
        if (!item.equals(lastItem)) {
            lastItem = item;
            lastSize = bytes(slotText(0, item));
        }
        return slot < 10 ? lastSize : lastSize + 1;
    }

    /** How much shorter {@link #keepingStoredText} is than the page written out, with {@code after} in {@code slot}. */
    private int savedByStoredText(int slot, ItemStack after, PageRead read) {
        if (stored != read) {
            stored = read;
            unchanged = unchanged(window, read);
            measured = null;
        }
        BitSet kept = (BitSet) unchanged.clone();
        kept.set(slot, isStored(slot, after, read));
        int writtenOut = HEADER.length();
        for (int each = kept.nextSetBit(0); each >= 0; each = kept.nextSetBit(each + 1)) {
            writtenOut += each == slot ? sizeOf(slot, after) : sizes[each];
        }
        // Literal four-byte characters can save space even in a subset of the stored page.
        if (kept.isEmpty() || (writtenOut <= bytes(read.getContents())
                && read.getContents().codePoints().noneMatch(Character::isSupplementaryCodePoint))) {
            return 0;
        }
        if (!kept.equals(measured)) {
            measured = kept;
            measuredSize = bytes(storedText(read, kept));
        }
        return writtenOut - measuredSize;
    }

    /**
     * The page with every slot that still holds what was stored kept as the stored text has it, and the changed slots
     * after them. A page can be stored in a shorter form than this server writes, for example with equal items written
     * once and referred to; written out it could be too long even after an item was taken out.
     */
    static String keepingStoredText(ItemStack[] items, PageRead read) {
        BitSet kept = unchanged(slot -> slot < items.length ? items[slot] : null, read);
        if (java.util.Arrays.equals(items, read.getItems())) {
            return read.getContents(); // Nothing changed: the text is known to fit, because it is stored.
        }
        StringBuilder text = new StringBuilder(kept.isEmpty() ? HEADER : storedText(read, kept));
        for (int slot = 0; slot < items.length; slot++) {
            if (!kept.get(slot) && !RemoteBagService.isEmptySlot(items[slot])) {
                text.append(slotText(slot, items[slot]));
            }
        }
        return text.toString();
    }

    private static BitSet unchanged(IntFunction<ItemStack> items, PageRead read) {
        BitSet same = new BitSet();
        for (int slot = 0; slot < RemoteBagService.MAX_PAGE_SLOTS; slot++) {
            same.set(slot, isStored(slot, items.apply(slot), read));
        }
        return same;
    }

    private static boolean isStored(int slot, ItemStack item, PageRead read) {
        return read.getContents() != null && slot < read.getItems().length && !RemoteBagService.isEmptySlot(item)
                && item.equals(read.getItems()[slot]);
    }

    /**
     * The stored items of {@code slots} alone, as a page. References between slots stay references. Only the items are
     * taken from the stored page, not what is around them: the text can always be followed by {@link #slotText}, also
     * when the page is stored on one line.
     */
    private static String storedText(PageRead read, BitSet slots) {
        DumperOptions options = new DumperOptions();
        options.setSplitLines(false);
        options.setWidth(Integer.MAX_VALUE);
        Yaml yaml = RemoteBagService.pageYaml(options);
        List<NodeTuple> kept = new ArrayList<>();
        for (NodeTuple entry : RemoteBagService.slotNodes(yaml.compose(new StringReader(read.getContents())))) {
            String slot = ((ScalarNode) entry.getKeyNode()).getValue();
            if (slots.get(Integer.parseInt(slot))) {
                kept.add(entry(slot, entry.getValueNode()));
            }
        }
        StringWriter text = new StringWriter();
        yaml.serialize(block(List.of(entry("items", block(kept)))), text);
        // Only a row already containing literal four-byte text proves that this column accepts it.
        // Keep that shorter form for unchanged slots when writing the full page would exceed the limit.
        return read.getContents().codePoints().anyMatch(Character::isSupplementaryCodePoint)
                ? text.toString() : RemoteBagService.storageYaml(text.toString());
    }

    private static NodeTuple entry(String key, Node value) {
        return new NodeTuple(new ScalarNode(Tag.STR, key, null, null, DumperOptions.ScalarStyle.PLAIN), value);
    }

    private static Node block(List<NodeTuple> entries) {
        return new MappingNode(Tag.MAP, entries, DumperOptions.FlowStyle.BLOCK);
    }

    /** One slot's lines, as they stand in a page this server writes. */
    private static String slotText(int slot, ItemStack item) {
        ItemStack[] alone = new ItemStack[slot + 1];
        alone[slot] = item;
        return RemoteBagService.serializeItems(alone).substring(HEADER.length());
    }

    static int bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8).length;
    }
}

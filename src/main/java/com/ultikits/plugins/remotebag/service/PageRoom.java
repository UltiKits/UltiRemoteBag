package com.ultikits.plugins.remotebag.service;

import com.ultikits.plugins.remotebag.service.RemoteBagService.PageRead;
import org.bukkit.inventory.ItemStack;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.Tag;

import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.BitSet;
import java.util.List;

/**
 * Whether what a window would show can be stored, asked before an item moves; one per window, main thread only.
 * <p>
 * It answers for exactly the text {@link RemoteBagService#encodePage} writes. A page's text is its header and the text
 * of each slot, so its size is a sum, and a slot is encoded again only when its item changed: a shift-click asks about
 * up to 45 slots in one tick.
 */
public final class PageRoom {

    /** What every page that holds an item starts with. */
    private static final String HEADER = "items:\n";

    private final RemoteBagService pages;
    /** The item last measured in each slot, and the size of its text. */
    private final ItemStack[] measured = new ItemStack[RemoteBagService.MAX_PAGE_SLOTS];
    private final int[] sizes = new int[RemoteBagService.MAX_PAGE_SLOTS];
    /** The slot measured last: a shift-click asks about the same item in slot after slot. */
    private int last;
    /** The stored slots last measured, of which stored page, and the size of their text. */
    private BitSet keptSlots;
    private PageRead keptOf;
    private int keptSize;

    public PageRoom(RemoteBagService pages) {
        this.pages = pages;
    }

    /**
     * Whether a page can be stored.
     *
     * @param items the page as it would be
     * @param read  what the window read, or what its last save wrote
     * @return true if the text written for it fits
     */
    public boolean holds(ItemStack[] items, PageRead read) {
        int room = pages.roomFor(read);
        if (room == Integer.MAX_VALUE) {
            return true;
        }
        int size = HEADER.length();
        for (int slot = 0; slot < items.length; slot++) {
            size += sizeOf(slot, items[slot]);
        }
        if (size <= room) {
            return true;
        }
        BitSet kept = unchanged(items, read);
        if (kept.isEmpty()) {
            return false;
        }
        if (read != keptOf || !kept.equals(keptSlots)) {
            keptSize = bytes(storedText(read, kept));
            keptSlots = kept;
            keptOf = read;
        }
        size = keptSize;
        for (int slot = kept.nextClearBit(0); slot < items.length; slot = kept.nextClearBit(slot + 1)) {
            size += sizeOf(slot, items[slot]);
        }
        return size <= room;
    }

    private int sizeOf(int slot, ItemStack item) {
        if (RemoteBagService.isEmptySlot(item)) {
            return 0;
        }
        if (!item.equals(measured[slot])) {
            // The slot's number is the only thing in the text that is not the item's.
            sizes[slot] = item.equals(measured[last])
                    ? sizes[last] + Integer.toString(slot).length() - Integer.toString(last).length()
                    : bytes(slotText(slot, item));
            measured[slot] = item.clone();
            last = slot;
        }
        return sizes[slot];
    }

    /**
     * The page with every slot that still holds what was stored kept as the stored text has it, and the changed slots
     * after them. A page can be stored in a shorter form than this server writes, for example with equal items written
     * once and referred to; written out in full it could be too long even after an item was taken out.
     *
     * @return the text, or {@code null} if no slot can be kept
     */
    static String keepingStoredText(ItemStack[] items, PageRead read) {
        BitSet kept = unchanged(items, read);
        if (kept.isEmpty()) {
            return null;
        }
        StringBuilder text = new StringBuilder(storedText(read, kept));
        for (int slot = kept.nextClearBit(0); slot < items.length; slot = kept.nextClearBit(slot + 1)) {
            if (!RemoteBagService.isEmptySlot(items[slot])) {
                text.append(slotText(slot, items[slot]));
            }
        }
        return text.toString();
    }

    private static BitSet unchanged(ItemStack[] items, PageRead read) {
        BitSet same = new BitSet();
        if (read.getContents() != null) {
            ItemStack[] stored = read.getItems();
            for (int slot = 0; slot < Math.min(items.length, stored.length); slot++) {
                same.set(slot, !RemoteBagService.isEmptySlot(items[slot]) && items[slot].equals(stored[slot]));
            }
        }
        return same;
    }

    /** The stored text of {@code slots} alone, as a page. References between slots stay references. */
    private static String storedText(PageRead read, BitSet slots) {
        DumperOptions options = new DumperOptions();
        options.setSplitLines(false);
        options.setWidth(Integer.MAX_VALUE);
        Yaml yaml = new Yaml(options);
        List<NodeTuple> entries = RemoteBagService.slotNodes(yaml.compose(new StringReader(read.getContents()))).stream()
                .filter(entry -> slots.get(Integer.parseInt(((ScalarNode) entry.getKeyNode()).getValue()))).toList();
        ScalarNode key = new ScalarNode(Tag.STR, "items", null, null, DumperOptions.ScalarStyle.PLAIN);
        MappingNode page = new MappingNode(Tag.MAP, entries, DumperOptions.FlowStyle.BLOCK);
        StringWriter text = new StringWriter();
        yaml.serialize(new MappingNode(Tag.MAP, List.of(new NodeTuple(key, page)), DumperOptions.FlowStyle.BLOCK), text);
        return text.toString();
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

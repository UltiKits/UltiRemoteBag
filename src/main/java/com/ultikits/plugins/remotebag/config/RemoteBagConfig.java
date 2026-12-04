package com.ultikits.plugins.remotebag.config;

import com.ultikits.ultitools.abstracts.AbstractConfigEntity;
import com.ultikits.ultitools.annotations.ConfigEntity;
import com.ultikits.ultitools.annotations.ConfigEntry;
import com.ultikits.ultitools.annotations.config.NotEmpty;
import com.ultikits.ultitools.annotations.config.Range;

import lombok.Getter;
import lombok.Setter;

/**
 * Remote Bag configuration.
 *
 * @author wisdomme
 * @version 1.0.0
 */
@Getter
@Setter
@ConfigEntity("config/remotebag.yml")
public class RemoteBagConfig extends AbstractConfigEntity {

    @Range(min = 1, max = 100)
    @ConfigEntry(path = "default_pages", comment = "Default number of bag pages for new players")
    private int defaultPages = 1;

    @Range(min = 1, max = 100)
    @ConfigEntry(path = "max_pages", comment = "Maximum number of bag pages a player can have")
    private int maxPages = 10;

    /** Slots in one inventory row. Fixed by Minecraft, named so the arithmetic is not a literal. */
    public static final int SLOTS_PER_ROW = 9;

    @Range(min = 1, max = 6)
    @ConfigEntry(path = "content_rows", comment = "{remotebag.config.comment.content_rows}")
    private int contentRows = 5;

    /** Configured slots; invalid values use the default in memory only, never rewrite the file. */
    public int getPageCapacity() {
        return contentRows >= 1 && contentRows <= 6 ? contentRows * SLOTS_PER_ROW : PAGE_CAPACITY;
    }

    /**
     * Effective capacity, retaining every occupied stored row after a shrink. Empty allocated rows do
     * not keep a page large forever. The persisted index ceiling is independent of configuration.
     *
     * @param configured configured slot capacity captured for this view
     * @param items stored items, possibly null
     * @return capacity in whole rows, never below the configured size
     */
    public static int effectiveCapacity(int configured, org.bukkit.inventory.ItemStack[] items) {
        int capacity = configured;
        if (items != null) {
            for (int slot = Math.min(items.length, MAX_ADDRESSABLE_SLOTS) - 1; slot >= configured; slot--) {
                org.bukkit.inventory.ItemStack item = items[slot];
                if (item != null && item.getType() != org.bukkit.Material.AIR && item.getAmount() > 0) {
                    capacity = (slot / SLOTS_PER_ROW + 1) * SLOTS_PER_ROW;
                    break;
                }
            }
        }
        return capacity;
    }

    /** Default only, retained for source and binary compatibility with existing integrations. */
    public static final int PAGE_CAPACITY = 5 * SLOTS_PER_ROW;

    /**
     * Persisted-slot ceiling, exclusive. Kept independent of configured capacity so lowering a setting
     * never makes an existing slot unreadable. Rows above the new capacity remain accessible through
     * overflow screens until emptied. The bound prevents an untrusted stored index sizing an allocation.
     */
    public static final int MAX_ADDRESSABLE_SLOTS = PAGE_CAPACITY + SLOTS_PER_ROW;

    @ConfigEntry(path = "permission_based_pages", comment = "Enable permission-based page limits")
    private boolean permissionBasedPages = true;

    @NotEmpty
    @ConfigEntry(path = "permission_prefix", comment = "Permission prefix for page limits (e.g., ultibag.pages.3)")
    private String permissionPrefix = "ultibag.pages.";

    /** Opt-in manual close mode; legacy save_on_close remains an ignored removed key. */
    @ConfigEntry(path = "require_manual_save", comment = "{remotebag.config.comment.require_manual_save}")
    private boolean requireManualSave = false;

    // ==================== 经济设置 ====================

    @ConfigEntry(path = "economy.enabled", comment = "{remotebag.config.comment.economy_enabled}")
    private boolean economyEnabled = true;

    @Range(min = 0, max = 1000000000)
    @ConfigEntry(path = "economy.base_price", comment = "{remotebag.config.comment.economy_base_price}")
    private int basePrice = 10000;

    @ConfigEntry(path = "economy.price_increase_enabled", comment = "{remotebag.config.comment.economy_price_increase_enabled}")
    private boolean priceIncreaseEnabled = true;

    @Range(min = 0.0, max = 10.0)
    @ConfigEntry(path = "economy.price_increase_rate", comment = "{remotebag.config.comment.economy_price_increase_rate}")
    private double priceIncreaseRate = 0.1;
    
    // ==================== 音效设置 ====================

    @ConfigEntry(path = "sound.enabled", comment = "{remotebag.config.comment.sound_enabled}")
    private boolean soundEnabled = true;

    @NotEmpty
    @ConfigEntry(path = "sound.open", comment = "{remotebag.config.comment.sound_open}")
    private String openSound = "BLOCK_CHEST_OPEN";

    @NotEmpty
    @ConfigEntry(path = "sound.close", comment = "{remotebag.config.comment.sound_close}")
    private String closeSound = "BLOCK_CHEST_CLOSE";

    @NotEmpty
    @ConfigEntry(path = "sound.purchase", comment = "{remotebag.config.comment.sound_purchase}")
    private String purchaseSound = "ENTITY_PLAYER_LEVELUP";

    @NotEmpty
    @ConfigEntry(path = "sound.error", comment = "{remotebag.config.comment.sound_error}")
    private String errorSound = "ENTITY_VILLAGER_NO";

    @Range(min = 0.0, max = 1.0)
    @ConfigEntry(path = "sound.volume", comment = "{remotebag.config.comment.sound_volume}")
    private double soundVolume = 1.0;

    @Range(min = 0.5, max = 2.0)
    @ConfigEntry(path = "sound.pitch", comment = "{remotebag.config.comment.sound_pitch}")
    private double soundPitch = 1.0;

    // ==================== 锁定设置 ====================

    // previousComments: the two comments earlier versions wrote here -- release v1.0.0's (and every master build's
    // before bd168a2), and the bilingual one master wrote from bd168a2 to 4cac234. Neither equals a text the
    // catalogues hold now; registering them lets the framework recognise an upgraded server's comment as its own
    // and rewrite it in the server's language (UltiKits/UltiRemoteBag#52).
    @Range(min = 10, max = 3600)
    @ConfigEntry(path = "lock.timeout_seconds", comment = "{remotebag.config.comment.lock_timeout_seconds}",
            previousComments = {"背包锁超时时间（秒），超时后自动释放",
                    "Bag lock recovery timeout in seconds. Reclaims a lock whose holder's session "
                    + "ended without releasing it; a holder who is online with the page open keeps "
                    + "the lock however long they idle. "
                    + "背包锁的回收超时时间（秒）。仅用于回收持有者会话异常结束而未释放的锁；"
                    + "持有者在线且页面仍打开时，无论空闲多久都会保留该锁"})
    private int lockTimeout = 300;
    
    @ConfigEntry(path = "lock.notify_readonly_viewers", comment = "{remotebag.config.comment.lock_notify_readonly_viewers}")
    private boolean notifyReadonlyViewers = true;

    public RemoteBagConfig(String configFilePath) {
        super(configFilePath);
    }
}

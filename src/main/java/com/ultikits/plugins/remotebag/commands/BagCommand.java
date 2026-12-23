package com.ultikits.plugins.remotebag.commands;

import com.ultikits.plugins.remotebag.config.RemoteBagConfig;
import com.ultikits.plugins.remotebag.entity.BagOpenResult;
import com.ultikits.plugins.remotebag.enums.AccessMode;
import com.ultikits.plugins.remotebag.gui.RemoteBagContentGUI;
import com.ultikits.plugins.remotebag.gui.RemoteBagMainGUI;
import com.ultikits.plugins.remotebag.service.BagLockService;
import com.ultikits.plugins.remotebag.service.RemoteBagService;
import com.ultikits.plugins.remotebag.text.BagText;
import com.ultikits.plugins.remotebag.util.SoundUtil;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.abstracts.command.BaseCommandExecutor;
import com.ultikits.ultitools.annotations.command.*;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.ui.UiService;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * 远程背包命令执行器
 * <p>
 * 支持普通玩家和管理员命令：
 * <ul>
 *   <li>普通命令：打开背包、保存背包</li>
 *   <li>管理命令：查看/创建/删除/清空其他玩家背包</li>
 * </ul>
 *
 * @author wisdomme
 * @version 2.0.0
 */
@CmdTarget(CmdTarget.CmdTargetType.PLAYER)
@CmdExecutor(
    alias = {"bag", "remotebag", "rb", "yunbag"},
    permission = "ultibag.use",
    description = "remotebag.command_description"
)
public class BagCommand extends BaseCommandExecutor {

    private final UltiToolsPlugin plugin;
    private final RemoteBagService bagService;
    private final BagLockService lockService;
    private final RemoteBagConfig config;

    @com.ultikits.ultitools.annotations.Autowired
    private BagText bagText;

    /** The framework's UI service, owned by this module: what every bag window is shown and closed through. */
    @com.ultikits.ultitools.annotations.Autowired
    private UiService ui;

    /** The framework's scheduler, owned by this module: what a page window orders its write answers onto. */
    @com.ultikits.ultitools.annotations.Autowired
    private Scheduler scheduler;

    public BagCommand(UltiToolsPlugin plugin, RemoteBagService bagService, BagLockService lockService, RemoteBagConfig config) {
        this.plugin = plugin;
        this.bagService = bagService;
        this.lockService = lockService;
        this.config = config;
    }
    
    // ==================== 玩家命令 ====================
    
    /**
     * 打开背包主页
     */
    @CmdMapping(format = "")
    public void openMainPage(@CmdSender Player player) {
        // 7.x writes every change as it is made, so an open page has nothing unsaved that this command must
        // refuse navigation for (require_manual_save is gone); it does have to give up its lock first.
        RemoteBagContentGUI.closeOpenWindow(player);
        new RemoteBagMainGUI(player, plugin, bagService, lockService, config, ui, scheduler, bagText).open();
    }
    
    /**
     * 打开指定页码的背包
     */
    @CmdMapping(format = "<page>")
    public void openPage(@CmdSender Player player, @CmdParam("page") int page) {
        int maxPages = bagService.getPlayerMaxPages(player);
        
        if (page < 1 || page > maxPages) {
            bagText.send(player, "page_out_of_range", String.valueOf(page), String.valueOf(maxPages));
            return;
        }
        
        // A page whose last save is still being written opens read-only from the kept content, before anything is
        // read from a database that may not be answering (UltiKits/UltiRemoteBag#54, gate 2 Codex P2).
        if (openKeptReadOnly(player, player.getUniqueId(), page)) {
            return;
        }

        // 检查背包是否存在 -- on what is stored now (UltiKits/UltiRemoteBag#54)
        bagService.refreshBag(player.getUniqueId());
        // The owner is offered page 1 even before anything is stored (UltiKits/UltiRemoteBag#26).
        List<Integer> existingPages = RemoteBagService.pagesOfferedToOwner(bagService.getPlayerBagPages(player.getUniqueId()));
        
        if (!existingPages.contains(page)) {
            bagText.send(player, "bag_not_exist", String.valueOf(page));
            return;
        }
        
        // Close whatever the sender has open BEFORE the lock is decided. If it is this same page in edit mode,
        // settling it now writes the page and releases the lock; letting the framework close the old session
        // when the new window opens would do it AFTER ownerOpen had answered "own lock, keep editing", releasing
        // the lock under the new page and letting a second player edit the same stored page
        // (UltiKits/UltiRemoteBag#41). The main GUI's page buttons and the content page's Refresh button
        // already close first.
        player.closeInventory();
        RemoteBagContentGUI.closeOpenWindow(player);

        // 尝试打开
        BagOpenResult result = lockService.ownerOpen(player.getUniqueId(), page, player);
        if (result.isSuccess()) {
            if (result.isReadOnlyMode()) {
                // Being edited on another server (UltiKits/UltiRemoteBag#54): say why it is read-only.
                result.sendTo(bagText, player);
            }
            new RemoteBagContentGUI(player, plugin, player.getUniqueId(), page, bagService, lockService, config,
                    result.getAccessMode(), ui, scheduler, bagText).open();
        } else {
            SoundUtil.playErrorSound(player, config);
            result.sendTo(bagText, player);
        }
    }
    
    /**
     * 手动保存背包
     * <p>
     * Persists the sender's bag pages. An item placed into a content page that is still open has
     * not reached the service cache yet -- only the page's own Save button and its edit-mode close
     * do that copy -- so the open page is flushed first. Without that, this command reported
     * `bag_saved_manually` while the just-placed item was never written, and it was lost on the
     * next restart (UltiKits/UltiRemoteBag#22).
     * <p>
     * It reports only a save it actually performed. With no page open there is nothing to write: every
     * change is written when it is made, and nothing is ever written from the cache, which would
     * overwrite a page another server sharing the database changed since (UltiKits/UltiRemoteBag#54).
     * The reply then says whether this server holds any page of the sender's at all. A change of the sender's that
     * was refused is named instead, until they open that page again.
     */
    @CmdMapping(format = "save")
    public void saveBag(@CmdSender Player player) {
        // 7.x writes every change the moment it is made, so this command has no page copy to flush: it observes
        // the write of the page the sender is looking at asynchronously (never blocking the server thread) and
        // replies with the real outcome once that write settles or hits the pending timeout.
        RemoteBagContentGUI.flushOpenEditPage(player, flushed -> {
            if (flushed == RemoteBagContentGUI.FlushOutcome.NOT_WRITTEN) {
                bagText.send(player, "msg_save_pending");
                return;
            }
            if (flushed == RemoteBagContentGUI.FlushOutcome.FAILED) {
                bagText.send(player, "msg_save_failed");
                return;
            }
            if (flushed == RemoteBagContentGUI.FlushOutcome.FAILED_REPORTED_BY_WINDOW) {
                return;
            }

            if (lockService.hasSavePending(player.getUniqueId())) {
                bagText.send(player, "msg_save_pending");
                return;
            }

            OptionalInt refusedPage = RemoteBagContentGUI.lastRefusedPage(player.getUniqueId());
            if (refusedPage.isPresent()) {
                // Everything else is stored, but the player's last change to this page is not: "saved" would hide it.
                bagText.send(player, "msg_last_save_refused", String.valueOf(refusedPage.getAsInt()));
                return;
            }

            if (flushed == RemoteBagContentGUI.FlushOutcome.WRITTEN) {
                bagText.send(player, "bag_saved_manually");
                return;
            }

            // Nothing was open: every page this server holds of the sender's is already stored.
            if (!bagService.hasCachedPages(player.getUniqueId())) {
                bagText.send(player, "msg_nothing_to_save");
            } else {
                bagText.send(player, "bag_saved_manually");
            }
        });
    }
    
    // ==================== 管理员命令 ====================
    
    /**
     * 查看其他玩家的背包（管理员）
     */
    @CmdMapping(format = "see <player>", permission = "ultibag.admin.see")
    public void seePlayerBag(@CmdSender Player admin, @CmdParam("player") String playerName) {
        UUID targetUuid = resolveTarget(admin, playerName);
        if (targetUuid == null) {
            return;
        }
        
        // Read what is stored now (UltiKits/UltiRemoteBag#54).
        bagService.refreshBag(targetUuid);
        List<Integer> pages = bagService.getPlayerBagPages(targetUuid);
        
        if (pages.isEmpty()) {
            bagService.forgetUnlessOnline(targetUuid);
            bagText.send(admin, "player_no_bags", playerName);
            return;
        }
        
        // 打开第一页
        openAdminBagPage(admin, targetUuid, pages.get(0), playerName);
    }
    
    /**
     * 查看其他玩家的指定页背包（管理员）
     */
    @CmdMapping(format = "see <player> <page>", permission = "ultibag.admin.see")
    public void seePlayerBagPage(@CmdSender Player admin, 
                                  @CmdParam("player") String playerName,
                                  @CmdParam("page") int page) {
        UUID targetUuid = resolveTarget(admin, playerName);
        if (targetUuid == null) {
            return;
        }
        
        openAdminBagPage(admin, targetUuid, page, playerName);
    }
    
    /**
     * Opens a page whose save is kept on this server read-only, showing the kept content, without reading the
     * database (UltiKits/UltiRemoteBag#54).
     *
     * @return true if it was such a page (and is now open)
     */
    private boolean openKeptReadOnly(Player viewer, UUID ownerUuid, int page) {
        if (!lockService.isSavePending(ownerUuid, page)) {
            return false;
        }
        viewer.closeInventory();
        BagOpenResult.readOnlySavePending().sendTo(bagText, viewer);
        new RemoteBagContentGUI(viewer, plugin, ownerUuid, page, bagService, lockService, config,
                AccessMode.READ_ONLY, ui, scheduler, bagText).open();
        return true;
    }

    /**
     * Resolves an administrator command's target by name, or tells the sender it was not found and
     * returns {@code null}.
     * <p>
     * An online player is matched by exact name ({@code Bukkit#getPlayerExact}, never a partial
     * name); anyone else is found by Bukkit's own record that the name has joined this server
     * before. The online match comes first because that record is not written until a player's
     * first session ends, so every administrator command used to refuse a genuinely online
     * first-time player (UltiKits/UltiRemoteBag#30). Whether the target has any bag page is each
     * command's own question.
     *
     * @param admin      the sender, told when the name is not found
     * @param playerName the name as typed
     * @return the target's UUID, or {@code null} if no such player is known
     */
    private UUID resolveTarget(Player admin, String playerName) {
        Player online = Bukkit.getPlayerExact(playerName);
        if (online != null) {
            return online.getUniqueId();
        }
        OfflinePlayer target = Bukkit.getOfflinePlayer(playerName);
        if (target != null && target.hasPlayedBefore()) {
            return target.getUniqueId();
        }
        bagText.send(admin, "player_not_found", playerName);
        return null;
    }

    /**
     * 管理员打开背包页
     */
    private void openAdminBagPage(Player admin, UUID ownerUuid, int page, String ownerName) {
        if (openKeptReadOnly(admin, ownerUuid, page)) {
            return;
        }
        // Read what is stored now; the window's close drops the copy again unless the owner is on this
        // server (UltiKits/UltiRemoteBag#54).
        bagService.refreshBag(ownerUuid);
        List<Integer> pages = bagService.getPlayerBagPages(ownerUuid);
        
        if (!pages.contains(page)) {
            bagService.forgetUnlessOnline(ownerUuid);
            bagText.send(admin, "bag_not_exist", String.valueOf(page));
            return;
        }
        
        // Close first, for the same reason as openPage: an administrator re-running /bag see on a
        // page they hold in edit mode must not have the old page's close release the lock under the
        // new one (UltiKits/UltiRemoteBag#41).
        admin.closeInventory();
        RemoteBagContentGUI.closeOpenWindow(admin);

        // 尝试以管理员身份打开
        BagOpenResult result = lockService.adminOpen(ownerUuid, page, admin);
        
        if (result.isSuccess()) {
            AccessMode mode = result.getAccessMode();
            if (mode == AccessMode.READ_ONLY) {
                result.sendTo(bagText, admin);
                // Say WHY it is read-only when the reason is presence rather than a recent lock.
                // A lock is no longer reclaimed while its page is open, so an admin who waited out
                // lock.timeout_seconds still gets read-only; without this line that is
                // indistinguishable from a bug.
                if (lockService.isHeldByViewingHolder(ownerUuid, page)) {
                    bagText.send(admin, "msg_owner_has_page_open");
                }
            }
            new RemoteBagContentGUI(admin, plugin, ownerUuid, page, bagService, lockService, config,
                    mode, ui, scheduler, bagText).open();
        } else {
            bagService.forgetUnlessOnline(ownerUuid);
            SoundUtil.playErrorSound(admin, config);
            result.sendTo(bagText, admin);
        }
    }
    
    /**
     * 为玩家创建新背包页（管理员）
     */
    @CmdMapping(format = "create <player>", permission = "ultibag.admin.create")
    public void createBag(@CmdSender Player admin, @CmdParam("player") String playerName) {
        UUID targetUuid = resolveTarget(admin, playerName);
        if (targetUuid == null) {
            return;
        }
        
        int newPage = bagService.createBagPage(targetUuid);
        bagService.forgetUnlessOnline(targetUuid);
        if (newPage > 0) {
            bagText.send(admin, "admin_bag_created", playerName, String.valueOf(newPage));
        } else {
            bagText.send(admin, "admin_bag_create_failed", playerName);
        }
    }
    
    /**
     * 删除玩家的背包页（管理员）
     */
    @CmdMapping(format = "delete <player> <page>", permission = "ultibag.admin.delete")
    public void deleteBag(@CmdSender Player admin,
                          @CmdParam("player") String playerName,
                          @CmdParam("page") int page) {
        UUID targetUuid = resolveTarget(admin, playerName);
        if (targetUuid == null) {
            return;
        }
        
        // 检查背包是否被锁定
        // Held on this server, or being edited on another server sharing the database: the page is claimed for
        // the delete itself, so nobody can start editing it meanwhile (UltiKits/UltiRemoteBag#54).
        if (!lockService.claimForAction(targetUuid, page, admin.getUniqueId())) {
            bagText.send(admin, "bag_in_use_cannot_delete");
            return;
        }

        boolean deleted;
        try {
            deleted = bagService.deleteBagPage(targetUuid, page);
        } finally {
            lockService.releaseAction(targetUuid, page);
            bagService.forgetUnlessOnline(targetUuid);
        }
        if (deleted) {
            bagText.send(admin, "admin_bag_deleted", playerName, String.valueOf(page));
        } else {
            bagText.send(admin, "admin_bag_delete_failed", playerName, String.valueOf(page));
        }
    }
    
    /**
     * 清空玩家的背包页内容（管理员）
     */
    @CmdMapping(format = "clear <player> <page>", permission = "ultibag.admin.clear")
    public void clearBag(@CmdSender Player admin,
                         @CmdParam("player") String playerName,
                         @CmdParam("page") int page) {
        UUID targetUuid = resolveTarget(admin, playerName);
        if (targetUuid == null) {
            return;
        }
        
        // 检查背包是否被锁定
        // Held on this server, or being edited on another server sharing the database: the page is claimed for
        // the clear itself, so nobody can start editing it meanwhile (UltiKits/UltiRemoteBag#54).
        if (!lockService.claimForAction(targetUuid, page, admin.getUniqueId())) {
            bagText.send(admin, "bag_in_use_cannot_clear");
            return;
        }

        boolean cleared;
        try {
            cleared = bagService.clearBagPage(targetUuid, page);
        } finally {
            lockService.releaseAction(targetUuid, page);
            bagService.forgetUnlessOnline(targetUuid);
        }
        if (cleared) {
            bagText.send(admin, "admin_bag_cleared", playerName, String.valueOf(page));
        } else {
            bagText.send(admin, "admin_bag_clear_failed", playerName, String.valueOf(page));
        }
    }
    
    /**
     * 列出玩家的所有背包（管理员）
     */
    @CmdMapping(format = "list <player>", permission = "ultibag.admin.list")
    public void listBags(@CmdSender Player admin, @CmdParam("player") String playerName) {
        UUID targetUuid = resolveTarget(admin, playerName);
        if (targetUuid == null) {
            return;
        }
        
        // Read what is stored now, and keep no copy afterwards unless the player is on this server
        // (UltiKits/UltiRemoteBag#54).
        bagService.refreshBag(targetUuid);
        List<Integer> pages = bagService.getPlayerBagPages(targetUuid);
        
        // The whole line is one catalogue message: its colour and the player's name are in its text.
        bagText.send(admin, "bag_list_title", playerName);
        
        if (pages.isEmpty()) {
            bagText.send(admin, "no_bags");
        } else {
            for (int pageNum : pages) {
                int itemCount = bagService.getItemCount(targetUuid, pageNum);
                int stackCount = bagService.getStackCount(targetUuid, pageNum);
                admin.sendMessage(ChatColor.YELLOW + "  #" + pageNum + ChatColor.WHITE + " - " +
                        bagText.log("items_stacks", String.valueOf(itemCount), String.valueOf(stackCount)));
            }
        }
        bagText.send(admin, "total_bags", String.valueOf(pages.size()));
        bagService.forgetUnlessOnline(targetUuid);
    }
    
    // ==================== 帮助命令 ====================
    
    @Override
    protected void handleHelp(CommandSender sender) {
        if (sender instanceof Player) {
            Player player = (Player) sender;
            player.sendMessage(ChatColor.GOLD + "=== UltiRemoteBag " + bagText.log("help_title") + " ===");
            player.sendMessage(ChatColor.YELLOW + "/bag" + ChatColor.WHITE + " - " + bagText.log("help_open"));
            player.sendMessage(ChatColor.YELLOW + "/bag <" + bagText.log("page") + ">" + ChatColor.WHITE + " - " + bagText.log("help_open_page"));
            player.sendMessage(ChatColor.YELLOW + "/bag save" + ChatColor.WHITE + " - " + bagText.log("help_save"));
            
            if (player.hasPermission("ultibag.admin.see")) {
                player.sendMessage("");
                player.sendMessage(ChatColor.RED + "=== " + bagText.log("admin_commands") + " ===");
                player.sendMessage(ChatColor.YELLOW + "/bag see <" + bagText.log("player") + "> [" + bagText.log("page") + "]" + 
                        ChatColor.WHITE + " - " + bagText.log("help_see"));
                player.sendMessage(ChatColor.YELLOW + "/bag create <" + bagText.log("player") + ">" + 
                        ChatColor.WHITE + " - " + bagText.log("help_create"));
                player.sendMessage(ChatColor.YELLOW + "/bag delete <" + bagText.log("player") + "> <" + bagText.log("page") + ">" + 
                        ChatColor.WHITE + " - " + bagText.log("help_delete"));
                player.sendMessage(ChatColor.YELLOW + "/bag clear <" + bagText.log("player") + "> <" + bagText.log("page") + ">" + 
                        ChatColor.WHITE + " - " + bagText.log("help_clear"));
                player.sendMessage(ChatColor.YELLOW + "/bag list <" + bagText.log("player") + ">" + 
                        ChatColor.WHITE + " - " + bagText.log("help_list"));
            }
        }
    }
    
    /**
     * i18n 快捷方法
     */
    private String log(String key, Object... values) {
        return bagText.log(key, values);
    }
}

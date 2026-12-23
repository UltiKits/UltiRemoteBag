# Migrating message text from UltiRemoteBag 6.x

6.x `lang/zh.yml` / `lang/en.yml` overrides are not imported. Copy only the lines you customized into
`plugins/UltiTools/pluginConfig/UltiRemoteBag/messages/<locale>.yml` (for example `messages/zh.yml`),
using the new key from the first column. Replace `§a`-style codes with MiniMessage tags (`<green>`),
and `{0}` / `{PAGE}` placeholders with the named placeholders of the second column, written in angle
brackets (`<page>`). Escape a literal `<` with a backslash. Apply the overrides with
`/ul reload UltiRemoteBag` after the upgrade restart.

Keys dropped with the `require_manual_save` setting: `msg_manual_save_required`,
`msg_manual_reopen_failed`, `lore_close_manual_save`, `lore_close_discard`,
`config_comment_require_manual_save`. `purchase_button` became two keys,
`remotebag.gui.button.purchase_yes` and `remotebag.gui.button.purchase_no`, because 7.x renders the
affordable and unaffordable icon from the catalogue instead of colouring the same string in code.

| New key | Placeholders | Previous Chinese | Previous English |
| --- | --- | --- | --- |
| `remotebag.message.admin.bag_clear_failed` | <player>, <page> | `清空玩家 {0} 的背包 #{1} 失败` | `Failed to clear bag #{1} of player {0}` |
| `remotebag.message.admin.bag_cleared` | <player>, <page> | `已清空玩家 {0} 的背包 #{1}` | `Cleared bag #{1} of player {0}` |
| `remotebag.message.admin.bag_create_failed` | <player> | `为玩家 {0} 创建背包失败` | `Failed to create bag for player {0}` |
| `remotebag.message.admin.bag_created` | <player>, <page> | `已为玩家 {0} 创建背包 #{1}` | `Created bag #{1} for player {0}` |
| `remotebag.message.admin.bag_delete_failed` | <player>, <page> | `删除玩家 {0} 的背包 #{1} 失败` | `Failed to delete bag #{1} of player {0}` |
| `remotebag.message.admin.bag_deleted` | <player>, <page> | `已删除玩家 {0} 的背包 #{1}` | `Deleted bag #{1} of player {0}` |
| `remotebag.message.admin.commands` | - | `管理员命令` | `Admin Commands` |
| `remotebag.bag_blocked_by_admin` | <player> | `§c该背包正被管理员 {PLAYER} 编辑中，请稍后再试` | `§cThis bag is being edited by admin {PLAYER}, please try again later` |
| `remotebag.bag_blocked_in_use` | <player> | `§c该背包正被 {PLAYER} 使用中，请稍后再试` | `§cThis bag is being used by {PLAYER}, please try again later` |
| `remotebag.bag_claim_lost_read_only` | - | `§c你编辑期间，该背包页在本服务器之外被改动。此窗口现为只读；自上次保存以来你放入的物品已归还给你` | `§cThis bag page was changed outside this server while you were editing it. This window is now read-only; the items you put in since your last save were given back to you` |
| `remotebag.bag_disabled` | - | `UltiRemoteBag 已禁用！` | `UltiRemoteBag has been disabled!` |
| `remotebag.bag_enabled` | - | `UltiRemoteBag 已启用！` | `UltiRemoteBag has been enabled!` |
| `remotebag.bag_in_use_cannot_clear` | - | `该背包正在使用中，无法清空` | `Bag is in use, cannot clear` |
| `remotebag.bag_in_use_cannot_delete` | - | `该背包正在使用中，无法删除` | `Bag is in use, cannot delete` |
| `remotebag.bag_list_title` | <player> | `的背包列表` | `'s Bag List` |
| `remotebag.bag_name` | <page> | `背包 #{0}` | `Bag #{0}` |
| `remotebag.bag_not_exist` | <page> | `背包 #{0} 不存在` | `Bag #{0} does not exist` |
| `remotebag.bag_price_changed` | - | `新背包的价格已变化，请重新查看菜单。` | `The price of a new bag has changed. Check the menu again.` |
| `remotebag.bag_read_only_claim_failed` | - | `§e无法为编辑占用该背包页（请查看服务器控制台），当前为只读模式` | `§eThis bag page could not be reserved for editing (see the server console); it is open in read-only mode` |
| `remotebag.bag_read_only_in_use` | <player> | `§e该背包正被 {PLAYER} 使用中，当前为只读模式` | `§eThis bag is being used by {PLAYER}; it is open in read-only mode` |
| `remotebag.bag_read_only_other_server` | - | `§e该背包页正在另一台服务器上编辑，当前为只读模式` | `§eThis bag page is being edited on another server; it is open in read-only mode` |
| `remotebag.bag_read_only_save_pending` | - | `§e该背包页的最近改动仍在保存中，当前以只读模式打开并显示这些改动，请稍后再试` | `§eThis bag page's last changes are still being saved; it is open in read-only mode and shows them. Try again shortly` |
| `remotebag.bag_saved_manually` | - | `背包已手动保存！` | `Bag saved manually!` |
| `remotebag.bag_storage_trouble_read_only` | - | `§c本服务器无法与数据库确认对该背包页的占用，此窗口现为只读。窗口中显示的内容已保留，数据库恢复响应后立即保存` | `§cThis server could not confirm its reservation of this bag page with the database, so this window is read-only now. What it shows is kept and saved as soon as the database answers` |
| `remotebag.gui.button.back` | - | `返回` | `Back` |
| `remotebag.gui.button.close` | - | `关闭` | `Close` |
| `remotebag.gui.button.content_next` | - | `下一内容屏` | `Next content screen` |
| `remotebag.gui.button.content_previous` | - | `上一内容屏` | `Previous content screen` |
| `remotebag.gui.button.refresh` | - | `刷新` | `Refresh` |
| `remotebag.gui.button.save` | - | `保存` | `Save` |
| `remotebag.gui.button.save_disabled` | - | `保存 (不可用)` | `Save (Disabled)` |
| `remotebag.command_description` | - | `远程背包系统` | `Remote bag system` |
| `remotebag.config.comment.content_rows` | - | `每个背包的储物行数（1-6，默认5）。缩容后保留已有物品所在的行。` | `Content rows per bag (1-6, default 5). Existing occupied rows are retained after shrinking.` |
| `remotebag.config.comment.economy_base_price` | - | `购买背包的基础价格` | `Base price for buying a bag` |
| `remotebag.config.comment.economy_enabled` | - | `是否启用购买背包功能（需要 Vault）` | `Whether buying bags is enabled (requires Vault)` |
| `remotebag.config.comment.economy_price_increase_enabled` | - | `是否启用价格递增（每购买一个背包价格增加）` | `Whether the price increases with each bag bought` |
| `remotebag.config.comment.economy_price_increase_rate` | - | `价格递增比率（0.1 = 每个背包增加10%）` | `Price increase rate (0.1 = the price rises 10% for each bag bought)` |
| `remotebag.config.comment.lock_notify_readonly_viewers` | - | `所有者开始使用背包时是否通知只读查看者` | `Whether read-only viewers are notified when the owner starts using the bag` |
| `remotebag.config.comment.lock_timeout_seconds` | - | `背包锁的回收超时时间（秒）。仅用于回收持有者会话异常结束而未释放的锁；持有者在线且页面仍打开时，无论空闲多久都会保留该锁` | `Bag lock recovery timeout in seconds. Reclaims a lock whose holder's session ended without releasing it; a holder who is online with the page open keeps the lock however long they idle.` |
| `remotebag.config.comment.sound_close` | - | `关闭背包音效` | `Sound played when a bag closes` |
| `remotebag.config.comment.sound_enabled` | - | `是否启用音效` | `Whether sound effects are enabled` |
| `remotebag.config.comment.sound_error` | - | `错误提示音效` | `Sound played when something goes wrong` |
| `remotebag.config.comment.sound_open` | - | `打开背包音效` | `Sound played when a bag opens` |
| `remotebag.config.comment.sound_pitch` | - | `音调 (0.5-2.0)` | `Pitch (0.5-2.0)` |
| `remotebag.config.comment.sound_purchase` | - | `购买成功音效` | `Sound played after a successful purchase` |
| `remotebag.config.comment.sound_volume` | - | `音量 (0.0-1.0)` | `Volume (0.0-1.0)` |
| `remotebag.create_button` | - | `创建新背包` | `Create New Bag` |
| `remotebag.create_failed` | - | `无法创建新背包。` | `Could not create a new bag.` |
| `remotebag.create_success` | <page> | `已创建背包 #{0}！` | `Created bag #{0}!` |
| `remotebag.framework_compatibility_refused` | <server>, <framework> | `UltiRemoteBag 在低于 Minecraft 1.21 的服务器上需要 UltiTools 6.4.0 或更高版本（服务器：{0}，UltiTools：{1}）。请更新 UltiTools。` | `UltiRemoteBag needs UltiTools 6.4.0 or later on Minecraft versions below 1.21 (server: {0}, UltiTools: {1}). Please update UltiTools.` |
| `remotebag.framework_compatibility_unknown` | <server>, <framework> | `UltiRemoteBag 无法解析服务器或 UltiTools 版本（服务器：{0}，UltiTools：{1}）；跳过兼容性检查并继续启动。` | `UltiRemoteBag could not parse the server or UltiTools version (server: {0}, UltiTools: {1}); continuing without the compatibility check.` |
| `remotebag.gui_close` | - | `关闭` | `Close` |
| `remotebag.gui_main_title` | <player> | `的远程背包` | `'s Remote Bags` |
| `remotebag.command.help.clear` | - | `清空玩家背包页` | `Clear player's bag page` |
| `remotebag.command.help.create` | - | `为玩家创建背包` | `Create bag for player` |
| `remotebag.command.help.delete` | - | `删除玩家背包页` | `Delete player's bag page` |
| `remotebag.command.help.list` | - | `列出玩家所有背包` | `List player's all bags` |
| `remotebag.command.help.open` | - | `打开背包主页` | `Open bag main page` |
| `remotebag.command.help.open_page` | - | `打开指定页背包` | `Open specified bag page` |
| `remotebag.command.help.save` | - | `手动保存背包` | `Manually save bag` |
| `remotebag.command.help.see` | - | `查看玩家背包` | `View player's bag` |
| `remotebag.command.help.title` | - | `帮助` | `Help` |
| `remotebag.items_stacks` | <items>, <stacks> | `{0} 个物品, {1} 个槽位` | `{0} items, {1} slots` |
| `remotebag.log.bag_claim_failed` | <player>, <page> | `无法读取或写入 {PLAYER} 的背包第 {PAGE} 页的编辑占用；该页在本服务器上以只读方式打开` | `Could not read or write the edit claim of bag page {PAGE} of {PLAYER}; the page opens read-only on this server` |
| `remotebag.log.bag_claim_lost` | <player>, <page> | `失去了 {PLAYER} 的背包第 {PAGE} 页的编辑占用：本服务器编辑该页期间，它在本服务器之外被改动。打开的窗口已变为只读，自上次保存以来放入的物品已归还` | `Lost the edit claim of bag page {PAGE} of {PLAYER}: it was changed outside this server while this server was editing the page. The open window is now read-only, and the items put in since its last save were given back` |
| `remotebag.log.bag_claim_release_failed` | <player>, <page> | `无法释放 {PLAYER} 的背包第 {PAGE} 页的编辑占用；它将在 lock.timeout_seconds 之后过期` | `Could not release the edit claim of bag page {PAGE} of {PLAYER}; it expires after lock.timeout_seconds` |
| `remotebag.log.bag_deserialize_failed` | - | `反序列化背包物品失败` | `Failed to deserialize bag items` |
| `remotebag.log.bag_items_owed` | <player>, <owner>, <page>, <items> | `{PLAYER} 不在本服务器上，放入 {OWNER} 的背包第 {PAGE} 页但未存储的物品将在其下次加入本服务器时归还：{ITEMS}` | `{PLAYER} is not on this server, so the items put into bag page {PAGE} of {OWNER} that were not stored are kept for their next join here: {ITEMS}` |
| `remotebag.log.bag_items_owed_dropped` | <player>, <owner>, <page>, <items> | `模块在 {PLAYER} 再次加入之前停止；放入 {OWNER} 的背包第 {PAGE} 页但未存储的以下物品未能归还：{ITEMS}` | `The module stopped before {PLAYER} joined again; the items put into bag page {PAGE} of {OWNER} and not stored could not be given back: {ITEMS}` |
| `remotebag.log.bag_items_returned` | <owner>, <page>, <player>, <items>, <dropped> | `已将放入 {OWNER} 的背包第 {PAGE} 页但未存储的物品归还给 {PLAYER}：{ITEMS}（其中 {DROPPED} 个掉落在其脚下）` | `Gave back to {PLAYER} the items put into bag page {PAGE} of {OWNER} that were not stored: {ITEMS} ({DROPPED} dropped at their feet)` |
| `remotebag.log.bag_save_abandoned` | <player>, <owner>, <page>, <items>, <returned> | `模块在 {PLAYER} 编辑的 {OWNER} 的背包第 {PAGE} 页保留的改动保存之前停止；编辑后的该页内容为：{ITEMS}。已归还给 {PLAYER} 的物品：{RETURNED}` | `The module stopped before the kept changes of bag page {PAGE} of {OWNER} edited by {PLAYER} could be saved; the page as edited held: {ITEMS}. Items given back to {PLAYER}: {RETURNED}` |
| `remotebag.log.bag_save_landed` | <owner>, <page> | `已保存 {OWNER} 的背包第 {PAGE} 页保留的改动` | `Saved the kept changes of bag page {PAGE} of {OWNER}` |
| `remotebag.log.bag_save_pending` | <player>, <owner>, <page> | `无法保存 {PLAYER} 编辑的 {OWNER} 的背包第 {PAGE} 页：数据库未响应。改动保留在内存中，数据库恢复响应后立即写入；在此之前该页在所有服务器上均为只读` | `Could not save bag page {PAGE} of {OWNER} edited by {PLAYER}: the database did not answer. The changes are kept in memory and written as soon as it answers; until then the page is read-only on every server` |
| `remotebag.log.bag_update_failed` | - | `更新背包数据失败` | `Failed to update bag data` |
| `remotebag.log.purchase_refund_failed` | <player>, <uuid>, <page>, <amount> | `{PLAYER}（{UUID}）购买背包页 {PAGE} 时，该页已由另一台服务器创建；本次购买已取消，但退还 {AMOUNT} 失败。请通过经济插件的管理命令手动退还` | `{PLAYER} ({UUID}) was buying bag page {PAGE}, but another server created that page first; the purchase was cancelled, but refunding {AMOUNT} failed. Refund it through the economy plugin's administrative commands` |
| `remotebag.log.purchase_refunded` | <player>, <uuid>, <page>, <amount> | `{PLAYER}（{UUID}）购买背包页 {PAGE} 时，该页已由另一台服务器创建；本次购买已取消，已退还 {AMOUNT}` | `{PLAYER} ({UUID}) was buying bag page {PAGE}, but another server created that page first; the purchase was cancelled and {AMOUNT} was refunded` |
| `remotebag.log.skipped_slot` | <page>, <key>, <reason> | `跳过背包第 {PAGE} 页中无法读取的槽位：键 '{KEY}'（{REASON}）；该页其余内容保留` | `Skipping unreadable slot in bag page {PAGE}: key '{KEY}' ({REASON}); the rest of the page is kept` |
| `remotebag.log.skipped_slot_beyond_max` | <max> | `槽位超出最大可寻址页面的 {MAX} 个槽位` | `slot beyond the largest addressable page of {MAX} slots` |
| `remotebag.log.skipped_slot_negative` | - | `槽位编号为负数` | `negative slot index` |
| `remotebag.log.skipped_slot_not_a_number` | - | `不是槽位编号` | `not a slot number` |
| `remotebag.log.skipped_slot_not_canonical` | - | `不是规范的槽位编号` | `not a canonical slot number` |
| `remotebag.gui.lore.back_to_main` | - | `返回背包列表` | `Return to bag list` |
| `remotebag.gui.lore.balance` | <balance> | `余额: §f{0}` | `Balance: §f{0}` |
| `remotebag.gui.lore.click_create` | - | `点击创建（免费）` | `Click to create (free)` |
| `remotebag.gui.lore.click_open` | - | `点击打开` | `Click to open` |
| `remotebag.gui.lore.click_purchase` | - | `点击购买` | `Click to purchase` |
| `remotebag.gui.lore.close_save` | - | `关闭并保存更改` | `Close and save changes` |
| `remotebag.gui.lore.content_screen` | <screen>, <total> | `内容屏 {0}/{1}` | `Content screen {0}/{1}` |
| `remotebag.gui.lore.edit_mode` | - | `您可以自由编辑此背包` | `You can freely edit this bag` |
| `remotebag.gui.lore.insufficient_balance` | - | `余额不足` | `Insufficient balance` |
| `remotebag.gui.lore.item_count` | <count> | `物品数量: §f{0} 个` | `Item Count: §f{0}` |
| `remotebag.gui.lore.price` | <price> | `价格: §e{0}` | `Price: §e{0}` |
| `remotebag.gui.lore.readonly_hint1` | - | `所有者正在使用此背包` | `Owner is using this bag` |
| `remotebag.gui.lore.readonly_hint2` | - | `当前为只读模式` | `Currently in read-only mode` |
| `remotebag.gui.lore.readonly_hint3` | - | `等待所有者退出后` | `Wait for owner to exit then` |
| `remotebag.gui.lore.readonly_hint4` | - | `点击刷新按钮切换为编辑模式` | `click refresh to switch to edit mode` |
| `remotebag.gui.lore.readonly_mode1` | - | `背包所有者正在使用` | `Bag owner is using it` |
| `remotebag.gui.lore.readonly_mode2` | - | `您只能查看，无法修改` | `You can only view, cannot modify` |
| `remotebag.gui.lore.refresh_hint1` | - | `点击刷新背包状态` | `Click to refresh bag status` |
| `remotebag.gui.lore.refresh_hint2` | - | `如果所有者已退出，` | `If the owner has exited,` |
| `remotebag.gui.lore.refresh_hint3` | - | `将自动切换为编辑模式` | `will auto-switch to edit mode` |
| `remotebag.gui.lore.save_hint` | - | `点击手动保存更改` | `Click to manually save changes` |
| `remotebag.gui.lore.slot_usage` | <used>, <total> | `占用槽位: §f{0}/{1}` | `Slots Used: §f{0}/{1}` |
| `remotebag.mode_edit` | - | `编辑模式` | `Edit Mode` |
| `remotebag.mode_readonly` | - | `只读模式` | `Read Only Mode` |
| `remotebag.message.bag_load_failed` | - | `背包加载失败，请稍后重试。` | `The bag could not be loaded. Please try again later.` |
| `remotebag.message.bag_redraw_failed` | - | `背包界面未能重新绘制，显示内容可能与已保存的不一致。此界面为只读；请关闭后重新打开该页查看已保存的内容。` | `The bag view could not be redrawn and may not match what is stored. This view is read-only; close and reopen the page to see its stored contents.` |
| `remotebag.message.bag_refresh_failed` | - | `背包刷新失败，当前显示的物品保持不变，此视图现为只读。` | `The bag could not be refreshed. The current contents are unchanged and this view is read-only.` |
| `remotebag.message.bag_saved` | - | `背包已保存！` | `Bag saved!` |
| `remotebag.message.cannot_drag_toolbar` | - | `底行是按钮而非储物格，无法将物品拖入其中。` | `The toolbar row is buttons, not storage — nothing can be dragged onto it.` |
| `remotebag.message.cannot_save_readonly` | - | `当前为只读模式，无法保存修改` | `Currently in read-only mode, cannot save changes` |
| `remotebag.message.capacity_retained` | <slots>, <configured> | `为保护已有物品，此背包暂时保留 {0} 个槽位（配置为 {1}）。取出额外行的物品后重新打开即可缩容。` | `This bag retains {0} slots to keep stored items safe (configured: {1}). Empty the extra rows and reopen to shrink it.` |
| `remotebag.message.items_returned` | - | `你放入此页的物品未能存储，已归还给你（放不下的掉落在你脚下）。` | `The items you put into this page were not stored and were given back to you (any that did not fit are at your feet).` |
| `remotebag.message.nothing_to_save` | - | `没有需要保存的内容。` | `Nothing to save.` |
| `remotebag.message.owner_has_page_open` | - | `所有者当前正打开此页，锁超时不会将其转交。待其关闭后点击刷新。` | `The owner has this page open right now, so the lock timeout does not hand it over. Click refresh once they close it.` |
| `remotebag.message.owner_started_using` | <player> | `{0} 已开始使用此背包，您的视图已切换为只读模式。点击刷新按钮可尝试获取编辑权限。` | `{0} has started using this bag, your view has been switched to read-only mode. Click the refresh button to try to acquire edit permission.` |
| `remotebag.message.owner_still_using` | - | `所有者仍在使用中，请稍后再试` | `Owner is still using, please try again later` |
| `remotebag.message.readonly_no_move` | - | `只读模式，无法移动物品` | `Read-only mode, cannot move items` |
| `remotebag.message.save_failed` | - | `保存未写入数据库，你的改动尚未存储。请查看服务器控制台。` | `The save did not reach the database, so your changes are not stored. Check the server console.` |
| `remotebag.message.save_pending` | - | `数据库未响应，此页尚未保存。你的改动已保留，数据库恢复响应后立即保存；在此之前此页为只读。` | `The database did not answer, so this page is not saved yet. Your changes are kept and saved as soon as it answers; until then the page is read-only.` |
| `remotebag.message.save_refused_lock_taken` | - | `此页现由他人持有，你的改动未被保存。请重新打开以查看当前内容。` | `This page is now held by someone else, so your changes were not saved. Reopen it to see the current contents.` |
| `remotebag.message.toolbar_item_conflict` | - | `该物品与本页某个按钮相同，因此操作已被取消——否则会把按钮从底行取走，或把你的物品并入其中。` | `That item matches one of this page's buttons, so the action was cancelled — it would have taken the button out of the toolbar or merged your item into it.` |
| `remotebag.message.upgrading_to_edit` | - | `所有者已退出，正在切换为编辑模式...` | `Owner has exited, switching to edit mode...` |
| `remotebag.no_bags` | - | `没有背包` | `No bags` |
| `remotebag.page` | - | `页码` | `page` |
| `remotebag.page_out_of_range` | <page>, <max> | `页码 {0} 超出范围，最大页码为 {1}` | `Page {0} out of range, max page is {1}` |
| `remotebag.player` | - | `玩家` | `player` |
| `remotebag.player_no_bags` | <player> | `玩家 {0} 没有任何背包` | `Player {0} has no bags` |
| `remotebag.player_not_found` | <player> | `找不到玩家: {0}` | `Player not found: {0}` |
| `remotebag.purchase_button` | - | `购买新背包` | `Purchase New Bag` |
| `remotebag.purchase_failed` | <price> | `购买失败！余额不足，需要 {0}` | `Purchase failed! Insufficient balance, requires {0}` |
| `remotebag.purchase_refund_failed` | <amount> | `另一台服务器同时创建了这个背包页，本次购买已取消，但退还 {0} 失败。请联系管理员。` | `Another server created this bag page at the same moment, so the purchase was cancelled, but refunding {0} failed. Please tell an administrator.` |
| `remotebag.purchase_refunded` | <amount> | `另一台服务器同时创建了这个背包页，本次购买已取消，已退还 {0}。` | `Another server created this bag page at the same moment, so the purchase was cancelled and {0} was refunded.` |
| `remotebag.purchase_success` | <page> | `成功购买背包 #{0}！` | `Successfully purchased bag #{0}!` |
| `remotebag.read_only` | - | `只读` | `Read Only` |
| `remotebag.config.removed.reason.auto_save_interval` | - | `它所指的定时自动保存已被移除，因为它没有任何事可做；对背包页面的每一次写入都已在同一操作中持久化（UltiKits/UltiRemoteBag#13、UltiKits/UltiRemoteBag#23）` | `the periodic auto-save it named was removed because it had nothing to do; every write to a bag page is already persisted in the same action (UltiKits/UltiRemoteBag#13, UltiKits/UltiRemoteBag#23)` |
| `remotebag.config.removed.reason.bag_saved` | - | `'/bag save' 的确认消息来自本模块的语言文件，即 'bag_saved_manually' 键（UltiKits/UltiRemoteBag#17）` | `the '/bag save' confirmation comes from this module's language files, key 'bag_saved_manually' (UltiKits/UltiRemoteBag#17)` |
| `remotebag.config.removed.reason.gui_title` | - | `背包页面的标题来自本模块的语言文件，即 lang/en.yml 与 lang/zh.yml 中的 'bag_name' 键（UltiKits/UltiRemoteBag#14）` | `a bag page's title comes from this module's language files, key 'bag_name' in lang/en.yml and lang/zh.yml (UltiKits/UltiRemoteBag#14)` |
| `remotebag.config.removed.reason.no_permission` | - | `权限拒绝消息来自 UltiTools 自身已翻译的消息，因此已经跟随服务器的 'language' 设置（UltiKits/UltiRemoteBag#15）` | `a permission refusal comes from UltiTools' own translated message, so it already follows the server's 'language' setting (UltiKits/UltiRemoteBag#15)` |
| `remotebag.config.removed.reason.page_locked` | - | `请求一个你无权打开的页面时，回复来自本模块的语言文件中已翻译的 'page_out_of_range' 键。如果你想修改的是页面正被他人占用时显示的那一行，它同样来自本模块的语言文件，即 'bag_read_only_in_use'、'bag_blocked_in_use' 与 'bag_blocked_by_admin' 键；要自定义这些文本，请把该语言文件复制为以其语言代码加连字符开头的文件（例如 lang/zh-myserver.yml），修改副本，并在 plugins/UltiTools/config.yml 中设置 language: zh-myserver，因为直接修改官方文件的改动会在下次启动或模块重载时被撤销（原文件保留为 .bak）（UltiKits/UltiRemoteBag#16、UltiKits/UltiRemoteBag#20）` | `asking for a page you may not open answers with this module's language files, key 'page_out_of_range', which is already translated. If what you were trying to change is the line shown when somebody ELSE is holding the page, that one also comes from this module's language files, keys 'bag_read_only_in_use', 'bag_blocked_in_use' and 'bag_blocked_by_admin'; to customise these texts, copy the language file to one whose name starts with its language code and a hyphen (for example lang/en-myserver.yml), edit the copy and set language: en-myserver in plugins/UltiTools/config.yml, because an edit made in the official file itself is undone at the next start or module reload (the previous file is kept as .bak) (UltiKits/UltiRemoteBag#16, UltiKits/UltiRemoteBag#20)` |
| `remotebag.config.removed.reason.rows_per_page` | - | `旧设置并不控制容量；请改用 content_rows（默认5）。已有的 rows_per_page 值仍被忽略（UltiKits/UltiRemoteBag#24、UltiKits/UltiRemoteBag#38）` | `the old setting did not control capacity; use content_rows (default 5) instead. Existing rows_per_page values remain ignored (UltiKits/UltiRemoteBag#24, UltiKits/UltiRemoteBag#38)` |
| `remotebag.config.removed.reason.save_on_close` | - | `这个不安全的旧开关仍被忽略；请使用 require_manual_save，要求有改动的页面先手动保存再关闭，而不是丢弃物品（UltiKits/UltiRemoteBag#18、UltiKits/UltiRemoteBag#37）` | `this unsafe legacy switch remains ignored; use require_manual_save to refuse closing changed pages until explicitly saved instead of discarding their items (UltiKits/UltiRemoteBag#18, UltiKits/UltiRemoteBag#37)` |
| `remotebag.config.removed.warning` | <file>, <key>, <reason> | `UltiRemoteBag：{FILE} 中的 '{KEY}' 已不再有任何作用，可以从文件中删除——{REASON}。` | `UltiRemoteBag: '{KEY}' in {FILE} no longer has any effect and can be deleted from the file -- {REASON}.` |
| `remotebag.total_bags` | <count> | `共 {0} 个背包` | `Total {0} bags` |

New 7.x keys with no 6.x counterpart: `remotebag.gui.button.purchase_no`, `remotebag.gui.button.purchase_yes`, `remotebag.gui.title.bag_readonly`, `remotebag.log.unwritten_returned`, `remotebag.message.damaged_page`, `remotebag.message.last_save_refused`, `remotebag.message.saving_read_only`, `remotebag.message.take_out_unconfirmed`.

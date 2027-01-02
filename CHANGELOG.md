# Changelog

All notable changes to this project are documented in this file.
Format based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

本文件记录本项目的所有重要更改，格式基于 [Keep a Changelog](https://keepachangelog.com/en/1.1.0/)。

## [5.1.3] - 2027-01-02

Requires UltiTools-API 7.15.0 or later. To upgrade from 5.1.2, stop the server, replace the JAR and restart.

- Bag pages with emoji or other four-byte characters now save on MySQL tables created by UltiTools-API 7.7.1 or earlier. No table conversion is needed. Update all servers that share a database together and do not roll back to an earlier version.

### 中文

需要 UltiTools-API 7.15.0 或更高版本。从 5.1.2 升级时，停服替换 JAR 后重启即可。

- 由 UltiTools-API 7.7.1 或更早版本创建的 MySQL 表，现在也能保存含表情符号等四字节字符的背包页，无需转换表的字符集。共用同一数据库的服务器请一起更新，更新后不要退回旧版。

## [5.1.2] - 2027-01-02

Requires UltiTools-API 7.15.0 or later. To upgrade from 5.1.1, stop the server, replace the JAR and restart.

- The item and slot counts on each line of `/bag list <player>` now use the administrator's language. The headings, argument labels and descriptions in `/bag help` also follow the reader's language.

### 中文

需要 UltiTools-API 7.15.0 或更高版本。从 5.1.1 升级时，停服替换 JAR 后重启即可。

- `/bag list <玩家>` 每页的物品数和槽位数现在按管理员的语言显示。`/bag help` 的标题、参数名和说明也会跟随查看帮助的玩家的语言。

## [5.1.1] - 2027-01-01

Requires UltiTools-API 7.15.0 or later. To upgrade from 5.1.0, stop the server, replace the JAR and restart.

- Without the resource pack, the bag list shows the integer price beside the bag number. If funds are low, the warning replaces the price when it fits. Longer warnings use `!` beside the number and keep the price visible when possible. Hover for the full offer, formatted price and warning with their original colors and line breaks. Long usage counts also keep their full wording on hover. Existing message keys still apply. The panel and confirmation page are unchanged.

### 中文

需要 UltiTools-API 7.15.0 或更高版本。从 5.1.0 升级时，停服替换 JAR 后重启即可。

- 无材质包时，背包列表在编号旁显示整数价格。余额不足时，编号旁优先显示余额不足提示。提示过长时改用 `!`，并尽量保留价格。悬停可查看完整购买说明、格式化价格和提示，保留原有颜色及换行。用量文字过长时也可悬停查看全文。原有文案键继续生效，材质包面板和购买确认页不变。

## [5.1.0] - 2027-01-01

Requires UltiTools-API 7.15.0 or later. To upgrade from 5.0.0, stop the server, back up your configuration and data, replace the UltiRemoteBag JAR and restart. Keep your settings and saved bags as they are. For earlier versions, read the 5.0.0 section first.

### Bag controls and titles

- Close is now the third button from the left on the bottom row, and Save is at the far right. The center icon shows a feather for editing or a book for read-only access. On pages with two screens, the arrows sit on either side of that icon.
- Default bag titles now use darker colors for better contrast. Your custom title translations and colors are preserved.
- The bag list and purchase confirmation now use white text without colored accents in plain dialogs.

### 中文

需要 UltiTools-API 7.15.0 或更高版本。从 5.0.0 升级时，请先停服，备份配置和数据，替换 UltiRemoteBag JAR 后启动。设置和已保存的背包无需改动。从更早版本升级请先阅读 5.0.0 一节。

### 背包按钮与标题

- 底栏的「关闭」移至左起第三格，「保存」移至最右侧。中间的羽毛表示可编辑，书本表示只读。背包页分两屏显示时，翻屏箭头分列图标两侧。
- 背包默认标题改用深色，方便阅读。服主自定义的标题文字和颜色不会被覆盖。
- 普通对话框中的背包列表和购买确认正文统一使用白色，去掉了彩色强调。

## [5.0.0] - 2026-12-31

Requires UltiTools-API 7.15.0 or later (previously 7.8.0). Stop the server, back up configuration and data, replace both the UltiTools and UltiRemoteBag JARs, then restart. If servers share a database, stop them all before backing up and replace both JARs on every server before restarting any of them. If you are upgrading from any version between 4.0.0 and 4.0.3 inclusive, you can keep your module settings and stored bags.

If upgrading from before 4.0.2, including versions before 4.0.0, first read the sections newer than your version in this order:

[2.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#200---2026-10-21) → [2.1.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#210---2026-11-09) → [3.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#300---2026-12-07) → [4.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#400---2026-12-24) → [4.0.1](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#401---2026-12-25) → [4.0.2](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#402---2026-12-25)

### Bag pages and purchases

- The bag list now shows up to eight entries per dialog screen. Before buying a new page, check the page number, price and balance and confirm the purchase. Cancel is the first option. You still deposit and withdraw items in a chest.
- If your client cannot display dialogs, use `/bag <page>` to open an existing page within your current page limit. Browsing the list and buying new pages require dialog support.
- The panel shows free slots, a capacity bar and the balance you would have after purchase. If funds are low, the price stays visible but the buy button is disabled. Reopen the list or switch pages after receiving funds. The plain dialog allows confirmation and checks funds at payment.
- Lowering the page limit leaves existing pages accessible from the list. An unreadable file for the next page blocks payment. Online buyers receive the result even if they close the dialog. If the write cannot be confirmed, check the logged transaction before issuing a refund.

### Optional resource pack

Once someone opens a panel or dialog for the first time on the server, players may be asked to accept the resource pack the next time they join. Declining keeps the plain dialog available. To disable the panel, open `plugins/UltiTools/config.yml` and set `mode` under `dialog-panel` to `"off"`. If you upgraded from an older framework and the section is missing, add it yourself. Then run `/ul reload`.

### Custom translations

All keys below use the `remotebag.` prefix. Translate the `_one` forms for singular quantities.

- New list counts and slot usage — `list_count`, `list_count_one`, `list_usage`, `list_usage_one`.
- New list status and free offer — `list_loading`, `list_error`, `list_unavailable`, `list_free`.
- New page and payment messages — `page_pending`, `page_unreadable`, `purchase_unknown`, `log_purchase_unknown`.
- New panel heading and save status — `dock_title`, `dock_owned`, `dock_owned_one`, `dock_saved`.
- New panel capacity details — `dock_items`, `dock_items_one`, `dock_free`, `dock_full`, `dock_new`.
- New panel offers — `dock_create`, `dock_buy`, `dock_short`.
- New panel confirmation — `dock_purchase`, `dock_balance`, `dock_after`, `dock_pay`, `dock_cancel`.
- Updated purchase buttons in the plain dialog (include `<page>`) — `gui.button.purchase_yes`, `gui.button.purchase_no`.
- The plain dialog uses `gui_main_title`, `create_button`, `purchase_button`, `gui.button.back`, `gui.lore.balance`, `gui.lore.insufficient_balance` and `gui.lore.price`. The panel shows prices directly.
- Removed chest list hints — `gui.lore.click_create`, `gui.lore.click_open`, `gui.lore.click_purchase`, `gui.lore.item_count`, `gui.lore.slot_usage`.

### 中文升级说明

最低要求从 UltiTools-API 7.8.0 提升至 7.15.0。请先停服，备份配置和数据，再替换 UltiTools 和 UltiRemoteBag 两个 JAR，最后启动服务器。多台服务器共用数据库时，请全部停服后再备份，在每台服务器上都换好两个 JAR 后再启动。从 4.0.0 至 4.0.3 中的任一版本升级时，无需修改模块设置或迁移已保存的背包。

从 4.0.2 以前的版本（包括 4.0.0 以前的版本）升级时，请先按以下顺序阅读比当前版本新的各节。

[2.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#200---2026-10-21) → [2.1.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#210---2026-11-09) → [3.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#300---2026-12-07) → [4.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#400---2026-12-24) → [4.0.1](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#401---2026-12-25) → [4.0.2](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#402---2026-12-25)

### 背包列表与购买

- 背包列表改用对话框，每屏最多 8 项。买新页时，先核对页码、价格和余额，确认后才扣款。确认页的第一项是取消。物品仍在箱子里存取。
- 客户端显示不了对话框时，可用 `/bag <页码>` 直接打开当前页数上限内的已有页。浏览背包列表和购买新页需要客户端支持对话框。
- 面板显示剩余格数、容量条和预计购买后余额。余额不足时仍显示价格，购买按钮不可用。到账后请重新打开列表或翻页。普通对话框仍允许确认，付款时会检查余额。
- 调低页数上限后，已有页仍可从列表打开。下一页文件无法读取时不会扣款。关闭对话框后，在线玩家仍会收到购买结果。若无法确认写入结果，请先核对日志中的交易记录再退款。

### 可选材质包

服务器上第一次有人打开面板或对话框后，玩家再次进服时才可能看到材质包请求。拒绝后仍可使用普通对话框。要关闭面板，请在 `plugins/UltiTools/config.yml` 中把 `dialog-panel` 下的 `mode` 设为 `"off"`。从旧版框架升级后，如果配置里没有这一节，请手动添加。改完执行 `/ul reload`。

### 自定义翻译

以下键均以 `remotebag.` 开头。请同时翻译表示单数的 `_one` 键。

- 新增列表数量和格子用量 — `list_count`、`list_count_one`、`list_usage`、`list_usage_one`。
- 新增列表状态和免费报价 — `list_loading`、`list_error`、`list_unavailable`、`list_free`。
- 新增背包页和付款提示 — `page_pending`、`page_unreadable`、`purchase_unknown`、`log_purchase_unknown`。
- 新增面板标题和保存状态 — `dock_title`、`dock_owned`、`dock_owned_one`、`dock_saved`。
- 新增面板容量信息 — `dock_items`、`dock_items_one`、`dock_free`、`dock_full`、`dock_new`。
- 新增面板报价 — `dock_create`、`dock_buy`、`dock_short`。
- 新增面板确认页 — `dock_purchase`、`dock_balance`、`dock_after`、`dock_pay`、`dock_cancel`。
- 普通对话框购买按钮有变动（请加入 `<page>`） — `gui.button.purchase_yes`、`gui.button.purchase_no`。
- 普通对话框使用 `gui_main_title`、`create_button`、`purchase_button`、`gui.button.back`、`gui.lore.balance`、`gui.lore.insufficient_balance` 和 `gui.lore.price`。面板直接显示价格。
- 已删除的箱子列表提示 — `gui.lore.click_create`、`gui.lore.click_open`、`gui.lore.click_purchase`、`gui.lore.item_count`、`gui.lore.slot_usage`。

## [4.0.3] - 2026-12-26

Requires UltiTools-API 7.8.0 or later. To update from 4.0.0, 4.0.1 or 4.0.2, stop the server, replace the module JAR and
start it again; stored bags and setting values do not change. If several servers share one database, stop all of them,
replace the JAR on each, and then start them. When updating from a version before 4.0.2, first read each of these
changelog sections that is newer than your version, in this order:

1. [2.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#200---2026-10-21)
2. [2.1.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#210---2026-11-09)
3. [3.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#300---2026-12-07)
4. [4.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#400---2026-12-24)
5. [4.0.1](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#401---2026-12-25)
6. [4.0.2](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#402---2026-12-25)

需要 UltiTools-API 7.8.0 或更高版本。从 4.0.0、4.0.1 或 4.0.2 升级时，停止服务器、替换模块 JAR 后重新启动即可，已存的背包和设置的值不变。
多台服务器共用一个数据库时，请先停止全部服务器，逐台替换 JAR，再启动。
从 4.0.2 以前的版本升级时，请先按顺序阅读下列更新日志中比你当前版本新的各节：

1. [2.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#200---2026-10-21)
2. [2.1.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#210---2026-11-09)
3. [3.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#300---2026-12-07)
4. [4.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#400---2026-12-24)
5. [4.0.1](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#401---2026-12-25)
6. [4.0.2](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.3/CHANGELOG.md#402---2026-12-25)

What server owners will notice after updating:

- On MySQL, a player who tries to put too much data on one bag page, for example many books with a lot of writing, is
  told that the page cannot store the item, and the item stays where it was.
- Items the module gives back that do not fit in the player's inventory can only be picked up by that player.
- With SQLite and JSON the module sets no limit on the size of a page, as before.
- A very long bag page that was stored but no longer opened, for example one with 31 full books, can be opened again.

升级后服主会看到的变化：

- 使用 MySQL 时，玩家往一页背包里放入太多数据（例如很多本写满字的书）会收到这一页存不下的提示，物品留在原处。
- 模块归还的物品如果放不进玩家的物品栏，掉落在地上后只有该玩家能捡起。
- 使用 SQLite 和 JSON 时，模块和以前一样不限制背包页的大小。
- 存进去以后打不开的很长的背包页（例如放了 31 本写满字的书）现在可以重新打开。

### Changed

- **A change that would make a bag page longer than the database can store is refused, and the items stay where they
  were.** The player is told to use another page or to take out items such as books with a lot of
  writing first. This covers putting in, taking out part of a stack, swapping and moving items within a page. A
  shift-click or a drag still fills the slots that fit and leaves the rest with the player. A page on MySQL may have
  65,535 bytes. If you made the `contents` column of `remote_bags` larger, the module notices at the next start and sets
  no limit of its own. For that it writes one test row at start and removes it again.
- **A page stored in a shorter form than the module writes can be emptied stack by stack.** The slots that did not change
  keep their stored form while the page would be too long without it. If part of a stack cannot be taken out of such a
  page, the player is told to take the whole stack.
- **Items given back that do not fit in the inventory are reserved for their player.** Other players and mobs cannot pick
  them up. A hopper still can.
- **背包页的数据超过数据库能存的大小时，这次操作会被拒绝，物品留在原处。** 会提示玩家放到另一页，或先取出写了很多字的书这类物品。
  放入、取出半叠、交换和在页内移动物品都是如此。Shift 点击和拖动仍会放满放得下的格子，其余留在玩家手里。
  MySQL 上每页最多 65,535 字节。如果你放宽了 `remote_bags` 表的 `contents` 列，模块在下次启动时会发现，自己不再限制。
  为此模块启动时会写入一行测试数据，随后删除。
- **以更短写法存储的背包页可以一叠一叠地取空。** 没有变化的格子在整页写全会过长时保留原来的写法。
  如果不能从这样的页中只取出一叠的一部分，会提示玩家整叠取出。
- **归还的物品放不进物品栏时，掉落物只归该玩家。** 其他玩家和生物不能捡起，漏斗仍可收走。

### Fixed

- **A very long bag page can be opened again.** A page of more than 3,145,728 characters, for example about 31 written
  books with 100 full pages each, was stored but could not be opened afterwards. It opens now, and everything that was
  stored in it is still there. This was possible with SQLite, with JSON and with a `contents` column you made larger.
- **很长的背包页可以重新打开。** 超过 3,145,728 个字符的一页（例如约 31 本写满 100 页的书）存进去以后打不开。
  现在可以打开，存在里面的物品都还在。使用 SQLite、JSON，或放宽了 `contents` 列的 MySQL 时可能遇到。

## [4.0.2] - 2026-12-25

Requires UltiTools-API 7.8.0 or later. To update from 4.0.0 or 4.0.1, stop the server, replace the module JAR and start
it again; stored bags and setting values do not change. When updating from a version before 4.0.1, first read each of
these changelog sections that is newer than your version, in this order:

1. [2.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.2/CHANGELOG.md#200---2026-10-21)
2. [2.1.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.2/CHANGELOG.md#210---2026-11-09)
3. [3.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.2/CHANGELOG.md#300---2026-12-07)
4. [4.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.2/CHANGELOG.md#400---2026-12-24)
5. [4.0.1](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.2/CHANGELOG.md#401---2026-12-25)

需要 UltiTools-API 7.8.0 或更高版本。从 4.0.0 或 4.0.1 升级时，停止服务器、替换模块 JAR 后重新启动即可，已存的背包和设置的值不变。
从 4.0.1 以前的版本升级时，请先按顺序阅读下列更新日志中比你当前版本新的各节：

1. [2.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.2/CHANGELOG.md#200---2026-10-21)
2. [2.1.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.2/CHANGELOG.md#210---2026-11-09)
3. [3.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.2/CHANGELOG.md#300---2026-12-07)
4. [4.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.2/CHANGELOG.md#400---2026-12-24)
5. [4.0.1](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.2/CHANGELOG.md#401---2026-12-25)

What server owners will notice after updating:

- Players hear the close sound once each time they close a bag page. If you had set `sound.close` in
  `config/remotebag.yml` but never heard it when a page closed, you will hear it now.
- With `sound.enabled: false` there is no close sound. That setting turns off all sounds of this module.
- Clicking Save no longer plays the close sound.

升级后服主会看到的变化：

- 玩家每次关闭背包页时，会听到一次关闭音效。如果你以前在 `config/remotebag.yml` 中设置了 `sound.close`，关闭页面时却听不到，现在会听到。
- `sound.enabled: false` 时没有关闭音效。该设置会关闭本模块的全部音效。
- 点击保存不再播放关闭音效。

### Fixed

- **The close sound plays again when a player closes a bag page** (UltiKits/UltiRemoteBag#120), with Escape or the Close
  button, once per close, now also for a read-only page. Since 3.0.0 it played only after a click on Save. Save itself no
  longer plays it, because the page stays open; the chat message still says that the bag was saved. Turning screens,
  going back to the bag list and closing the list do not play it.
- **玩家关闭背包页时重新播放关闭音效**（UltiKits/UltiRemoteBag#120）：按 Esc 或点击关闭按钮都会播放，每次关闭只响一次，只读页面现在也会播放。
  从 3.0.0 起，只有点击保存后才会播放。现在点击保存不再播放，因为页面仍然开着；聊天栏仍会提示背包已保存。
  翻页、返回背包列表和关闭列表时都不播放。

## [4.0.1] - 2026-12-25

Requires UltiTools-API 7.8.0 or later. To update from 4.0.0, stop the server, replace the module JAR and start it again;
stored bags and setting values do not change. When updating from a version before 4.0.0, first read each of these
changelog sections that is newer than your version, in this order:

1. [2.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.1/CHANGELOG.md#200---2026-10-21)
2. [2.1.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.1/CHANGELOG.md#210---2026-11-09)
3. [3.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.1/CHANGELOG.md#300---2026-12-07)
4. [4.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.1/CHANGELOG.md#400---2026-12-24)

需要 UltiTools-API 7.8.0 或更高版本。从 4.0.0 升级时，停止服务器、替换模块 JAR 后重新启动即可，已存的背包和设置的值不变。
从 4.0.0 以前的版本升级时，请先按顺序阅读下列更新日志中比你当前版本新的各节：

1. [2.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.1/CHANGELOG.md#200---2026-10-21)
2. [2.1.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.1/CHANGELOG.md#210---2026-11-09)
3. [3.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.1/CHANGELOG.md#300---2026-12-07)
4. [4.0.0](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.1/CHANGELOG.md#400---2026-12-24)

What server owners will notice after updating:

- With the default price settings, bag pages 3, 4 and 5 now cost 12100, 13310 and 14641, one less than before.
- Old sound names such as `BLOCK_NOTE_BLOCK_PLING` in the `sound` settings of `config/remotebag.yml` are recognized
  again. A name that matches no sound is named in one console warning.
- If the server crashes while a recovery file's items are being given back to a player, the file now stays in
  `plugins/UltiTools/pluginConfig/UltiRemoteBag/pending-deposits/` with a name ending in `.yml.delivering`. Its items are
  not handed out again by themselves. Every start lists the file in the log until you have settled it; the steps are in
  [the README](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.1/README.md#items-whose-return-was-cut-short--归还中断的物品).
- The backup advice in the README was wrong. It did not say to stop the server first, and for MySQL it named a table,
  `ulti_remote_bag`, that does not exist. If you followed it, check that your backup holds the bags before you update.
  [The corrected list](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.1/README.md#-faq) names every table and folder.
  Copy the module's folder on every server, also when they share one database: each server keeps its own
  `pending-deposits/`.

升级后服主会看到的变化：

- 使用默认价格设置时，第 3、4、5 页背包的价格现在是 12100、13310、14641，比之前各少 1。
- `config/remotebag.yml` 的 `sound` 设置中，`BLOCK_NOTE_BLOCK_PLING` 这类旧音效名称恢复可用。找不到对应音效的名称会在控制台警告一次。
- 如果服务器在把恢复文件中的物品归还给玩家的途中崩溃，该文件现在会留在
  `plugins/UltiTools/pluginConfig/UltiRemoteBag/pending-deposits/`，文件名以 `.yml.delivering` 结尾。其中的物品不会自动再次发放。
  在你处理之前，每次启动都会在日志中列出该文件；处理步骤见 [README](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.1/README.md#items-whose-return-was-cut-short--归还中断的物品)。
- README 原来的备份说明有误：没有写要先停止服务器，MySQL 部分写的数据表 `ulti_remote_bag` 也并不存在。如果你照做过，
  升级前请确认备份里确实有背包数据。[更正后的清单](https://github.com/UltiKits/UltiRemoteBag/blob/v4.0.1/README.md#-faq)列出了全部数据表和目录。
  即使共用数据库，也要在每台服务器上复制模块目录：各服务器的 `pending-deposits/` 是各自独立的。

### Changed

- **Items owed to a player stay on record until they are handed over** (UltiKits/UltiRemoteBag#119). Before, a crash
  between closing the record and filling the inventory lost the items of a recovery file. The file in
  `pending-deposits/` is now renamed to `<token>.yml.delivering` first and deleted only afterwards. A file left over
  after a crash is named in the log at every start and is never handed out again by itself. The log also lists the
  items before a file or a row of `remote_bag_refunds` is handed over. The README explains how to settle what is left.
- **欠玩家的物品在发放完成前会一直保留记录**（UltiKits/UltiRemoteBag#119）。此前服务器若在关闭记录之后、放入物品栏之前崩溃，恢复文件中的物品会丢失。
  现在会先把 `pending-deposits/` 中的文件改名为 `<token>.yml.delivering`，发放后才删除。崩溃后留下的文件会在每次启动时写入日志，
  且不会再次自动发放。发放恢复文件或 `remote_bag_refunds` 中的行之前，日志也会先列出物品。README 说明了如何处理留下的记录。

### Fixed

- **Page prices that are whole numbers are no longer one too high** (UltiKits/UltiRemoteBag#123). With the default
  settings, pages 3, 4 and 5 now cost 12100, 13310 and 14641 instead of 12101, 13311 and 14642. Real fractions still
  round up.
- **本应为整数的背包页价格不再多收 1**（UltiKits/UltiRemoteBag#123）。默认设置下，第 3、4、5 页现在是 12100、13310、14641，
  此前是 12101、13311、14642。真有小数时仍向上取整。
- **Old sound names with an underscore inside a word work again** (UltiKits/UltiRemoteBag#122), for example
  `BLOCK_NOTE_BLOCK_PLING`. A name that matches no sound is now named in one console warning, and a name with a space or
  other invalid character no longer causes an error when it should play.
- **单词内部带下划线的旧音效名称恢复可用**（UltiKits/UltiRemoteBag#122），例如 `BLOCK_NOTE_BLOCK_PLING`。找不到对应音效的名称现在会在控制台
  警告一次；带空格等无效字符的名称不再在播放时报错。
- **The comment above `default_pages` says what the setting does** (UltiKits/UltiRemoteBag#121): it is the highest page
  a player without a page permission may reach, not a number of pages given. The comment now follows the server language,
  and the old one in an existing `remotebag.yml` is replaced. Values are not changed.
- **`default_pages` 上方的注释现在与实际作用一致**（UltiKits/UltiRemoteBag#121）：它是没有页数权限的玩家最多可以使用到第几页，不是赠送的页数。
  注释现在跟随服务器语言，已有 `remotebag.yml` 中的旧注释会被替换，设置的值不变。
- **The README feature list no longer says that bags are saved on close** (UltiKits/UltiRemoteBag#124). Changes are
  saved as they are made.
- **README 的功能列表不再写“关闭时保存”**（UltiKits/UltiRemoteBag#124）。改动会在发生时立即保存。
- **The README's backup advice now says to stop the server first** and names the tables, files and folders the module
  really uses.
- **README 的备份说明现在写明先停止服务器**，并列出模块实际使用的数据表、文件和目录。

## [4.0.0] - 2026-12-24

### Upgrade notes

- **Before upgrading**, stop every server that shares the database and back it up. Update UltiTools-API to 7.8.0 and
  UltiRemoteBag on all of them, then start them. A server still on 3.0.0 can create the same bag page twice.
- **New places that hold players' items; keep and back them up:** the table `remote_bag_refunds`, the folder
  `plugins/UltiTools/pluginConfig/UltiRemoteBag/pending-deposits/` on every server, and the rows of `remote_bag_claims`, including
  `store:identity`. Existing bags stay as they are and nothing has to be migrated by hand.
- **When the console says “Automatic recovery pending”, do not give the items back by hand.** Start the server again
  with the same database; the module then checks whether the deposit was stored and returns it only if it was not.
- **Before going back to 3.0.0**, let players collect what is owed to them and make sure `pending-deposits/` is empty
  on every server.
  3.0.0 reads neither the refund table nor that folder, so items still waiting there are not handed out.
- **升级前**，请停止共用数据库的全部服务器并备份数据库，在每台服务器上更新 UltiTools-API 到 7.8.0 和 UltiRemoteBag，再启动。
  仍在使用 3.0.0 的服务器可能重复创建同一页背包。
- **以下新增位置存有玩家物品，请保留并一起备份：** 数据表 `remote_bag_refunds`、
  每台服务器上的 `plugins/UltiTools/pluginConfig/UltiRemoteBag/pending-deposits/`，以及 `remote_bag_claims` 中的记录（包括 `store:identity`）。
  已有背包不变，无需手动迁移。
- **控制台提示「等待自动恢复」时，请勿手动补发物品。** 使用原来的数据库重新启动服务器，模块会核对物品是否已存入，只在没有存入时归还。
- **换回 3.0.0 之前**，请先让玩家领完待归还的物品，并确认每台服务器的 `pending-deposits/` 都为空。3.0.0 不读取退款表和该目录，
  留在里面的物品不会发给玩家。

### Changed

- **Buying a bag page checks the page and the price again.** If either changed while the menu was open, nothing is
  charged and the menu shows the new offer. Free pages are checked the same way (UltiKits/UltiRemoteBag#97, #100).
- **购买背包页时会再次核对页码和价格。** 菜单打开期间有变化时不扣钱，并显示新的内容；免费页同样会核对
  （UltiKits/UltiRemoteBag#97、#100）。
- **Requires UltiTools-API 7.8.0 or later.** The minimum framework version goes up from 7.1.0 to 7.8.0
  (`api-version: 780`); an older framework refuses to load this version. Update UltiTools first.
- **An item on the cursor is no longer dropped by clicking outside a bag page opened for editing.** The framework
  refuses that click, and the item stays on the cursor, even after the page has turned read-only while open. A page
  that was read-only when it opened is not affected.
- **A MySQL read that gets no answer now ends after 30 seconds by default** (`mysql.socketTimeout` in
  `plugins/UltiTools/config.yml`), or after about 60 seconds over TLS. The save involved
  is kept and retried as before; you no longer need to add a `socketTimeout` yourself.
- **After two failed MySQL connection attempts in a row, new ones are refused for 5 seconds by default**
  (`mysql.failFastMillis`; `0` turns this off). A database that comes back just as the server stops can therefore
  be missed by the module's last save attempts.
- **On SQLite, a power loss can undo the last saves** with the framework's default `sqlite.synchronous: NORMAL`.
  Set it to `FULL` in `plugins/UltiTools/config.yml` and restart if every save must reach the disk first.
- The developer examples use `getBeanRegistry()`; the framework is removing `getContext()`.
- **需要 UltiTools-API 7.8.0 或更高版本。** 最低框架版本从 7.1.0 提高到 7.8.0（`api-version: 780`），更早的框架会拒绝加载
  本版本，请先更新 UltiTools。
- **以编辑模式打开的背包页，点击窗口外不再丢出光标上的物品。** 框架会拒绝这次点击，物品留在光标上；该页打开期间转为只读后
  仍是如此。打开时就是只读的页面不受影响。
- **MySQL 读取得不到响应时，默认 30 秒后结束**（`plugins/UltiTools/config.yml` 的 `mysql.socketTimeout`），使用 TLS 时约 60 秒。
  涉及的保存照旧保留并重试，不再需要自行添加 `socketTimeout`。
- **连续两次 MySQL 连接失败后，默认 5 秒内直接拒绝新的连接请求**（`mysql.failFastMillis`，设为 `0` 可关闭）。因此恰好在停服时
  恢复的数据库，可能赶不上模块最后的保存重试。
- **使用 SQLite 时，断电可能撤销最后几次保存**（框架默认 `sqlite.synchronous: NORMAL`）。需要每次保存都先落盘时，在
  `plugins/UltiTools/config.yml` 中设为 `FULL` 并重启。
- 开发者示例改用 `getBeanRegistry()`；框架将移除 `getContext()`。

### Fixed

- **A normal stop during a deposit no longer returns items that were already stored.** If the result is unknown when the
  server stops, the module keeps a record and settles it at the next start (UltiKits/UltiRemoteBag#107).
- **存入途中正常停服，不再把已存入的物品又归还一份。** 停服时结果不明的，模块会保留记录，下次启动时再处理
  （UltiKits/UltiRemoteBag#107）。
- **Items owed to an offline player now survive a restart.** The player receives them at their next join, on any server
  sharing the database; before, a stop lost them (UltiKits/UltiRemoteBag#112).
- **欠离线玩家的物品现在重启后仍会保留。** 玩家下次进入共用数据库的任一服务器时领取；此前停服就会丢失
  （UltiKits/UltiRemoteBag#112）。
- **Two servers can no longer create the same bag page twice.** If the losing server had taken a payment, it is refunded.
  Duplicates that already exist are kept, and the same one is now always used (UltiKits/UltiRemoteBag#103).
- **两台服务器不会再重复创建同一页背包。** 没有创建成功的一方若已收费，会退款。已有的重复页会保留，且固定使用其中同一份
  （UltiKits/UltiRemoteBag#103）。
- **With exactly 45 or 90 pages, the offer for the next page is visible again** (UltiKits/UltiRemoteBag#102).
- **正好拥有 45 或 90 页时，下一页的购买或领取图标重新可见**（UltiKits/UltiRemoteBag#102）。
- **`/bag save` names a change that was refused** (UltiKits/UltiRemoteBag#91). After a change to one of your own
  pages was refused, the command answered that the bag was saved. It now names every page whose last change is not
  stored, until you open that page again.
- **`/bag save` 会指出被拒绝的改动**（UltiKits/UltiRemoteBag#91）。自己某一页的改动被拒绝后，此命令过去仍回答背包已保存；
  现在会说明哪一页的上次改动没有存储，直到你重新打开该页。
- **A second write with other contents is never answered as stored** (UltiKits/UltiRemoteBag#91). While a page's write
  was unsettled, a second request with different contents took over the first one's answer, although its extra items were
  not in the database. It is now answered as not stored and the extra items go back to the player. The bag window itself
  never makes such a request.
- **内容不同的第二次写入不再被当作已存储**（UltiKits/UltiRemoteBag#91）。某页的写入尚未结算时，内容不同的第二次请求过去会沿用
  第一次的结果，而多出的物品并不在数据库里；现在会回答未存储，并把多出的物品归还玩家。背包窗口本身不会发出这样的请求。
- **The "Lost the edit claim" log line no longer says the items are already back.** It is written before that is
  settled, and a player who is offline gets them at their next join. The line now says so, and that a separate line
  names the items. How items are returned is unchanged.
- **“失去编辑占用”日志不再说物品已归还。** 这行日志写出时归还尚未确定，不在线的玩家要到下次加入时才会拿到。现在会如实说明，
  并指出另有一行日志列出物品。归还方式不变。

### Removed

- `BagEditClaimService#saveWindow`, `#writeFromUiWindow` and `#deferPendingWrite`, which nothing in the module called
  any more (UltiKits/UltiRemoteBag#91). `submitUiWrite` and `deferPendingWriteState` are the ones in use.
- 移除模块内已无调用的 `BagEditClaimService#saveWindow`、`#writeFromUiWindow` 与 `#deferPendingWrite`
  （UltiKits/UltiRemoteBag#91），使用中的是 `submitUiWrite` 与 `deferPendingWriteState`。

## [3.0.0] - 2026-12-07

### Added

- **6.x data reads back unchanged on real Paper**（真 Paper 夹具读回门禁）: pages stored by the published
  UltiRemoteBag 2.1.0 on Paper 1.21.11 (byte-exact `contents` fixtures under `src/test/resources/legacy/`) are
  read back slot-for-slot by 7.x — item type/count, coloured custom name, differently styled lore lines,
  enchantment id/level, damage, the explicit `max_stack_size` and `enchantment_glint_override` components and
  PDC keys/values — with slots 44/45/53 covered and the stored bytes untouched by reading, then written through
  the real conditional save and re-read. Damaged pages (broken YAML, unreadable value, negative and
  out-of-range slot index — one mutation each of the pristine sample) classify as `UNREADABLE`/`DAMAGED_SLOTS`
  and keep their bytes. The SQLite table and slot encoding are the 6.x ones; upgrading reads old pages as they
  are. `RemoteBagLegacyProbe` + `LegacyBag6xReadbackIT` (real Paper, `mvn verify` with
  the EULA accepted); MySQL read-back exercises the same 6.x fixtures and probe against a locally isolated
  MySQL 8.0 instance outside CI (CI runs no MySQL service, so SQLite runs in CI and the MySQL leg is
  recorded separately as release verification evidence).
  (Hand-written note: a pre-existing row with a NULL primary key cannot be saved by the module --
  every real 6.x row carries the id its ORM generated, and the fixture loader writes one too.)

### Changed

- **Pages write as they change; the manual-save switch is gone** (UltiKits/UltiRemoteBag#37). On 7.x every
  item move inside a content page is stored at once under the page's edit claim, and closing a window only
  settles what is already written, so `require_manual_save` has nothing left to control. The setting is
  removed from `config/remotebag.yml`; a leftover copy in an operator's file is now ignored and reported at
  start-up like the other removed keys, and its close-refusal limitation (UltiKits/UltiRemoteBag#83) no
  longer exists.
- **页面改动即写入；手动保存开关移除**（UltiKits/UltiRemoteBag#37）。7.x 下内容页内的每次物品移动都会在编辑占用保护下
  立即写回，关闭窗口只结算已写入内容，`require_manual_save` 不再有事可管。该设置从 `config/remotebag.yml` 移除；配置文件里
  残留的旧键会像其他已移除键一样被忽略并在启动时提示，其“拒绝关闭”限制（UltiKits/UltiRemoteBag#83）也随之不存在。

## [2.1.0] - 2026-11-09

**Do not downgrade to 2.0.0 after any page has used a sixth content row.** 2.0.0 shows and saves only slots
0–44 of a page, so items in slots 45–53 (the sixth row, `content_rows: 6`, or a page that retained six rows
after shrinking) would not be shown there, and the next save from 2.0.0 drops them. Before rolling back, empty
the sixth row of every page (or set `content_rows` to 5 or less and empty each page's extra rows) on this version.

**使用过第 6 行储物后不要降级到 2.0.0。** 2.0.0 只显示并保存每页的 0–44 号槽位，第 6 行（`content_rows: 6`，或缩容后保留了
6 行的页面）中 45–53 号槽位的物品在 2.0.0 中不会显示，并会在 2.0.0 的下一次保存时丢失。回退前，请先在本版本中清空每页的第 6 行
（或把 `content_rows` 设为 5 及以下，并清空各页保留的额外行）。

### Added

- **Bag page capacity is configurable** with the new `content_rows` setting in `config/remotebag.yml`: 1–6 rows of
  nine slots (9–54 slots), default 5 (45 slots, unchanged behaviour). Below five rows the window is smaller; at six
  rows the page has two content screens inside the same window, switched with **Previous/Next content screen** on
  toolbar columns 1 and 7. Switching keeps unsaved edits and the edit claim; Save, close, `/bag save`, quit and
  module disable save the whole page. Shrinking never drops items: a page keeps every occupied whole row (a yellow
  line says so) until those rows are emptied and the page is reopened, and the main menu's `Slots Used` shows the
  real capacity. Slots 45–53 that older versions stored but never showed now appear on the second screen. A value
  outside 1–6 refuses the module with a validation error; the operator's file is never rewritten. The removed
  `rows_per_page` key stays ignored. Reload affects newly opened windows only (UltiKits/UltiRemoteBag#38).
- With `require_manual_save: true` (UltiKits/UltiRemoteBag#37), the unsaved-change check covers every content
  screen of the page, so a change on a screen not currently shown still refuses the close; switching screens is
  not leaving the page and is never refused (UltiKits/UltiRemoteBag#38).
- **背包页容量可配置**：`config/remotebag.yml` 新增 `content_rows`，1–6 行、每行 9 格（9–54 格），默认 5 行（45 格，行为不变）。
  少于 5 行时窗口变小；6 行时同一窗口内有两个内容屏，用工具栏第 2、8 格的「上一屏/下一屏」切换，切换保留未保存的改动与编辑占用；
  保存、关闭、`/bag save`、退出和模块停用都保存整页。缩容不会丢物品：页面保留所有有物品的整行（聊天中黄色提示说明），清空这些行并重新
  打开后才缩容；主页「已用槽位」显示实际容量。旧版本存下却从未显示的 45–53 号槽位现在出现在第二屏。超出 1–6 的值会以校验错误拒绝加载
  模块，不会改写服主的配置文件。已移除的 `rows_per_page` 仍被忽略。重载只影响之后新打开的窗口（UltiKits/UltiRemoteBag#38）。
- 启用 `require_manual_save: true`（UltiKits/UltiRemoteBag#37）时，未保存改动的检查覆盖该页的所有内容屏：当前未显示的屏上有改动，
  关闭同样会被拒绝；在页内切换内容屏不算离开页面，不会被拒绝（UltiKits/UltiRemoteBag#38）。
- **Opt-in manual saving** with the new `require_manual_save` setting in `config/remotebag.yml` (default `false`,
  unchanged behaviour). When it is `true`, closing or leaving a page with unsaved changes is refused: the window
  reopens on the next tick with "Save this page before closing or leaving it", and the claim is kept. Save (or
  `/bag save` for your own bag) saves it. Quit and module stop still save for safety; if the window cannot reopen,
  its changes are saved instead. The removed `save_on_close` key stays ignored (UltiKits/UltiRemoteBag#37).
- **Start-up check for older servers.** On a server below Minecraft 1.21 the module now refuses to start unless
  UltiTools is 6.4.0 or later, and logs an error naming both versions ("UltiRemoteBag needs UltiTools 6.4.0 or later
  on Minecraft versions below 1.21"). If either version cannot be read, it logs a warning and starts. On Minecraft
  1.21 and later nothing changes (UltiKits/UltiTools-Reborn#655).
- **可选的手动保存**：`config/remotebag.yml` 新增 `require_manual_save`（默认 `false`，行为不变）。设为 `true` 时，关闭或离开有未保存改动的页面
  会被拒绝：窗口在下一刻重新打开并提示先保存，编辑占用保留；点击「保存」（或对自己的背包使用 `/bag save`）即可保存。退出和模块停止仍会为安全
  而保存；窗口无法重新打开时改为保存其改动。已移除的 `save_on_close` 仍被忽略（UltiKits/UltiRemoteBag#37）。
- **低版本服务器的启动检查**：在低于 Minecraft 1.21 的服务器上，除非 UltiTools 为 6.4.0 或更高版本，本模块现在会拒绝启动，并在控制台记录写明
  两个版本号的错误；任一版本号无法解析时只记录警告并继续启动。Minecraft 1.21 及以上不受影响（UltiKits/UltiTools-Reborn#655）。

### Changed

- **For plugin authors:** `RemoteBagService#readPage(UUID, int)` now gives up after a bounded wait (at most about
  two seconds, or a sixth of `lock.timeout_seconds` if that is shorter) and throws
  `java.util.concurrent.CompletionException` when the storage read fails or times out. A failed read is never
  returned as an empty page; catch the exception and retry later instead of treating the page as empty
  (UltiKits/UltiRemoteBag#57, #82).
- **面向插件作者：** `RemoteBagService#readPage(UUID, int)` 现在最多等待一段有限时间（约两秒，若 `lock.timeout_seconds` 的六分之一更短则取其值），
  存储读取失败或超时时抛出 `java.util.concurrent.CompletionException`。读取失败绝不会以空页返回；请捕获该异常并稍后重试，
  不要把页面当作空页处理（UltiKits/UltiRemoteBag#57、#82）。
- **For plugin authors:** `RemoteBagService#purchasePage(Player)` returns a `PurchaseResult` (`CREATED`, `NOT_CREATED`, `REFUNDED`,
  `REFUND_FAILED`); `purchaseBag(Player)` is unchanged and returns `true` only for `CREATED`.
- **面向插件作者：** `RemoteBagService#purchasePage(Player)` 返回 `PurchaseResult`（`CREATED`、`NOT_CREATED`、`REFUNDED`、
  `REFUND_FAILED`）；`purchaseBag(Player)` 不变，只在 `CREATED` 时返回 `true`。
- The project now ships an MIT `LICENSE` file and declares the licence in its POM (UltiKits/UltiRemoteBag#79).
- 项目现在附带 MIT `LICENSE` 文件，并在 POM 中声明该许可证（UltiKits/UltiRemoteBag#79）。
- README clarifications: page saving and upgrade notes, the cross-server purchase race, editing the official
  language files, and the manual-save limitation (UltiKits/UltiRemoteBag#68, #55, #53, #83).
- README 补充说明：页面保存与升级注意事项、跨服务器购买竞争、修改官方语言文件，以及手动保存的限制
  （UltiKits/UltiRemoteBag#68、#55、#53、#83）。

### Fixed

- **A page whose contents cannot be read is no longer opened.** Reading a content page on open or Refresh waits at
  most a sixth of `lock.timeout_seconds` (at most two seconds). An open that times out is refused with "The bag could
  not be loaded. Please try again later." and releases the claim it took; a Refresh that times out keeps the shown
  items, turns the window read-only and writes nothing back. Module stop now waits (bounded) for outstanding claim
  releases, and the display cache is safe across threads (UltiKits/UltiRemoteBag#57).
- 内容页读取失败时不再打开。打开或刷新内容页时最多等待 `lock.timeout_seconds` 的六分之一（上限两秒）；打开超时会被拒绝，提示「背包加载失败，
  请稍后重试。」，并释放本次取得的占用；刷新超时保留当前显示的物品、窗口变为只读且不回写。模块停止时会在有限时间内等待尚未完成的占用释放，
  显示缓存在多线程下安全（UltiKits/UltiRemoteBag#57）。
- **A page purchase that loses a creation race is refunded.** When another server sharing the database creates the
  same player's next page between the purchase's read and its insert, the purchase now gives the price back with one
  deposit, tells the player (yellow) and logs a warning. If the economy plugin refuses or fails the refund it is not
  retried: the player is told to contact an administrator and the console logs an error naming the player, page and
  amount (UltiKits/UltiRemoteBag#81).
- 购买背包页时若另一台共用数据库的服务器抢先创建了同一页，现在会以一次存款退还已扣的钱、提示玩家（黄色）并在控制台记录警告。
  经济插件拒绝或退款出错时不会重试：提示玩家联系管理员，并在控制台记录写明玩家、页码和金额的错误（UltiKits/UltiRemoteBag#81）。
- **A failed redraw no longer claims the contents are unchanged.** A redraw after a refused save, lost edit rights or
  a settled kept write that times out now says the view could not be redrawn and may not match what is stored; the
  Refresh button keeps its own message (UltiKits/UltiRemoteBag#82).
- 拒绝保存、失去编辑权或保留的写入落定后的界面重绘读取超时时，不再声称“内容未改变”，而是提示界面未能重新绘制、可能与已保存的
  不一致；“刷新”按钮仍使用原提示（UltiKits/UltiRemoteBag#82）。

## [2.0.0] - 2026-10-21

**Upgrade UltiTools to 6.3.0 or later before replacing this module's JAR.** This version declares
`api-version: 630` in `plugin.yml`, up from `620` in the last release, 1.0.0. An older framework refuses
`UltiRemoteBag` before its start-up runs, with a warning that the UltiTools version is outdated.
Adding or replacing a module JAR needs a server restart; `/ul reload` does not load it
(UltiKits/UltiTools-Reborn#544).

**先将 UltiTools 升级到 6.3.0 或更高版本，再替换本模块的 JAR。** 本版本在 `plugin.yml` 中声明
`api-version: 630`，由上一个发布版本 1.0.0 的 `620` 提升。更早的框架会在 `UltiRemoteBag` 的启动逻辑
运行之前拒绝加载它，并给出 UltiTools 版本过旧的警告。新增或替换模块 JAR 后需要重启服务器，
`/ul reload` 不会加载它（UltiKits/UltiTools-Reborn#544）。

### Added

- **One bag page is edited on one server at a time** when several servers share one database. Opening a page
  for editing claims it in a new database table, `remote_bag_claims`; while another server holds the page it opens
  read-only on this server, for the owner and for administrators alike, with the line "This bag page is being
  edited on another server; it is open in read-only mode", and an administrator's `/bag clear` and `/bag delete`
  of that page are refused as for a page in use. The claim is released when the window closes, when its player
  quits and when the module stops. While the window is open, the server renews the claim on a background task, so a
  stalled main thread does not lose it; another server may take a claim over only after seeing it unrenewed for a
  full `lock.timeout_seconds` on its own clock, so a crashed server's claim lets go by itself and disagreeing clocks
  change nothing. If a claim is ever lost, the window turns read-only at once and gives back the items put in
  since its last save. On one server nothing changes: the owner still outranks an administrator. The table is
  created on the first start; no existing table changes and nothing is migrated. Known limitation: a writer that
  does not use the claim -- an older version of this module during a rolling upgrade, another plugin, a hand edit of
  the table -- can still change a page under an open window; an item taken out during that session can then exist
  twice (README, "Known limitations") (UltiKits/UltiRemoteBag#54).
- **多台服务器共享一个数据库时，同一背包页同一时间只能在一台服务器上编辑。** 打开编辑时会在新的数据库表 `remote_bag_claims` 中占用该页；
  另一台服务器占用期间，本服务器对所有者和管理员都以只读方式打开，并提示“该背包页正在另一台服务器上编辑，当前为只读模式”，管理员对该页的
  `/bag clear` 与 `/bag delete` 也会被拒绝。窗口关闭、玩家退出、模块停止时释放占用。窗口打开期间，服务器在后台任务中续期占用，主线程卡顿
  不会丢失占用；另一台服务器只有在自己的时钟上连续 `lock.timeout_seconds` 看到占用未续期后才能接手，因此崩溃服务器的占用会自行释放，
  各服务器时钟不一致也没有影响。若占用丢失，窗口立即变为只读，并归还自上次保存以来放入的物品。单台服务器上的规则不变。该表在首次启动时创建；
  现有表不变，也没有任何迁移。已知限制：不使用占用的写入者（滚动升级期间的旧版本模块、其他插件、手动编辑数据表）仍可能在窗口打开时改动该页，
  该会话中取出的物品可能出现两份（见 README“已知限制”）（UltiKits/UltiRemoteBag#54）。
- **A bag page survives a database that does not answer.** Every database call of the edit claim and of a page
  save is given up on after a sixth of `lock.timeout_seconds` (at most two seconds while the main thread waits),
  and one call that hangs no longer holds up the claims of other pages. If the claim's renewal fails or does not
  answer, the window turns read-only at once and what it shows is saved as soon as the database answers. If a save
  fails or does not answer -- at close, on the Save button, at quit or by `/bag save` -- the claim is kept, the
  changes stay in memory and the same save is retried in the background until it lands; meanwhile the page is
  read-only everywhere and a reopen on this server shows the kept changes. Nothing is given back while such a save
  can still land. Only a save the database refuses gives back the items put in (at the next join if the player has
  left). Module stop now saves the pages still open for editing, keeps trying kept saves for five seconds and logs,
  with their items, those it could not write. Every page save is fenced on the claim: one database transaction
  checks that the claim is still this server's and writes the page, so a save held up past another server's
  takeover writes nothing, and a save that reported an error is given back only when its receipt shows it was not
  written; at module stop that receipt is read behind any save still running on the database, and a save that
  cannot be decided in time is logged, not given back. `/bag clear` and `/bag delete` claim the page for their own action.
  Known limitation: a kept save is held in memory and a server crash loses it, as it loses an unsaved window
  (README, "Known limitations") (UltiKits/UltiRemoteBag#54).
- **数据库未响应时，背包页不再丢失改动。** 占用和保存的每次数据库调用最多等待 `lock.timeout_seconds` 的六分之一（主线程等待时最多两秒），
  一次挂起的调用不再耽误其他页面的占用续期。续期失败或未响应时，窗口立即变为只读，窗口中显示的内容在数据库恢复响应后立即保存。保存失败或未响应时——
  关闭窗口、点击保存按钮、退出或 `/bag save`——保留占用，改动保留在内存中，并在后台重试同一保存直到成功；期间该页在所有服务器上只读，
  在本服务器重新打开会显示保留的改动。只要这次保存仍可能完成，就不归还任何物品。
  只有被数据库拒绝的保存才归还放入的物品（玩家已离开时在其下次加入时归还）。模块停止时会保存仍在编辑中打开的背包页，对保留的保存再尝试五秒，
  无法写入的连同物品记录在日志中。每次保存都以占用为栅栏：同一个数据库事务确认占用仍属于本服务器并写入页面，因此在另一台服务器接手之后被耽搁的保存不会写入任何内容，
  报告了错误的保存只有在其记录表明未写入时才会被归还；模块停止时，该记录会在仍在数据库上运行的保存之后读取，无法及时判定的保存只记录日志、不归还。`/bag clear` 与 `/bag delete` 会为自身操作占用该页。已知限制：保留的保存在内存中，服务器崩溃会丢失它，
  与未保存的窗口相同（见 README“已知限制”）（UltiKits/UltiRemoteBag#54）。

### Fixed

- **Bag pages on servers that share one database.** A bag page changed on another server sharing the database is
  no longer overwritten by an old copy held on this server, so an item taken out there no longer comes back here
  (duplicated), and an item put in there is no longer lost. Each server kept every page of a player's bag in memory
  from the first read -- also after an administrator only looked at another player's bag with `/bag see` or
  `/bag list` -- and wrote the whole copy back: every cached page of that player on any save, and every cached page
  of every player when the module stopped. Now nothing is written from that copy. A page is saved only from its own
  window, only that page, and only if the stored page is still what the window read when it opened (or last saved);
  otherwise nothing is written, the console logs `Failed to update bag data`, the player sees the existing
  "The save did not reach the database" line, and the items put into the window since it read the page are given
  back to the player (what does not fit drops at their feet; one console line lists them). Creating, clearing and deleting a page are decided on what is stored
  at that moment, and write only that page. Stopping or unloading the module, quitting, and `/bag save` with no page
  open write nothing (every change is written when it is made; `/bag save` still answers `Bag saved manually!` when
  this server holds any of your pages). A copy of another player's bag is dropped when the administrator's window
  closes or the command is done, unless that player is on this server (UltiKits/UltiRemoteBag#54).
- **共享同一数据库的多台服务器上的背包页。** 另一台共享该数据库的服务器修改过的背包页，不会再被本服务器持有的旧副本覆盖：在那里取出的物品
  不会在这里重新出现（复制），在那里放入的物品也不会丢失。此前每台服务器从首次读取起就把玩家背包的每一页保存在内存里——包括管理员只是用
  `/bag see` 或 `/bag list` 查看了别人的背包之后——并整份写回：任意一次保存都会写回该玩家所有缓存页，模块停止时还会写回所有玩家的所有缓存页。
  现在不再从这份副本写入任何内容。背包页只能由它自己的窗口保存，只写这一页，并且仅当存储的内容仍是窗口打开时（或上次保存时）读到的内容时
  才写入；否则不写入，控制台记录 `Failed to update bag data`，玩家看到既有的“保存未写入数据库”提示，自窗口读取该页以来放入的物品
  归还给玩家（放不下的掉落在脚下；控制台记录一行列出这些物品）。创建、清空、删除背包页都以当时存储的内容
  为准，且只写这一页。停止或卸载模块、玩家退出、以及没有打开页面时的 `/bag save` 都不写入任何内容（每次改动在发生时就已写入；本服务器持有你的
  背包页时，`/bag save` 仍回复“背包已手动保存！”）。管理员查看他人背包的窗口关闭或命令结束后，该玩家背包的副本即被丢弃，除非该玩家就在本服务器上
  （UltiKits/UltiRemoteBag#54）。
- A bag save whose stored row has been deleted in the meantime is now reported as not saved. On a MySQL
  database shared by several servers, an administrator on another server who deletes a bag page at the moment
  this server saves it made that save write nothing while `/bag save` still answered that the bag was saved;
  now the save logs `Failed to update bag data` and the save is reported as failed (UltiKits/UltiRemoteBag#50;
  since UltiKits/UltiRemoteBag#54 a save writes only its own page).
- 已存储的背包行在保存时已被删除，现在会报告为未保存。多个服务器共用同一个 MySQL 数据库时，若另一台服务器上的管理员恰好在本服务器保存时
  删除了某一页背包，该次保存什么也没写入，`/bag save` 却仍回复背包已保存；现在会记录 `Failed to update bag data`，
  并且报告保存失败（UltiKits/UltiRemoteBag#50；自 UltiKits/UltiRemoteBag#54 起一次保存只写它自己的那一页）。

- `config/remotebag.yml` now writes its comments in the server's language. Thirteen comments (the `economy.*`,
  `sound.*` and `lock.*` settings) used to be Chinese-only, so a fresh install under `language: en` got a file
  with Chinese comments. Each is now a language-file key that the framework resolves in the server's `language`
  every time it writes the file, with an English and a Chinese entry in `lang/en.yml` and `lang/zh.yml`. On an
  existing server the comments the framework wrote on these thirteen settings, the ones earlier versions wrote
  included (also the two older comments above `lock.timeout_seconds`, release v1.0.0's and the later bilingual
  one, UltiKits/UltiRemoteBag#52), switch to the server's language at the next start, and after you change
  `language` and run a bare `/ul reload`; values are
  untouched, and a comment you wrote yourself is kept as you wrote it (UltiKits/UltiTools-Reborn#611)
  (UltiKits/UltiRemoteBag#48).
- `config/remotebag.yml` 的注释现在跟随服务器语言。此前有十三条注释（`economy.*`、`sound.*`、`lock.*` 各设置）只有中文，`language: en`
  的全新安装得到的文件注释是中文。现在每条注释都是一个语言文件键，框架每次写入文件时按服务器的 `language` 解析，`lang/en.yml` 与 `lang/zh.yml`
  各有英文和中文条目。已有服务器上框架在这十三个设置上写下的注释（包括旧版本写下的注释，`lock.timeout_seconds` 上方的两种旧注释——v1.0.0 版本的和之后的中英双语注释——也在内，
  UltiKits/UltiRemoteBag#52）会在下次启动时、以及你修改 `language` 并执行不带参数的 `/ul reload` 后切换为服务器语言；设置值不受影响，
  你自己写的注释保持原样（UltiKits/UltiTools-Reborn#611）（UltiKits/UltiRemoteBag#48）。

- When an administrator has deleted one of a player's middle bag pages (for example the player keeps pages 1
  and 3), the next-page icon, its price, the page limit and the page that is created now all use the same page
  number, the one after the highest page the player has (page 4 in the example). Before, the icon and the price
  counted pages instead and said "page 3" while page 4 was created, and at a limit of 3 the purchase took the
  money and then refused to create page 4. Now the icon is not offered when the next page number is above the
  limit, so nothing is charged for a page that cannot be created (UltiKits/UltiRemoteBag#46).
- 管理员删除了玩家中间的某一页背包后（例如玩家只剩第 1、3 页），下一页图标、价格、页数上限检查和实际创建的页码现在统一使用同一个页码：
  玩家现有最高页的下一页（例子中为第 4 页）。此前图标和价格按「页数」计算，显示「第 3 页」而实际创建的是第 4 页；页数上限为 3 时，购买会先扣款、
  再因无法创建第 4 页而失败。现在下一页页码超过上限时不再显示该图标，因此不会为无法创建的页扣款（UltiKits/UltiRemoteBag#46）。

- The module loads on UltiTools-API 6.3.0 again. Its start-up warning about settings removed in 6.3.0 that
  are still in `config/remotebag.yml` used to read the configuration object that 6.3.0 removes, so on 6.3.0
  the module was refused at load with a `NoSuchMethodError`. It now asks the framework whether each removed
  key is present in the file (`isPresentInFile`), with the same warnings in the same order and language as
  before: one per removed key still in the file, none for a file without them, and none for a file the
  framework could not parse (UltiKits/UltiRemoteBag#49).
- 本模块可再次在 UltiTools-API 6.3.0 上加载。此前启动时关于「6.3.0 已移除、但仍留在 `config/remotebag.yml` 中的设置」的警告读取的是
  6.3.0 移除的配置对象，因此在 6.3.0 上模块加载时被拒绝并抛出 `NoSuchMethodError`。现在改为向框架询问每个已移除的键是否出现在文件中
  （`isPresentInFile`），警告内容、顺序和语言与之前相同：文件中仍有的已移除键各一条，没有则不警告，框架无法解析的文件也不警告（UltiKits/UltiRemoteBag#49）。

- With `economy.enabled: false`, or no economy plugin installed, the bag list window (`/bag`) now shows
  a green `Create New Bag` icon while the player is under their page limit; clicking it adds the next page
  for free and answers `Created bag #<n>!`. Before, only the paid purchase icon existed, and it was hidden
  whenever the economy was off, so such a server had no way to add a bag page (UltiKits/UltiRemoteBag#25).
  If the economy comes on or goes off while the window is open, a click on either icon does nothing,
  answers `The price of a new bag has changed. Check the menu again.` and redraws the window, so a free
  icon never charges and a priced one never acts for free.
- 当 `economy.enabled: false` 或未安装经济插件时，背包列表窗口（`/bag`）在玩家未达页数上限时会显示绿色的「创建新背包」图标，
  点击即可免费添加下一页，并提示「已创建背包 #<n>！」。此前只有付费购买图标，且经济关闭时该图标隐藏，这样的服务器无法添加背包页（UltiKits/UltiRemoteBag#25）。
  窗口打开期间经济开启或关闭时，点击任一图标都不执行，提示「新背包的价格已变化，请重新查看菜单。」并刷新窗口：免费图标不会扣费，付费图标也不会免费生效。

- The administrator commands `/bag see`, `/bag create`, `/bag delete`, `/bag clear` and `/bag list`
  now accept a player who is online in their very first session: the target is found by exact name
  among online players first, and anyone else is found, as before, when the name has joined this server
  before. Before, all of them answered `Player not found` for an online first-time player, because they
  relied only on Bukkit's "played before" record, which is not written until the first session ends. A
  name that has never joined is still not found, and a partial name never matches an online player
  (UltiKits/UltiRemoteBag#30).
- 管理员命令 `/bag see`、`/bag create`、`/bag delete`、`/bag clear`、`/bag list` 现在接受首次进服、仍在线的玩家：先按完整名字在在线玩家中查找，
  其他玩家仍按「曾经进服」记录查找，与此前相同。此前这些命令只依赖 Bukkit 的「曾经进服」记录（首次会话结束前不会写入），对这样的玩家一律回复「找不到玩家」。
  从未进过服的名字仍然找不到，部分名字不会匹配在线玩家（UltiKits/UltiRemoteBag#30）。

- `/bag list <player>` and `/bag see <player>` now report a player with no stored bag page as having
  none (`No bags` / `Player <player> has no bags`), including after an administrator deletes every
  page; before, page 1 was always listed. A player's own `/bag` always offers page 1, stored or not, so
  a player who adds page 2 before ever using page 1 keeps page 1; `/bag create <player>` for a player
  with no stored page now creates page 1 (UltiKits/UltiRemoteBag#26).
- `/bag list <玩家>` 和 `/bag see <玩家>` 现在会如实报告没有已存储背包页的玩家（「没有背包」/「玩家 <玩家> 没有背包」），
  包括管理员删除全部背包页之后；此前总会列出第 1 页。玩家自己的 `/bag` 始终提供第 1 页（无论是否已存储），先添加第 2 页的玩家也不会失去第 1 页；
  对没有已存储背包页的玩家执行 `/bag create <玩家>` 现在会创建第 1 页（UltiKits/UltiRemoteBag#26）。

- In a read-only bag page, pressing a number key or the off-hand swap key over an empty slot now
  answers `Read-only mode, cannot move items` and plays the error sound like every other refused move;
  before, it was refused silently. Nothing could move either way (UltiKits/UltiRemoteBag#35).
- 只读背包页中，在空格子上按数字键或副手交换键时，现在会像其它被拒绝的移动一样提示「只读模式，无法移动物品」并播放错误音效；
  此前是静默拒绝。两种情况下物品都不会移动（UltiKits/UltiRemoteBag#35）。

- `lock.timeout_seconds` in `config/remotebag.yml` now follows `/ul reload UltiRemoteBag`: the lock
  service reads it each time it decides whether a lock can be reclaimed. Before, the value was copied
  once when the module loaded, so a changed timeout took effect only after a server restart
  (UltiKits/UltiRemoteBag#39).
- `config/remotebag.yml` 中的 `lock.timeout_seconds` 现在随 `/ul reload UltiRemoteBag` 生效：锁服务每次判断能否回收锁时都读取该值。
  此前该值只在模块加载时复制一次，修改后要重启服务器才生效（UltiKits/UltiRemoteBag#39）。

- Re-running `/bag <page>` or `/bag see <player> <page>` on a page you already have open no longer
  releases its lock, so two players can no longer edit the same page at once (UltiKits/UltiRemoteBag#41).
  These two commands, and `/bag see <player>`, now close whatever window you have open before they
  decide the lock, so a page you had open is saved and released first, also when the page you asked
  for is then refused.
- 修复：对已打开的页再次执行打开命令不再释放该页的锁，两名玩家不能再同时编辑同一页
  （UltiKits/UltiRemoteBag#41）。这两个命令以及 `/bag see <玩家>` 现在会在判断锁之前先关闭你当前打开的窗口，
  因此你原先打开的页会先保存并释放，即使你请求的页随后被拒绝也是如此。

- `language: en` now applies to the line shown when somebody else holds the bag page you open:
  "This bag is being used by <name>; it is open in read-only mode", "This bag is being used by
  <name>, please try again later" and "This bag is being edited by admin <name>, please try again
  later" were fixed Chinese text in every language (UltiKits/UltiRemoteBag#20). The `/bag` command's
  description (shown by `/help`) now follows `language` too.
- `language: zh` now applies to the console lines that were fixed English text: the module's
  enabled and disabled lines (which the language files already carried), the warning about a
  setting this version no longer reads, a skipped unreadable slot when a bag page is loaded, and a
  failed bag write or read. Their English wording is unchanged, except that the warning for a
  leftover `messages.page_locked` now says the someone-else-holds-the-page lines come from the
  language files, where it used to point at this issue as still open.
- `language: en` 现在对打开一个正被他人占用的背包页面时显示的那一行生效：「该背包正被 <名字> 使用中，当前为只读模式」
  「该背包正被 <名字> 使用中，请稍后再试」「该背包正被管理员 <名字> 编辑中，请稍后再试」原先在任何语言下都是写死的中文
  （UltiKits/UltiRemoteBag#20）。`/bag` 命令的描述（由 `/help` 显示）现在也跟随 `language`。
- `language: zh` 现在也对原先写死为英文的控制台日志生效：本模块的启用与禁用日志（语言文件里本来就有这两条）、
  关于本版本不再读取的设置的警告、加载背包页面时跳过无法读取的槽位，以及背包写入或读取失败。它们的英文措辞不变，
  只是残留的 `messages.page_locked` 的警告现在说明「页面被他人占用」的那几行来自语言文件，而不再指向本问题仍未解决。

- `/ul reload UltiRemoteBag` now reloads this module's configuration and refreshes its language
  catalogue; previously this module replaced the framework's reload step, so neither happened and
  an edited `config/remotebag.yml` took effect only after a restart (UltiKits/UltiRemoteBag#12).
- Unloading this module with `/upm uninstall UltiRemoteBag` now really removes its commands and
  stops its listeners firing, where previously both stayed active until the server restarted.
  Open edit windows are saved through the bounded shutdown described above, not from cached bags
  (UltiKits/UltiRemoteBag#12, UltiKits/UltiRemoteBag#54).
- Viewing another player's bag read-only (`/bag see <player>` while that player is holding the page
  open) no longer lets the viewer move items. A normal click, a shift-click in either direction, a
  number-key swap and a drag are all refused now, and the greyed-out Save icon can no longer be
  picked up out of the toolbar. Previously every one of these went through while the "Read-only
  mode, cannot move items" refusal was still being shown, so an item could be taken out of another
  player's bag and duplicated (UltiKits/UltiRemoteBag#27).
- Editing your own bag page now works for every gesture: clicking, shift-clicking and number-key
  swapping within the page, and dragging. Previously every click on one of the page's own 45 content
  slots was cancelled and so was every drag, so an item could only be put in by shift-clicking it
  from your own inventory, and could never be rearranged or taken back out by clicking
  (UltiKits/UltiRemoteBag#27).
- The toolbar icons on the bottom row of a bag page (Back, Refresh, Save, the mode indicator, the
  fillers and Close) can no longer be picked up as items, in either mode; clicking one still
  performs its action (UltiKits/UltiRemoteBag#27).
- `/bag save` now stores an item placed into a bag page that is still open. Previously it saved
  only what had already reached the plugin's cache — which happens when the page's own Save button
  is clicked, or when it is closed in edit mode — so an item placed and then saved with `/bag save`
  was reported as saved and then lost on the next restart (UltiKits/UltiRemoteBag#22).
- Loading a bag page no longer destroys it when `rows_per_page` is set below 5. The page is read
  back at whatever size its stored slots need, so an item saved from one of the content GUI's
  higher slots survives; previously the load threw out of bounds, the failure was swallowed, and
  every item on that page was silently lost. A single unreadable entry in a stored page (a
  non-numeric or negative slot key, or one at or beyond slot 54) is now skipped with a `WARNING`
  naming the page and the key, instead of costing the whole page. Slots 45 to 53 are read but are
  not shown: the window holds 45, so an item stored in that band is invisible and is deleted by the
  first save of that page. Nothing this module writes can land there — it saves exactly 45 slots —
  so only a hand-edited or foreign-written row can hold one, and such a row should be repaired
  before the page is opened. The GUI has always shown and saved 45 slots, and
  `rows_per_page` has since been removed entirely, so a page's capacity is now that fixed 45 and
  nothing claims otherwise; see the `Changed` and `Removed` entries below
  (UltiKits/UltiRemoteBag#24).
- An administrator no longer takes an edit lock from an owner who has the page open, however long that
  owner idles. `lock.timeout_seconds` reclaims a lock whose holder's session ended without releasing
  it; it is not a lease a present holder has to renew. Previously the lock was handed over once the
  configured timeout elapsed even though the owner was still looking at the page, and the owner's next
  save then wrote a snapshot taken before the administrator existed over the row — destroying whatever
  the administrator had added, or restoring an item the administrator had taken out so that it existed
  twice. The administrator is now told why their view is read-only instead of being downgraded
  silently (UltiKits/UltiRemoteBag#34).
- A toolbar button can no longer be collected out of a bag page, or have one of your items merged
  into it. Two vanilla actions are not confined to the slot you clicked — a double-click sweeps
  matching stacks out of the whole page, and a shift-click from your own inventory looks anywhere in
  the page for somewhere to put the stack — so if you were holding an item identical to one of the
  buttons, the button could be taken (and reappear when the page was reopened, duplicating it) or
  your item could vanish into the button row and be lost when the page closed. Both are refused now,
  with a line saying why. Holding such an item is realistic on a server upgrading from a version
  where the buttons could be picked up (UltiKits/UltiRemoteBag#34).
- A save whose database write fails now says so instead of confirming a save. The page's own Save
  button, `/bag save` and closing the page in edit mode all reported success whenever the copy into
  memory succeeded, even when the write to the database did not, so an edit that existed only in
  memory was reported as stored and then lost on the next restart. "Nothing to save" and "the save
  failed" are also told apart now, because they ask different things of the operator
  (UltiKits/UltiRemoteBag#34).
- The read-only Refresh button now clears a slot the owner has emptied since you opened the view.
  Previously it drew only what was stored and left everything else as it was, so a refreshed view
  could keep showing an item the owner had already taken out (UltiKits/UltiRemoteBag#34).
- A bag page no longer overrides another plugin's decision to cancel a click or a drag. Previously
  editing your own page cleared a cancellation an anti-cheat or region plugin had already set
  (UltiKits/UltiRemoteBag#34).
- A hand-edited or foreign-written stored page whose slot key is written `+5` or `05` no longer
  silently drops an item: such a key parses to the same slot as its plain form and one of the two
  items disappeared with no warning. It is now skipped with the same warning as any other unreadable
  key, and those warnings now carry this module's own log prefix like every other line it emits
  (UltiKits/UltiRemoteBag#34).
- A drag confined to your own inventory is no longer refused while you are viewing somebody else's
  bag read-only. Read-only guards the bag, not your own inventory, which is already how clicking
  behaves. And a drag that IS refused now says why, in both modes, instead of failing silently
  (UltiKits/UltiRemoteBag#34).
- With the sender's own edit-mode page open, `/bag save` reports success only after that page is written.
  With no page open and no save pending, it writes nothing: it still replies `Bag saved manually!` when
  pages are cached because those pages are already stored, or `Nothing to save.` when none are cached.
  It no longer persists every cached page twice after flushing an open page (UltiKits/UltiRemoteBag#34).
- `lock.notify_readonly_viewers` now decides whether an administrator viewing a bag read-only is
  told when the owner starts using it again. Previously the line was sent whatever the setting
  said, so `lock.notify_readonly_viewers: false` did nothing; now it is honoured. The declared
  default is unchanged at `true`, which is what every server has been doing, so no server's
  behaviour changes until its operator turns it off. The setting is read each time rather than at
  startup, so `/ul reload UltiRemoteBag` applies a change without a restart. The neighbouring
  `lock.timeout_seconds` now also follows reload, as described above (UltiKits/UltiRemoteBag#39)
  (UltiKits/UltiRemoteBag#19).
- `/ul reload UltiRemoteBag` 现在会重载本模块的配置并刷新其语言文件；此前本模块替换了框架的重载步骤，两者都不会发生，
  修改 `config/remotebag.yml` 后只有重启才会生效（UltiKits/UltiRemoteBag#12）。
- 通过 `/upm uninstall UltiRemoteBag` 卸载本模块时，其命令现在会被真正移除，监听器也不再触发；此前两者都会保持生效，直到服务器重启。
  打开的编辑窗口通过上文所述的有时限停机流程保存，而非从背包缓存写回（UltiKits/UltiRemoteBag#12、UltiKits/UltiRemoteBag#54）。
- 以只读方式查看他人背包（该玩家正打开该页时执行 `/bag see <player>`）现在真的无法移动物品：普通点击、
  两个方向的 Shift 点击、数字键交换与拖拽全部被取消，置灰的保存图标也不再能被拿走。此前这些操作都会生效，
  而"只读模式，无法移动物品"的拒绝提示仍会照常显示，因此可以把他人背包中的物品取走并复制
  （UltiKits/UltiRemoteBag#27）。
- 编辑自己的背包页现在对所有操作都有效：页内点击、Shift 点击、数字键交换以及拖拽。此前该页自身 45 个内容
  格上的每一次点击以及每一次拖拽都会被取消，物品只能通过从自己背包 Shift 点击塞进去，且无法用点击整理或取回
  （UltiKits/UltiRemoteBag#27）。
- 背包页底行的工具栏图标（返回、刷新、保存、模式指示、填充格与关闭）在两种模式下都不再能被当作物品拿走；
  点击它们仍会执行各自的功能（UltiKits/UltiRemoteBag#27）。
- `/bag save` 现在会保存放入仍处于打开状态的背包页中的物品。此前它只保存已经进入插件缓存的内容（点击该页
  自身的保存按钮，或在编辑模式下关闭该页时才会进入缓存），因此放入物品后立刻执行 `/bag save`，会收到已保存
  的提示，但该物品会在下次重启后丢失（UltiKits/UltiRemoteBag#22）。
- 当 `rows_per_page` 被设为小于 5 时，加载背包页不再会销毁该页。读取时会按照所存槽位实际需要的大小还原，
  因此从内容界面较高槽位保存的物品能够保留；此前加载会数组越界，该失败被静默吞掉，该页中的所有物品都会悄无声息地
  丢失。所存页面中单个无法读取的条目（非数字、负数，或等于及超过第 54 格）现在只会被跳过，
  并输出一条指明页码与键名的 `WARNING`，而不再让整页作废。第 45 至 53 格会被读取但不会被显示：
  窗口只有 45 格，因此存在该区间的物品不可见，并会在该页的第一次保存时被删除。本模块写入的任何
  内容都不会落在那里——它恰好保存 45 格——因此只有手改或由外部写入的行才会带有这样的条目，
  这样的行应在打开该页之前修复。界面一直显示并保存 45 个槽位，而 `rows_per_page` 已被整个移除，
  因此一页的容量就是这固定的 45 格，也再没有任何地方声称其他数字；见下文 `Changed`
  与 `Removed` 条目（UltiKits/UltiRemoteBag#24）。
- 管理员不再从正打开该页的所有者手中夺取编辑锁，无论所有者空闲多久。`lock.timeout_seconds` 用于回收持有者会话
  异常结束而未释放的锁，并非持有者在场时仍需续期的租约。此前只要配置的超时时间到达，即使所有者仍在查看该页，锁
  也会被转交，而所有者随后的保存会把管理员出现之前的快照写回该行——销毁管理员放入的物品，或把管理员取出的物品
  还原，导致其存在两份。现在管理员会被告知其视图为何是只读，而不再被静默降级（UltiKits/UltiRemoteBag#34）。
- 现在无法再把工具栏按钮从背包页中取走，也无法把自己的物品并入按钮中。有两种原版操作并不局限于你点击的那一格——
  双击会把整页中相同的物品全部收拢到光标上，从自己背包 Shift 点击则会在整页中寻找可放置的位置——因此如果你手持
  与某个按钮完全相同的物品，该按钮可能被取走（重新打开页面后又会重新生成，从而复制），或者你的物品会被并入按钮行
  并在关闭页面时丢失。现在两者都会被拒绝，并说明原因。从按钮可被取走的旧版本升级而来的服务器上，玩家持有这类物品
  是现实存在的情况（UltiKits/UltiRemoteBag#34）。
- 数据库写入失败的保存现在会明确报错，而不再确认保存成功。此前只要写入内存缓存成功，页面自身的保存按钮、
  `/bag save` 以及在编辑模式下关闭页面都会报告成功，即使数据库写入并未成功，因此仅存在于内存中的改动会被
  报告为已保存，并在下次重启后丢失。现在也会区分「没有需要保存的内容」与「保存失败」，因为二者要求操作者
  采取的行动不同（UltiKits/UltiRemoteBag#34）。
- 只读模式下的刷新按钮现在会清空所有者在你打开视图后已取空的槽位。此前它只绘制已存储的内容，其余槽位保持原样，
  因此刷新后的视图可能仍显示所有者早已取走的物品（UltiKits/UltiRemoteBag#34）。
- 背包页不再覆盖其他插件取消点击或拖拽的决定。此前编辑自己的背包页会清除反作弊或领地插件已设置的取消标记
  （UltiKits/UltiRemoteBag#34）。
- 手工编辑或由外部写入的存档页中，写成 `+5` 或 `05` 的槽位键不再静默丢弃物品：这类键会解析成与其普通形式相同的
  槽位，导致两个物品中的一个无声消失。现在它会与其他无法读取的键一样被跳过并给出警告，且这些警告会带上本模块自身
  的日志前缀，与它输出的其他每一行一致（UltiKits/UltiRemoteBag#34）。
- 以只读方式查看他人背包时，完全在自己背包内进行的拖拽不再被拒绝：只读保护的是背包本身，而不是查看者自己的
  背包——点击操作原本就是如此。并且被拒绝的拖拽现在会在两种模式下都说明原因，而不再静默失败
  （UltiKits/UltiRemoteBag#34）。
- 当发送者自己的背包页以编辑模式打开时，`/bag save` 只在该页写入后报告保存成功。
  没有打开页面且没有待完成的保存时，它不写入任何内容：有缓存页时仍回复“背包已手动保存！”，因为这些页已经存储；
  没有缓存页时回复“没有需要保存的内容。”。刷新打开的页面后，不再把每个缓存页重复保存两次
  （UltiKits/UltiRemoteBag#34）。
- `lock.notify_readonly_viewers` 现在真的决定以只读方式查看背包的管理员，是否会在所有者重新使用时收到提示。
  此前无论该设置为何都会发送该提示，`lock.notify_readonly_viewers: false` 毫无作用；现在它会被遵守。声明的默认值
  仍为 `true`，也就是所有服务器一直在做的事，因此在运维主动关掉它之前，没有任何服务器的行为会变化。
  该设置每次通知时实时读取而非在启动时缓存，因此 `/ul reload UltiRemoteBag` 无需重启即可生效。同一区块的
  `lock.timeout_seconds` 现在也随重载生效，见上文（UltiKits/UltiRemoteBag#39）（UltiKits/UltiRemoteBag#19）。

### Changed

- `plugin.yml` now declares `identify-string: ultiremotebag`, the key of this module's entry in the
  UltiCloud catalogue. The framework's update check and `/upm update` skip a module that does not
  declare it, so this module now takes part in both: a later published version carrying the same key
  is reported at startup and can be installed with `/upm update` (UltiKits/UltiTools-Reborn#474).
- `plugin.yml` 现在声明 `identify-string: ultiremotebag`，即本模块在 UltiCloud 模块目录中的条目键。框架的更新检查和
  `/upm update` 会跳过未声明该键的模块，因此本模块现在会参与两者：带有同一键的更高发布版本会在启动时提示，
  并可用 `/upm update` 安装（UltiKits/UltiTools-Reborn#474）。

- The main menu's `Slots Used: x/y` line now reports a page's real capacity. A full page reads
  `Slots Used: 45/45`. It used to read `Slots Used: 45/54` at the shipped settings — promising nine
  slots a player could never fill — and `Slots Used: 45/18` on a server that had lowered
  `rows_per_page`, reporting more used than the page was said to hold. The denominator was that
  setting; a page's capacity has always been a fixed 45 (UltiKits/UltiRemoteBag#24).
- 主界面的 `Slots Used: x/y` 那一行现在报的是背包页的真实容量，装满一页显示 `Slots Used: 45/45`。
  此前在出厂设置下它显示 `Slots Used: 45/54`——承诺了九个玩家永远填不上的槽位——而在调低了
  `rows_per_page` 的服务器上显示 `Slots Used: 45/18`，即已用数超过它声称的容量。分母原本就是那个设置；
  而一页的容量一直是固定的 45 格（UltiKits/UltiRemoteBag#24）。

### Removed

- **For plugin authors:** the public `RemoteBagService#setBagPage`, `#saveBag`, `#saveAllBags` and
  `#autoSaveTask()` methods from released 1.0.0 have been removed. Update and recompile third-party callers:
  read each page with `readPage(UUID, int)`, keep its `PageRead`, and pass it with the edited items to
  `savePage(UUID, int, ItemStack[], PageRead)`. A non-null result is the baseline for the next save;
  `null` means nothing was written and must be handled as an unsuccessful save. A storage failure can
  also throw a `RuntimeException` rather than return `null`; callers must handle that failure separately.
  This is a conditional, single-page write, not a direct equivalent of the old cache setter or bulk saves;
  the display cache is never flushed to the database (UltiKits/UltiRemoteBag#54).
- Removed the module's own 'configuration reloaded' console line; UltiTools 6.3.0 logs one reload
  line per module.
- `auto_save_interval` never controlled the save period and has been removed; it can be deleted
  from existing files. The fixed 300-second cache rewrite is also removed: a page is saved by its
  own window, and a failed or unanswered save is kept and retried in the background as described
  above. A stop or crash during a database outage can still lose kept changes; see README,
  "Known limitations". `last_updated` now advances only when the page is actually written, not
  every 300 seconds on an idle cached page; external tools must not use it as a liveness signal
  (UltiKits/UltiRemoteBag#13, UltiKits/UltiRemoteBag#23, UltiKits/UltiRemoteBag#54).
- `gui_title` never took effect and has been removed; it can be deleted from existing files. A bag
  page's title comes from this module's language files, key `bag_name` -- which is why an English
  server already shows an English title and editing this setting changed nothing
  (UltiKits/UltiRemoteBag#14).
- `messages.no_permission` never took effect and has been removed; it can be deleted from existing
  files. A permission refusal comes from UltiTools' own translated message, so it already follows
  the server's `language` setting (UltiKits/UltiRemoteBag#15).
- `messages.page_locked` never took effect and has been removed; it can be deleted from existing
  files. Asking for a page you may not open is answered from this module's language files, key
  `page_out_of_range`; the page limit that refusal reports is the permission-derived one, so it is
  the same situation this setting described, and it is already translated. The separate lines shown
  when somebody **else** holds the page now also come from the module's language files, keys
  `bag_read_only_in_use`, `bag_blocked_in_use` and `bag_blocked_by_admin`, as described above
  (UltiKits/UltiRemoteBag#16, UltiKits/UltiRemoteBag#20).
- `messages.bag_saved` never took effect and has been removed; it can be deleted from existing
  files. `/bag save` confirms with this module's language files, key `bag_saved_manually`
  (UltiKits/UltiRemoteBag#17).
- A server whose `config/remotebag.yml` still holds any of the settings removed above now logs one
  warning per key at startup, naming the module, the file and the key, and saying where that
  setting's job went instead. Removing a key from the code does not remove it from anybody's file,
  so without this an operator who had edited one of them would see no trace of the removal at all
  (UltiKits/UltiRemoteBag#13, #14, #15, #16, #17, #18, #23).
- `save_on_close` never took effect and has been removed; it can be deleted from existing files.
  Closing a bag page in edit mode always saves it, which is what this module has always done, so no
  server's behaviour changes. It was briefly wired instead, and that was reversed: with the setting
  off, an item the player had dragged into the window was destroyed — it had already left their own
  inventory, and nothing handed it back. Wanting a page that only saves on demand is reasonable and
  is recorded as UltiKits/UltiRemoteBag#37, with the constraint that any implementation must return
  the window's contents when it declines to save (UltiKits/UltiRemoteBag#18).
- `rows_per_page` has been removed; it can be deleted from existing files. A bag page holds a fixed
  45 slots, and nothing an operator could set ever changed that. The setting was a floor on the
  array a page is loaded with, the size of a newly created or cleared page, and the denominator of
  the `Slots Used` line — never a cap, and never the size of the window, which the code fixes at
  45 in both directions. Its only visible effect was that denominator, and it was wrong: see the
  `Changed` entry above. Nothing an operator has stored is affected, because what a page holds does
  not change. Making capacity genuinely configurable is wanted and is recorded as
  UltiKits/UltiRemoteBag#38 (UltiKits/UltiRemoteBag#24).
- **给插件作者：** 已发布的 1.0.0 中的 public 方法 `RemoteBagService#setBagPage`、`#saveBag`、`#saveAllBags` 与
  `#autoSaveTask()` 已移除。第三方调用者需要修改代码并重新编译：逐页调用 `readPage(UUID, int)`，保留返回的 `PageRead`，
  再将其与编辑后的物品一起传给 `savePage(UUID, int, ItemStack[], PageRead)`。非空返回值是下次保存的基准；
  返回 `null` 表示未写入任何内容，必须按保存未成功处理。存储失败也可能抛出 `RuntimeException`，而非返回 `null`；
  调用者必须单独处理这种失败。这是有条件的单页写入，并非旧缓存赋值方法或批量保存的直接等价替代；
  显示缓存从不整份写回数据库（UltiKits/UltiRemoteBag#54）。
- 移除了本模块自身的"配置已重载"控制台日志行；UltiTools 6.3.0 会为每个模块输出一行重载日志。
- `auto_save_interval` 从未控制保存周期，现已移除，可从现有配置文件中删除。固定每 300 秒重写缓存的任务也已移除：
  背包页由其自身窗口保存，失败或未响应的保存会按上文所述保留并在后台重试。数据库故障期间停机或崩溃仍可能丢失保留的改动，
  见 README“已知限制”。`last_updated` 现在仅在页面真正写入时推进，不再每 300 秒重写空闲缓存页；外部工具不要将其作为活跃信号
  （UltiKits/UltiRemoteBag#13、UltiKits/UltiRemoteBag#23、UltiKits/UltiRemoteBag#54）。
- `gui_title` 从来没有生效，现已移除；可从现有配置文件中删除。背包页的标题来自本模块的语言文件（键 `bag_name`）——
  这也是英文服务器本来就显示英文标题、修改该设置毫无效果的原因（UltiKits/UltiRemoteBag#14）。
- `messages.no_permission` 从来没有生效，现已移除；可从现有配置文件中删除。权限拒绝由 UltiTools 自身的已翻译消息给出，
  本来就会跟随服务器的 `language` 设置（UltiKits/UltiRemoteBag#15）。
- `messages.page_locked` 从来没有生效，现已移除；可从现有配置文件中删除。请求一个无权打开的页面由本模块的语言文件
  回答（键 `page_out_of_range`）；该拒绝所报的页数上限就是按权限推导出来的那个，因此与该设置所描述的是同一情形，
  且已经是翻译过的。**别人**正持有该页时显示的另外几条消息，现在也来自本模块的语言文件，键为
  `bag_read_only_in_use`、`bag_blocked_in_use`、`bag_blocked_by_admin`，见上文
  （UltiKits/UltiRemoteBag#16、UltiKits/UltiRemoteBag#20）。
- `messages.bag_saved` 从来没有生效，现已移除；可从现有配置文件中删除。`/bag save` 的确认消息来自本模块的
  语言文件（键 `bag_saved_manually`）（UltiKits/UltiRemoteBag#17）。
- `save_on_close` 从来没有生效，现已移除；可从现有配置文件中删除。编辑模式下关闭背包页总是会保存，
  这就是本模块一直在做的事，因此没有任何服务器的行为会变化。曾经改为把它接线，该决定已被推翻：
  设为关闭时，玩家拖进窗口的物品会被销毁——它已经离开了玩家自己的背包，而没有任何路径把它退回。
  想要一个只在手动时保存的页面是合理的，已记在 UltiKits/UltiRemoteBag#37，并附上约束：任何实现在不保存时
  必须把窗口内容退还给玩家（UltiKits/UltiRemoteBag#18）。
- `rows_per_page` 已移除；可从现有配置文件中删除。一个背包页固定为 45 格，运维能设的任何值
  都从未改变这一点。该设置是加载页面时数组尺寸的下限、新建或清空页面的尺寸，以及 `Slots Used`
  那一行的分母——从来不是上限，也从来不是窗口大小，窗口在两个方向上都被代码固定为 45。
  它唯一可见的效果就是那个分母，而那个分母是错的，见上文 `Changed` 条目。运维已存的任何东西
  都不受影响，因为一页能装多少并未改变。想要真正可配置的容量是合理的，已记在
  UltiKits/UltiRemoteBag#38（UltiKits/UltiRemoteBag#24）。
- 若服务器的 `config/remotebag.yml` 中仍留有上述任何一个被移除的设置，现在启动时会逐键输出一条警告，
  点名模块、文件与该键，并说明该设置的职责转到了哪里。从代码中删键并不会从任何人的文件中删键，
  若无此警告，改过其中一个设置的运维将完全看不到任何移除的痕迹
  （UltiKits/UltiRemoteBag#13、#14、#15、#16、#17、#18、#23）。

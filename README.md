# UltiRemoteBag

[![UltiTools-API](https://img.shields.io/badge/UltiTools--API-7.15.0%2B-blue)](https://github.com/UltiKits/UltiTools-Reborn)

**UltiRemoteBag** 是 UltiTools-API 框架的一个插件模块，为 Minecraft 服务器提供虚拟云存储（远程背包）功能。玩家可以随时随地访问自己的远程背包，安全存储物品。

## ✨ 功能特性

### 核心功能

- 🎒 **多页背包系统** - 每个玩家可拥有多个背包页，每页默认 45 个槽位，可配置为 9–54 个槽位
- 💾 **Saved as you go / 改动即保存** - Every change in an open page is saved when it is made; closing only waits for the last one. 编辑模式下每次改动都会立即保存，关闭页面只是等待最后一次写入完成。
- 🔐 **背包锁定机制** - 防止并发访问冲突，支持编辑/只读模式
- 📊 **物品统计** - 在 GUI 中显示物品数量和槽位占用

### 经济集成

- 💰 **Vault 经济支持** - 可配置的背包购买价格
- 📈 **价格递增** - 可选的价格递增公式：`basePrice × (1 + rate)^(n-1)`
- 💵 **余额显示** - 购买界面显示当前余额和价格

### 管理员功能
- 👁️ **查看玩家背包** - 管理员可查看任意玩家的背包
- ➕ **创建背包** - 为玩家创建新的背包页
- 🗑️ **删除背包** - 删除指定玩家的背包页
- 🧹 **清空背包** - 清空背包内容但保留页面
- 📋 **列出背包** - 查看玩家所有背包的概览

### 访问控制

- 🔒 **所有者优先** - 当所有者使用背包时，管理员自动进入只读模式
- 🔄 **模式切换** - 只读模式下可刷新检查是否可升级为编辑模式
- ⏱️ **锁超时** - 可配置的锁超时时间，防止死锁

### 用户体验

- 🔊 **音效反馈** - 可配置的打开、关闭、购买、错误音效
- 🎨 **现代化 GUI** - 每屏最多 8 项。未加载材质包时使用普通对话框。选择背包后进入箱子，购买前请核对页码、价格和余额并确认。
- 🌍 **多语言支持** - 内置中文和英文支持

## 📦 安装

### 依赖项
- **UltiTools-API 7.15.0 or later** - 核心框架（本模块声明 `api-version: 71500`，更早的框架会拒绝加载它）
- **Vault** (可选) - 经济功能支持

### 安装步骤

1. 确保已安装 UltiTools-API
2. 将 `UltiRemoteBag.jar` 放入 `plugins/UltiTools/plugins/` 目录
3. 重启服务器（新增或替换模块 JAR 后必须重启；`/ul reload` 只重载配置，不会加载新的模块 JAR）
4. 编辑配置文件 `plugins/UltiTools/pluginConfig/UltiRemoteBag/config/remotebag.yml`

## How pages save / 页面如何保存

Since 7.x a content page **writes as it is changed**: every item move inside the page is written back
at once, fenced on the page's edit claim, and closing the window only settles what is already written
(UltiKits/UltiRemoteBag#37). There is no manual-save mode to turn on: the `require_manual_save` switch
is gone, and a leftover copy of it in `config/remotebag.yml` is ignored and reported at start-up like
every other removed key. `/bag save` still works on your own open page and answers what it did.

7.x 起，内容页**改动即写入**：页内每一次物品移动都会在编辑占用的保护下立即写回，关闭窗口只是结算已经写入的
内容（UltiKits/UltiRemoteBag#37）。不再有需要开启的手动保存模式：`require_manual_save` 开关已移除，配置文件里
残留的旧键会像其他已移除的键一样被忽略并在启动时提示。`/bag save` 仍可对自己打开的页面手动触发，并报告会做什么。

## ⚙️ 配置说明

### remotebag.yml

```yaml
# 基础配置
default_pages: 1                # Highest page without a page permission; a limit, pages are not given (1-100) / 没有页数权限时的页数上限，不是赠送的页数
max_pages: 10                   # 最大背包页数 (1-100)
content_rows: 5                 # 每页储物行数 (1-6，每行9格，默认45格)

# 权限配置
permission_based_pages: true    # 是否基于权限决定页数
permission_prefix: "ultibag.pages."  # 权限前缀

# 经济配置（需要 Vault）
economy:
  enabled: true                 # 是否启用购买背包
  base_price: 10000             # 基础价格 (0-1000000000)
  price_increase_enabled: true  # 是否启用价格递增
  price_increase_rate: 0.1      # 递增比率 (0-10)

# 音效配置
sound:
  enabled: true                 # 是否启用音效
  open: "BLOCK_CHEST_OPEN"      # 打开音效
  close: "BLOCK_CHEST_CLOSE"    # 关闭音效
  purchase: "ENTITY_PLAYER_LEVELUP"  # 购买音效
  error: "ENTITY_VILLAGER_NO"   # 错误音效
  volume: 1.0                   # 音量 (0-1)
  pitch: 1.0                    # 音调 (0.5-2)

# 锁定配置
lock:
  timeout_seconds: 300          # 锁超时时间（秒，10-3600）
  notify_readonly_viewers: true # 通知只读查看者
```

### Sound names / 音效名称

A `sound.*` name can be the current key (`block.note_block.pling`, with or without `minecraft:`) or the old spelling
(`BLOCK_NOTE_BLOCK_PLING`); dots and underscores count as the same. A name that matches no sound plays nothing and is
named in one console warning.

`sound.*` 可以填写现在的键名（`block.note_block.pling`，可带 `minecraft:`），也可以填写旧写法（`BLOCK_NOTE_BLOCK_PLING`），
点和下划线视为相同。找不到对应音效时不会播放，控制台会给出一次警告并写明该名称。

`sound.close` plays once when a player closes a bag page with Escape or the Close button. It does not play when Save is
clicked, when the player turns screens or goes back to the bag list, or when the bag list is closed.

玩家按 Esc 或点击关闭按钮关闭背包页时，`sound.close` 播放一次。点击保存、翻页、返回背包列表或关闭背包列表时不播放。

### Page capacity / 每页容量

`content_rows` controls real storage capacity, from 1 to 6 rows (9–54 slots), default 5 (45 slots).
Edit `plugins/UltiTools/pluginConfig/UltiRemoteBag/config/remotebag.yml`, then run
`ul reload UltiRemoteBag` from the console. Newly opened windows use the new size; windows already
open keep their captured layout until closed. Invalid file values refuse module loading with a validation error; the operator's
file is not repaired or overwritten. The removed `rows_per_page` key remains ignored and warned about:
old values do not activate the new feature.

The last window row is always buttons, never storage. Up to five content rows fit above it. At six
content rows, use **Next content screen** and **Previous content screen** (zero-based toolbar columns 5 and 3)
to move between slots 0–44 and 45–53 of the SAME bag page.
The last row has Back on the left, Close in the third slot and Save on the right.
A feather in the center means you can edit. A book and a read-only title mean you can only view the page.
Navigation keeps unsaved edits and the same
edit reservation; Save, close, `/bag save`, quit and module disable all save the whole page, not just
its current screen. Unused cells on a final screen are protected fillers, not storage.

**Shrinking never drops stored items.** Each page retains enough whole rows to expose its highest
occupied slot. A yellow message explains its retained and configured capacity, and the main menu's
`Slots Used` denominator reports that actual retained capacity. Remove items from the extra rows and
close/reopen to shrink that page. For example, changing 5 rows to 2 keeps an item at slot 44 accessible
on a later content screen; once it is removed, the next open uses 18 slots. The loader still reads
all existing slots 0–53, including the formerly invisible legacy 45–53 band; those slots now appear on
later screens and survive saving. No schema migration or automatic item transfer is performed.

**Do not downgrade to 2.0.0 once any page has used a sixth row.** 2.0.0 shows and saves only slots 0–44,
so items in slots 45–53 would not be shown there and its next save of that page drops them. Before rolling
back, empty the sixth row of every page on this version.

`content_rows` 设置真实容量（1–6 行，每行 9 格，默认 5 行）。重载后只影响新打开的窗口，已打开的窗口不会被截断。
底行始终是工具栏，超过单屏的内容用工具栏左起第 4、6 格的箭头切换，仍是同一个背包页，不另收费。
缩容时保留已有物品所在的额外行，聊天会说明原因，主页分母显示实际保留容量；取出额外行的物品后关闭再打开才缩容。
旧的 `rows_per_page` 仍无效，不会覆盖或迁移你写的配置。
**使用过第 6 行后不要降级到 2.0.0**：2.0.0 只显示并保存 0–44 号槽位，45–53 号槽位的物品在 2.0.0 中不会显示，并会在其下一次保存该页时丢失；回退前请先在本版本中清空每页的第 6 行。

## 📜 命令

### 玩家命令

| 命令 | 描述 | 权限 |
|------|------|------|
| `/bag` | 打开背包主页 | `ultibag.use` |
| `/bag <页码>` | 打开指定页背包 | `ultibag.use` |
| `/bag save` | 手动保存背包 | `ultibag.use` |

### 管理员命令

| 命令 | 描述 | 权限 |
|------|------|------|
| `/bag see <玩家> [页码]` | 查看玩家背包 | `ultibag.admin.see` |
| `/bag create <玩家>` | 为玩家创建背包 | `ultibag.admin.create` |
| `/bag delete <玩家> <页码>` | 删除玩家背包页 | `ultibag.admin.delete` |
| `/bag clear <玩家> <页码>` | 清空玩家背包页 | `ultibag.admin.clear` |
| `/bag list <玩家>` | 列出玩家所有背包 | `ultibag.admin.list` |

### 命令别名

- `/bag`, `/remotebag`, `/rb`, `/yunbag`

## 🔑 权限节点

### 玩家权限

| 权限 | 描述 | 默认 |
|------|------|------|
| `ultibag.use` | 使用远程背包 | op |
| `ultibag.pages.1` | 页数上限为 1 页 | op |
| `ultibag.pages.2` | 页数上限为 2 页 | op |
| `ultibag.pages.3` | 页数上限为 3 页 | op |
| `ultibag.pages.N` | 页数上限为 N 页 | op |

非 OP 玩家必须显式获得 `ultibag.use` 才能使用 `/bag`。单独授予页数权限无法打开背包。

默认开启 `permission_based_pages`。插件从 `max_pages` 向下查找玩家拥有的最高页数权限。
没有匹配的权限时，页数上限取 `default_pages`（默认 1）。这不会授予 `ultibag.pages.1` 或 `ultibag.use`。
`default_pages` 是上限，不是赠送的页数：第 1 页之后的页仍需购买或创建。
`default_pages` is a limit, not a number of pages given: pages after the first are still bought or created.
因此，默认配置下只需授予 `ultibag.use`，玩家即可使用第 1 页。

### 管理员权限

| 权限 | 描述 | 默认 |
|------|------|------|
| `ultibag.admin.*` | 所有管理员权限 | op |
| `ultibag.admin.see` | 查看玩家背包 | op |
| `ultibag.admin.create` | 创建玩家背包 | op |
| `ultibag.admin.delete` | 删除玩家背包 | op |
| `ultibag.admin.clear` | 清空玩家背包 | op |
| `ultibag.admin.list` | 列出玩家背包 | op |

## 🏗️ 架构设计

### 项目结构

```
com.ultikits.plugins.remotebag/
├── UltiRemoteBag.java          # 插件主类
├── commands/
│   └── BagCommand.java         # 命令执行器
├── config/
│   └── RemoteBagConfig.java    # 配置类
├── entity/
│   ├── RemoteBagData.java      # 数据实体
│   ├── BagLockInfo.java        # 锁信息
│   └── BagOpenResult.java      # 打开结果
├── enums/
│   ├── LockType.java           # 锁类型 (OWNER/ADMIN)
│   └── AccessMode.java         # 访问模式 (EDIT/READ_ONLY)
├── gui/
│   ├── RemoteBagMainGUI.java   # 主页 GUI
│   └── RemoteBagContentGUI.java # 内容 GUI
├── listener/
│   └── BagListener.java        # 事件监听器
├── service/
│   ├── RemoteBagService.java   # 背包服务
│   └── BagLockService.java     # 锁定服务
└── util/
    └── SoundUtil.java          # 音效工具
```

### 锁定机制

UltiRemoteBag 实现了一套完整的并发访问控制机制：

```
┌─────────────────────────────────────────────────────────┐
│                    背包访问流程                          │
├─────────────────────────────────────────────────────────┤
│                                                         │
│  所有者访问自己的背包:                                    │
│  ┌─────────┐    ┌──────────┐    ┌─────────────┐        │
│  │ 请求访问 │───▶│ 检查锁状态 │───▶│ 编辑模式打开 │        │
│  └─────────┘    └──────────┘    └─────────────┘        │
│                       │                                 │
│                       ▼ (管理员持有锁)                   │
│                 ┌───────────┐                           │
│                 │ 阻止访问   │                           │
│                 └───────────┘                           │
│                                                         │
│  管理员访问他人背包:                                      │
│  ┌─────────┐    ┌──────────┐    ┌─────────────┐        │
│  │ 请求访问 │───▶│ 检查锁状态 │───▶│ 编辑模式打开 │        │
│  └─────────┘    └──────────┘    └─────────────┘        │
│                       │                                 │
│                       ▼ (所有者持有锁)                   │
│                 ┌───────────┐                           │
│                 │ 只读模式   │                           │
│                 └───────────┘                           │
│                                                         │
└─────────────────────────────────────────────────────────┘
```

**优先级规则：**

- 所有者 (OWNER) 拥有最高优先级
- 管理员 (ADMIN) 在所有者使用时只能只读访问
- 同一时间只有一个用户可以编辑

### Several servers sharing one database / 多台服务器共享一个数据库

With MySQL shared by several servers (UltiKits/UltiRemoteBag#54):

- **One bag page is edited on one server at a time.** Opening a page for editing claims it in the database
  table `remote_bag_claims`; while another server holds the page, it opens read-only on this server, for the
  owner and for administrators alike ("This bag page is being edited on another server; it is open in read-only
  mode"). On one server nothing changes: the owner still outranks an administrator. Across servers the first
  server to claim the page edits it, owner or not.
- **Release and renewal.** The claim is released when the window closes, when its player quits, and when the
  module stops (or, while a save is still being written -- see below -- as soon as it is). While a window is open,
  its server renews the claim on a background task every third of `lock.timeout_seconds` (default 300), adding one
  to the claim's counter; a stalled main thread does not stop it, and one database call that hangs does not hold up
  the renewal of any other page.
- **Expiry does not depend on clocks.** Another server may take a claim over only after it has seen the same
  counter for a full `lock.timeout_seconds` on its own clock. A crashed server's claim is taken over one timeout
  after another server first sees it; a running server keeps its claim however far the servers' clocks disagree.
- **No stale copies.** A page is written only by its own window, only if the stored page is still what the
  window read; nothing is written from a cached copy at quit, at shutdown or by `/bag save` without an open page.
  If a save is refused, the items put into the window since it last read or saved the page are given back to the
  player (what does not fit drops at their feet). If the claim is ever lost, the window turns read-only at once
  and gives those items back.
- **Page-read timeouts.** Reading a content page on open or Refresh uses the storage pool and waits at most a sixth
  of `lock.timeout_seconds`, capped at two seconds. An opening that times out is refused with "The bag could not be
  loaded. Please try again later." and releases the lock/claim acquired by that opening. A Refresh that times out
  leaves every displayed item unchanged, keeps the same window read-only and says "The bag could not be refreshed.
  The current contents are unchanged and this view is read-only." A redraw after a refused save, lost edit rights or
  a settled kept write that times out says instead "The bag view could not be redrawn and may not match what is
  stored. This view is read-only; close and reopen the page to see its stored contents." Clicks and drags cannot move items into or out of
  that page, and Save, close, quit and module stop do not write that display back. A late read result is discarded;
  an unknown result is never treated as an empty page. These messages are translated in both shipped languages.
- **When the database does not answer.** Every database call of the claim and of a page save is given up on after a
  sixth of `lock.timeout_seconds` (at most two seconds while the main thread waits); a call given up on may still
  land later, and its answer is still used.
  - If a renewal fails or does not answer, the window turns read-only at once ("This server could not confirm its
    reservation of this bag page with the database ..."). What it shows is kept and saved as soon as the claim is
    confirmed again; nothing is given back, because that save can still land. A window whose claim has not been
    confirmed for half the timeout turns read-only by itself at the next click, even if the renewal task is stuck.
  - If a save fails or does not answer (at close, on the Save button, at quit, or by `/bag save`), the claim is kept
    and renewed, the page's content stays in memory, and the same conditional save is retried in the background
    until it lands. Meanwhile the page is read-only on every server; reopening it on this server shows the kept
    content. Kept saves survive the player quitting and reopening; when the module stops it keeps trying for five
    seconds and logs, with their items, the saves it could not write. With a database that does not answer at all,
    shutdown can spend about 13 seconds waiting for storage and background work. Allow up to two seconds to
    stop renewals, five to flush saves, two to decide uncertain saves, two to store or release refunds and two
    to release claims.
    Already-running background releases share that final release deadline; the module waits for them before stopping
    the storage pool, but a database call that still does not answer can leave a claim until its normal timeout.
  - **Every save is fenced on the claim.** One database transaction first moves the claim's counter on, only if the
    claim still carries this server's session and the counter it last confirmed, then writes the page only if it
    is still what the window read, and records the save as written. On SQLite and MySQL a save therefore lands only
    while this server holds the page's claim, however late it runs: once another server has taken the page over, a
    save that was held up writes nothing. Whether a save that reported a database error had in fact been written is
    read from that record, never guessed: the retry and the abandon after a lost claim read it only after the save's
    transaction has ended (the claim row's lock orders them), and when the module stops it is read in a transaction
    that first locks the claim row, so it waits for a save still running on the database (MySQL's `socketTimeout`
    can give up on a save the database then commits). A save that cannot be decided before the stop's deadline is
    held for automatic recovery when the module can save the deposit file.
  - If a refusal or takeover confirms a refund before shutdown finishes, an offline player can collect
    it on any server sharing the database. Only undecided deposits need local recovery.
  - The framework ends a MySQL read that gets no answer after `mysql.socketTimeout` in `plugins/UltiTools/config.yml`
    (30000 ms unless you set it; restart after changing it), so a call on a half-open connection does not wait for
    TCP keep-alive. Over TLS, closing the connection can take a second timeout, about 60 seconds in total at the
    default. Do not set it to `0`, which removes the limit.
  - After two failed connection attempts in a row, the framework refuses new ones for `mysql.failFastMillis`
    (5000 ms unless you set it), then lets one attempt test the database. The module's last save attempts at stop
    also take at most five seconds, so a database that comes back just as the server stops can be missed. Those
    saves are then handled like any other the stop could not write. `0` turns this pause off, and each attempt
    then waits for the database up to `mysql.connectionTimeout`. Restart after changing it.
  - Refund claims run on the storage pool. Only the server thread hands items to the player. A connection lost in the middle of a save also leaves the page's claim row locked on the
    database until the database drops that session, so no server can take the page over meanwhile. MySQL's
    `wait_timeout` (default 28800 s, eight hours) is what ends such a dead session and frees its locks: set it
    moderately. `innodb_lock_wait_timeout` only limits how long other servers wait for the lock on each attempt.
- **Upgrading** needs no manual migration: the `remote_bag_claims` and `remote_bag_refunds` tables are created on the
  first start, no existing table changes, and a page without a claim row is free. Stop every server sharing the
  database, back it up, update all of them, then start them. From then on also back up
  `plugins/UltiTools/pluginConfig/UltiRemoteBag/pending-deposits/` on every server; each one keeps its own.
- **Going back to 3.0.0:** first let players collect what is owed to them and make sure `pending-deposits/` is empty
  on every server.
  3.0.0 reads neither that folder nor `remote_bag_refunds`, so items still waiting there are not handed out.
- **从 3.0.0 升级**无需手动迁移：首次启动时会创建所需的数据表，已有的表不变。请停止共用数据库的全部服务器并备份数据库，全部更新后再启动；
  之后请把每台服务器上的 `plugins/UltiTools/pluginConfig/UltiRemoteBag/pending-deposits/` 也纳入备份，各服务器的目录是各自独立的。
- **换回 3.0.0：** 请先让玩家领完待归还的物品，并确认每台服务器的 `pending-deposits/` 都为空。3.0.0 不读取该目录和 `remote_bag_refunds`，
  留在里面的物品不会发给玩家。

#### Known limitations

When several servers share one database, the module keeps every item in exactly one place in normal play, and
across crashes, restarts and a database that stops answering. A few rare situations remain in which an item can be
lost or can exist twice. They are listed here so you can avoid them.

**What to do:** keep the shared database responsive and on a low-latency link to every server; keep
`mysql.socketTimeout` above `0` and set a moderate `wait_timeout` on MySQL (see above); upgrade every server sharing the database together; do not edit
the bag tables by hand while servers are running.

- **Something other than this module changes a page while a window has it open**: a server still on an older
  version of this module during a rolling upgrade, another plugin writing `remote_bags`, or a hand edit of the
  table. The window's save is refused and the items put in go back to the player, but an item taken out in that
  session can exist twice.
- **The database is very slow while acquiring an edit claim.** If acquiring that claim waits more than about two
  seconds, the page opens read-only provided its subsequent content read succeeds (a content-read timeout refuses
  the opening instead). If that slow call then completes after the player has quickly
  reopened the same page, the reopened window can lose its claim. In rare cases an item the player takes out of
  it can then exist twice. If an exceptional same-server claim reaches the defensive refusal for another local
  session, its read-only notice also says "being edited on another server"; that notice alone does not prove a second
  server is involved. The ordinary local owner/administrator lock rules prevent this handoff.
- **One server is cut off from a database the other servers still reach, for a full `lock.timeout_seconds`** (or
  the whole server process freezes for that long). Another server takes the page over. The cut-off server's window
  turns read-only when its first renewal fails, and the items put in are given back once the database answers.
  Items taken out between its last save and the moment it turned read-only can exist twice; that is at most
  about half `lock.timeout_seconds` after the cut.
- **Normal stop during a deposit.** If the console says “Automatic recovery pending”, keep the module's
  `pending-deposits/` folder, the `store:identity` row and the save receipts in `remote_bag_claims`.
  Restart with the original SQLite or MySQL database. A fallback or different database leaves recovery pending.
  A committed deposit stays in the bag. If recovery proves a rollback, the original server returns the
  items when the player is online there. Shutdown can take about 13 seconds if storage does not respond.
  **Do not reimburse a pending deposit manually**, even if a player joins before the database responds.
  A file ending in `.yml.delivering` is no longer pending: see
  [Items whose return was cut short](#items-whose-return-was-cut-short--归还中断的物品).
- **Crash or recovery file write failure.** A crash can lose an unsaved deposit or leave a withdrawal in both
  inventories. “Could not save the recovery file” means the module could not queue automatic recovery for that
  deposit. The database write may still have committed. Check the original database before taking action.
- **Confirmed refunds for offline players.** The module stores these separately in `remote_bag_refunds`.
  They survive a normal restart when storage is available. Players receive them on their next join to a
  server using that database. If the refund arrives after the join check, the server checks again about
  every ten seconds while the player is online. JSON storage belongs to one server.
  After a lost response, the server checks its unique claim token before handing over items. If the
  player disconnects or the server stops normally before delivery, the server releases the unpaid refund
  for collection. A `closed:<token>` row prevents further collection. After delivery, the server clears
  the item data and marks the row `paid`. If cleanup fails, it retries once and logs the outcome.
  A closed row can retain item data if both attempts fail. Do not reimburse again because of a cleanup
  warning. Keep both closed and paid IDs so a delayed retry cannot issue the same refund again. If the database is
  unavailable during release or the server crashes during delivery, check the inventory and return logs
  before intervening. A claim token alone does not prove that inventory delivery finished. See
  [Items whose return was cut short](#items-whose-return-was-cut-short--归还中断的物品).
- **A protection plugin can cancel a refund drop.** If returned items do not fit in the player's inventory and a
  third-party plugin cancels their `ItemSpawnEvent`, they may be lost; UltiRemoteBag does not bypass that protection
  (see also [UltiTools-Reborn#1215](https://github.com/UltiKits/UltiTools-Reborn/issues/1215)).
- **A JDBC driver call that never returns can outlive module unload.** Giving up on the call or stopping the module
  does not forcibly stop the driver. Its daemon storage thread can keep the old module's classloader in memory until
  the call returns, even if the module is loaded again. Keep the framework's `mysql.socketTimeout` above `0`;
  if stuck calls accumulate across unloads, restore database connectivity and restart the server rather than repeatedly
  unload and load the module.
- **Bag-list reads remain synchronous.** The content page's read is bounded, but listing a player's pages (including
  the existence check before `/bag <page>` or `/bag see`) still reads synchronously; a slow list query can block the
  main thread before the content window is opened. Refresh has no cooldown and each attempt may wait up to the
  content-read deadline. Keep the database responsive and `mysql.socketTimeout` above `0`. A failed read is not evidence
  that the stored page is empty; do not delete or replace its stored data to work around an outage.
- **Another server's stale edit claim is not cleared at startup.** After a crash, a page may say "This bag page is
  being edited on another server; it is open in read-only mode" even though that server has stopped. Startup does
  not delete that claim: normal takeover still requires observing its unchanged counter for a full
  `lock.timeout_seconds`. Prefer waiting for that normal takeover. There is no in-game claim-cleanup command:
  `/bag clear` clears items and `/bag delete` deletes a bag page, not a stale claim. If manual clearing is necessary,
  first confirm the server that held this claim is stopped and will not resume the old editing session (`holder_run`
  is a generated run UUID, not a hostname; if you cannot identify the holder, stop every database-sharing server). Pause all
  servers sharing the database and back it up. Inspect `remote_bag_claims` for the exact page id `<owner UUID>:<page>`
  (`RemoteBagEditClaim#idOf`), verify its `holder_run` and `holder_token`, then delete only that matching row:
  `DELETE FROM remote_bag_claims WHERE id='<owner UUID>:<page>' AND holder_run='<confirmed stopped run>' AND holder_token='<verified token>';`.
  Do not delete `remote_bags` or sweep the claims table. Save receipts use session-token ids in that same table,
  not page ids; they are a separate class of record and are not covered by this manual edit-claim procedure.
- **Crash-left save receipts are retained.** Receipt rows in `remote_bag_claims` can remain after a process crashes.
  Startup does not sweep them: a live server may still need a receipt to decide an uncertain save after another server
  took the page over. Do not delete these internal rows while any server sharing the database may still need them.
- **A purchase races with page creation on another server** (UltiKits/UltiRemoteBag#55, #81). If an administrator
  on another server sharing the database creates the same player's next page after the purchase reads their pages
  but before it creates the new page, the purchase creates no page and refunds the price with one deposit; the
  player is told, and the console logs a warning. The page the other server created is not overwritten. If the
  economy plugin refuses or fails that refund, it is not retried: the player is told to contact an administrator,
  and the console logs an error naming the player, page and amount — refund it through your economy provider's
  administrative commands. A storage error while creating the page is not refunded, because whether the page was
  written is unknown; check the player's stored pages and balance.
- **Older MySQL tables.** Since 5.1.3, pages with emoji and other four-byte characters also save on tables created by
  UltiTools-API 7.7.1 or earlier. The page limit counts the bytes of the stored YAML, including character escapes.
  Update all servers that share a database together and do not roll back to an earlier version.
- **On MySQL a bag page may have 65,535 bytes.** That is what the `contents` column of `remote_bags` holds. A change that
  would make a page longer is refused, and the items stay where they were; the player is told to use another page. Books
  with a lot of writing take the most room. With SQLite and JSON the module sets no limit, and a stored page of any length
  can be opened again. If you made the column larger yourself, the module finds out at the next start and sets no limit of
  its own.
- **A hopper can collect items given back on the ground.** What does not fit in the player's inventory drops at their feet
  and only that player can pick it up; mobs cannot while the server runs. The server does not save the setting for mobs,
  so after a restart a mob can pick up an item that is still there.
- **Two small technical notes.** On MySQL, comparing a page's stored contents follows the column's collation, which
  ignores letter case. On the JSON backend, which belongs to one server, the claim check and the page write are
  not one transaction; with one server that changes nothing.
- **Manual reimbursement after an outage or crash.** Wait for automatic recovery to finish. Check the
  original bag page, pending files, refund record, return logs and player inventory. Refunds marked `due`
  or `due:<version>` can still be delivered automatically. Only replace items confirmed missing with no
  automatic return outstanding.
- **Moving an item between two slots on the same page performs two consecutive writes**: Picking an item up triggers an immediate save before placing it into another slot starts a second save, so clicking the second slot before the first write finishes temporarily blocks the move with a saving-in-progress notice while items stay conserved; pause briefly and click again, and note that if a single-click cursor or hotbar swap is refused by the database, only the added items are returned while items already taken out stay in the player's inventory.
- **Player inventory saves and the bag database are not one transaction**: Updating a player's own inventory files and writing to the bag database occur in separate storage systems, so abruptly killing or crashing the server between an item move (or return) and either side flushing to disk can leave one side saved without the other while normal operation and clean shutdowns conserve every item; always stop the server cleanly and check both inventory and bag records after a crash.
- **A power loss can undo the last SQLite saves**: With the framework's default `sqlite.synchronous: NORMAL`, a save survives a crash of the server process, but a power loss or operating system crash can undo the last commits, so an item just taken out or put in can exist twice or be lost. Set `sqlite.synchronous: FULL` in `plugins/UltiTools/config.yml` and restart to have every save written to disk before it is reported as saved.
- **An item on the cursor cannot be dropped by clicking outside a bag page opened for editing**: The framework refuses that click and the item stays on the cursor, even after the page has turned read-only while open. Put the item into a slot of your own inventory, or close the page first. A page that was read-only when it opened is not affected.
- **Third-party plugins cancelling inventory clicks leave a temporary copy on screen**: When another plugin cancels or intercepts clicks or drags in an open bag GUI, unapproved moves never write to storage and items stay conserved, though the client window can briefly display an out-of-sync copy until clicking **Refresh** or closing and reopening reloads the page; exempt bag GUIs from plugins that cancel or rewrite chest interactions.
- **Concurrent `/bag save` on a refused write can skip the error sound**: In the rare race where `/bag save` reports a refusal just ahead of the open window's handler, the player still receives one red save-failed chat message and any added items are still returned safely without the configured error sound playing; items remain fully conserved and no manual fix is required.
- **Normal close after an earlier storage timeout can still emit a saved message**: When a write first times out or hits a background renewal error (turning the window read-only) and its retry finishes right before or during a normal window close without clicking **Save**, the player may receive a green "Bag saved!" chat notice on close while all items remain safely saved and conserved; players and operators can treat it as a harmless confirmation.

页面读取超时：打开内容页时最多等待 `lock.timeout_seconds` 的六分之一（上限两秒）；超时拒绝打开，提示「背包加载失败，请稍后重试。」，释放本次取得的锁与占用。刷新超时则提示「背包刷新失败，当前显示的物品保持不变，此视图现为只读。」，当前窗口与物品不变，不接受物品移动，保存、关闭、退出和停用均不写回该显示；迟到的读取结果被丢弃。补充限制：背包列表及打开前的页面存在性检查仍会同步等待数据库，刷新按钮没有冷却时间。请保持数据库低延迟，且不要把 `mysql.socketTimeout` 设为 0；不要因读取失败而删除或替换背包数据。另一台服务器崩溃遗留的编辑占用不在启动时自动删除，页面可能仍提示另一服务器正在编辑并以只读方式打开；通常应等待观察到计数器不变满一个 `lock.timeout_seconds` 后正常接手。没有游戏内清理占用命令，`/bag clear` 和 `/bag delete` 操作的是物品或背包页。确需手动清理时，先确认占用来源服务器已停止且不会恢复旧会话，暂停共享该库的所有服务器并备份，核对 `remote_bag_claims` 中 id 为 `<所有者 UUID>:<页码>` 的行及其 `holder_run`、`holder_token`，只按上方带三项条件的 DELETE 删除这一行。不要删除 `remote_bags`，不要清空占用表，也不要把会话 token 作 id 的保存回执当成页面编辑占用。模块卸载不能强制结束永不返回的 JDBC 调用，其后台线程可能继续持有旧模块的类加载器；如果反复卸载后出现此类堆积，修复数据库连接后重启服务器，不要反复卸载再加载。崩溃遗留的保存回执不会在启动时清理，因为其他仍在运行的服务器可能需要它来判定保存是否成功，不能仅因页面已被其他服务器接手就删除回执。停用时已经发出的后台释放与其他释放共享最后的等待期限；仍不响应的数据库调用可能让占用保留到正常超时。

多台服务器共享 MySQL 时（UltiKits/UltiRemoteBag#54）：同一背包页同一时间只能在一台服务器上编辑——打开编辑时在数据库表
`remote_bag_claims` 中占用该页；另一台服务器占用期间，本服务器对所有者和管理员都以只读方式打开。单台服务器上的规则不变（所有者优先于
管理员）；跨服务器时先占用者编辑。窗口关闭、玩家退出、模块停止时释放占用；窗口打开期间，服务器在后台任务中每过三分之一
`lock.timeout_seconds` 续期一次（计数器加一），主线程卡顿不会中断续期。过期不依赖时钟：另一台服务器只有在自己的时钟上连续
`lock.timeout_seconds` 看到同一计数器值后才能接手；崩溃服务器的占用在另一台服务器首次看到它的一个超时后被接手。背包页只由它自己的窗口
写入，且仅当存储内容仍是窗口读取时的内容；保存被拒绝时，自上次读取或保存以来放入窗口的物品归还给玩家（放不下的掉落在脚下）；若占用丢失，
窗口立即变为只读并归还这些物品。数据库未响应时：占用和保存的每次数据库调用最多等待 `lock.timeout_seconds` 的六分之一（主线程等待时最多两秒），
放弃等待的调用仍可能稍后完成，其结果仍会被采用；续期失败或未响应时窗口立即变为只读，窗口内容被保留，占用恢复确认后立即保存，不归还物品；
保存失败或未响应时保留占用并继续续期，内容保留在内存中，在后台重试同一条件写入直到成功，期间该页在所有服务器上只读，在本服务器重新打开会显示
保留的内容；只有被数据库拒绝的保存才归还放入的物品（玩家离线时，可在下次加入使用同一数据库的任一服务器时领取）。保留的保存在玩家退出和重新打开后仍然有效；模块停止时
再尝试五秒，无法写入的连同物品记录在日志中；数据库完全不响应时，模块停用最多可能耗时约 13 秒。每次保存都以占用为栅栏：同一个数据库事务先在占用仍属于
本服务器的会话且计数器仍是其最后确认的值时推进计数器，再在页面仍是窗口读取时的内容时写入页面，并记录这次保存已写入；因此在 SQLite 和 MySQL 上，
保存只会在本服务器持有该页占用时生效，无论它多晚执行——另一台服务器接手之后，被耽搁的保存不会写入任何内容；报告了数据库错误的保存是否实际已写入，
从这条记录中读取而不是猜测：重试和占用丢失后的放弃都只在该保存的事务结束后读取（占用行的锁保证这一顺序）；模块停止时，在先锁定占用行的事务中读取，因此会等待仍在数据库上运行的保存（MySQL 的 `socketTimeout` 可能放弃一个随后被数据库提交的保存）。在停止期限内无法判定的存入暂不归还，模块会尝试写入恢复文件。MySQL 读取得不到响应时，框架会在
`plugins/UltiTools/config.yml` 的 `mysql.socketTimeout`（默认 30000 毫秒，修改后需重启）到期后结束这次调用，因此半开连接不会一直等到 TCP keep-alive；使用 TLS 时，关闭连接可能再等一个超时，默认设置下合计约 60 秒；不要设为 0，那会取消限制。连续两次连接失败后，框架会在 `mysql.failFastMillis`（默认 5000 毫秒）内直接拒绝新的连接请求，之后放行一次请求试探数据库是否恢复；模块停止时最后的保存重试也最多五秒，因此恰好在停服时恢复的数据库可能赶不上，这些保存按停服时未能写入的保存处理；设为 0 可关闭这段拒绝时间，此时每次请求最多等待 `mysql.connectionTimeout`；修改后需重启。保存进行中断开的连接还会让该页的占用行在数据库上保持锁定，直到数据库丢弃该会话，期间任何服务器都无法接手该页——结束这种失效会话并释放其锁的是 MySQL 的 `wait_timeout`（默认 28800 秒，即八小时），请将其设为适中的值；`innodb_lock_wait_timeout` 只限制其他服务器每次等待该锁的时长。升级无需迁移。已知限制（均为罕见情况，均会记录日志）。运维建议：让共享数据库保持响应迅速、与每台服务器之间低延迟；不要把 `mysql.socketTimeout` 设为 0，并为 MySQL 设置适中的 `wait_timeout`；共享数据库的所有服务器一起升级；服务器运行时不要手动编辑背包数据表。一、本模块以外的写入者（滚动升级期间仍运行旧版本模块的服务器、写 `remote_bags` 的其他插件、手动编辑数据表）在窗口打开时改动该页：保存被拒绝、放入的物品归还，但该会话中取出的物品可能出现两份。二、取得编辑占用时数据库非常慢：占用调用等待超过约两秒后，只有随后的页面内容读取成功才会只读打开（内容读取超时则拒绝打开）；如果这次缓慢的占用调用在玩家迅速重新打开同一页之后才完成，重新打开的窗口可能失去占用，在罕见情况下玩家从中取出的物品可能出现两份。三、某台服务器与其他服务器仍可访问的数据库断开整整一个 `lock.timeout_seconds`（或整个服务器进程冻结这么久）：另一台服务器接手该页；断开的服务器在第一次续期失败时窗口变为只读，数据库恢复后归还放入的物品，自上次保存到变为只读之间（断开后最多约半个超时）取出的物品可能出现两份。四、正常停服时如日志提示“等待自动恢复”，请保留模块的 `pending-deposits/` 目录、`remote_bag_claims` 中的 `store:identity` 和保存回执，使用原 SQLite 或 MySQL 数据库重启。切换到其他数据库或回退到 JSON 时恢复会暂停。已提交的物品留在背包中，确认未提交的物品在玩家于本服在线时归还。自动恢复完成前请勿手动补发。以 `.yml.delivering` 结尾的文件不再自动处理，见下文“归还中断的物品”。崩溃可能导致未保存的存入丢失或取出物品重复。若提示“无法写入恢复文件”，此次存入无法自动恢复，但仍可能已提交。补发前须核对原数据库、物品栏、待恢复文件和归还日志，确认物品丢失且没有待处理的自动归还。正常停服时，写入或释放退款最多额外等待两秒，总等待时间约 13 秒。
五、已确认的离线退款单独存入 `remote_bag_refunds`。存储可用时，正常重启后仍可在使用同一数据库的任一服务器领取。若退款在登录检查后才写入，服务器约每十秒为在线玩家补查一次。领取操作在后台完成，若数据库响应丢失，服务器会核对本次领取的唯一令牌后再发放。若发放前玩家离线或服务器正常停止，服务器会释放未发放的退款，供再次领取。`closed:<token>` 状态禁止再次领取。发放后，服务器清除物品数据并将记录标记为 `paid`。清理失败时会重试一次并记录结果。若两次清理均失败，已关闭的记录可能保留物品数据。请勿因清理警告再次补偿，请保留已关闭和已领取的记录，以免延迟重试重复退款。释放时数据库不可用或发放期间服务器崩溃时，仅凭领取令牌无法确认玩家是否已收到物品。若停服时无法确认写入或发放报错，手动补偿前请核对背包、退款记录、发放日志和玩家物品栏，处理步骤见下文“归还中断的物品”。`due` 或 `due:<version>` 状态的退款仍可能自动发放。
六、两条技术说明：MySQL 上页面内容的比较遵循列的排序规则（不区分大小写）；JSON 存储只属于一台服务器，其占用检查与页面写入不在同一个事务中，单台服务器上没有影响。
七、SQLite 断电：框架默认 `sqlite.synchronous: NORMAL`，保存在服务器进程崩溃后仍然有效，但断电或操作系统崩溃可能撤销最后几次提交，刚取出或放入的物品可能出现两份或丢失。需要每次保存都先落盘时，在 `plugins/UltiTools/config.yml` 中设置 `sqlite.synchronous: FULL` 并重启。
八、以编辑模式打开的背包页，点击窗口外不能丢出光标上的物品：框架会拒绝这次点击，物品留在光标上；该页打开期间转为只读后仍是如此。请先放回自己的物品栏，或关闭页面后再丢弃。打开时就是只读的页面不受影响。
九、MySQL 上每个背包页最多 65,535 字节，这是 `remote_bags` 表 `contents` 列能存的大小。页面大小按实际存储的 YAML 字节数计算，包含转义字符。让页面超过这个大小的操作会被拒绝，物品留在原处，并提示玩家放到另一页；写了很多字的书最占空间。使用 SQLite 和 JSON 时模块不限制大小，存进去的页再长也能重新打开。如果你自己放宽了这一列，模块在下次启动时会发现，自己不再限制。从 5.1.3 起，UltiTools-API 7.7.1 或更早版本创建的 MySQL 表也能保存含表情符号等四字节字符的背包页。共用同一数据库的服务器请一起更新，更新后不要退回旧版。
十、归还的物品放不进物品栏时掉落在玩家脚下，只有该玩家能捡起，服务器运行期间生物也不能捡起；漏斗仍可收走。服务器不会保存对生物的设置，重启后仍在地上的物品可能被生物捡走。

#### Items whose return was cut short / 归还中断的物品

Once a return is recorded as started, the module does not try it again by itself: a second try could give the player the
same items twice. The record keeps the complete items until they are handed over, so if the server crashes before that,
you can check and settle it. After the hand-over the items are removed from the record. If the server then crashes before
it saves the player's inventory, there is nothing left to restore: hand out what is missing by hand, using the log, which
names only the type and amount of each item. In the log, look for:

- `About to give back to <player> ...: <items>. Record: <record>`: written before anything moves. If no later line about
  this return follows, go by the state of the record, not by this line: the player may have left before the hand-over, or
  another server may have dealt with it.
- `Gave back to <player> ...`: the items were handed over. If the server crashed right after this line, still check the
  inventory, because the server may not have saved it.
- `Delivered bag refund <id> once. Receipt cleanup failed ...`: the items were handed over; only clearing the row failed.
- `Giving items back to <player> ... did not finish: <items>`: written when a return breaks off, and at every start for each
  file that is still there.

The record is either a file, `plugins/UltiTools/pluginConfig/UltiRemoteBag/pending-deposits/<token>.yml.delivering`, or a
row of the table `remote_bag_refunds`. Both hold the complete items, with names and enchantments. A row in state `due` or
`due:<version>` is still returned automatically; leave it alone. A row in state `paid` is settled.

For a `.yml.delivering` file, or a row in state `closed:<token>` that still has `contents`, first look for a
`Gave back to` or `Delivered bag refund` line for this return. If there is one and the server did not crash right after
it, the items were already handed over: follow step 1, even if the player no longer has them, because they may have moved
them elsewhere. Otherwise compare the player's inventory with the items in the log:

1. **The player has the items:** delete the file. Leave a row as it is.
2. **The player has none of them:** stop the server and back up the folder and the database. Rename the file back by
   removing `.delivering`, so that it ends in `.yml`; for a row, run
   `UPDATE remote_bag_refunds SET delivery='due' WHERE id='<id>' AND delivery LIKE 'closed:%';`. Start the server. The
   module gives the items back when the player is online. Do this once, and do not also give the items by hand.
   With JSON storage, start the server once after the crash and stop it normally before you edit anything. Then change
   the value of `"delivery"` from `"closed:<token>"` to `"due"` in
   `plugins/UltiTools/data/UltiRemoteBag/remote_bag_refunds/<id>.json` instead of running the SQL statement.
3. **The player has some of them:** give the missing ones by hand, then delete the file or leave the row as it is.

归还一旦记录为已开始，模块就不会自行重试，因为再试一次可能让玩家得到两份。物品发放之前，记录中会保留完整的物品；服务器在此之前崩溃时，
您可以核对并处理。发放之后，记录中的物品会被清除。如果服务器随后在保存玩家物品栏之前崩溃，就没有记录可以恢复，只能根据日志手动补发缺少的物品，
而日志只写明每种物品的类型和数量。请在日志中查找：

- `即将把放入 … 但未存储的物品归还给 <player>：<items>。记录：<record>`：在移动任何物品之前写出。如果后面没有关于这次归还的其他日志，
  请以记录的状态为准，不要只看这一行：玩家可能在发放前离开，也可能已由另一台服务器处理。
- `已将放入 … 但未存储的物品归还给 <player>`：物品已发放。如果服务器在这一行之后马上崩溃，仍请核对物品栏，因为服务器可能还没有保存玩家数据。
- `Delivered bag refund <id> once. Receipt cleanup failed ...`（此行只有英文）：物品已发放，只是清理该行失败。
- `向 <player> 归还 … 的物品时未能完成：<items>`：归还中断时写出；文件仍在时，每次启动也会写出。

记录是文件 `plugins/UltiTools/pluginConfig/UltiRemoteBag/pending-deposits/<token>.yml.delivering`，或数据表 `remote_bag_refunds`
中的一行，两者都保存完整的物品（包括名称和附魔）。状态为 `due` 或 `due:<version>` 的行仍会自动归还，请不要处理。
状态为 `paid` 的行已经了结。

对于 `.yml.delivering` 文件，或状态为 `closed:<token>` 且 `contents` 仍有内容的行，请先查找这次归还的 `已将放入 …` 或
`Delivered bag refund` 日志。如果有，并且服务器没有紧接着崩溃，说明物品已经发过：即使玩家身上已经没有这些物品，也按第 1 种处理，
因为玩家可能已把物品移到别处。否则，请将玩家物品栏与日志中的物品对照：

1. **玩家已有这些物品：** 删除该文件；数据表中的行保持不变。
2. **玩家一件也没有：** 停止服务器，备份该目录和数据库。把文件名末尾的 `.delivering` 去掉，使其以 `.yml` 结尾；如果是数据表中的行，执行
   `UPDATE remote_bag_refunds SET delivery='due' WHERE id='<id>' AND delivery LIKE 'closed:%';`。启动服务器后，模块会在玩家在线时归还。
   只做一次，并且不要再手动补发。
   使用 JSON 存储时，请在崩溃后先启动一次服务器并正常停止，再修改文件：不执行 SQL，而是在
   `plugins/UltiTools/data/UltiRemoteBag/remote_bag_refunds/<id>.json` 中把 `"delivery"` 的值从 `"closed:<token>"` 改为 `"due"`。
3. **玩家只有一部分：** 手动补发缺少的物品，然后删除该文件；数据表中的行保持不变。

## 🔧 开发者 API

### 获取服务实例

```java
// 通过 IoC 容器获取服务
RemoteBagService bagService = plugin.getBeanRegistry().getBean(RemoteBagService.class);
BagLockService lockService = plugin.getBeanRegistry().getBean(BagLockService.class);
```

### 操作背包数据

```java
// 加载背包
bagService.loadBagIfNeeded(playerUuid);

// 获取背包页列表
List<Integer> pages = bagService.getPlayerBagPages(playerUuid);

// 获取背包内容（只读缓存，用于显示）
ItemStack[] contents = bagService.getBagPage(playerUuid, pageNum);

// 读取一页（从数据库）并保存修改：仅当存储的内容仍是读取时的内容才写入，否则返回 null
// Read one page from the database and save a change to it: written only if the stored page is
// still what was read; otherwise nothing is written and null comes back (UltiKits/UltiRemoteBag#54)
RemoteBagService.PageRead read = bagService.readPage(playerUuid, pageNum);
RemoteBagService.PageRead written = bagService.savePage(playerUuid, pageNum, newContents, read);
```

缓存只读，从不写回数据库；`setBagPage`、`saveBag`、`saveAllBags` 已移除（UltiKits/UltiRemoteBag#54）。
The cache is read-only and never written back; `setBagPage`, `saveBag` and `saveAllBags` were removed
(UltiKits/UltiRemoteBag#54).

### 锁定操作

```java
// 所有者打开背包
BagOpenResult result = lockService.ownerOpen(ownerUuid, pageNum, player);

// 管理员打开背包
BagOpenResult result = lockService.adminOpen(ownerUuid, pageNum, admin);

// 检查结果
if (result.isEditMode()) {
    // 编辑模式
} else if (result.isSuccess()) {
    // 只读模式
    AccessMode mode = result.getAccessMode();
} else {
    // 被阻止
    String message = result.getMessage();
}

// 释放锁
lockService.release(ownerUuid, pageNum, holderUuid);

// 玩家退出时释放所有锁
lockService.releaseAll(playerUuid);
```

### 打开 GUI

```java
// 打开主页
new RemoteBagMainGUI(player, bagService, lockService, config).open();

// 打开内容页
new RemoteBagContentGUI(player, ownerUuid, pageNum, 
    bagService, lockService, config, accessMode).open();
```

## 📊 数据存储

背包数据支持三种存储方式（由 UltiTools-API 配置）：

| 存储方式 | 特点 |
|---------|------|
| **JSON** | 文件存储，人类可读，适合小型服务器 |
| **SQLite** | 本地数据库，良好性能，推荐默认选项 |
| **MySQL** | 远程数据库，适合大型服务器和跨服同步 |

### 数据表结构

| Table / 数据表 | Contents / 内容 |
|---|---|
| `remote_bags` | One row per bag page with its items. 每页背包一行，保存其中的物品。 |
| `remote_bag_claims` | Which server is editing a page, and which saves were written. 哪台服务器正在编辑某页，以及哪些保存已写入。 |
| `remote_bag_refunds` | Items owed to players. 欠玩家的物品。 |

## 🌍 多语言

支持的语言：
- 🇨🇳 简体中文 (zh)
- 🇺🇸 English (en)

自定义翻译时，只把要覆盖的条目写入 `plugins/UltiTools/pluginConfig/UltiRemoteBag/messages/<语言>.yml`，例如 `zh.yml`。使用 UTF-8 编码，保留模块[内置翻译](src/main/resources/messages/zh.yml)中的完整键名和占位符。保存后执行 `/ul reload UltiRemoteBag`。

框架只读取这些文件，不会写入或覆盖它们。旧版 6.x 的翻译不会自动迁移，请按当前键名和 MiniMessage 语法重新填写需要的条目。

## 📝 更新日志

### v5.1.3 (2027-01-02)

- 由 UltiTools-API 7.7.1 或更早版本创建的 MySQL 表，现在也能保存含表情符号等四字节字符的背包页，无需转换表的字符集。共用同一数据库的服务器请一起更新，更新后不要退回旧版。
- Bag pages with emoji or other four-byte characters now save on MySQL tables created by UltiTools-API 7.7.1 or earlier. No table conversion is needed. Update all servers that share a database together and do not roll back to an earlier version.

### v5.1.2 (2027-01-02)

- `/bag list <玩家>` 每页的统计和 `/bag help` 全文现在按执行命令的玩家的语言显示。
- Each page’s counts in `/bag list <player>` and all of `/bag help` now use the sender’s language.

### v5.1.1 (2027-01-01)

- 无材质包时，背包列表会缩短购买按钮和过长的用量文字。悬停可查看完整说明和价格。
- Without the pack, the bag list shortens purchase labels and oversized usage counts. Hover for the full description and price.

### v5.1.0 (2027-01-01)

- 背包底栏的「关闭」移至左起第三格，「保存」移至最右侧。背包默认标题改用深色。详见[更新日志](CHANGELOG.md#510---2027-01-01)。
- On the bottom row of each bag, Close is now third from the left and Save is at the far right. Default bag titles use darker colors. See the [release notes](CHANGELOG.md#510---2027-01-01).

### v5.0.0 (2026-12-31)

- 需要 UltiTools-API 7.15.0 或更高版本。背包列表改用对话框，购买新页前需核对页码、价格和余额并确认。物品仍在箱子里存取。详见[更新日志](CHANGELOG.md#500---2026-12-31)。
- Requires UltiTools-API 7.15.0 or later. The bag list now opens in a dialog. Confirm the page number, price and balance before buying a new page. You still store and retrieve items in a chest. See the [release notes](CHANGELOG.md#500---2026-12-31).

### v4.0.3 (2026-12-26)

- 背包页的数据超过数据库能存的大小时，这次操作会被拒绝，物品留在原处。A change that would make a bag page longer than the
  database can store is refused, and the items stay where they were.
- 归还时掉落的物品只有本人能捡起。Items given back on the ground are reserved for their player.
- 存进去以后打不开的很长的背包页现在可以重新打开。A very long bag page that was stored but no longer opened can be
  opened again.
- 完整内容见 [CHANGELOG.md](CHANGELOG.md)。See [CHANGELOG.md](CHANGELOG.md).

### v4.0.2 (2026-12-25)

- 玩家关闭背包页时重新播放一次关闭音效；完整内容见 [CHANGELOG.md](CHANGELOG.md)。The close sound plays again, once,
  when a player closes a bag page. See [CHANGELOG.md](CHANGELOG.md).

### v4.0.1 (2026-12-25)

- 修正背包页价格、旧音效名称，以及归还物品途中崩溃时的记录；完整内容见 [CHANGELOG.md](CHANGELOG.md)。Fixes bag page
  prices, old sound names and the record kept when a crash interrupts a return. See [CHANGELOG.md](CHANGELOG.md).

### v4.0.0 (2026-12-24)

- 需要 UltiTools-API 7.8.0 或更高版本；完整内容见 [CHANGELOG.md](CHANGELOG.md)。Requires UltiTools-API 7.8.0 or later. See
  [CHANGELOG.md](CHANGELOG.md) for everything in this version.

### v3.0.0 (2026-12-07)

- 需要 UltiTools-API 7.1.0 或更高版本（`api-version: 710`）
- 购买背包页时若另一台服务器同时创建了该页，自动退还已扣的钱并告知玩家；退款失败只记录给服主（#81）
- 非“刷新”按钮触发的界面重绘读取超时时，改用“界面未能重新绘制”的提示（#82）

### v1.0.0 (2026-02-15)

- 🎉 初始版本发布

#### 功能

- ✨ 背包锁定机制 - 所有者优先，管理员只读模式
- ✨ 管理员命令 - see, create, delete, clear, list
- ✨ 音效系统 - 可配置的操作音效
- ✨ 经济集成 - Vault 支持，价格递增公式
- ✨ GUI - 使用 BasePaginationPage 框架
- ✨ 物品统计 - 显示物品数量和槽位占用
- 🔧 服务层分离，数据缓存
- 🐛 并发访问保护；玩家退出时释放其持有的锁

## ❓ FAQ

**Q: 如何增加玩家可用的背包页数？**
> 开启 `permission_based_pages` 时，给已有 `ultibag.use` 的玩家授予相应页数权限（如 `ultibag.pages.3`），并确保 `max_pages` 不低于该页数。
> 关闭时，所有有权使用背包的玩家都以 `max_pages` 为上限。

**Q: Why does a player's own bag window still offer page 1 after an administrator deletes only page 1? / 管理员只删除了第 1 页后，玩家自己的背包窗口为什么仍然显示第 1 页？**
> By design (UltiKits/UltiRemoteBag#47). A player's own window always offers page 1, whether or not anything is stored on it, because page 1 is every player's default page; deleting a page removes its stored row and items, not the player's right to open page 1. The next page a player adds is always numbered one past their highest page, so after pages 1 and 3 the next one is page 4 (UltiKits/UltiRemoteBag#46).
> 这是设计如此（UltiKits/UltiRemoteBag#47）：玩家自己的窗口始终提供第 1 页，无论其中是否有存储内容，因为第 1 页是所有玩家的默认页；删除背包页只会删除该页的存储记录和物品，不会取消玩家打开第 1 页的权利。玩家新增的下一页页码始终是其最高页的下一页，因此只剩第 1、3 页时，下一页是第 4 页（UltiKits/UltiRemoteBag#46）。

**Q: 管理员查看背包时为什么是只读的？**
> 当背包所有者正在使用时，管理员会自动进入只读模式。等所有者关闭后，点击刷新按钮即可切换为编辑模式。

**Q: 数据存储在哪里？**
> 取决于 UltiTools-API 的配置。默认使用 SQLite，数据库文件是 `plugins/UltiTools/sqliteDB/UltiRemoteBag.db`。

**Q: How do I back up players' bags? / 如何备份玩家背包数据？**

> Stop the server normally first; with MySQL, stop every server that shares the database. While a server runs, the
> newest changes may not be in the files or the database yet. Then copy the folder
> `plugins/UltiTools/pluginConfig/UltiRemoteBag/`, which holds the settings and `pending-deposits/` with items owed to
> players, together with the data. Copy this folder on every server: each server keeps its own, and it is not in the
> shared database.
>
> - SQLite: `plugins/UltiTools/sqliteDB/UltiRemoteBag.db`, and `UltiRemoteBag.db-wal` beside it if it is still there
> - MySQL: the tables `remote_bags`, `remote_bag_claims` and `remote_bag_refunds`
> - JSON: the folder `plugins/UltiTools/data/UltiRemoteBag/`
>
> 请先正常停止服务器；使用 MySQL 时，请停止共用数据库的全部服务器。服务器运行时，最新的改动可能还没有写进文件或数据库。然后复制目录
> `plugins/UltiTools/pluginConfig/UltiRemoteBag/`（其中有设置，以及存放欠玩家物品的 `pending-deposits/`），并一起备份数据。
> 每台服务器都要复制这个目录：各服务器的目录是各自独立的，不在共用数据库里。
>
> - SQLite：`plugins/UltiTools/sqliteDB/UltiRemoteBag.db`；如果旁边还有 `UltiRemoteBag.db-wal`，也一起复制
> - MySQL：数据表 `remote_bags`、`remote_bag_claims` 和 `remote_bag_refunds`
> - JSON：目录 `plugins/UltiTools/data/UltiRemoteBag/`

## 🤝 贡献

欢迎提交 Issue 和 Pull Request！

- GitHub: [UltiKits/UltiTools-Reborn](https://github.com/UltiKits/UltiTools-Reborn)
- 问题反馈: [Issues](https://github.com/UltiKits/UltiTools-Reborn/issues)

## 📄 许可证

本项目采用 [MIT License](LICENSE) 开源协议。

---

**Made with ❤️ by UltiKits Team**

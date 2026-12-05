# 6.x sample pages for the legacy read-back gate (UltiKits/UltiRemoteBag#18 migration)

Generated ONCE offline — never by the 7.x build. Every value below is what the generation run printed.

* Server: Paper `1.21.11 build 132` (`paper-1.21.11-132.jar`, sha256 `5ffef465eeeb5f2a3c23a24419d97c51afd7dbb4923ff42df9a3f58bba1ccfba`), Java `21`, headless, `online-mode=false`.
* Framework: published `UltiTools-API-6.4.0.jar` (sha256 `90f87035dd08e8173695d0a8ff578e7d1249e3bacb485a2bd4420dc15b10f775`).
* Module: published `UltiRemoteBag-2.1.0.jar` (sha256 `bd52b116ddfb1deb538ee7092eca0221e1f7b0664de2b17085db9ca65b013966`).
* Writer: `LegacyFixtureWriter` (external one-shot probe plugin, kept in the local verification archive). On the Paper main thread it fetched the ACTUALLY LOADED UltiRemoteBag `RemoteBagService` bean through the 6.x framework registry and called `readPage` then `savePage` for each page — the stored YAML is the old module's own serialisation, not written by 7.x.
* Owner UUID is synthetic: `6c6c0000-0000-4000-8000-000000002100`; pages 1 and 2; no real player was involved.
* Rows exported with SQLite `writefile` (exact stored bytes): `page1.contents.raw` sha256 `a766b0848379d61382cd5e241ecad9e1eefa83b059c982d8f787bea517088032`, `page2.contents.raw` sha256 `41aa008d2bc3013a824197f0b32ab67be19351993e9476a825fbbc775019402e`.

Page 1 items (slot: content): 0 diamond×5 (coloured custom name, two differently styled lore lines, HIDE_ATTRIBUTES, PDC string `minecraft:fixture-page`); 12 damaged iron sword (damage 120, `minecraft:unbreaking` 3); 44 gold ingot×3 (PDC integer `minecraft:fixture-number`); 45 emerald with an explicit `enchantment_glint_override: 1b`; 53 cyan shulker box (PDC string `minecraft:fixture-marker`).
Page 2 items (sparse): 0 diamond×1 (`minecraft:fixture-page` = page-two); 27 oak sign×8 with an explicit `max_stack_size: 3` component; 53 diamond×64.

Corrupt variants are ONE mutation each of `page1.contents.raw` (the pristine sample stays untouched):
* `corrupt-unreadable` — the `items:` mapping line becomes an unclosed flow sequence (whole page undecodable);
* `corrupt-badvalue` — slot 0's `id` names a nonexistent item (that slot unreadable, page readable);
* `corrupt-negativeindex` — slot 0's key becomes `-1` (an index that is not an index);
* `corrupt-outofrangeindex` — slot 53's key becomes `99` (outside the 0–53 contract).

Generation console log and the writer source are kept in the local verification archive (not part of the module repository).

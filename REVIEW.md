# Review precedents

- With insufficient funds, the panel locks the offer until the list refreshes. The plain dialog preserves its selectable offer. Both paths rely on the same server-side payment check before granting a paid page (#136).
- Keep `<page>` in custom purchase labels. If it is omitted, unrelated digits such as 27 in “Buy 27 slots” can be mistaken for page 2. The confirmation still shows the actual page (#146).

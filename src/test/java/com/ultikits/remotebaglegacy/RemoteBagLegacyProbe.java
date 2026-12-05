package com.ultikits.remotebaglegacy;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Same-JVM console probe for the 6.x read-back gate (UltiKits/UltiRemoteBag#18 migration).
 *
 * <p>Loads the byte-exact {@code contents} of pages generated offline by the published UltiRemoteBag
 * 2.1.0 on Paper 1.21.11 (see {@code src/test/resources/legacy/FIXTURE.md}) into this server's SQLite
 * store, then drives the ACTUALLY LOADED 7.x module's own {@code RemoteBagService} through the
 * framework registry -- by reflection, because the module's classes live in the framework's module
 * classloader, not in this plugin's. Every check ends in a console line; a failed check throws with a
 * message naming the clause, so the server log carries the evidence and {@code assertNoErrors()} fails
 * the IT.
 */
public final class RemoteBagLegacyProbe extends JavaPlugin implements CommandExecutor {

    /** The synthetic owner the 6.x writer used. */
    static final UUID OWNER = UUID.fromString("6c6c0000-0000-4000-8000-000000002100");

    @Override
    public void onEnable() {
        if (getCommand("legacyfixture") != null) {
            getCommand("legacyfixture").setExecutor(this);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        try {
            if (args.length == 1 && args[0].equals("load")) {
                loadFixturePages();
                sender.sendMessage("LEGACY_LOAD_OK");
            } else if (args.length == 1 && args[0].equals("verify")) {
                verifyFixturePages();
                sender.sendMessage("LEGACY_VERIFY_OK");
            } else if (args.length == 1 && args[0].equals("save")) {
                conditionalSaveThenReread();
                sender.sendMessage("LEGACY_SAVE_OK");
            } else if (args.length == 1 && args[0].equals("corrupt")) {
                corruptVariants();
                sender.sendMessage("LEGACY_CORRUPT_OK");
            } else if (args.length == 1 && args[0].equals("earlyair")) {
                earlyAirCompatibility();
                sender.sendMessage("LEGACY_EARLY_AIR_OK");
            } else if (args.length == 1 && args[0].equals("mysqlcheck")) {
                verifyMysqlTransactionsAndClaims();
                sender.sendMessage("LEGACY_MYSQL_CHECK_OK");
            } else {
                sender.sendMessage("LEGACY_USAGE load|verify|save|corrupt|earlyair|mysqlcheck");
            }
        } catch (Throwable failure) {
            Throwable detail = failure;
            while (detail.getCause() != null) {
                detail = detail.getCause();
            }
            getLogger().severe("LEGACY_PROBE_FAILED: " + detail + " " + detail.getMessage());
            sender.sendMessage("LEGACY_PROBE_FAILED: " + detail.getMessage());
        }
        return true;
    }

    // ==================== the store ====================

    private Connection store() throws Exception {
        Plugin framework = Bukkit.getPluginManager().getPlugin("UltiTools");
        Object dataStore = invoke(framework, "getDataStore");
        String storeType = String.valueOf(invoke(dataStore, "getStoreType"));
        if ("mysql".equalsIgnoreCase(storeType)) {
            Class<?> scopeType = framework.getClass().getClassLoader()
                    .loadClass("com.ultikits.ultitools.manager.DataScope");
            javax.sql.DataSource ds = (javax.sql.DataSource) invokeWith(
                    dataStore, "getDataSource", new Class<?>[] {scopeType}, new Object[] {null});
            return ds.getConnection();
        }
        java.io.File db = new java.io.File(framework.getDataFolder(), "sqliteDB/UltiRemoteBag.db");
        return DriverManager.getConnection("jdbc:sqlite:" + db.getAbsolutePath());
    }

    private static String rawContents(Connection store, int page) throws Exception {
        try (PreparedStatement find = store.prepareStatement(
                "SELECT contents FROM remote_bags WHERE player_uuid = ? AND page_number = ?")) {
            find.setString(1, OWNER.toString());
            find.setInt(2, page);
            try (ResultSet rows = find.executeQuery()) {
                return rows.next() ? rows.getString(1) : null;
            }
        }
    }

    private void loadFixturePages() throws Exception {
        try (Connection store = store()) {
            insertPage(store, 1, resource("legacy/page1.contents.raw"), System.currentTimeMillis());
            insertPage(store, 2, resource("legacy/page2.contents.raw"), System.currentTimeMillis());
        }
    }

    private static void insertPage(Connection store, int page, String contents, long now) throws Exception {
        try (PreparedStatement del = store.prepareStatement(
                "DELETE FROM remote_bags WHERE player_uuid = ? AND page_number = ?")) {
            del.setString(1, OWNER.toString());
            del.setInt(2, page);
            del.executeUpdate();
        }
        try (PreparedStatement put = store.prepareStatement(
                "INSERT INTO remote_bags (player_uuid, page_number, contents, last_updated, id) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            put.setString(1, OWNER.toString());
            put.setInt(2, page);
            put.setString(3, contents);
            put.setLong(4, now);
            put.setString(5, java.util.UUID.randomUUID().toString()); // the 6.x ORM always wrote an id
            put.executeUpdate();
        }
    }

    private String resource(String path) throws Exception {
        try (InputStream in = RemoteBagLegacyProbe.class.getResourceAsStream("/" + path)) {
            if (in == null) {
                throw new IllegalStateException("fixture resource missing from the probe jar: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    // ==================== the module's service ====================

    private Object moduleBean(String className) throws Exception {
        Plugin framework = Bukkit.getPluginManager().getPlugin("UltiTools");
        Object registry = invoke(framework, "getPluginManager");
        Object module = null;
        for (Object candidate : (java.util.List<?>) invoke(registry, "getPluginList")) {
            if ("UltiRemoteBag".equals(invoke(candidate, "getPluginName").toString())) {
                module = candidate;
            }
        }
        if (module == null) {
            throw new IllegalStateException("the UltiRemoteBag module is not loaded");
        }
        Object context = invoke(module, "getContext");
        Class<?> beanType = module.getClass().getClassLoader().loadClass(className);
        Object bean = context.getClass().getMethod("getBean", Class.class).invoke(context, beanType);
        if (bean == null) {
            throw new IllegalStateException(className + " is not a bean of the loaded module");
        }
        return bean;
    }

    private Object service() throws Exception {
        return moduleBean("com.ultikits.plugins.remotebag.service.RemoteBagService");
    }

    private static Object invoke(Object target, String name) throws Exception {
        return invokeWith(target, name, new Class<?>[0], new Object[0]);
    }

    /** Invokes the named method wherever it sits in the target's class hierarchy (proxies subclass it). */
    private static Object invokeWith(Object target, String name, Class<?>[] params, Object[] args) throws Exception {
        for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Method m = c.getDeclaredMethod(name, params);
                m.setAccessible(true);
                return m.invoke(target, args);
            } catch (NoSuchMethodException ignored) {
                // try the superclass
            }
        }
        throw new NoSuchMethodException(name + " on " + target.getClass().getName());
    }

    private static Method method(Object bean, String name, Class<?>... params) throws Exception {
        return bean.getClass().getMethod(name, params);
    }

    private Object readPage(Object bean, int page) throws Exception {
        return invokeWith(bean, "readPage", new Class<?>[] {UUID.class, int.class}, new Object[] {OWNER, page});
    }

    private static ItemStack[] readItems(Object pageRead) throws Exception {
        return (ItemStack[]) invoke(pageRead, "getItems");
    }

    private static String readStatus(Object pageRead) throws Exception {
        return invoke(pageRead, "getStatus").toString();
    }

    @SuppressWarnings("unchecked")
    private static Set<Integer> readDamaged(Object pageRead) throws Exception {
        return (Set<Integer>) invoke(pageRead, "getDamagedSlots");
    }

    // ==================== the verification ====================

    private void verifyFixturePages() throws Exception {
        Object bean = service();
        try (Connection store = store()) {
            String bytesOneBefore = rawContents(store, 1);
            String bytesTwoBefore = rawContents(store, 2);
            assertThat("page 1 fixture bytes match exact 6.x export", resource("legacy/page1.contents.raw"),
                    bytesOneBefore);
            assertThat("page 2 fixture bytes match exact 6.x export", resource("legacy/page2.contents.raw"),
                    bytesTwoBefore);

            Object pageOne = readPage(bean, 1);
            Object pageTwo = readPage(bean, 2);

            assertThat("page 1 is stored", true, invoke(pageOne, "isStored"));
            assertThat("page 1 reads READY", "READY", readStatus(pageOne));
            assertThat("page 2 reads READY", "READY", readStatus(pageTwo));
            assertThat("page 1 bytes unchanged by reading", bytesOneBefore,
                    rawContents(store, 1));
            assertThat("page 2 bytes unchanged by reading", bytesTwoBefore,
                    rawContents(store, 2));

            ItemStack[] one = readItems(pageOne);
            expectColouredDiamond(one[0], 5, "legacy-fixture:page-one");
            assertThat("slot 12 is an iron sword", Material.IRON_SWORD, one[12].getType());
            Damageable sword = (Damageable) one[12].getItemMeta();
            assertThat("sword damage", 120, sword.getDamage());
            assertThat("sword unbreaking 3", 3, one[12].getEnchantmentLevel(
                    Enchantment.getByKey(NamespacedKey.minecraft("unbreaking"))));
            assertThat("slot 44 gold x3", Material.GOLD_INGOT, one[44].getType());
            assertThat("slot 44 count", 3, one[44].getAmount());
            assertThat("slot 44 PDC int", 424242, pdc(one[44], "fixture-number", PersistentDataType.INTEGER));
            assertThat("slot 45 emerald", Material.EMERALD, one[45].getType());
            assertThat("slot 45 glint override", Boolean.TRUE,
                    one[45].getItemMeta().getEnchantmentGlintOverride());
            assertThat("slot 53 shulker", Material.CYAN_SHULKER_BOX, one[53].getType());
            assertThat("slot 53 PDC string", "legacy-band", pdc(one[53], "fixture-marker", PersistentDataType.STRING));
            assertThat("page 1 holds exactly the five sample items", 5, stored(one));

            ItemStack[] two = readItems(pageTwo);
            expectColouredDiamond(two[0], 1, "legacy-fixture:page-two");
            assertThat("slot 27 oak sign", Material.OAK_SIGN, two[27].getType());
            assertThat("slot 27 count", 8, two[27].getAmount());
            assertThat("slot 27 max_stack_size component", 3, two[27].getItemMeta().getMaxStackSize());
            expectColouredDiamond(two[53], 64, "legacy-fixture:page-two-slot53");
            assertThat("page 2 holds exactly the three sample items", 3, stored(two));
        }
    }

    private void conditionalSaveThenReread() throws Exception {
        Object bean = service();
        Object before = readPage(bean, 1);
        ItemStack[] items = readItems(before);
        items[30] = new ItemStack(Material.OAK_LOG, 7);
        Method save = method(bean, "savePage", UUID.class, int.class, ItemStack[].class, before.getClass());
        Object written = save.invoke(bean, OWNER, 1, items, before);
        assertThat("the conditional save stored", true, invoke(written, "isStored"));
        ItemStack[] after = readItems(readPage(bean, 1));
        assertThat("the saved item is back", Material.OAK_LOG, after[30].getType());
        assertThat("the saved count", 7, after[30].getAmount());
        expectColouredDiamond(after[0], 5, "legacy-fixture:page-one");
        assertThat("slot 45 still glints", Boolean.TRUE, after[45].getItemMeta().getEnchantmentGlintOverride());
        assertThat("the page now holds six items", 6, stored(after));
    }

    private void corruptVariants() throws Exception {
        Object bean = service();
        try (Connection store = store()) {
            insertPage(store, 3, resource("legacy/corrupt-unreadable.contents.raw"), System.currentTimeMillis());
            insertPage(store, 4, resource("legacy/corrupt-badvalue.contents.raw"), System.currentTimeMillis());
            insertPage(store, 5, resource("legacy/corrupt-negativeindex.contents.raw"), System.currentTimeMillis());
            insertPage(store, 6, resource("legacy/corrupt-outofrangeindex.contents.raw"), System.currentTimeMillis());
            String[] before = new String[7];
            for (int page = 3; page <= 6; page++) {
                before[page] = rawContents(store, page);
            }

            Object unreadable = readPage(bean, 3);
            assertThat("the broken-YAML page is stored", true, invoke(unreadable, "isStored"));
            assertThat("the broken-YAML page is UNREADABLE", "UNREADABLE", readStatus(unreadable));
            assertThat("the broken-YAML page is not writable", false, invoke(unreadable, "isWritable"));

            Object badValue = readPage(bean, 4);
            assertThat("the bad-value page is DAMAGED_SLOTS", "DAMAGED_SLOTS", readStatus(badValue));
            assertThat("slot 0 is the damaged one", true, readDamaged(badValue).contains(0));
            ItemStack[] four = readItems(badValue);
            assertThat("the bad slot shows empty", null, four[0]);
            assertThat("the good slot 44 survived", Material.GOLD_INGOT, four[44].getType());

            Object negative = readPage(bean, 5);
            assertThat("the negative-index page is DAMAGED_SLOTS", "DAMAGED_SLOTS", readStatus(negative));
            assertThat("the unplaceable key is marked", true, readDamaged(negative).contains(-1));
            ItemStack[] five = readItems(negative);
            assertThat("the negative key stored no slot 0", null, five[0]);
            assertThat("slot 44 is intact on page 5", Material.GOLD_INGOT, five[44].getType());

            Object outOfRange = readPage(bean, 6);
            assertThat("the out-of-range page is DAMAGED_SLOTS", "DAMAGED_SLOTS", readStatus(outOfRange));
            assertThat("the out-of-range key is marked", true, readDamaged(outOfRange).contains(-1));
            ItemStack[] six = readItems(outOfRange);
            assertThat("slot 0 is intact on page 6", Material.DIAMOND, six[0].getType());
            assertThat("key 99 stored no slot 53", null, six[53]);

            for (int page = 3; page <= 6; page++) {
                assertThat("corrupt page " + page + " bytes unchanged by reading", before[page],
                        rawContents(store, page));
            }
        }
    }

    private void earlyAirCompatibility() throws Exception {
        Object bean = service();
        // Exact YAML format written by early 7.x PR builds on Paper 26.3 for empty slots (`minecraft:air`
        // alongside occupied slots): must decode READY with null empty slots and rewrite without air keys.
        StringBuilder bloated = new StringBuilder("items:\n");
        for (int slot = 0; slot < 54; slot++) {
            if (slot == 1 || slot == 2) {
                bloated.append("  '").append(slot).append("':\n")
                        .append("    ==: org.bukkit.inventory.ItemStack\n")
                        .append("    DataVersion: 4671\n")
                        .append("    id: minecraft:diamond\n")
                        .append("    count: 1\n")
                        .append("    schema_version: 1\n");
            } else {
                bloated.append("  '").append(slot).append("':\n")
                        .append("    ==: org.bukkit.inventory.ItemStack\n")
                        .append("    id: minecraft:air\n")
                        .append("    DataVersion: 5023\n")
                        .append("    schema_version: 1\n");
            }
        }
        try (Connection store = store()) {
            insertPage(store, 7, bloated.toString(), System.currentTimeMillis());

            Object read = readPage(bean, 7);
            assertThat("early-7.x air page reads READY", "READY", readStatus(read));
            assertThat("early-7.x air page has zero damaged slots", 0, readDamaged(read).size());
            ItemStack[] items = readItems(read);
            assertThat("slot 0 empty -> null", null, items[0]);
            assertThat("slot 3 empty -> null", null, items[3]);
            assertThat("slot 1 diamond", Material.DIAMOND, items[1].getType());
            assertThat("slot 2 diamond", Material.DIAMOND, items[2].getType());
            assertThat("early-7.x air page counts two items", 2, stored(items));

            items[5] = new ItemStack(Material.EMERALD, 2);
            Method save = method(bean, "savePage", UUID.class, int.class, ItemStack[].class, read.getClass());
            Object written = save.invoke(bean, OWNER, 7, items, read);
            assertThat("conditional save over early-7.x air page succeeds", true,
                    written != null && Boolean.TRUE.equals(invoke(written, "isStored")));

            String rewritten = rawContents(store, 7);
            assertThat("compacted YAML omits air keys", false,
                    rewritten == null || rewritten.toLowerCase(Locale.ROOT).contains("minecraft:air"));
            org.bukkit.configuration.file.YamlConfiguration parsed = new org.bukkit.configuration.file.YamlConfiguration();
            parsed.loadFromString(rewritten);
            assertThat("compacted YAML has exact occupied keys [1, 2, 5]",
                    Set.of("1", "2", "5"), parsed.getConfigurationSection("items").getKeys(false));

            ItemStack[] reread = readItems(readPage(bean, 7));
            assertThat("reread retains all 3 non-empty items", 3, stored(reread));
            assertThat("slot 5 emerald count", 2, reread[5].getAmount());

            // Also verify direct serializePage on Paper 26.3 ItemStack.empty() / AIR emits zero air keys.
            ItemStack[] direct = new ItemStack[54];
            java.util.Arrays.fill(direct, ItemStack.empty());
            direct[1] = new ItemStack(Material.DIAMOND);
            direct[2] = new ItemStack(Material.AIR);
            String serialized = (String) method(bean, "serializePage", ItemStack[].class)
                    .invoke(bean, (Object) direct);
            assertThat("serializePage omits ItemStack.empty() and AIR", false,
                    serialized.toLowerCase(Locale.ROOT).contains("minecraft:air"));
        }
    }

    private void verifyMysqlTransactionsAndClaims() throws Exception {
        Plugin framework = Bukkit.getPluginManager().getPlugin("UltiTools");
        Object dataStore = invoke(framework, "getDataStore");
        assertThat("active store is mysql", "mysql", String.valueOf(invoke(dataStore, "getStoreType")));

        Object bagBean = service();
        Object claimBean = moduleBean("com.ultikits.plugins.remotebag.service.BagEditClaimService");
        String beforePageOne;
        try (Connection store = store()) {
            beforePageOne = rawContents(store, 1);
            assertThat("page 1 exists before mysqlcheck", true, beforePageOne != null && !beforePageOne.isEmpty());
        }

        // Stale conditional write must be refused on MySQL without modifying stored contents.
        Object currentRead = readPage(bagBean, 1);
        Object staleRead = bagBean.getClass()
                .getMethod("storedRead", ItemStack[].class, String.class)
                .invoke(bagBean, new ItemStack[54], "items: {}\n");
        Method writePage = method(bagBean, "writePage",
                UUID.class, int.class, ItemStack[].class, String.class, currentRead.getClass());
        Object staleOutcome = writePage.invoke(bagBean, OWNER, 1, new ItemStack[54], "items: {}\n", staleRead);
        assertThat("stale conditional write refused on MySQL", null, staleOutcome);
        try (Connection store = store()) {
            assertThat("page 1 unchanged after stale refusal", beforePageOne, rawContents(store, 1));
        }

        // Transaction rollback must revert a conditional update in InnoDB.
        IllegalStateException rollbackSignal = new IllegalStateException("mysql-probe-rollback");
        try {
            Method inTx = method(bagBean, "inPageTransaction", java.util.concurrent.Callable.class);
            inTx.invoke(bagBean, (java.util.concurrent.Callable<Void>) () -> {
                String mutated = (String) method(bagBean, "serializePage", ItemStack[].class)
                        .invoke(bagBean, (Object) new ItemStack[54]);
                Object innerWritten = writePage.invoke(bagBean, OWNER, 1, new ItemStack[54], mutated, currentRead);
                assertThat("inside transaction write succeeded", true, innerWritten != null);
                throw rollbackSignal;
            });
            throw new AssertionError("inPageTransaction did not propagate rollback signal");
        } catch (java.lang.reflect.InvocationTargetException wrapped) {
            if (wrapped.getCause() != rollbackSignal) {
                throw wrapped;
            }
        }
        try (Connection store = store()) {
            assertThat("page 1 rolled back cleanly on MySQL", beforePageOne, rawContents(store, 1));
        }

        // Claim + release round-trip on MySQL remote_bag_claims table.
        Method claimMethod = method(claimBean, "claim", UUID.class, int.class, UUID.class);
        Object claimOutcome = claimMethod.invoke(claimBean, OWNER, 1, OWNER);
        assertThat("claim outcome on MySQL", "CLAIMED", claimOutcome.toString());
        try (Connection store = store();
             PreparedStatement q = store.prepareStatement(
                     "SELECT holder_token FROM remote_bag_claims WHERE id = ?")) {
            q.setString(1, OWNER + ":1");
            try (ResultSet rs = q.executeQuery()) {
                assertThat("claim row present in MySQL", true, rs.next());
                String token = rs.getString(1);
                assertThat("claim token non-empty while held", true, token != null && !token.isEmpty());
            }
        }
        method(claimBean, "release", UUID.class, int.class).invoke(claimBean, OWNER, 1);
        try (Connection store = store();
             PreparedStatement q = store.prepareStatement(
                     "SELECT holder_token FROM remote_bag_claims WHERE id = ?")) {
            q.setString(1, OWNER + ":1");
            try (ResultSet rs = q.executeQuery()) {
                assertThat("claim row still present after release", true, rs.next());
                assertThat("claim token empty after release", "", rs.getString(1));
            }
        }
    }

    // ==================== assertions ====================

    private static void expectColouredDiamond(ItemStack item, int amount, String pageTag) {
        assertThat("diamond material", Material.DIAMOND, item.getType());
        assertThat("diamond count", amount, item.getAmount());
        ItemMeta meta = item.getItemMeta();
        String name = meta.getDisplayName();
        assertThat("custom name keeps both words", true,
                name != null && name.contains("Legacy") && name.contains("Fixture"));
        assertThat("custom name keeps both colours (gold and aqua)", true,
                name != null && name.contains("\u00A76") && name.contains("\u00A7b"));
        var lore = meta.getLore();
        assertThat("two lore lines", 2, lore == null ? -1 : lore.size());
        assertThat("first lore line: gray writer text", true,
                lore != null && lore.get(0).contains("2.1.0") && lore.get(0).contains("\u00A77"));
        assertThat("second lore line: dark-purple read-back text", true,
                lore != null && lore.get(1).contains("7.x") && lore.get(1).contains("\u00A75"));
        assertThat("the two lines keep their own colour", true,
                lore != null && lore.get(0).contains("\u00A77") && !lore.get(0).contains("\u00A75")
                        && lore.get(1).contains("\u00A75") && !lore.get(1).contains("\u00A77"));
        assertThat("PDC page tag", pageTag, pdc(item, "fixture-page", PersistentDataType.STRING));
    }

    private static Object pdc(ItemStack item, String key, PersistentDataType<?, ?> type) {
        PersistentDataContainer container = item.getItemMeta().getPersistentDataContainer();
        return container.get(NamespacedKey.minecraft(key), cast(type));
    }

    @SuppressWarnings("unchecked")
    private static <T, A> PersistentDataType<T, A> cast(PersistentDataType<?, ?> type) {
        return (PersistentDataType<T, A>) type;
    }

    private static int stored(ItemStack[] page) {
        int n = 0;
        for (ItemStack item : page) {
            if (item != null) {
                n++;
            }
        }
        return n;
    }

    private static void assertThat(String clause, Object expected, Object actual) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError(clause + ": expected " + expected + " but was [" + actual + "]");
        }
    }
}

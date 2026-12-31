package com.ultikits.plugins.remotebag.i18n;

import com.ultikits.plugins.remotebag.config.RemoteBagConfig;
import com.ultikits.plugins.remotebag.text.BagKeys;
import com.ultikits.ultitools.annotations.ConfigEntry;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Language guard for the 7.x message catalogue: every message this module can show or log is named by a
 * call site, exists in BOTH shipped catalogues, declares the same placeholders in both, and is reached by
 * somebody. It replaces the 6.x guard over {@code lang/<code>.yml} and {@code plugin.i18n(key)}; the
 * catalogue now lives in {@code messages/<code>.yml} and is rendered by the framework's message machinery.
 *
 * <h2>What the module can still get wrong (and this catches)</h2>
 * <ul>
 *   <li>a call site names a message no catalogue holds -- the player would see the key;</li>
 *   <li>a key exists in one language only, or with different placeholders -- the other language renders
 *       the placeholder tag literally;</li>
 *   <li>{@link BagKeys}'s table (generated with the catalogues) disagrees with what the catalogues hold;</li>
 *   <li>a message nobody asks for any more -- an operator edits it and nothing changes;</li>
 *   <li>Chinese in the English catalogue, or a message name that is itself a sentence;</li>
 *   <li>a leftover 6.x text call ({@code plugin.i18n}, {@code Language}), which 7.x no longer has.</li>
 * </ul>
 *
 * <p>What this module does NOT decide: which language a given player gets, how {@code {key}} comments are
 * rendered into a config file, or what the framework does when a catalogue is published twice -- all
 * proved in the framework's own suite.
 */
@DisplayName("Language guard: the message catalogue and its call sites")
class UltiRemoteBagMessageCatalogueTest {

    /** The catalogue languages this module ships. */
    private static final List<String> LANGUAGES = List.of("en", "zh");

    @Test
    void customChestTitlesKeepTheirWordsAndColors() {
        var messages = com.ultikits.plugins.remotebag.testsupport.TestMessages.forCode("en");
        var text = com.ultikits.plugins.remotebag.testsupport.BagTexts.with(messages);
        for (String name : List.of("bag_name", "gui.title.bag_readonly")) {
            messages.override(BagKeys.key(name), "<aqua>Vault <page>");
            var title = messages.render(text.text(name, 7), java.util.Locale.ENGLISH);
            assertThat(title.color()).isEqualTo(net.kyori.adventure.text.format.NamedTextColor.AQUA);
            assertThat(net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                    .serialize(title)).isEqualTo("Vault 7");
        }
    }

    @Test
    void chestTitlesUseDarkInkInBothLanguages() {
        for (String language : LANGUAGES) {
            for (String key : List.of("remotebag.bag_name", "remotebag.gui.title.bag_readonly")) {
                assertThat(CatalogueText.template(language, key)).startsWith("<#243651>").endsWith("<#36465A>#<page>");
            }
        }
    }

    /** A {@code bagText.text/send/log("name", ...)} call site. */
    private static final Pattern CALL_SITE =
            Pattern.compile("bagText\\.(?:text|send|log)\\(\\s*\"([a-z0-9_.]+)\"");
    /** A MiniMessage tag, {@code <player>} or {@code <gold>}; the ones below are not arguments. */
    private static final Pattern PLACEHOLDER = Pattern.compile("<([a-z][a-z0-9_]*)>");
    /** MiniMessage's own tags (colours, formatting, decoration): a template's use of one is not a placeholder. */
    private static final Set<String> MINI_MESSAGE_TAGS = Set.of(
            "black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple", "gold", "gray", "grey",
            "green", "yellow", "dark_gray", "purple", "red", "white", "aqua", "blue", "rainbow", "gradient",
            "bold", "b", "italic", "i", "underlined", "u", "strikethrough", "s", "obfuscated", "obf", "reset", "r",
            "hover", "hover_event", "show_text", "show_item", "show_entity", "show_achievement", "click",
            "click_open_url", "click_run_command", "click_suggest_command", "click_change_page", "click_copy_server",
            "insertion", "font", "keybind", "translatable", "translatable_args", "newline", "new_line", "space",
            "pre", "block", "expanded", "custom_color", "colour");
    /** Leftovers of the 6.x text API, which 7.x does not have. */
    private static final Pattern LEGACY_TEXT_CALL = Pattern.compile("\\.i18n\\(|entities\\.Language\\b");

    /** Catalogue key -> templates, by language. */
    private static Map<String, Map<String, String>> catalogues;
    /** Every message name found in a main-source call site. */
    private static Set<String> referencedNames;
    /** Every source file scanned, for the control assertion. */
    private static List<Path> scanned;

    private static synchronized void scan() throws IOException {
        if (catalogues != null) {
            return;
        }
        catalogues = new LinkedHashMap<>();
        for (String code : LANGUAGES) {
            catalogues.put(code, CatalogueText.entries(code));
        }
        Path root = mainSources();
        referencedNames = new LinkedHashSet<>();
        scanned = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                scanned.add(file);
                String source = Files.readString(file, StandardCharsets.UTF_8);
                Matcher calls = CALL_SITE.matcher(source);
                while (calls.find()) {
                    referencedNames.add(calls.group(1));
                }
            }
        }
    }

    /** The module's main source tree, found from the compiled class like the 6.x guard did. */
    private static Path mainSources() throws IOException {
        String packagePath = "com/ultikits/plugins/remotebag";
        Path classes = Path.of(UltiRemoteBagMessageCatalogueTest.class.getProtectionDomain()
                .getCodeSource().getLocation().getPath());
        Path sourceRoot = classes.resolve("../../src/main/java").normalize();
        if (!Files.isDirectory(sourceRoot.resolve(packagePath))) {
            throw new IllegalStateException("cannot find this module's sources from " + classes);
        }
        return sourceRoot;
    }

    // ==================== controls: the guard can fail ====================

    @Test
    @DisplayName("control: the scan reached this module's sources and both catalogues")
    void scanCoveredSourcesAndCatalogues() throws Exception {
        scan();
        assertThat(scanned).as("main source files scanned").hasSizeGreaterThanOrEqualTo(20);
        assertThat(referencedNames).as("message names found in call sites").hasSizeGreaterThan(50);
        for (String code : LANGUAGES) {
            assertThat(catalogues.get(code)).as("messages/%s.yml keys", code).isNotEmpty();
        }
        // BagKeys is generated with the catalogues: if the scan found nothing the guard below is vacuous.
        assertThat(BagKeys.key("bag_not_exist")).as("the generated key table is loaded").isNotBlank();
    }

    @Test
    @DisplayName("control: a name the catalogues do not hold is reported by name (the guard is not vacuous)")
    void aMissingKeyIsCaught() throws Exception {
        scan();
        Map<String, String> en = catalogues.get("en");
        String missing = "remotebag.not_a_real_message";
        assertThat(en).doesNotContainKey(missing);
        assertThatThrownBy(() -> CatalogueText.text("en", missing))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining(missing);
    }

    @Test
    @DisplayName("control: giving a message the wrong number of values fails, naming the key and its values")
    void aWrongValueCountIsCaught() throws Exception {
        scan();
        assertThatThrownBy(() -> CatalogueText.text("en", "bag_blocked_by_admin", "a", "b", "c"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("bag_blocked_by_admin");
    }

    // ==================== the guard ====================

    @Test
    @DisplayName("every message a call site names exists in every shipped catalogue")
    void everyCallSiteNamesAKeyEveryLanguageHolds() throws Exception {
        scan();
        for (String name : referencedNames) {
            String key = BagKeys.key(name);
            for (String code : LANGUAGES) {
                assertThat(catalogues.get(code))
                        .as("%s (%s) in messages/%s.yml", name, key, code)
                        .containsKey(key);
                assertThat(catalogues.get(code).get(key))
                        .as("%s (%s) in messages/%s.yml has text", name, key, code)
                        .isNotBlank();
            }
        }
    }

    @Test
    void staleOfferWarningCoversPageAndPriceChanges() throws IOException {
        assertThat(CatalogueText.entries("en").get("remotebag.bag_price_changed"))
                .containsIgnoringCase("page number or price");
    }

    @Test
    @DisplayName("the lost-claim log line does not say the items are already back: it is written before that is settled, and an offline player gets them at their next join")
    void lostClaimLineDoesNotSayTheItemsAreBack() {
        assertThat(CatalogueText.text("en", "log_bag_claim_lost", "Steve", 1))
                .doesNotContain("were given back").contains("go back", "at their next join");
        assertThat(CatalogueText.text("zh", "log_bag_claim_lost", "Steve", 1))
                .doesNotContain("已归还").contains("归还", "下次加入时");
    }

    @Test
    @DisplayName("the two catalogues hold exactly the same keys, with the same placeholders in each")
    void theCataloguesMatchEachOther() throws Exception {
        scan();
        Set<String> english = catalogues.get("en").keySet();
        Set<String> chinese = catalogues.get("zh").keySet();
        assertThat(chinese).containsExactlyInAnyOrderElementsOf(english);
        for (String key : english) {
            assertThat(placeholders(catalogues.get("zh").get(key)))
                    .as("placeholders of %s agree between languages", key)
                    .containsExactlyInAnyOrderElementsOf(placeholders(catalogues.get("en").get(key)));
        }
    }

    @Test
    @DisplayName("the generated key table names exactly the keys the catalogues hold, with their placeholders")
    void theGeneratedKeyTableMatchesTheCatalogues() throws Exception {
        scan();
        Set<String> declared = new TreeSet<>();
        for (String name : new TreeSet<>(CatalogueText.entries("en").keySet())) {
            declared.add(name);
        }
        Set<String> fromTable = new TreeSet<>();
        for (String name : referencedNames) {
            fromTable.add(BagKeys.key(name));
        }
        // Every key the call sites reach is a catalogue key (asserted above); the reverse direction -- a key
        // no call site reaches -- is the next case, so only reachability is compared here.
        assertThat(fromTable).allSatisfy(key -> assertThat(declared).contains(key));
        for (String name : referencedNames) {
            String key = BagKeys.key(name);
            assertThat(BagKeys.placeholders(key))
                    .as("%s declares the placeholders its English text uses", key)
                    .containsExactlyInAnyOrderElementsOf(placeholders(catalogues.get("en").get(key)));
        }
    }

    @Test
    @DisplayName("no catalogue key is unreachable: every key is named by a call site or by a config comment token")
    void everyKeyIsReachable() throws Exception {
        scan();
        Set<String> reachable = new TreeSet<>();
        for (String name : referencedNames) {
            reachable.add(BagKeys.key(name));
        }
        // A message named in any string literal is reached too: a result's notice names its message where the
        // notice is declared, and the message service maps the name at the moment it is sent.
        for (Path file : scanned) {
            Matcher literals = Pattern.compile("\"([a-z0-9_.]{3,})\"").matcher(Files.readString(file, StandardCharsets.UTF_8));
            while (literals.find()) {
                String name = literals.group(1);
                if (CatalogueText.entries("en").containsKey(BagKeys.key(name)) && BagKeys.key(name).startsWith("remotebag.")) {
                    reachable.add(BagKeys.key(name));
                }
            }
        }
        for (Field field : RemoteBagConfig.class.getDeclaredFields()) {
            ConfigEntry entry = field.getAnnotation(ConfigEntry.class);
            if (entry == null) {
                continue;
            }
            String comment = entry.comment().trim();
            if (comment.matches("\\{[^{}]+}")) {
                reachable.add(comment.substring(1, comment.length() - 1));
            }
        }
        Set<String> unreachable = new TreeSet<>(catalogues.get("en").keySet());
        unreachable.removeAll(reachable);
        assertThat(unreachable).as("keys no call site and no config comment names").isEmpty();
    }

    @Test
    @DisplayName("the English catalogue holds no Chinese text, and no message name is a Chinese sentence")
    void englishStaysEnglishAndKeysAreNotSentences() throws Exception {
        scan();
        for (Map.Entry<String, String> entry : catalogues.get("en").entrySet()) {
            assertThat(containsHan(entry.getKey())).as("key %s is not Chinese", entry.getKey()).isFalse();
            assertThat(containsHan(entry.getValue()))
                    .as("English text of %s holds no Chinese", entry.getKey())
                    .isFalse();
        }
    }

    @Test
    @DisplayName("no main source still asks the plugin for text (the 6.x API is gone)")
    void noLegacyTextCallRemains() throws Exception {
        scan();
        List<String> leftovers = new ArrayList<>();
        for (Path file : scanned) {
            String source = Files.readString(file, StandardCharsets.UTF_8);
            if (file.getFileName().toString().equals("BagText.java") || file.getFileName().toString().equals("BagKeys.java")) {
                continue;
            }
            Matcher legacy = LEGACY_TEXT_CALL.matcher(source);
            while (legacy.find()) {
                leftovers.add(file + ": " + legacy.group());
            }
        }
        assertThat(leftovers).isEmpty();
    }

    private static Set<String> placeholders(String template) {
        Set<String> names = new TreeSet<>();
        Matcher matcher = PLACEHOLDER.matcher(template);
        while (matcher.find()) {
            String tag = matcher.group(1);
            if (!MINI_MESSAGE_TAGS.contains(tag)) {
                names.add(tag);
            }
        }
        return names;
    }

    private static boolean containsHan(String text) {
        return text.codePoints().anyMatch(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN
                || (cp >= 0x3000 && cp <= 0x303F) || (cp >= 0xFF00 && cp <= 0xFFEF));
    }

}

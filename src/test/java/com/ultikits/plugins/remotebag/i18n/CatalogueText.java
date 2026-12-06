package com.ultikits.plugins.remotebag.i18n;

import com.ultikits.plugins.remotebag.testsupport.BagTexts;
import com.ultikits.plugins.remotebag.testsupport.TestMessages;
import com.ultikits.plugins.remotebag.text.BagKeys;
import com.ultikits.plugins.remotebag.text.BagText;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Text;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Test support: the module's own message text, read from the catalogues this module really ships
 * ({@code messages/<code>.yml}), so an assertion compares against what a player or a console sees
 * rather than against a string the test wrote out.
 *
 * <p>A message is named by its 6.x name (for example {@code "bag_not_exist"}) and values are given in
 * the order the message names its placeholders, exactly as at the call sites; {@link BagKeys} maps the
 * name to the catalogue key. A missing name or a wrong value count fails loudly.
 *
 * <p>Replaces 6.x's doubles of {@code plugin.i18n(key)} (which answered a language file's raw line with
 * {@code {0}} placeholders): on 7.x the text is rendered by the message machinery, so colour tags are
 * gone in the plain form returned here.
 */
public final class CatalogueText {

    private CatalogueText() {
    }

    /**
     * The message as a plain line (no colour tags) in {@code code}'s catalogue ("en" or "zh").
     *
     * @param legacyName the 6.x message name
     * @param values     one value per placeholder, in the order they appear in the text
     */
    public static String text(String code, String name, Object... values) {
        TestMessages messages = TestMessages.forCode(code);
        String key = messages.isDefined(messages.key(BagKeys.key(name)), null) ? BagKeys.key(name) : name;
        if (!messages.isDefined(messages.key(key), null)) {
            throw new AssertionError("no message " + name + " (key " + key + ") in messages/" + code + ".yml");
        }
        List<String> names = BagKeys.placeholders(key);
        if (names.size() != values.length) {
            throw new IllegalArgumentException(key + " takes " + names.size() + " value(s) " + names
                    + " but got " + values.length);
        }
        Arg[] args = new Arg[names.size()];
        for (int i = 0; i < names.size(); i++) {
            args[i] = Arg.string(names.get(i), String.valueOf(values[i]));
        }
        return TestMessages.plainOf(Text.of(messages.key(key), args), messages);
    }

    /**
     * The message as a key-only stub, {@code [key] name=value ...}: for assertions that only care which
     * message was used, not its wording.
     */
    public static String keyForm(String legacyName, Object... values) {
        return BagTexts.keysOnly().log(legacyName, values);
    }

    /** The catalogue {@code code} ("en" or "zh") as a dotted-key to raw-template map. */
    public static Map<String, String> entries(String code) {
        String path = "messages/" + code + ".yml";
        try (InputStream in = CatalogueText.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("the module ships no " + path);
            }
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.loadFromString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            Map<String, String> entries = new LinkedHashMap<>();
            for (String key : yaml.getKeys(true)) {
                if (yaml.isString(key)) {
                    entries.put(key, yaml.getString(key));
                }
            }
            return Collections.unmodifiableMap(entries);
        } catch (IOException | InvalidConfigurationException e) {
            throw new IllegalStateException("cannot read " + path, e);
        }
    }

    /** The raw template a dotted catalogue key holds (unrendered, MiniMessage tags and all). */
    public static String template(String code, String keyPath) {
        String template = entries(code).get(keyPath);
        if (template == null) {
            throw new AssertionError("messages/" + code + ".yml has no key " + keyPath);
        }
        return template;
    }

    /** The module's message service in {@code code}'s catalogue, for injecting into a service under test. */
    public static BagText bagText(String code) {
        return BagTexts.in(code);
    }

    /** A message service that answers each message with its own key, as 6.x's {@code i18n} double did. */
    public static BagText identityBagText() {
        return BagTexts.identity();
    }

    /** A message service in {@code code}'s catalogue that sends chat as a plain string. */
    public static BagText plainBagText(String code) {
        return BagTexts.plain(code);
    }
}

package com.ultikits.plugins.remotebag.testsupport;

import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.MessageKey;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * A test {@link Messages} that renders the module's REAL {@code messages/<code>.yml} catalogue
 * through MiniMessage, ignoring the audience's locale (the rendered language is fixed by
 * {@code forCode}). This replaces 6.x's {@code plugin.i18n(key)} doubles: assertions read the same
 * catalogue text the shipped plugin would show, in the same serialisation the renderer uses.
 */
public final class TestMessages implements Messages {

    private final String code;
    private final Map<String, String> catalogue;
    private final boolean keysOnly;

    private TestMessages(String code) {
        this.code = code;
        this.catalogue = keysOnly(code) ? java.util.Collections.emptyMap() : load(code);
        this.keysOnly = keysOnly(code);
    }

    private static boolean keysOnly(String code) {
        return "keys".equals(code);
    }

    /** Renders from {@code messages/<code>.yml} (en or zh). */
    public static TestMessages forCode(String code) {
        return new TestMessages(code);
    }

    /**
     * Renders every key as {@code [path]} followed by {@code name=value} for each argument -- the
     * shape 6.x tests asserted on ({@code plugin.i18n(key)} answered {@code [key]}), so key-level
     * assertions survive without the real text.
     */
    public static TestMessages keysOnly() {
        return new TestMessages("keys");
    }

    /** The raw catalogue template behind a key, for tests that assert on the catalogue itself. */
    public String template(String key) {
        return catalogue.get(key);
    }

    public String code() {
        return code;
    }

    @Override
    public String namespace() {
        return "remotebag";
    }

    @Override
    public MessageKey key(String path) {
        return MessageKey.of(namespace(), path);
    }

    @Override
    public Component render(MessageKey key, Locale locale, com.ultikits.ultitools.text.Arg... args) {
        // Unlike the framework implementation this test double accepts a null locale (the caller
        // means "no client: use the fixed catalogue language").
        return render(Text.of(key, args), (Locale) null);
    }

    @Override
    public Component render(MessageKey key, Audience audience, com.ultikits.ultitools.text.Arg... args) {
        return render(Text.of(key, args), (Locale) null);
    }

    @Override
    public Component render(Text text, Locale locale) {
        if (text instanceof Text.Literal literal) {
            return literal.component();
        }
        if (keysOnly && text instanceof Text.Translated translated) {
            StringBuilder line = new StringBuilder("[").append(translated.key().path()).append("]");
            for (Arg arg : translated.args()) {
                String value = arg instanceof Arg.Unparsed unparsed ? unparsed.value()
                        : arg instanceof Arg.Numeric numeric ? String.valueOf(numeric.value())
                        : arg instanceof Arg.Moment moment ? moment.value().toString()
                        : String.valueOf(arg);
                line.append(' ').append(arg.name()).append('=').append(value);
            }
            return Component.text(line.toString());
        }
        if (text instanceof Text.Translated translated) {
            String template = catalogue.get(translated.key().path());
            if (template == null) {
                return Component.text("[" + translated.key().path() + "]");
            }
            TagResolver[] resolvers = translated.args().stream()
                    .map(TestMessages::resolver)
                    .toArray(TagResolver[]::new);
            return MiniMessage.miniMessage().deserialize(template, resolvers);
        }
        throw new IllegalArgumentException("Unknown Text implementation: " + text.getClass());
    }

    @Override
    public Component render(Text text, Audience audience) {
        // Tests are deterministic: the catalogue language is fixed by forCode, not by the audience.
        return render(text, (Locale) null);
    }

    @Override
    public Component shared(Text text) {
        return render(text, (Locale) null);
    }

    @Override
    public void forEachRecipient(Audience audience, Text text,
                                 BiConsumer<? super Audience, ? super Component> action) {
        action.accept(audience, render(text, audience));
    }

    @Override
    public void send(Audience audience, MessageKey key, com.ultikits.ultitools.text.Arg... args) {
        // Route every key-level send through send(Text) so the keys-only channel is used.
        send(audience, Text.of(key, args));
    }

    @Override
    public void send(Audience audience, Text text) {
        if (keysOnly) {
            // 6.x parity: the shipped string on the legacy channel, so sendMessage(String)
            // verifications written against the 6.x module keep matching.
            String legacy = PlainTextComponentSerializer.plainText().serialize(render(text, audience));
            if (audience instanceof org.bukkit.command.CommandSender sender) {
                sender.sendMessage(legacy);
            } else {
                audience.sendMessage(Component.text(legacy));
            }
            return;
        }
        audience.sendMessage(render(text, audience));
    }

    @Override
    public void sendActionBar(Audience audience, Text text) {
        audience.sendActionBar(render(text, audience));
    }

    @Override
    public boolean isDefined(MessageKey key, Locale locale) {
        return catalogue.containsKey(key.path());
    }

    /** The key path this text carries, for tests that assert WHICH message was shown. */
    public static String pathOf(Text text) {
        return text instanceof Text.Translated translated ? translated.key().path() : null;
    }

    public static String plainOf(Text text, TestMessages messages) {
        return PlainTextComponentSerializer.plainText().serialize(messages.render(text, (Locale) null));
    }

    private static TagResolver resolver(Arg arg) {
        if (arg instanceof Arg.Unparsed unparsed) {
            return inserting(unparsed.name(), unparsed.value());
        }
        if (arg instanceof Arg.Numeric numeric) {
            return inserting(numeric.name(), String.valueOf(numeric.value()));
        }
        if (arg instanceof Arg.Moment moment) {
            return inserting(moment.name(), moment.value().toString());
        }
        throw new IllegalArgumentException("Unknown Arg implementation: " + arg.getClass());
    }

    private static TagResolver inserting(String name, String value) {
        return TagResolver.resolver(name, (queue, context) ->
                net.kyori.adventure.text.minimessage.tag.Tag.selfClosingInserting(Component.text(value)));
    }

    private static Map<String, String> load(String code) {
        String path = "messages/" + code + ".yml";
        try (InputStream in = TestMessages.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Missing test catalogue: " + path);
            }
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.loadFromString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            Map<String, String> result = new LinkedHashMap<>();
            for (String key : yaml.getKeys(true)) {
                if (yaml.isString(key)) {
                    result.put(key, yaml.getString(key));
                }
            }
            return result;
        } catch (Exception e) {
            throw new IllegalStateException("Cannot read test catalogue " + path, e);
        }
    }
}

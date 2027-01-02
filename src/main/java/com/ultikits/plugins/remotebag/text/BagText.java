package com.ultikits.plugins.remotebag.text;

import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.Service;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import java.util.List;

/**
 * One place where this module turns a message into text, chat or a console line.
 *
 * <p>A caller names the message with its 6.x language-file name (for example {@code "bag_not_exist"}), so a
 * line can still be compared against the 6.x catalogue it came from; {@link BagKeys} maps that name to the
 * 7.x key. Values are given in the order the placeholders appear in the message text, which keeps a call site
 * short and makes a wrong count a loud error rather than a shifted sentence.
 *
 * <p>Chat goes out through {@link Messages#send}, so every recipient gets their own language. Console lines
 * render with the server's fallback language, as the framework does for a non-player audience.
 */
@Service
public class BagText {

    private static final java.util.regex.Pattern LEGACY_STYLE =
            java.util.regex.Pattern.compile("(?i)[&§](?:#[0-9a-f]{6}|[0-9a-fk-orx])");

    /** Draw one line in the panel theme, keeping the original for hints and plain dialogs. */
    public Text panel(Audience viewer, Text source) {
        return Text.plain(panelLine(viewer, source));
    }

    public Text tooltip(Audience viewer, Text... lines) {
        return Text.literal(Component.join(JoinConfiguration.newlines(),
                java.util.Arrays.stream(lines).map(line -> messages.render(line, viewer)).toList()));
    }

    public String panelLine(Audience viewer, Text source) {
        String line = PlainTextComponentSerializer.plainText().serialize(messages.render(source, viewer));
        return LEGACY_STYLE.matcher(line).replaceAll("").replaceAll("\\R", " ");
    }

    @Autowired
    private Messages messages;

    /**
     * The message as text, ready for a title, a book, a component or a {@code Text} parameter.
     *
     * @param legacyName the 6.x message name
     * @param values     one value per placeholder, in the order they appear in the text
     */
    public Text text(String legacyName, Object... values) {
        String key = BagKeys.key(legacyName);
        return Text.of(messages.key(key), arguments(key, values));
    }

    /**
     * The message as a plain console line (no colour tags, fallback language).
     *
     * @param legacyName the 6.x message name
     * @param values     one value per placeholder, in the order they appear in the text
     */
    public String log(String legacyName, Object... values) {
        return plain(Audience.empty(), legacyName, values);
    }

    /** Render a fragment in the recipient's language for a line styled by the caller. */
    public String plain(Audience recipient, String legacyName, Object... values) {
        return PlainTextComponentSerializer.plainText()
                .serialize(messages.render(text(legacyName, values), recipient));
    }

    /**
     * Sends the message to one audience in their own language.
     *
     * @param audience   who receives it
     * @param legacyName the 6.x message name
     * @param values     one value per placeholder, in the order they appear in the text
     */
    public void send(Audience audience, String legacyName, Object... values) {
        messages.send(audience, text(legacyName, values));
    }

    private Arg[] arguments(String key, Object... values) {
        List<String> names = BagKeys.placeholders(key);
        if (names.size() != values.length) {
            throw new IllegalArgumentException(
                    key + " takes " + names.size() + " value(s) " + names + " but got " + values.length);
        }
        Arg[] args = new Arg[names.size()];
        for (int i = 0; i < args.length; i++) {
            args[i] = Arg.string(names.get(i), String.valueOf(values[i]));
        }
        return args;
    }
}

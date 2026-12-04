package com.ultikits.plugins.remotebag.testsupport;

import com.ultikits.plugins.remotebag.text.BagText;
import com.ultikits.ultitools.text.Messages;

import java.lang.reflect.Field;

/**
 * A {@link BagText} that renders through the given {@link Messages} (normally a {@link TestMessages}
 * reading the module's shipped catalogue), for tests that wire this module's services by hand instead
 * of booting the module.
 */
public final class BagTexts {

    private BagTexts() {
    }

    /** The module's message service, answering in {@code code}'s shipped catalogue ("en" or "zh"). */
    public static BagText in(String code) {
        return with(TestMessages.forCode(code));
    }

    /** The module's message service, rendering every key as {@code [key]} (key-level assertions). */
    public static BagText keysOnly() {
        return with(TestMessages.keysOnly());
    }

    /** The module's message service backed by {@code messages}. */
    public static BagText with(Messages messages) {
        try {
            BagText text = new BagText();
            Field field = BagText.class.getDeclaredField("messages");
            field.setAccessible(true);
            field.set(text, messages);
            return text;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot give BagText its messages service", e);
        }
    }
}

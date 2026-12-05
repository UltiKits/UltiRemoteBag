package com.ultikits.plugins.remotebag.config;

import com.ultikits.plugins.remotebag.text.BagText;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.interfaces.impl.logger.PluginLogger;

/**
 * Settings this module used to declare in {@code config/remotebag.yml} and no longer reads, and the
 * warning that tells an operator whose file still holds one.
 *
 * <p><b>Why a module needs this at all.</b> Deleting a {@code @ConfigEntry} field removes the key
 * from the code, not from anybody's disk. The framework writes a missing key's declared default
 * into the operator's file on first boot and never deletes a key it no longer declares
 * ({@code AbstractConfigEntity#init}), so every server that has ever run this module still has all
 * of the keys below in its file, carrying whatever value its operator last set. Without this
 * warning the only observable consequence of the removal, for that operator, is that a setting they
 * had edited quietly stops being mentioned anywhere — which is indistinguishable from it still
 * working.
 *
 * <p>Each line names the module, the file and the key, and says where the setting's job went
 * instead, because "this no longer does anything" without "here is what does" only tells half of
 * what the operator has to act on.
 *
 * <p>The check is deliberately scoped to an explicit list rather than derived by comparing the file
 * against the declared fields: an unknown key in the file is not necessarily a key this module ever
 * had (a typo, a hand-written note, another tool's key), and reporting all of them would make the
 * real removals harder to see, not easier.
 */
public final class RemovedConfigKeys {

    /**
     * The removed keys, as each path appears in the file, in the order their warnings are logged.
     * What became of each one is the language file's text, chosen in {@link #reasonFor}.
     */
    private static final String[] REMOVED = {
            "auto_save_interval",
            "gui_title",
            "messages.no_permission",
            "messages.page_locked",
            "rows_per_page",
            "save_on_close",
            "messages.bag_saved",
            "require_manual_save",
    };

    private RemovedConfigKeys() {
    }

    /**
     * Where one removed key's job went, from the language file. Each removed key names its own entry,
     * so a key added to {@link #REMOVED} without a case fails loudly instead of being given another
     * key's explanation.
     */
    private static String reasonFor(BagText bagText, String removedKey) {
        switch (removedKey) {
            case "auto_save_interval":
                return bagText.log("removed_key_reason_auto_save_interval");
            case "gui_title":
                return bagText.log("removed_key_reason_gui_title");
            case "messages.no_permission":
                return bagText.log("removed_key_reason_no_permission");
            case "messages.page_locked":
                return bagText.log("removed_key_reason_page_locked");
            case "rows_per_page":
                return bagText.log("removed_key_reason_rows_per_page");
            case "save_on_close":
                return bagText.log("removed_key_reason_save_on_close");
            case "messages.bag_saved":
                return bagText.log("removed_key_reason_bag_saved");
            case "require_manual_save":
                return bagText.log("removed_key_reason_require_manual_save");
            default:
                throw new IllegalStateException("No guidance for removed key " + removedKey);
        }
    }

    /**
     * Logs one warning per removed key that is still present in the operator's file, in the server's
     * language.
     *
     * <p>Asks the framework whether each removed key is present in the file it last loaded
     * ({@code AbstractConfigEntity#isPresentInFile}). That answer covers keys this entity no longer
     * declares, which is exactly what a residual key is, and a key holding an explicit null. It is
     * {@code false} for every key when the file could not be read or parsed, so an unreadable file
     * is never reported as holding removed keys. A fresh install has none of them, so a clean
     * server logs nothing.
     *
     * @param config the module's configuration entity, after the framework has loaded it; may be
     *               null, or not yet bound to a plugin, in which case nothing is reported
     * @param logger the module's logger; may be null, in which case nothing is reported
     */
    public static void warnIfStillPresent(RemoteBagConfig config, PluginLogger logger,
                                       BagText bagText) {
        if (config == null || logger == null) {
            return;
        }
        // The plugin the framework bound the configuration to when it loaded the file; without it
        // the framework never loaded this entity, so there is no file to ask about.
        UltiToolsPlugin plugin = config.getUltiToolsPlugin();
        if (plugin == null) {
            return;
        }
        String file = config.getConfigFilePath();
        for (String removed : REMOVED) {
            if (config.isPresentInFile(removed)) {
                logger.warn(bagText.log("removed_key_warning", String.valueOf(file), removed, reasonFor(bagText, removed)));
            }
        }
    }
}

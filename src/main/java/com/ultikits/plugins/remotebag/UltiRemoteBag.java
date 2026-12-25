package com.ultikits.plugins.remotebag;
import com.ultikits.plugins.remotebag.text.BagText;
import com.ultikits.ultitools.annotations.Autowired;

import com.ultikits.plugins.remotebag.config.RemoteBagConfig;
import com.ultikits.plugins.remotebag.config.RemovedConfigKeys;
import com.ultikits.plugins.remotebag.gui.RemoteBagContentGUI;
import com.ultikits.plugins.remotebag.service.BagEditClaimService;
import com.ultikits.plugins.remotebag.service.RemoteBagService;
import com.ultikits.plugins.remotebag.util.FrameworkCompatibility;
import com.ultikits.plugins.remotebag.util.SoundUtil;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.annotations.UltiToolsModule;
import com.ultikits.ultitools.context.BeanRegistry;


/**
 * UltiRemoteBag - Virtual cloud storage module.
 * Provides remote bag (virtual chest) functionality for players.
 *
 * @author wisdomme
 * @version 2.0.0
 */
@UltiToolsModule(
    scanBasePackages = {"com.ultikits.plugins.remotebag"}
)
public class UltiRemoteBag extends UltiToolsPlugin {

    /*
     * What onUnregister() needs, looked up while the module starts: the framework's bean registry may be used
     * only while the module is loaded, not once its teardown has begun. onUnregister() never runs for a module
     * whose registerSelf() did not succeed.
     */
    private BagText bagText;
    private BagEditClaimService claimService;

    @Override
    public boolean registerSelf() {
        BeanRegistry beans = getBeanRegistry();
        bagText = beans.getBean(BagText.class);
        String serverVersion = Bukkit.getBukkitVersion();
        Plugin core = Bukkit.getPluginManager().getPlugin("UltiTools");
        String frameworkVersion = core == null ? null : core.getDescription().getVersion();
        FrameworkCompatibility.Decision compatibility = FrameworkCompatibility.evaluate(serverVersion, frameworkVersion);
        if (compatibility == FrameworkCompatibility.Decision.REFUSE) {
            getLogger().error(bagText.log("framework_compatibility_refused", String.valueOf(serverVersion), String.valueOf(frameworkVersion)));
            return false;
        }
        if (compatibility == FrameworkCompatibility.Decision.UNKNOWN) {
            getLogger().warn(bagText.log("framework_compatibility_unknown", String.valueOf(serverVersion), String.valueOf(frameworkVersion)));
        }
        // 初始化服务
        RemoteBagService bagService = beans.getBean(RemoteBagService.class);
        if (bagService != null) {
            bagService.init();
        }
        // The edit claims shared with other servers; the framework creates their table on first use
        // (UltiKits/UltiRemoteBag#54).
        claimService = beans.getBean(BagEditClaimService.class);
        if (claimService != null) {
            claimService.init();
        }

        // lock.timeout_seconds is read by BagLockService at each use, so /ul reload applies it
        // (UltiKits/UltiRemoteBag#39); nothing is copied here.
        RemoteBagConfig config = beans.getBean(RemoteBagConfig.class);

        // Settings removed in 6.3.0 stay in the operator's file until they delete them, so say so
        // once per boot rather than letting an edited value fail silently.
        RemovedConfigKeys.warnIfStillPresent(config, getLogger(), bagText);
        SoundUtil.reportUnknownNamesTo(name -> getLogger().warn(bagText.log("log_sound_unknown", name)));

        getLogger().info(bagText.log("bag_enabled"));
        return true;
    }

    /**
     * Writes no cached bag: a cached copy written here would overwrite a change another server sharing the
     * database made since. Every edit window still open keeps what it shows and closes; the claim service then
     * writes those and every other kept write for a bounded time (logging, with its items, any that cannot land),
     * stops the background claim renewal and releases every edit claim this server holds, so another server can
     * edit those pages at once (UltiKits/UltiRemoteBag#54, gate 1 F2 and F3).
     */
    @Override
    protected void onUnregister() {
        getLogger().info(bagText.log("bag_disabled"));
        if (claimService != null) {
            RemoteBagContentGUI.keepOpenEditWindowsForDisable();
            claimService.shutdown();
        }
    }
}

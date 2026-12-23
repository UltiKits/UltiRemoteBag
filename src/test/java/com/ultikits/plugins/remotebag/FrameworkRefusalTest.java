package com.ultikits.plugins.remotebag;

import com.ultikits.plugins.remotebag.i18n.CatalogueText;
import com.ultikits.ultitools.context.BeanRegistry;
import com.ultikits.ultitools.interfaces.impl.logger.PluginLogger;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

import java.util.logging.Logger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@DisplayName("Released framework refusal lifecycle")
class FrameworkRefusalTest {
    @ParameterizedTest
    @ValueSource(strings = {"en", "zh"})
    @DisplayName("Refuses before module initialization: says why, looks up no service and registers nothing")
    void refusesWithoutRegistrations(String language) throws Exception {
        UltiRemoteBag module = mock(UltiRemoteBag.class);
        PluginLogger log = mock(PluginLogger.class);
        BeanRegistry context = mock(BeanRegistry.class);
        when(module.registerSelf()).thenCallRealMethod();
        when(module.getLogger()).thenReturn(log);
        when(module.getBeanRegistry()).thenReturn(context);
        when(module.getPluginName()).thenReturn("UltiRemoteBag");
        when(module.getVersion()).thenReturn("2.0.0");
        // 7.x: the module's text comes from its own message service, looked up from the context.
        when(context.getBean(com.ultikits.plugins.remotebag.text.BagText.class))
                .thenReturn(CatalogueText.bagText(language));
        org.bukkit.plugin.PluginManager bukkitPlugins = mock(org.bukkit.plugin.PluginManager.class);
        BukkitScheduler scheduler = mock(BukkitScheduler.class);
        Plugin corePlugin = mock(Plugin.class);
        when(corePlugin.getDescription()).thenReturn(new PluginDescriptionFile("UltiTools", "6.3.0", "core.Main"));
        when(bukkitPlugins.getPlugin("UltiTools")).thenReturn(corePlugin);
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::getBukkitVersion).thenReturn("1.20.6-R0.1-SNAPSHOT");
            bukkit.when(Bukkit::getPluginManager).thenReturn(bukkitPlugins);
            bukkit.when(Bukkit::getScheduler).thenReturn(scheduler);
            bukkit.when(Bukkit::getLogger).thenReturn(Logger.getLogger("refusal-test"));
            // This assertion is the RED control before a guard exists, not a constructor/lookup failure.
            assertThat(module.registerSelf()).isFalse();
            verifyNoInteractions(scheduler);
            // Nothing of the module's own is asked for; only the message service, to say why it refused.
            verify(context, never()).getBean(com.ultikits.plugins.remotebag.service.RemoteBagService.class);
            verify(context, never()).getBean(com.ultikits.plugins.remotebag.service.BagLockService.class);
            verify(context, never()).getBean(com.ultikits.plugins.remotebag.service.BagEditClaimService.class);
            verify(context, never()).getBean(com.ultikits.plugins.remotebag.config.RemoteBagConfig.class);
            verify(log).error(CatalogueText.text(language, "framework_compatibility_refused",
                    "1.20.6-R0.1-SNAPSHOT", "6.3.0"));
            verify(log, never()).info(anyString());
            // What the framework does with a refused module (no commands, listeners or tasks) is its own contract.
            verify(bukkitPlugins, never()).registerEvents(any(), any());
            verify(bukkitPlugins, never()).disablePlugin(any(Plugin.class));
        }
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
            "1.20.6,6.4.0,false", "1.20.6,6.4.0-SNAPSHOT,false",
            "1.21.11,6.3.0,false", "garbage,6.3.0,true", "1.20.6,garbage,true",
            "26.3.build.258-stable,7.7.1,false", "26.3.build.258-stable,7.8.0,false",
            "1.20.6,,true"
    })
    @DisplayName("Accepted combinations initialize normally; unknown versions warn and continue")
    void continues(String server, String framework, boolean warning) {
        UltiRemoteBag module = mock(UltiRemoteBag.class);
        BeanRegistry context = mock(BeanRegistry.class);
        PluginLogger log = mock(PluginLogger.class);
        when(module.registerSelf()).thenCallRealMethod();
        when(module.getBeanRegistry()).thenReturn(context);
        when(module.getLogger()).thenReturn(log);
        when(context.getBean(com.ultikits.plugins.remotebag.text.BagText.class))
                .thenReturn(CatalogueText.bagText("en"));
        com.ultikits.plugins.remotebag.service.RemoteBagService bags = mock(com.ultikits.plugins.remotebag.service.RemoteBagService.class);
        com.ultikits.plugins.remotebag.service.BagEditClaimService claims = mock(com.ultikits.plugins.remotebag.service.BagEditClaimService.class);
        when(context.getBean(com.ultikits.plugins.remotebag.service.RemoteBagService.class)).thenReturn(bags);
        when(context.getBean(com.ultikits.plugins.remotebag.service.BagEditClaimService.class)).thenReturn(claims);
        org.bukkit.plugin.PluginManager manager = mock(org.bukkit.plugin.PluginManager.class);
        if (framework != null) {
            Plugin core = mock(Plugin.class);
            when(core.getDescription()).thenReturn(new PluginDescriptionFile("UltiTools", framework, "core.Main"));
            when(manager.getPlugin("UltiTools")).thenReturn(core);
        }
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::getBukkitVersion).thenReturn(server);
            bukkit.when(Bukkit::getPluginManager).thenReturn(manager);
            assertThat(module.registerSelf()).isTrue();
            verify(bags).init();
            verify(claims).init();
            verify(log).info(CatalogueText.text("en", "bag_enabled"));
            verify(log, never()).error(anyString());
            if (warning) {
                verify(log).warn(CatalogueText.text("en", "framework_compatibility_unknown",
                        server, String.valueOf(framework)));
            } else {
                verify(log, never()).warn(anyString());
            }
        }
    }
}

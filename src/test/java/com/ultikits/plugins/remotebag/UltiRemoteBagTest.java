package com.ultikits.plugins.remotebag;

import com.ultikits.plugins.remotebag.config.RemoteBagConfig;
import com.ultikits.plugins.remotebag.service.BagLockService;
import com.ultikits.plugins.remotebag.service.RemoteBagService;
import com.ultikits.ultitools.context.SimpleContainer;
import com.ultikits.ultitools.interfaces.impl.logger.PluginLogger;

import org.junit.jupiter.api.*;
import org.mockito.InOrder;

import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("UltiRemoteBag Main Class Tests")
class UltiRemoteBagTest {

    private org.mockito.MockedStatic<org.bukkit.Bukkit> bukkit;

    @BeforeEach
    void compatibleRuntime() {
        bukkit = mockStatic(org.bukkit.Bukkit.class);
        bukkit.when(org.bukkit.Bukkit::getBukkitVersion).thenReturn("1.21.11-R0.1-SNAPSHOT");
        org.bukkit.plugin.PluginManager manager = mock(org.bukkit.plugin.PluginManager.class);
        org.bukkit.plugin.Plugin core = mock(org.bukkit.plugin.Plugin.class);
        when(core.getDescription()).thenReturn(new org.bukkit.plugin.PluginDescriptionFile("UltiTools", "6.3.0", "core.Main"));
        when(manager.getPlugin("UltiTools")).thenReturn(core);
        bukkit.when(org.bukkit.Bukkit::getPluginManager).thenReturn(manager);
    }

    @AfterEach
    void tearDown() throws Exception {
        bukkit.close();
        UltiRemoteBagTestHelper.tearDown();
    }

    // ==================== registerSelf ====================

    @Nested
    @DisplayName("registerSelf")
    class RegisterSelf {

        @Test
        @DisplayName("Should return true when beans are null")
        void returnsTrueWhenBeansNull() throws Exception {
            UltiRemoteBag plugin = mock(UltiRemoteBag.class);
            PluginLogger logger = mock(PluginLogger.class);
            when(plugin.getLogger()).thenReturn(logger);

            SimpleContainer mockContext = mock(SimpleContainer.class);
            when(mockContext.getBean(com.ultikits.plugins.remotebag.text.BagText.class))
                    .thenReturn(com.ultikits.plugins.remotebag.i18n.CatalogueText.identityBagText());
            when(plugin.getContext()).thenReturn(mockContext);
            when(mockContext.getBean(any(Class.class))).thenReturn(null);
            when(mockContext.getBean(com.ultikits.plugins.remotebag.text.BagText.class))
                    .thenReturn(com.ultikits.plugins.remotebag.i18n.CatalogueText.identityBagText());

            when(plugin.registerSelf()).thenCallRealMethod();

            // The console line follows the server's language: rendered from the real zh catalogue.
            when(mockContext.getBean(com.ultikits.plugins.remotebag.text.BagText.class))
                    .thenReturn(com.ultikits.plugins.remotebag.i18n.CatalogueText.bagText("zh"));
            String expected = com.ultikits.plugins.remotebag.i18n.CatalogueText.text("zh", "bag_enabled");

            boolean result = plugin.registerSelf();

            assertThat(result).isTrue();
            verify(logger).info(expected);
        }

        @Test
        @DisplayName("Should initialize bagService when available")
        void initializesBagService() throws Exception {
            UltiRemoteBag plugin = mock(UltiRemoteBag.class);
            PluginLogger logger = mock(PluginLogger.class);
            when(plugin.getLogger()).thenReturn(logger);

            SimpleContainer mockContext = mock(SimpleContainer.class);
            when(mockContext.getBean(com.ultikits.plugins.remotebag.text.BagText.class))
                    .thenReturn(com.ultikits.plugins.remotebag.i18n.CatalogueText.identityBagText());
            when(plugin.getContext()).thenReturn(mockContext);

            RemoteBagService bagService = mock(RemoteBagService.class);
            when(mockContext.getBean(RemoteBagService.class)).thenReturn(bagService);
            when(mockContext.getBean(BagLockService.class)).thenReturn(null);

            when(plugin.registerSelf()).thenCallRealMethod();

            boolean result = plugin.registerSelf();

            assertThat(result).isTrue();
            verify(bagService).init();
        }

        @Test
        @DisplayName("Does not copy lock.timeout_seconds into the lock service at load (UltiKits/UltiRemoteBag#39)")
        void doesNotCopyTheLockTimeoutAtLoad() throws Exception {
            UltiRemoteBag plugin = mock(UltiRemoteBag.class);
            PluginLogger logger = mock(PluginLogger.class);
            when(plugin.getLogger()).thenReturn(logger);

            SimpleContainer mockContext = mock(SimpleContainer.class);
            when(mockContext.getBean(com.ultikits.plugins.remotebag.text.BagText.class))
                    .thenReturn(com.ultikits.plugins.remotebag.i18n.CatalogueText.identityBagText());
            when(plugin.getContext()).thenReturn(mockContext);

            RemoteBagService bagService = mock(RemoteBagService.class);
            BagLockService lockService = mock(BagLockService.class);
            RemoteBagConfig config = mock(RemoteBagConfig.class);
            when(config.getLockTimeout()).thenReturn(600);

            when(mockContext.getBean(RemoteBagService.class)).thenReturn(bagService);
            when(mockContext.getBean(BagLockService.class)).thenReturn(lockService);
            when(mockContext.getBean(RemoteBagConfig.class)).thenReturn(config);

            when(plugin.registerSelf()).thenCallRealMethod();

            boolean result = plugin.registerSelf();

            assertThat(result).isTrue();
            // The lock service reads the timeout from the configuration at each use; a copy made
            // here would be stale after /ul reload.
            verifyNoInteractions(lockService);
        }

        @Test
        @DisplayName("Should not set lock timeout when config is null")
        void doesNotSetLockTimeoutWhenConfigNull() throws Exception {
            UltiRemoteBag plugin = mock(UltiRemoteBag.class);
            PluginLogger logger = mock(PluginLogger.class);
            when(plugin.getLogger()).thenReturn(logger);

            SimpleContainer mockContext = mock(SimpleContainer.class);
            when(mockContext.getBean(com.ultikits.plugins.remotebag.text.BagText.class))
                    .thenReturn(com.ultikits.plugins.remotebag.i18n.CatalogueText.identityBagText());
            when(plugin.getContext()).thenReturn(mockContext);

            BagLockService lockService = mock(BagLockService.class);
            when(mockContext.getBean(RemoteBagService.class)).thenReturn(null);
            when(mockContext.getBean(BagLockService.class)).thenReturn(lockService);
            when(mockContext.getBean(RemoteBagConfig.class)).thenReturn(null);

            when(plugin.registerSelf()).thenCallRealMethod();

            plugin.registerSelf();

            verifyNoInteractions(lockService);
        }
    }

    // ==================== onUnregister (UltiKits/UltiRemoteBag#12) ====================

    @Nested
    @DisplayName("onUnregister")
    class OnUnregister {

        @Test
        @DisplayName("Should log the disabled line when the RemoteBagService bean is null")
        void logMessageWhenServiceNull() throws Exception {
            UltiRemoteBag plugin = mock(UltiRemoteBag.class);
            PluginLogger logger = mock(PluginLogger.class);
            when(plugin.getLogger()).thenReturn(logger);

            SimpleContainer mockContext = mock(SimpleContainer.class);
            when(mockContext.getBean(com.ultikits.plugins.remotebag.text.BagText.class))
                    .thenReturn(com.ultikits.plugins.remotebag.i18n.CatalogueText.identityBagText());
            when(plugin.getContext()).thenReturn(mockContext);
            when(mockContext.getBean(any(Class.class))).thenReturn(null);
            when(mockContext.getBean(com.ultikits.plugins.remotebag.text.BagText.class))
                    .thenReturn(com.ultikits.plugins.remotebag.i18n.CatalogueText.identityBagText());

            doCallRealMethod().when(plugin).onUnregister();
            when(mockContext.getBean(com.ultikits.plugins.remotebag.text.BagText.class))
                    .thenReturn(com.ultikits.plugins.remotebag.i18n.CatalogueText.bagText("zh"));
            String expected = com.ultikits.plugins.remotebag.i18n.CatalogueText.text("zh", "bag_disabled");

            plugin.onUnregister();

            verify(logger).info(expected);
        }

        /**
         * Nothing is written at disable since UltiKits/UltiRemoteBag#54 (maintainer decision 2026-10-06
         * 00:04): every change was written when it was made, and a cached copy written here would
         * overwrite a page another server sharing the database changed since. This case asserted the
         * shutdown write it now forbids.
         */
        @Test
        @DisplayName("Writes no bag at disable, and logs the disabled line (UltiRemoteBag#54)")
        void writesNoBagAtDisable() throws Exception {
            UltiRemoteBag plugin = mock(UltiRemoteBag.class);
            PluginLogger logger = mock(PluginLogger.class);
            when(plugin.getLogger()).thenReturn(logger);

            SimpleContainer mockContext = mock(SimpleContainer.class);
            when(mockContext.getBean(com.ultikits.plugins.remotebag.text.BagText.class))
                    .thenReturn(com.ultikits.plugins.remotebag.i18n.CatalogueText.identityBagText());
            when(plugin.getContext()).thenReturn(mockContext);

            RemoteBagService bagService = mock(RemoteBagService.class);
            when(mockContext.getBean(RemoteBagService.class)).thenReturn(bagService);

            doCallRealMethod().when(plugin).onUnregister();
            when(mockContext.getBean(com.ultikits.plugins.remotebag.text.BagText.class))
                    .thenReturn(com.ultikits.plugins.remotebag.i18n.CatalogueText.bagText("zh"));
            String expected = com.ultikits.plugins.remotebag.i18n.CatalogueText.text("zh", "bag_disabled");

            plugin.onUnregister();

            verify(logger).info(expected);
            verifyNoInteractions(bagService);
        }
    }

    // ==================== reload (UltiKits/UltiRemoteBag#12) ====================

    @Test
    @DisplayName("Should declare no reload hook of its own - the framework's final reloadSelf() does all reload work")
    void declaresNoReloadHook() {
        assertThatThrownBy(() -> UltiRemoteBag.class.getDeclaredMethod("onReload"))
                .isInstanceOf(NoSuchMethodException.class);
        assertThatThrownBy(() -> UltiRemoteBag.class.getDeclaredMethod("reloadSelf"))
                .isInstanceOf(NoSuchMethodException.class);
    }

}

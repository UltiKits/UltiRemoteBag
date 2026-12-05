package com.ultikits.remotebaglegacy;

import com.ultikits.ultitools.testkit.server.RealServer;
import com.ultikits.ultitools.testkit.server.UltiToolsServerTest;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;


import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The legacy read-back gate on real Paper (UltiKits/UltiRemoteBag#18 migration): pages written by the
 * PUBLISHED UltiRemoteBag 2.1.0 on Paper 1.21.11 (fixtures under {@code src/test/resources/legacy/},
 * generated once offline -- see {@code FIXTURE.md}) are loaded into this server's SQLite store by the
 * staged probe plugin and read back by the packaged module's own service, in this order:
 * load -> item-for-item verification (pure read, bytes untouched) -> the real conditional save and a
 * re-read -> the four one-mutation corrupt variants. (A same-JVM process restart on the produced
 * database is not something the server testkit offers yet; the brief's restart wording is covered
 * by the write-through-and-reread here plus the MockBukkit reopen suite.)
 */
@UltiToolsServerTest(alsoInstall = "target/paper-plugins/RemoteBagLegacyProbe.jar")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class LegacyBag6xReadbackIT {

    private static final String CORRUPT_YAML_STACK_OPENING =
            "at org.yaml.snakeyaml.parser.ParserImpl$ParseFlowSequenceEntry.produce(ParserImpl.java:772)";
    private static final String CORRUPT_ITEM_DESERIALIZE_ERROR =
            "[org.bukkit.configuration.serialization.ConfigurationSerialization] Could not call method "
                    + "'public static org.bukkit.inventory.ItemStack org.bukkit.inventory.ItemStack.deserialize(java.util.Map)' "
                    + "of class org.bukkit.inventory.ItemStack for deserialization";

    @Test
    @Order(1)
    void loadingThe6xRowsSucceeds(RealServer server) {
        server.assertModuleLoaded("UltiRemoteBag");
        for (String command : List.of("bag", "remotebag", "rb", "yunbag")) {
            server.assertCommandRegistered(command);
        }
        assertThat(server.console("legacyfixture load")).contains("LEGACY_LOAD_OK");
    }

    @Test
    @Order(2)
    void thePackagedModuleReadsEvery6xItemBackUnchanged(RealServer server) {
        assertThat(server.console("legacyfixture verify")).contains("LEGACY_VERIFY_OK");
    }

    @Test
    @Order(3)
    void the6xPageSurvivesARealConditionalSaveAndReread(RealServer server) {
        assertThat(server.console("legacyfixture save")).contains("LEGACY_SAVE_OK");
        server.assertNoErrors();
    }

    @Test
    @Order(4)
    void early7xPageWithAirEntriesReadsBackAndCompactsOnRealPaper(RealServer server) {
        assertThat(server.console("legacyfixture earlyair")).contains("LEGACY_EARLY_AIR_OK");
        server.assertNoErrors();
    }

    @Test
    @Order(5)
    void damagedVariantsClassifyAndKeepTheirStoredBytes(RealServer server) throws IOException {
        assertThat(server.console("legacyfixture corrupt")).contains("LEGACY_CORRUPT_OK");
        String log = Files.readString(server.consoleLog());
        for (int page = 3; page <= 6; page++) {
            assertThat(log).contains("(owner 6c6c0000-0000-4000-8000-000000002100, page " + page + ")");
        }
        server.assertNoErrors(CORRUPT_YAML_STACK_OPENING, CORRUPT_ITEM_DESERIALIZE_ERROR);
    }
}

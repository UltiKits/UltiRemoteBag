package com.ultikits.plugins.remotebag;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The release metadata the framework reads from the shipped {@code plugin.yml}, pinned against the
 * repository's own records (UltiKits/UltiTools-Reborn#474, #544).
 * <ul>
 *   <li>{@code api-version} is the lowest UltiTools level this build runs on. This module is built
 *       against UltiTools 7.15.0, so it must declare {@code 71500}: an older framework then refuses it at
 *       load with a warning that names the cause.</li>
 *   <li>{@code identify-string} is the key the framework's update check and {@code /upm update} use to
 *       find this module in the UltiCloud catalogue; a module without it is skipped by both. It must
 *       equal {@code identifyString} in {@code ultikits.json}, the record the catalogue entry is
 *       published from.</li>
 *   <li>The README's UltiTools-API badge, and every "X.Y.Z or later" framework claim in its prose,
 *       must name the same floor, compared as a {@code (major, minor)} pair so a two-digit patch
 *       ({@code 6.2.10}) cannot pass for the next minor version.</li>
 * </ul>
 * Files outside the test classpath are found from the project directory Surefire reports
 * ({@code basedir}), not from whatever directory the runner started in.
 */
@DisplayName("Release metadata: api-version 71500, identify-string and the README's framework floor")
class PluginMetadataTest {

    /** The UltiTools level this module needs: 7.15, encoded the way {@code api-version} encodes it. */
    private static final int REQUIRED_API_VERSION = 71500;

    /** The README's UltiTools-API badge, e.g. {@code UltiTools--API-7.15.0%2B-blue}. */
    private static final Pattern BADGE = Pattern.compile("UltiTools--API-(\\d+\\.\\d+\\.\\d+)(?:%2B|\\+)?-");

    /**
     * A minimum-version claim in prose: {@code 7.15.0+}, {@code 7.15.0 或更高版本}, {@code 7.15.0 or later}.
     * Only major versions 6 and 7 are read, which in these READMEs is always the framework (module versions
     * are 1.x to 3.x; Paper and Java are written with two components).
     */
    private static final Pattern MINIMUM_CLAIM =
            Pattern.compile("\\b([67]\\.\\d+\\.\\d+)(?:\\+|%2B|\\s*或更高|\\s+or (?:later|newer|higher))");

    /** The README section listing past releases, each with the framework it required. */
    private static final String CHANGELOG_HEADING = "## 📝 更新日志";

    private static YamlConfiguration shippedPluginYml() throws IOException {
        InputStream in = PluginMetadataTest.class.getClassLoader().getResourceAsStream("plugin.yml");
        assertThat(in).as("shipped plugin.yml on the test classpath").isNotNull();
        try {
            return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } finally {
            in.close();
        }
    }

    /** A file in the project directory ({@code basedir}, set by Surefire), else the working directory. */
    private static Path projectFile(String name) {
        String basedir = System.getProperty("basedir");
        if (basedir != null) {
            Path candidate = Paths.get(basedir, name);
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        return Paths.get(name);
    }

    private static String read(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    /**
     * Whether {@code major.minor.patch} is exactly the framework level {@code apiVersion} encodes:
     * {@code 630} is major 6, minor 3. The patch never counts.
     */
    static boolean namesLevel(String version, int apiVersion) {
        String[] parts = version.split("\\.");
        int major = Integer.parseInt(parts[0]);
        int minor = Integer.parseInt(parts[1]);
        return major == apiVersion / 10000 && minor == (apiVersion % 10000) / 100;
    }

    @Test
    @DisplayName("plugin.yml declares api-version 71500")
    void declaresTheRequiredApiVersion() throws Exception {
        YamlConfiguration yml = shippedPluginYml();
        // Control: this is the module's own descriptor, not some other plugin.yml on the classpath.
        assertThat(yml.getString("main")).as("control: main class").isEqualTo(UltiRemoteBag.class.getName());

        assertThat(yml.getInt("api-version", -1)).as("api-version").isEqualTo(REQUIRED_API_VERSION);
    }

    @Test
    @DisplayName("plugin.yml's identify-string equals ultikits.json's identifyString")
    void identifyStringMatchesUltikitsJson() throws Exception {
        JsonObject json = JsonParser.parseString(read(projectFile("ultikits.json"))).getAsJsonObject();
        String expected = json.get("identifyString").getAsString();
        // Control: the catalogue record really carries a value, so equality below is not vacuous.
        assertThat(expected).as("control: ultikits.json identifyString").isNotBlank();

        assertThat(shippedPluginYml().getString("identify-string"))
                .as("plugin.yml identify-string")
                .isEqualTo(expected);
    }

    @Test
    void readmePermissionDefaults() throws Exception {
        String text = read(projectFile("README.md"));
        assertThat(text.lines()
                .filter(line -> line.startsWith("| `ultibag.use`") || line.startsWith("| `ultibag.pages.1`"))
                .map(line -> line.split("[|]")[3].strip()))
                .as("defaults for bag access and the one-page permission")
                .containsExactlyInAnyOrder("op", "op");
    }

    @Test
    @DisplayName("the README's badge and every framework minimum in its prose name UltiTools 7.15")
    void readmeNamesTheDeclaredFloor() throws Exception {
        String text = read(projectFile("README.md"));
        Matcher badge = BADGE.matcher(text);
        // Control: the badge is really there and parsed, so the comparison below is not vacuous.
        assertThat(badge.find()).as("README carries the UltiTools-API badge").isTrue();
        assertThat(namesLevel(badge.group(1), REQUIRED_API_VERSION))
                .as("badge %s names UltiTools 7.15", badge.group(1))
                .isTrue();

        List<String> stale = new ArrayList<>();
        // The changelog keeps what each released version required; every other part states today's floor.
        int changelog = text.indexOf("\n" + CHANGELOG_HEADING);
        assertThat(changelog).as("control: the README's changelog heading").isPositive();
        Matcher claim = MINIMUM_CLAIM.matcher(text.substring(0, changelog));
        int claims = 0;
        while (claim.find()) {
            claims++;
            if (!namesLevel(claim.group(1), REQUIRED_API_VERSION)) {
                stale.add(claim.group());
            }
        }
        assertThat(claims).as("control: the prose states the framework minimum").isPositive();
        assertThat(stale).as("framework minimums in the README that are not 7.15").isEmpty();
    }

    @Test
    @DisplayName("control: 7.15.0 and 7.15.12 name 71500; 7.7.1, 7.1.0, 7.10.0 and 6.8.0 do not")
    void levelComparison() {
        assertThat(namesLevel("7.15.0", 71500)).isTrue();
        assertThat(namesLevel("7.15.12", 71500)).isTrue();
        assertThat(namesLevel("7.7.1", 71500)).isFalse();
        assertThat(namesLevel("7.1.0", 71500)).isFalse();
        assertThat(namesLevel("7.10.0", 71500)).isFalse();
        assertThat(namesLevel("6.8.0", 71500)).isFalse();
    }

    @Test
    @DisplayName("control: the prose pattern finds 7.1.0+, 7.1.0 或更高版本 and 7.1.0 or later")
    void minimumClaimPatternFindsEachForm() {
        for (String sample : new String[] {"UltiTools-API 7.1.0+ 框架", "7.1.0 或更高版本", "7.1.0 or later"}) {
            Matcher m = MINIMUM_CLAIM.matcher(sample);
            assertThat(m.find()).as(sample).isTrue();
            assertThat(m.group(1)).isEqualTo("7.1.0");
        }
    }
}

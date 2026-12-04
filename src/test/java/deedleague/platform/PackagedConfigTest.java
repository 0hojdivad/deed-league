package deedleague.platform;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Static checks of the application's packaged configuration, src/main/resources/application.yaml. */
public class PackagedConfigTest {

    static final Path CONFIG = Path.of("src/main/resources/application.yaml");

    /** Every key of application.yaml, flattened to dotted form, with its value as text. */
    @SuppressWarnings("unchecked")
    public static Map<String, String> flattened() {
        assertTrue(Files.exists(CONFIG), "missing file: " + CONFIG);
        Map<String, String> out = new LinkedHashMap<>();
        try {
            for (Object doc : new Yaml(new SafeConstructor(new LoaderOptions()))
                    .loadAll(Files.readString(CONFIG, StandardCharsets.UTF_8))) {
                if (doc instanceof Map<?, ?> m) {
                    flatten("", (Map<String, Object>) m, out);
                }
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static void flatten(String prefix, Map<String, Object> map, Map<String, String> out) {
        map.forEach((k, v) -> {
            String key = prefix.isEmpty() ? k : prefix + "." + k;
            if (v instanceof Map<?, ?> m) {
                flatten(key, (Map<String, Object>) m, out);
            } else {
                out.put(key, String.valueOf(v));
            }
        });
    }

    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^}:]+)(:[^}]*)?}");

    // @spec PLAT-CONF-004
    @Test
    void noSecretHasADefault() {
        List<String> offending = new ArrayList<>();
        flattened().forEach((key, value) -> {
            if (key.toLowerCase().matches(".*(password|secret|private-?key).*")) {
                Matcher m = PLACEHOLDER.matcher(value);
                boolean placeholderWithoutDefault = m.matches() && m.group(2) == null;
                if (!placeholderWithoutDefault) {
                    offending.add(key + "=" + value);
                }
            }
        });
        assertTrue(offending.isEmpty(), "secrets must be ${VARIABLE} placeholders without defaults: " + offending);
    }

    // @spec PLAT-CONF-005
    @Test
    void envExampleListsEveryVariableTheConfigurationNames() throws IOException {
        Set<String> named = new TreeSet<>();
        for (String value : flattened().values()) {
            Matcher m = PLACEHOLDER.matcher(value);
            while (m.find()) {
                if (m.group(1).matches("[A-Z][A-Z0-9_]*")) {
                    named.add(m.group(1));
                }
            }
        }
        Set<String> listed = new TreeSet<>(Files.readString(Path.of(".env.example")).lines()
                .map(String::strip).filter(l -> !l.isEmpty() && !l.startsWith("#"))
                .map(l -> l.split("=", 2)[0].strip()).toList());
        named.removeAll(listed);
        assertTrue(named.isEmpty(), ".env.example does not list: " + named);
    }

    // @spec PLAT-WEB-003
    @Test
    void localPortIs8080() {
        String port = flattened().get("server.port");
        assertTrue(port == null || port.equals("8080"), "packaged configuration changes the port to " + port);
    }
}

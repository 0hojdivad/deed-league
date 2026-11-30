package deedleague.infra;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Shared access to the infrastructure files under test.
 *
 * <p>Conventions the tests rely on (documented in infra/README.md once it exists):
 * <ul>
 *   <li>The template uses CloudFormation's long-form intrinsic functions ({@code Fn::Sub}, {@code Ref})
 *       so it parses as plain YAML.</li>
 *   <li>The first-boot script writes each configuration file with a heredoc of the form
 *       {@code cat > /path/to/file <<'EOF' ... EOF}.</li>
 * </ul>
 */
final class Infra {

    static final Path ROOT = Path.of("").toAbsolutePath();
    static final Path TEMPLATE = ROOT.resolve("infra/deedleague.yaml");
    static final Path PARAMS = ROOT.resolve("infra/deedleague-params.json");
    static final Path WRITE_ENV = ROOT.resolve("infra/write-env.sh");
    static final Path DEPLOY = ROOT.resolve("infra/deploy.sh");
    static final Path RUNBOOK = ROOT.resolve("infra/README.md");
    static final Path ENV_EXAMPLE = ROOT.resolve(".env.example");

    static final String INSTANCE_TYPE = "AWS::Lightsail::Instance";
    static final String STATIC_IP_TYPE = "AWS::Lightsail::StaticIp";
    static final String DATABASE_TYPE = "AWS::Lightsail::Database";

    private Infra() {
    }

    static String read(Path path) {
        assertTrue(Files.exists(path), "missing file: " + ROOT.relativize(path));
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> template() {
        assertTrue(Files.exists(TEMPLATE), "missing file: infra/deedleague.yaml");
        try (Reader reader = Files.newBufferedReader(TEMPLATE, StandardCharsets.UTF_8)) {
            return (Map<String, Object>) new Yaml(new SafeConstructor(new LoaderOptions())).load(reader);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> resources() {
        return (Map<String, Object>) template().get("Resources");
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> parameters() {
        Object p = template().get("Parameters");
        return p == null ? Map.of() : (Map<String, Object>) p;
    }

    /** The logical ID of the only resource of the given type. */
    @SuppressWarnings("unchecked")
    static String logicalIdOf(String type) {
        List<String> ids = new ArrayList<>();
        resources().forEach((id, r) -> {
            if (type.equals(((Map<String, Object>) r).get("Type"))) {
                ids.add(id);
            }
        });
        assertEquals(1, ids.size(), "expected exactly one " + type + " but found " + ids);
        return ids.get(0);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> resource(String type) {
        return (Map<String, Object>) resources().get(logicalIdOf(type));
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> props(String type) {
        Object p = resource(type).get("Properties");
        return p == null ? Map.of() : (Map<String, Object>) p;
    }

    /** The instance's first-boot script as written in the template (before Fn::Sub substitution). */
    static String userData() {
        Object ud = props(INSTANCE_TYPE).get("UserData");
        String script = unwrapString(ud);
        if (script == null) {
            fail("the app instance's UserData must be a string or an Fn::Sub/Fn::Base64 of one, but was: " + ud);
        }
        return script;
    }

    @SuppressWarnings("unchecked")
    private static String unwrapString(Object value) {
        if (value instanceof String s) {
            return s;
        }
        if (value instanceof Map<?, ?> m) {
            if (m.containsKey("Fn::Base64")) {
                return unwrapString(m.get("Fn::Base64"));
            }
            if (m.containsKey("Fn::Sub")) {
                Object sub = m.get("Fn::Sub");
                return sub instanceof List<?> list ? unwrapString(list.get(0)) : unwrapString(sub);
            }
        }
        return null;
    }

    /** The body of the heredoc that writes {@code path} in {@code script}, if any. */
    static Optional<String> heredoc(String script, String path) {
        Pattern p = Pattern.compile(
                "cat\\s+>\\s*" + Pattern.quote(path) + "\\s*<<-?\\s*['\"]?(\\w+)['\"]?[^\\n]*\\n(.*?)\\n\\s*\\1\\s*(\\n|$)",
                Pattern.DOTALL);
        Matcher m = p.matcher(script);
        return m.find() ? Optional.of(m.group(2)) : Optional.empty();
    }

    /** All heredoc bodies written to paths starting with {@code prefix}. */
    static List<String> heredocsUnder(String script, String prefix) {
        Pattern p = Pattern.compile(
                "cat\\s+>\\s*(" + Pattern.quote(prefix) + "\\S*)\\s*<<-?\\s*['\"]?(\\w+)['\"]?[^\\n]*\\n(.*?)\\n\\s*\\2\\s*(\\n|$)",
                Pattern.DOTALL);
        Matcher m = p.matcher(script);
        List<String> bodies = new ArrayList<>();
        while (m.find()) {
            bodies.add(m.group(3));
        }
        return bodies;
    }

    static String requireHeredoc(String script, String path) {
        return heredoc(script, path).orElseGet(() -> {
            fail("first-boot script does not write " + path + " with a heredoc (cat > " + path + " <<'EOF')");
            return "";
        });
    }

    /** Non-blank lines that are not shell comments. */
    static List<String> codeLines(String script) {
        return script.lines()
                .map(String::strip)
                .filter(l -> !l.isEmpty() && !l.startsWith("#"))
                .toList();
    }
}

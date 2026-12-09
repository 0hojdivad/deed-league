package deedleague.support;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.util.List;
import java.util.Map;

/** Reads JSON response bodies in tests (JSON is YAML, so the YAML parser reads it). */
public final class Json {

    private Json() {
    }

    public static Object parse(String body) {
        return new Yaml(new SafeConstructor(new LoaderOptions())).load(body);
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> object(String body) {
        return (Map<String, Object>) parse(body);
    }

    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> array(String body) {
        return (List<Map<String, Object>>) parse(body);
    }

    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> array(Object value) {
        return (List<Map<String, Object>>) value;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> object(Object value) {
        return (Map<String, Object>) value;
    }

    public static long id(Object value) {
        return ((Number) value).longValue();
    }
}

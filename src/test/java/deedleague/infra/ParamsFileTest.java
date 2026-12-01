package deedleague.infra;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks of the committed stack parameter file infra/deedleague-params.json. */
class ParamsFileTest {

    // @spec INFRA-SEC-014
    @Test
    @SuppressWarnings("unchecked")
    void containsOnlyNonSecretStackParameters() {
        String text = Infra.read(Infra.PARAMS);
        assertFalse(text.contains("PRIVATE KEY"), "parameter file contains a private key");
        // JSON is valid YAML, so the YAML parser reads the file.
        List<Map<String, Object>> params =
                (List<Map<String, Object>>) new Yaml(new SafeConstructor(new LoaderOptions())).load(text);
        Map<String, String> values = params.stream().collect(Collectors.toMap(
                p -> String.valueOf(p.get("ParameterKey")), p -> String.valueOf(p.get("ParameterValue"))));
        assertEquals(Set.of("InstanceGeneration", "DomainName", "AdminSshPublicKey", "DeploySshPublicKey"),
                values.keySet(), "parameter file must set exactly the template's parameters");
        for (String key : List.of("AdminSshPublicKey", "DeploySshPublicKey")) {
            assertTrue(values.get(key).matches("(ssh-ed25519|ssh-rsa|ecdsa-sha2-nistp\\d+) \\S+( .*)?"),
                    key + " must be an SSH public key");
        }
    }
}

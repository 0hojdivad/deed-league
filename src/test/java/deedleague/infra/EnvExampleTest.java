package deedleague.infra;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks of the repository's .env.example. */
class EnvExampleTest {

    // @spec INFRA-SEC-011
    @Test
    void envExampleListsAllVariablesWithoutSecretValues() {
        assertTrue(WriteEnvScriptTest.exampleNames().containsAll(List.of("SPRING_DATASOURCE_URL", "SPRING_DATASOURCE_USERNAME",
                "SPRING_DATASOURCE_PASSWORD", "FACEBOOK_CLIENT_ID", "FACEBOOK_CLIENT_SECRET")));
        Infra.read(Infra.ENV_EXAMPLE).lines().map(String::strip)
                .filter(l -> l.matches("[A-Z0-9_]*(PASSWORD|SECRET)[A-Z0-9_]*=.*"))
                .forEach(l -> assertTrue(l.endsWith("="), ".env.example has a secret value: " + l.split("=")[0]));
    }
}

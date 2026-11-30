package deedleague.infra;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Validates the template with the real CloudFormation API. Run with {@code ./gradlew awsTest}. */
@Tag("aws")
class TemplateValidationAwsTest {

    private static String aws() {
        Path windowsDefault = Path.of("C:/Program Files/Amazon/AWSCLIV2/aws.exe");
        return Files.exists(windowsDefault) ? windowsDefault.toString() : "aws";
    }

    // @spec INFRA-STACK-014
    @Test
    void passesCloudFormationValidation() throws IOException, InterruptedException {
        assertTrue(Files.exists(Infra.TEMPLATE), "missing file: infra/deedleague.yaml");
        Process p = new ProcessBuilder(aws(), "cloudformation", "validate-template",
                "--region", "eu-west-2",
                "--template-body", "file://" + Shell.slashes(Infra.TEMPLATE))
                .redirectErrorStream(true).start();
        String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(p.waitFor(60, TimeUnit.SECONDS), "validate-template timed out");
        assertEquals(0, p.exitValue(), "validate-template failed:\n" + output);
    }
}

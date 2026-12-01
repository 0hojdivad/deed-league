package deedleague.infra;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks that the runbook infra/README.md describes each operator procedure. */
class RunbookTest {

    private static void mentionsAll(List<String> fragments) {
        String runbook = Infra.read(Infra.RUNBOOK);
        for (String f : fragments) {
            assertTrue(runbook.contains(f), "infra/README.md does not mention: " + f);
        }
    }

    // @spec INFRA-OPS-006
    @Test
    void describesFirstCreation() {
        mentionsAll(List.of("infra/deploy.sh", "Fasthosts", "A record", "deedleague-ip", "infra/write-env.sh"));
    }

    // @spec INFRA-OPS-007
    @Test
    void describesInstanceReplacement() {
        mentionsAll(List.of("InstanceGeneration", "/var/lib/deedleague/bootstrap-complete",
                "infra/write-env.sh", "host key", "deployment"));
    }

    // @spec INFRA-OPS-008
    @Test
    void describesRecoveryFromFailedFirstCreation() {
        mentionsAll(List.of("describe-stacks", "delete-relational-database", "--skip-final-snapshot"));
    }

    // @spec INFRA-OPS-009
    @Test
    void describesRemovingTheRetainedDatabase() {
        mentionsAll(List.of("create-relational-database-snapshot", "delete-relational-database"));
    }

    // @spec INFRA-OPS-010
    @Test
    void describesRecoveryFromFailedFirstBoot() {
        mentionsAll(List.of("/var/log/cloud-init-output.log", "InstanceGeneration"));
    }
}

package deedleague.infra;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Runs infra/deploy.sh against a stub aws command. */
class DeployScriptTest {

    @TempDir
    Path work;
    @TempDir
    Path stubs;

    private Shell.Result deploy(String answer, Map<String, String> env) {
        return Shell.run(Infra.DEPLOY, answer, env, work, stubs);
    }

    private static Map<String, String> existingStack() {
        return Map.of("STUB_STACK_EXISTS", "1");
    }

    private static boolean inEuWest2(String call) {
        return call.contains("--region eu-west-2") || call.contains("|region=eu-west-2|");
    }

    // @spec INFRA-OPS-001
    @Test
    void createsChangeSetWithoutExecutingIt() {
        Shell.Result r = deploy("no\n", existingStack());
        List<String> creates = r.callsMatching("cloudformation create-change-set");
        assertEquals(1, creates.size(), "expected one create-change-set call: " + r.calls());
        String create = creates.get(0);
        assertTrue(create.contains("--stack-name deedleague"), create);
        assertTrue(inEuWest2(create), "change set not created in eu-west-2: " + create);
        assertTrue(create.matches(".*--template-body file://\\S*infra/deedleague\\.yaml.*"), create);
        assertTrue(create.contains("--change-set-type UPDATE"), "existing stack must be updated: " + create);
        assertTrue(r.callsMatching("execute-change-set").isEmpty(), "change set executed without confirmation");
    }

    // @spec INFRA-OPS-001
    @Test
    void createsStackWhenItDoesNotExist() {
        Shell.Result r = deploy("no\n", Map.of());
        assertTrue(r.callsMatching("cloudformation create-change-set").stream()
                .anyMatch(c -> c.contains("--change-set-type CREATE")), "new stack must use a CREATE change set");
    }

    // @spec INFRA-OPS-002
    @Test
    void showsEachChangeAndMarksReplacements() {
        Shell.Result r = deploy("no\n", existingStack());
        String instanceLine = r.stdout().lines().filter(l -> l.contains("AppInstance")).findFirst()
                .orElseThrow(() -> new AssertionError("AppInstance change not shown:\n" + r.output()));
        String ipLine = r.stdout().lines().filter(l -> l.contains("StaticIp")).findFirst()
                .orElseThrow(() -> new AssertionError("StaticIp change not shown:\n" + r.output()));
        assertTrue(instanceLine.toLowerCase().contains("replace"), "replacement not marked: " + instanceLine);
        assertFalse(ipLine.toLowerCase().contains("replace"), "non-replacement marked as replacement: " + ipLine);
    }

    // @spec INFRA-OPS-003
    @Test
    void executesOnlyAfterExplicitYes() {
        Shell.Result yes = deploy("yes\n", existingStack());
        assertEquals(0, yes.exit(), yes.output());
        assertEquals(1, yes.callsMatching("cloudformation execute-change-set").size(), "confirmed change set not executed");
    }

    // @spec INFRA-OPS-003
    @Test
    void doesNotExecuteWithoutAnAnswer() {
        Shell.Result none = deploy("", existingStack());
        assertTrue(none.callsMatching("execute-change-set").isEmpty(), "executed with no confirmation");
    }

    // @spec INFRA-OPS-004
    @Test
    void declinedChangeSetIsDeleted() {
        Shell.Result r = deploy("no\n", existingStack());
        assertEquals(0, r.exit(), r.output());
        assertTrue(r.callsMatching("execute-change-set").isEmpty());
        assertEquals(1, r.callsMatching("cloudformation delete-change-set").size(), "declined change set not deleted");
    }

    // @spec INFRA-OPS-005
    @Test
    void reportsNoChangesWithoutPrompting() {
        Map<String, String> env = Map.of("STUB_STACK_EXISTS", "1", "STUB_NO_CHANGES", "1");
        Shell.Result r = deploy("yes\n", env);
        assertEquals(0, r.exit(), r.output());
        assertTrue(r.output().toLowerCase().contains("no changes"), "no-change result not reported:\n" + r.output());
        assertTrue(r.callsMatching("execute-change-set").isEmpty(), "empty change set executed");
    }

    // @spec INFRA-OPS-011
    @Test
    void takesParametersFromCommittedFile() {
        Shell.Result r = deploy("no\n", existingStack());
        String create = r.callsMatching("cloudformation create-change-set").stream().findFirst()
                .orElseThrow(() -> new AssertionError("no create-change-set call"));
        assertTrue(create.matches(".*--parameters file://\\S*infra/deedleague-params\\.json.*"), create);
    }
}

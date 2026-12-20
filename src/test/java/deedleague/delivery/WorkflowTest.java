package deedleague.delivery;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks of {@code .github/workflows/build-and-deploy.yml}, read as YAML. Contract: two jobs,
 * {@code build} and {@code deploy}; the manual run's input is named {@code ref}.
 */
class WorkflowTest {

    static final Path WORKFLOW = Path.of(".github/workflows/build-and-deploy.yml");
    static final Set<String> ALLOWED = Set.of("actions/checkout", "actions/setup-java", "gradle/actions/setup-gradle",
            "actions/upload-artifact", "actions/download-artifact");

    private static String text() {
        try {
            assertTrue(Files.exists(WORKFLOW), "missing " + WORKFLOW);
            return Files.readString(WORKFLOW);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<Object, Object> workflow() {
        return (Map<Object, Object>) new Yaml(new SafeConstructor(new LoaderOptions())).load(text());
    }

    /** {@code on:} reads as the boolean true in YAML 1.1. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> triggers() {
        Map<Object, Object> w = workflow();
        Object on = w.containsKey("on") ? w.get("on") : w.get(Boolean.TRUE);
        assertNotNull(on, "no triggers");
        return (Map<String, Object>) on;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> job(String name) {
        Map<String, Object> jobs = (Map<String, Object>) workflow().get("jobs");
        assertNotNull(jobs, "no jobs");
        assertTrue(jobs.containsKey(name), "no job " + name + ": " + jobs.keySet());
        return (Map<String, Object>) jobs.get(name);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> steps(String job) {
        return (List<Map<String, Object>>) job(job).get("steps");
    }

    private static String condition(String job) {
        return String.valueOf(job(job).getOrDefault("if", ""));
    }

    private static String all(Object o) {
        return String.valueOf(o);
    }

    private static Map<String, Object> stepUsing(String job, String action) {
        return steps(job).stream().filter(s -> String.valueOf(s.get("uses")).startsWith(action + "@")).findFirst()
                .orElseThrow(() -> new AssertionError(job + " does not use " + action));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> with(Map<String, Object> step) {
        return (Map<String, Object>) step.getOrDefault("with", Map.of());
    }

    // @spec DLV-BUILD-001
    @Test
    void buildRunsOnPushesForkPullRequestsAndByHand() {
        Map<String, Object> on = triggers();
        assertTrue(on.containsKey("push"), "no push trigger");
        Object push = on.get("push");
        assertTrue(push == null || !all(push).contains("branches:") || all(push).contains("'**'") || all(push).contains("**"),
                "push is limited to some branches: " + push);
        assertTrue(all(on.get("pull_request")).contains("main"), "pull requests into main do not build: " + on.get("pull_request"));
        assertTrue(on.containsKey("workflow_dispatch"), "cannot be started by hand");
        String cond = condition("build");
        assertTrue(cond.contains("github.event_name != 'pull_request'")
                && cond.contains("github.event.pull_request.head.repo.full_name != github.repository"),
                "the build job does not skip pull requests from this repository's own branches: " + cond);
    }

    // @spec DLV-BUILD-002
    @Test
    void buildRunsGradleOnUbuntuWithJava21() {
        assertEquals("ubuntu-latest", job("build").get("runs-on"));
        Map<String, Object> java = with(stepUsing("build", "actions/setup-java"));
        assertEquals("21", all(java.get("java-version")));
        assertEquals("temurin", java.get("distribution"));
        stepUsing("build", "gradle/actions/setup-gradle");
        assertTrue(all(with(stepUsing("build", "actions/checkout")).get("ref")).contains("inputs.ref"), "a manual run does not build its commit");
        assertTrue(steps("build").stream().anyMatch(s -> all(s.get("run")).contains("./gradlew build")), "no ./gradlew build");
    }

    /** The file modes git stores, so Linux can run them: Windows checkouts do not show them. */
    // @spec DLV-BUILD-002, DLV-DEPLOY-004
    @Test
    void gradlewAndTheDeployScriptAreStoredAsExecutable() throws Exception {
        for (String file : List.of("gradlew", "delivery/deploy-app.sh")) {
            Process git = new ProcessBuilder("git", "ls-files", "-s", "--", file).redirectErrorStream(true).start();
            String out = new String(git.getInputStream().readAllBytes()).strip();
            assertEquals(0, git.waitFor(), out);
            assertTrue(out.startsWith("100755 "), file + " is not stored as executable: " + out);
        }
    }

    // @spec DLV-BUILD-003
    @Test
    void testReportsKeptForAWeekOnFailure() {
        Map<String, Object> upload = steps("build").stream()
                .filter(s -> String.valueOf(s.get("uses")).startsWith("actions/upload-artifact@") && all(with(s).get("path")).contains("build/reports"))
                .findFirst().orElseThrow(() -> new AssertionError("test reports are not kept"));
        assertEquals("failure()", all(upload.get("if")).replace("${{", "").replace("}}", "").strip());
        assertEquals("7", all(with(upload).get("retention-days")));
    }

    // @spec DLV-BUILD-004
    @Test
    void jarKeptForDeployment() {
        Map<String, Object> upload = steps("build").stream()
                .filter(s -> String.valueOf(s.get("uses")).startsWith("actions/upload-artifact@") && all(with(s).get("path")).contains("build/libs"))
                .findFirst().orElseThrow(() -> new AssertionError("the jar is not kept"));
        String cond = all(upload.get("if"));
        assertTrue(cond.contains("refs/heads/main") && cond.contains("workflow_dispatch"), "jar kept on the wrong runs: " + cond);
        assertTrue(cond.contains("success()"), "a failed build's jar would be kept: " + cond);
    }

    // @spec DLV-DEPLOY-001
    @Test
    void deployOnlyAfterABuildOnMainOrByHandWhileEnabled() {
        assertEquals("build", all(job("deploy").get("needs")));
        String cond = condition("deploy");
        assertTrue(cond.contains("vars.DEPLOY_ENABLED == 'true'"), cond);
        assertTrue(cond.contains("github.ref == 'refs/heads/main'") && cond.contains("github.event_name == 'push'"), cond);
        assertTrue(cond.contains("github.event_name == 'workflow_dispatch'"), cond);
    }

    // @spec DLV-DEPLOY-002
    @Test
    @SuppressWarnings("unchecked")
    void oneDeploymentAtATimeNeverCancelled() {
        Map<String, Object> concurrency = (Map<String, Object>) job("deploy").get("concurrency");
        assertNotNull(concurrency, "no concurrency group");
        assertEquals("deploy", all(concurrency.get("group")));
        assertEquals(Boolean.FALSE, concurrency.get("cancel-in-progress"));
    }

    // @spec DLV-DEPLOY-003
    @Test
    @SuppressWarnings("unchecked")
    void manualRunTakesTheCommit() {
        Map<String, Object> dispatch = (Map<String, Object>) triggers().get("workflow_dispatch");
        Map<String, Object> inputs = (Map<String, Object>) dispatch.get("inputs");
        Map<String, Object> ref = (Map<String, Object>) inputs.get("ref");
        assertEquals("main", ref.get("default"));
        assertEquals("string", ref.get("type"));
    }

    // @spec DLV-DEPLOY-004
    @Test
    @SuppressWarnings("unchecked")
    void deployRunsTheScriptWithItsSettings() {
        Map<String, Object> run = steps("deploy").stream().filter(s -> all(s.get("run")).contains("delivery/deploy-app.sh"))
                .findFirst().orElseThrow(() -> new AssertionError("the deploy job does not run delivery/deploy-app.sh"));
        Map<String, Object> env = (Map<String, Object>) run.get("env");
        assertEquals("${{ secrets.DEPLOY_SSH_KEY }}", env.get("DEPLOY_SSH_KEY"));
        assertEquals("${{ secrets.DEPLOY_KNOWN_HOSTS }}", env.get("DEPLOY_KNOWN_HOSTS"));
        assertEquals("${{ vars.DEPLOY_HOST }}", env.get("DEPLOY_HOST"));
        assertEquals("${{ vars.APP_URL }}", env.get("APP_URL"));
        assertTrue(all(env.get("JAR")).endsWith(".jar") || all(run.get("run")).contains(".jar"), "no jar given: " + run);
        stepUsing("deploy", "actions/download-artifact");
    }

    // @spec DLV-DEPLOY-005
    @Test
    void automaticDeploysOfAnOlderCommitAreSkipped() {
        List<Map<String, Object>> steps = steps("deploy");
        Map<String, Object> head = steps.stream().filter(s -> all(s.get("run")).contains("commits/main")).findFirst()
                .orElseThrow(() -> new AssertionError("the deploy job does not look up the head of main"));
        assertEquals("head", head.get("id"));
        String run = all(head.get("run"));
        assertTrue(run.contains("GITHUB_SHA") && run.contains("current=") && run.contains("GITHUB_OUTPUT"), run);
        assertTrue(run.contains("workflow_dispatch"), "a manual run would be skipped: " + run);
        for (Map<String, Object> s : steps.subList(steps.indexOf(head) + 1, steps.size())) {
            assertTrue(all(s.get("if")).contains("steps.head.outputs.current == 'true'"), "runs for an older commit: " + s);
        }
    }

    // @spec DLV-WF-001
    @Test
    void onlyPinnedOwnActions() {
        Pattern pinned = Pattern.compile("[0-9a-f]{40}");
        List<String> uses = new ArrayList<>();
        for (String j : List.of("build", "deploy")) {
            for (Map<String, Object> s : steps(j)) {
                if (s.containsKey("uses")) {
                    uses.add(String.valueOf(s.get("uses")));
                }
            }
        }
        assertFalse(uses.isEmpty());
        for (String u : uses) {
            String[] parts = u.split("@", 2);
            assertTrue(ALLOWED.contains(parts[0]), "action not allowed: " + u);
            assertTrue(parts.length == 2 && pinned.matcher(parts[1]).matches(), "not pinned to a full commit: " + u);
        }
    }

    // @spec DLV-WF-002
    @Test
    void readOnlyPermissions() {
        assertEquals(Map.of("contents", "read"), workflow().get("permissions"));
        for (String j : List.of("build", "deploy")) {
            Object p = job(j).get("permissions");
            assertTrue(p == null || Map.of("contents", "read").equals(p), j + " asks for more: " + p);
        }
    }

    // @spec DLV-WF-003
    @Test
    void secretsOnlyInTheDeployJob() {
        assertFalse(all(job("build")).contains("secrets."), "the build job sees secrets");
        assertFalse(all(workflow().get("env")).contains("secrets."), "secrets are given to every job");
        assertTrue(all(job("deploy")).contains("secrets.DEPLOY_SSH_KEY"));
    }

    // @spec DLV-WF-004
    @Test
    void manualInputOnlyThroughTheEnvironment() {
        for (String j : List.of("build", "deploy")) {
            for (Map<String, Object> s : steps(j)) {
                String run = all(s.get("run"));
                assertFalse(run.contains("${{ inputs.") || run.contains("${{ github.event.inputs.") || run.contains("${{inputs."),
                        "the manual input is written into a script: " + run);
            }
        }
    }

    // @spec DLV-WF-005
    @Test
    void jobsHaveTimeouts() {
        assertEquals(45, ((Number) job("build").get("timeout-minutes")).intValue());
        assertEquals(15, ((Number) job("deploy").get("timeout-minutes")).intValue());
    }
}

package deedleague.delivery;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Runs delivery/deploy-app.sh against stand-in ssh, scp, curl and sleep. */
class DeployAppScriptTest {

    static final String KEY = "-----BEGIN OPENSSH PRIVATE KEY-----\nb3BlbnNzaC1rZXktdjEAAAAAtestkeyZq7Kx2\n-----END OPENSSH PRIVATE KEY-----\n";
    static final String KNOWN_HOSTS = "203.0.113.10 ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIHostKeyForTests";
    static final String TARGET = "deploy@203.0.113.10";
    static final String KEEP = "sudo -n install -o root -g root -m 0644 /opt/deedleague/app.jar /opt/deedleague/app.previous.jar";
    static final String INSTALL = "sudo -n install -o root -g root -m 0644 /home/deploy/app.jar /opt/deedleague/app.jar";
    static final String RESTORE = "sudo -n install -o root -g root -m 0644 /opt/deedleague/app.previous.jar /opt/deedleague/app.jar";
    static final String RESTART = "sudo -n systemctl restart deedleague";

    @TempDir
    Path work;
    @TempDir
    Path stubs;

    private DeployHarness.Result deploy(Map<String, String> env) {
        return DeployHarness.run(env, work, stubs);
    }

    private static String health(int unhealthy, String last) {
        return String.join(",", Collections.nCopies(unhealthy, "503")) + (last == null ? "" : "," + last);
    }

    private static String read(Path p) {
        try {
            return Files.readString(p).replace("\r\n", "\n");
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    // @spec DLV-SCRIPT-001
    @Test
    void connectsAsDeployWithTheGivenKeyAndPinnedHostKey() throws IOException {
        DeployHarness.Result r = deploy(Map.of("STUB_HAS_JAR", "1"));
        assertEquals(0, r.exit(), r.output());
        List<String> connections = new ArrayList<>(r.matching("ssh|"));
        connections.addAll(r.matching("scp|"));
        assertFalse(connections.isEmpty());
        for (String c : connections) {
            assertTrue(c.contains(TARGET), "not to deploy@host: " + c);
            for (String option : List.of("StrictHostKeyChecking=yes", "IdentitiesOnly=yes", "ConnectTimeout=30", "BatchMode=yes",
                    "UserKnownHostsFile=", "GlobalKnownHostsFile=/dev/null")) {
                assertTrue(c.contains(option), "missing " + option + ": " + c);
            }
            assertTrue(c.contains("-i "), "no key given: " + c);
        }
        assertEquals(KEY.strip(), read(r.capture().resolve("key-1")).strip(), "connected with another key");
        assertEquals(KNOWN_HOSTS, read(r.capture().resolve("known-hosts-1")).strip(), "checked against other host keys");
    }

    // @spec DLV-SCRIPT-001, DLV-SCRIPT-008
    @Test
    void aHostKeyThatDoesNotMatchStopsBeforeCopying() {
        DeployHarness.Result r = deploy(Map.of("STUB_BAD_HOST_KEY", "1", "STUB_HAS_JAR", "1"));
        assertNotEquals(0, r.exit());
        assertEquals(List.of(), r.matching("scp|"), "copied before the host key was checked");
        assertEquals(List.of(), r.matching("sudo"), "ran commands after a host key mismatch");
        assertTrue(r.output().toLowerCase().contains("host key"), r.output());
    }

    // @spec DLV-SCRIPT-002
    @Test
    void uploadsTheJar() {
        DeployHarness.Result r = deploy(Map.of());
        List<String> copies = r.matching("scp|");
        assertEquals(1, copies.size(), r.calls().toString());
        assertTrue(copies.get(0).contains(DeployHarness.slashes(work.resolve("deedleague.jar"))), copies.get(0));
        assertTrue(copies.get(0).endsWith(TARGET + ":/home/deploy/app.jar"), copies.get(0));
    }

    // @spec DLV-SCRIPT-003, DLV-SCRIPT-004
    @Test
    void keepsTheInstalledJarThenInstallsAndRestarts() {
        DeployHarness.Result r = deploy(Map.of("STUB_HAS_JAR", "1"));
        assertEquals(0, r.exit(), r.output());
        int upload = r.index("scp|");
        int keep = r.index(KEEP);
        int install = r.index(INSTALL);
        int restart = r.index(RESTART);
        assertTrue(upload >= 0 && keep > upload && install > keep && restart > install, "order: " + r.calls());
        assertEquals(1, r.matching(RESTART).size());
        assertEquals(List.of(), r.matching(RESTORE));
    }

    // @spec DLV-SCRIPT-003
    @Test
    void nothingToKeepOnAFirstDeployment() {
        DeployHarness.Result r = deploy(Map.of());
        assertEquals(0, r.exit(), r.output());
        assertEquals(List.of(), r.matching(KEEP));
        assertEquals(1, r.matching(INSTALL).size());
    }

    // @spec DLV-SCRIPT-005
    @Test
    void waitsForTheAppToAnswer() {
        DeployHarness.Result r = deploy(Map.of("STUB_HAS_JAR", "1", "STUB_HEALTH", "000,502,401"));
        assertEquals(0, r.exit(), r.output());
        List<String> checks = r.matching("curl|");
        assertEquals(3, checks.size(), r.calls().toString());
        for (String c : checks) {
            assertTrue(c.contains("https://deedleague.example/api/me"), c);
        }
        assertEquals(2, r.matching("sleep|5").size(), "not 5 seconds between checks: " + r.calls());
        assertTrue(r.index("curl|") > r.index(RESTART), "checked before restarting");
    }

    // @spec DLV-SCRIPT-005, DLV-SCRIPT-006
    @Test
    void rollsBackWhenTheNewJarNeverAnswersAndSaysItWorked() {
        DeployHarness.Result r = deploy(Map.of("STUB_HAS_JAR", "1", "STUB_HEALTH", health(24, "401")));
        assertNotEquals(0, r.exit(), "a rolled-back deployment succeeded");
        int restore = r.index(RESTORE);
        assertTrue(restore > 0, "did not roll back: " + r.calls());
        List<String> afterRestore = r.calls().subList(restore, r.calls().size());
        assertTrue(afterRestore.stream().anyMatch(c -> c.contains(RESTART)), "did not restart after rolling back");
        assertEquals(25, r.matching("curl|").size(), "not 24 checks (2 minutes) before rolling back, then a check after");
        assertTrue(r.output().toLowerCase().contains("rolled back") && r.output().toLowerCase().contains("healthy"), r.output());
        assertFalse(r.output().toLowerCase().contains("rollback did not"), r.output());
    }

    // @spec DLV-SCRIPT-006
    @Test
    void saysSoWhenTheRollbackDoesNotHelpEither() {
        DeployHarness.Result r = deploy(Map.of("STUB_HAS_JAR", "1", "STUB_HEALTH", "503"));
        assertNotEquals(0, r.exit());
        assertEquals(48, r.matching("curl|").size(), "not 2 minutes of checks before and after rolling back");
        assertEquals(1, r.matching(RESTORE).size());
        assertTrue(r.output().toLowerCase().contains("rollback did not"), r.output());
    }

    // @spec DLV-SCRIPT-007
    @Test
    void nothingToRollBackTo() {
        DeployHarness.Result r = deploy(Map.of("STUB_HEALTH", "503"));
        assertNotEquals(0, r.exit());
        assertEquals(List.of(), r.matching(RESTORE));
        assertEquals(24, r.matching("curl|").size());
        assertTrue(r.output().toLowerCase().contains("nothing to roll back to"), r.output());
    }

    // @spec DLV-SCRIPT-008
    @Test
    void aFailedUploadStopsAndSaysSo() {
        DeployHarness.Result r = deploy(Map.of("STUB_FAIL", "scp", "STUB_HAS_JAR", "1"));
        assertNotEquals(0, r.exit());
        assertEquals(List.of(), r.matching("sudo"), "carried on after the upload failed");
        assertTrue(r.output().toLowerCase().contains("upload"), r.output());
    }

    // @spec DLV-SCRIPT-008
    @Test
    void aFailedRestartStopsAndSaysSo() {
        DeployHarness.Result r = deploy(Map.of("STUB_FAIL", "systemctl restart", "STUB_HAS_JAR", "1"));
        assertNotEquals(0, r.exit());
        assertEquals(List.of(), r.matching("curl|"), "health-checked after a failed restart");
        assertTrue(r.output().toLowerCase().contains("restart"), r.output());
    }

    // @spec DLV-SCRIPT-009
    @Test
    void keyNeverPrintedAndItsFilesRemoved() throws IOException {
        for (Map<String, String> env : List.of(Map.<String, String>of(), Map.of("STUB_HEALTH", "503"), Map.of("STUB_BAD_HOST_KEY", "1"))) {
            DeployHarness.Result r = deploy(env);
            assertFalse(r.output().contains("testkeyZq7Kx2"), "the key was printed");
            Path paths = r.capture().resolve("paths");
            assertTrue(Files.exists(paths), "no key file was given to ssh or scp");
            for (String p : Files.readAllLines(paths)) {
                Path file = Path.of(p.startsWith("/") && p.length() > 2 && p.charAt(2) == '/' ? p.charAt(1) + ":" + p.substring(2) : p);
                assertFalse(Files.exists(file), "left behind: " + p + " (" + env + ")");
            }
            Files.delete(paths);
            try (var files = Files.list(r.capture())) {
                for (Path f : files.toList()) {
                    Files.delete(f);
                }
            }
        }
    }
}

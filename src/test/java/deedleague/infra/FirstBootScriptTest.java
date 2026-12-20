package deedleague.infra;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Static checks of the app instance's first-boot script (the template's UserData).
 * The script's real behaviour is verified on a live instance with the runbook's checklist.
 */
class FirstBootScriptTest {

    private String script;
    private List<String> code;

    @BeforeEach
    void load() {
        script = Infra.userData();
        code = Infra.codeLines(script);
    }

    private boolean anyLine(String regex) {
        Pattern p = Pattern.compile(regex);
        return code.stream().anyMatch(l -> p.matcher(l).find());
    }

    private String unit() {
        return Infra.requireHeredoc(script, "/etc/systemd/system/deedleague.service");
    }

    private static boolean hasLine(String body, String line) {
        return body.lines().map(String::strip).anyMatch(line::equals);
    }

    // @spec INFRA-BOOT-001
    @Test
    void appliesPendingPackageUpdates() {
        assertTrue(anyLine("\\bapt-get\\b.*\\bupdate\\b"), "no apt-get update");
        assertTrue(anyLine("\\bapt-get\\b.*\\s-y\\b.*\\b(upgrade|full-upgrade|dist-upgrade)\\b")
                        || anyLine("\\bapt-get\\b.*\\b(upgrade|full-upgrade|dist-upgrade)\\b.*\\s-y\\b"),
                "no non-interactive apt-get upgrade");
    }

    // @spec INFRA-BOOT-002
    @Test
    void enablesUnattendedSecurityUpgrades() {
        String periodic = Infra.requireHeredoc(script, "/etc/apt/apt.conf.d/20auto-upgrades");
        assertTrue(hasLine(periodic, "APT::Periodic::Update-Package-Lists \"1\";"));
        assertTrue(hasLine(periodic, "APT::Periodic::Unattended-Upgrade \"1\";"));
    }

    // @spec INFRA-BOOT-003
    @Test
    void rebootsAutomaticallyAt0400WhenRequired() {
        String conf = String.join("\n", Infra.heredocsUnder(script, "/etc/apt/apt.conf.d/"));
        assertTrue(hasLine(conf, "Unattended-Upgrade::Automatic-Reboot \"true\";"));
        assertTrue(hasLine(conf, "Unattended-Upgrade::Automatic-Reboot-Time \"04:00\";"));
    }

    // @spec INFRA-BOOT-004
    @Test
    void installsJava21Runtime() {
        assertTrue(anyLine("\\bapt-get\\b.*\\binstall\\b.*\\bopenjdk-21-jre-headless\\b"));
    }

    // @spec INFRA-BOOT-005
    @Test
    void installsCaddyFromOfficialRepository() {
        assertTrue(script.contains("https://dl.cloudsmith.io/public/caddy/stable/"),
                "Caddy's official package repository is not configured");
        assertTrue(anyLine("\\bapt-get\\b.*\\binstall\\b.*\\scaddy\\b"));
    }

    // @spec INFRA-BOOT-006
    @Test
    void createsDeedleagueSystemUserWithoutLoginShell() {
        String line = code.stream().filter(l -> l.matches(".*\\buseradd\\b.*\\sdeedleague$"))
                .findFirst().orElseThrow(() -> new AssertionError("no useradd ... deedleague"));
        assertTrue(line.matches(".*\\s(--system|-r)\\b.*"), "deedleague must be a system user: " + line);
        assertTrue(line.matches(".*\\s(--shell|-s)\\s+/usr/sbin/nologin\\b.*"), "deedleague must have no login shell: " + line);
    }

    // @spec INFRA-BOOT-007
    @Test
    void createsAppDirectories() {
        assertTrue(anyLine("\\b(mkdir|install\\s+-d)\\b.*\\s/opt/deedleague(\\s|$)"), "/opt/deedleague not created");
        assertTrue(anyLine("\\b(mkdir|install\\s+-d)\\b.*\\s/etc/deedleague(\\s|$)"), "/etc/deedleague not created");
    }

    // @spec INFRA-BOOT-008
    @Test
    void installsAndEnablesDeedleagueService() {
        String unit = unit();
        assertTrue(hasLine(unit, "User=deedleague"));
        assertTrue(hasLine(unit, "EnvironmentFile=/etc/deedleague/deedleague.env"));
        assertTrue(hasLine(unit, "Restart=on-failure"));
        assertTrue(unit.lines().anyMatch(l -> l.strip().matches("ExecStart=\\S*java\\b.*-jar /opt/deedleague/app\\.jar.*")),
                "ExecStart must run java -jar /opt/deedleague/app.jar");
        assertTrue(anyLine("\\bsystemctl\\b.*\\benable\\b.*\\bdeedleague(\\.service)?\\b"), "service not enabled");
    }

    // @spec INFRA-BOOT-009
    @Test
    void serviceStartsOnlyWhenJarAndEnvFileExist() {
        String unit = unit();
        assertTrue(hasLine(unit, "ConditionPathExists=/opt/deedleague/app.jar"));
        assertTrue(hasLine(unit, "ConditionPathExists=/etc/deedleague/deedleague.env"));
    }

    // @spec INFRA-NET-003
    @Test
    void serviceBindsToLoopbackPort8080() {
        String unit = unit();
        boolean viaEnv = unit.contains("SERVER_ADDRESS=127.0.0.1") && unit.contains("SERVER_PORT=8080");
        boolean viaArgs = unit.contains("--server.address=127.0.0.1") && unit.contains("--server.port=8080");
        assertTrue(viaEnv || viaArgs, "service must set the bind address 127.0.0.1 and port 8080");
    }

    // @spec INFRA-BOOT-010
    @Test
    void createsDeployUserWithOnlyDeployKey() {
        assertTrue(anyLine("\\buseradd\\b.*\\sdeploy$"), "no useradd ... deploy");
        List<String> writes = code.stream().filter(l -> l.contains("/home/deploy/.ssh/authorized_keys")
                && (l.contains(">") || l.contains("tee"))).toList();
        assertEquals(1, writes.size(), "deploy's authorized_keys must be written exactly once: " + writes);
        String write = writes.get(0);
        assertTrue(write.contains("${DeploySshPublicKey}"), "deploy key not written: " + write);
        assertFalse(write.contains("${AdminSshPublicKey}"), "admin key must not be authorized for deploy");
        assertFalse(write.contains(">>") || write.contains("tee -a"), "deploy's authorized_keys must be overwritten, not appended");
    }

    // @spec INFRA-BOOT-011
    @Test
    void sudoersAllowsDeployExactlyFourCommands() {
        List<String> rules = Infra.heredocsUnder(script, "/etc/sudoers.d/").stream()
                .flatMap(String::lines).map(String::strip)
                .filter(l -> !l.isEmpty() && !l.startsWith("#"))
                .toList();
        assertEquals(1, rules.size(), "expected exactly one sudoers rule: " + rules);
        String rule = rules.get(0);
        assertTrue(rule.startsWith("deploy ALL=(root) NOPASSWD: "), "unexpected rule head: " + rule);
        Set<String> commands = Arrays.stream(rule.substring("deploy ALL=(root) NOPASSWD: ".length()).split(","))
                .map(String::strip).collect(Collectors.toSet());
        assertEquals(Set.of(
                "/usr/bin/install -o root -g root -m 0644 /opt/deedleague/app.jar /opt/deedleague/app.previous.jar",
                "/usr/bin/install -o root -g root -m 0644 /home/deploy/app.jar /opt/deedleague/app.jar",
                "/usr/bin/install -o root -g root -m 0644 /opt/deedleague/app.previous.jar /opt/deedleague/app.jar",
                "/usr/bin/systemctl restart deedleague"), commands);
        assertTrue(anyLine("\\bvisudo\\s+-c"), "sudoers file must be checked with visudo -c");
    }

    // @spec INFRA-BOOT-012
    @Test
    void authorizesAdminKeyForUbuntu() {
        assertTrue(code.stream().anyMatch(l -> l.contains("${AdminSshPublicKey}")
                && l.contains("/home/ubuntu/.ssh/authorized_keys")), "admin key not authorized for ubuntu");
    }

    // @spec INFRA-BOOT-013
    @Test
    void writesCompletionMarkerLast() {
        assertEquals("touch /var/lib/deedleague/bootstrap-complete", code.get(code.size() - 1));
    }

    // @spec INFRA-BOOT-014
    @Test
    void stopsOnFirstFailure() {
        assertTrue(script.startsWith("#!/bin/bash") || script.startsWith("#!/usr/bin/env bash"),
                "first-boot script must start with a bash shebang");
        assertEquals("set -euo pipefail", code.get(0), "first command must be set -euo pipefail");
    }

    // @spec INFRA-BOOT-015
    @Test
    void leavesTimeZoneAtUtc() {
        assertFalse(anyLine("\\bset-timezone\\s+(?!(UTC|Etc/UTC)\\b)"), "time zone changed from UTC");
        assertFalse(script.contains("/etc/localtime"), "script must not touch /etc/localtime");
        assertFalse(script.contains("/etc/timezone"), "script must not touch /etc/timezone");
    }

    // @spec INFRA-BOOT-016
    @Test
    void neverRebootsDuringFirstBoot() {
        assertFalse(anyLine("^(sudo\\s+)?(reboot|shutdown\\s+-r|systemctl\\s+reboot)\\b"), "first-boot script reboots");
    }

    // @spec INFRA-NET-002
    @Test
    void sshRejectsPasswordAuthentication() {
        String conf = String.join("\n", Infra.heredocsUnder(script, "/etc/ssh/sshd_config.d/"));
        assertTrue(hasLine(conf, "PasswordAuthentication no"));
        assertTrue(anyLine("\\bsystemctl\\s+(restart|reload)\\s+ssh(\\.service)?\\b"), "ssh not reloaded");
    }

    // @spec INFRA-NET-004
    @Test
    void caddyServesDomainAndProxiesEverythingToApp() {
        List<String> lines = Infra.requireHeredoc(script, "/etc/caddy/Caddyfile").lines()
                .map(String::strip).filter(l -> !l.isEmpty() && !l.startsWith("#")).toList();
        assertEquals("${DomainName} {", lines.get(0));
        assertTrue(lines.contains("reverse_proxy 127.0.0.1:8080"));
        assertEquals(1, lines.stream().filter(l -> l.endsWith("{")).count(), "Caddyfile must have a single site block");
    }
}

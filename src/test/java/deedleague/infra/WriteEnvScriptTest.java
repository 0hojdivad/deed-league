package deedleague.infra;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Runs infra/write-env.sh against stub aws and ssh commands. */
class WriteEnvScriptTest {

    static final Set<String> DERIVED = Set.of(
            "SPRING_DATASOURCE_URL", "SPRING_DATASOURCE_USERNAME", "SPRING_DATASOURCE_PASSWORD");
    static final String FACEBOOK_SECRET = "fb-secret-Wm4Rt9";

    @TempDir
    Path work;
    @TempDir
    Path stubs;

    private List<String> prompted;
    private Shell.Result result;

    /** Variable names in .env.example, in order. */
    static List<String> exampleNames() {
        return Infra.read(Infra.ENV_EXAMPLE).lines()
                .map(String::strip)
                .filter(l -> !l.isEmpty() && !l.startsWith("#"))
                .map(l -> l.split("=", 2)[0].strip())
                .toList();
    }

    static String answerFor(String name) {
        return name.equals("FACEBOOK_CLIENT_SECRET") ? FACEBOOK_SECRET : "value-for-" + name;
    }

    @BeforeEach
    void runScript() {
        prompted = exampleNames().stream().filter(n -> !DERIVED.contains(n)).toList();
        StringBuilder stdin = new StringBuilder();
        prompted.forEach(n -> stdin.append(answerFor(n)).append('\n'));
        result = Shell.run(Infra.WRITE_ENV, stdin.toString(), Map.of(), work, stubs);
        assertEquals(0, result.exit(), "write-env.sh failed:\n" + result.output());
    }

    /** The ssh call that installs the environment file, and the file content it streamed. */
    private int installCallIndex() {
        List<String> ssh = result.calls().stream().filter(c -> c.startsWith("ssh|")).toList();
        for (int i = 0; i < ssh.size(); i++) {
            if (ssh.get(i).contains("/etc/deedleague/deedleague.env")) {
                return i;
            }
        }
        throw new AssertionError("no ssh call installs /etc/deedleague/deedleague.env: " + ssh);
    }

    private String installCall() {
        return result.calls().stream().filter(c -> c.startsWith("ssh|")).toList().get(installCallIndex());
    }

    private Map<String, String> envFile() {
        String content = result.sshInputs().get(installCallIndex());
        Map<String, String> vars = new LinkedHashMap<>();
        content.lines().map(String::strip).filter(l -> !l.isEmpty() && !l.startsWith("#")).forEach(l -> {
            String[] kv = l.split("=", 2);
            vars.put(kv[0], kv.length > 1 ? kv[1] : "");
        });
        return vars;
    }

    // @spec INFRA-SEC-003
    @Test
    void readsDatabaseEndpointAndPasswordWithAwsCli() {
        assertFalse(result.calls().stream().filter(c -> c.contains("lightsail get-relational-database ")
                && c.contains("deedleague-db")).toList().isEmpty(), "endpoint not read from deedleague-db");
        assertFalse(result.calls().stream().filter(c -> c.contains("get-relational-database-master-user-password")
                && c.contains("deedleague-db")).toList().isEmpty(), "password not read from deedleague-db");
    }

    // @spec INFRA-SEC-004
    @Test
    void setsJdbcUrlWithTlsRequired() {
        assertEquals("jdbc:postgresql://" + Shell.DB_ENDPOINT + ":5432/deedleague?sslmode=require",
                envFile().get("SPRING_DATASOURCE_URL"));
    }

    // @spec INFRA-SEC-005
    @Test
    void setsDatabaseUserAndPassword() {
        assertEquals("deedleague", envFile().get("SPRING_DATASOURCE_USERNAME"));
        assertEquals(Shell.DB_PASSWORD, envFile().get("SPRING_DATASOURCE_PASSWORD"));
    }

    // @spec INFRA-SEC-006
    @Test
    void promptsForEveryNonDerivedExampleVariable() {
        Map<String, String> env = envFile();
        for (String name : prompted) {
            assertEquals(answerFor(name), env.get(name), "value typed for " + name + " not written");
        }
    }

    // @spec INFRA-SEC-007
    @Test
    void readsFacebookSecretWithoutEcho() {
        String source = Infra.read(Infra.WRITE_ENV);
        assertTrue(Pattern.compile("\\bread\\s+(-[a-zA-Z]*s[a-zA-Z]*\\b|.*\\s-s\\b)").matcher(source).find(),
                "write-env.sh never reads input silently (read -s)");
    }

    // @spec INFRA-SEC-008
    @Test
    void installsEnvFileOverSshAsRootMode0600() {
        String call = installCall();
        assertTrue(call.contains("ubuntu@" + Shell.STATIC_IP), "must connect as ubuntu to the static IP: " + call);
        assertTrue(call.contains("install") && call.contains("-o root") && call.contains("-m 0600"),
                "must install the file owned by root with mode 0600: " + call);
        assertEquals(Set.copyOf(exampleNames()), envFile().keySet(),
                "environment file must contain exactly the variables listed in .env.example");
    }

    // @spec INFRA-SEC-009
    @Test
    void writesNoSecretToLocalDisk() throws IOException {
        List<Path> leaks = new ArrayList<>();
        try (Stream<Path> files = Files.walk(work)) {
            for (Path f : files.filter(Files::isRegularFile).toList()) {
                String content = Files.readString(f, StandardCharsets.ISO_8859_1);
                if (content.contains(Shell.DB_PASSWORD) || content.contains(FACEBOOK_SECRET)) {
                    leaks.add(f);
                }
            }
        }
        assertTrue(leaks.isEmpty(), "secrets written to local disk: " + leaks);
    }

    // @spec INFRA-SEC-010
    @Test
    void printsNoSecret() {
        assertFalse(result.output().contains(Shell.DB_PASSWORD), "database password printed");
        assertFalse(result.output().contains(FACEBOOK_SECRET), "Facebook client secret printed");
    }

    // @spec INFRA-SEC-012
    @Test
    void restartsServiceWhenJarIsInstalled() {
        assertTrue(result.calls().stream().anyMatch(c -> c.startsWith("ssh|")
                        && c.contains("/opt/deedleague/app.jar") && c.contains("systemctl restart deedleague")),
                "no ssh call restarts deedleague conditional on /opt/deedleague/app.jar");
    }

    // @spec INFRA-SEC-013
    @Test
    void neverReadsExistingEnvFileBack() {
        Pattern reads = Pattern.compile("\\b(cat|head|tail|less|more|grep|cp|scp|base64)\\b[^|;&]*deedleague\\.env");
        assertTrue(result.calls().stream().filter(c -> c.startsWith("ssh|")).noneMatch(c -> reads.matcher(c).find()),
                "an ssh call reads the environment file back");
        assertTrue(result.calls().stream().noneMatch(c -> c.startsWith("aws|") && c.contains("deedleague.env")));
    }
}

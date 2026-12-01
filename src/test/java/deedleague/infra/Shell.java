package deedleague.infra;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Runs the infra shell scripts under bash with stub {@code aws} and {@code ssh} commands first on
 * PATH, so no real AWS call or SSH connection is made.
 *
 * <p>Stub contract the scripts are written against:
 * <ul>
 *   <li>Every stub call is appended to the log as {@code aws|region=<AWS_REGION>|<args>} or
 *       {@code ssh|<args>}.</li>
 *   <li>{@code aws} answers {@code --output text} style: one value per call.
 *       {@code get-relational-database} prints the endpoint address,
 *       {@code get-relational-database-master-user-password} the password, {@code get-static-ip}
 *       the address, {@code describe-stacks} a status (or fails when the stack does not exist).
 *       {@code describe-change-set} prints tab-separated lines of Action, LogicalResourceId,
 *       ResourceType and Replacement, or, for a change set without changes, its status reason.
 *       {@code wait change-set-create-complete} fails for a change set without changes.</li>
 *   <li>{@code ssh} saves its standard input to {@code <ssh-dir>/stdin-N}.</li>
 * </ul>
 */
final class Shell {

    static final String DB_ENDPOINT = "ls-test.abc123.eu-west-2.rds.amazonaws.com";
    static final String DB_PASSWORD = "db-pass-Zq7Kx2";
    static final String STATIC_IP = "203.0.113.10";

    record Result(int exit, String stdout, String stderr, List<String> calls, List<String> sshInputs) {
        String output() {
            return stdout + stderr;
        }

        List<String> callsMatching(String fragment) {
            return calls.stream().filter(c -> c.contains(fragment)).toList();
        }
    }

    private static final String AWS_STUB = """
            #!/usr/bin/env bash
            printf '%s\\n' "aws|region=${AWS_REGION:-${AWS_DEFAULT_REGION:-}}|$*" >> "$STUB_LOG"
            args=" $* "
            case "$args" in
              *" get-relational-database-master-user-password "*) echo "$STUB_DB_PASSWORD" ;;
              *" get-relational-database "*) echo "$STUB_DB_ENDPOINT" ;;
              *" get-static-ip "*) echo "$STUB_STATIC_IP" ;;
              *" describe-stacks "*)
                if [ "${STUB_STACK_EXISTS:-0}" = 1 ]; then echo "UPDATE_COMPLETE"
                else echo "An error occurred (ValidationError) when calling the DescribeStacks operation: Stack with id deedleague does not exist" >&2; exit 254; fi ;;
              *" create-change-set "*) echo "arn:aws:cloudformation:eu-west-2:000000000000:changeSet/test/1" ;;
              *" wait change-set-create-complete "*)
                if [ "${STUB_NO_CHANGES:-0}" = 1 ]; then echo "Waiter ChangeSetCreateComplete failed: Waiter encountered a terminal failure state" >&2; exit 255; fi ;;
              *" describe-change-set "*)
                if [ "${STUB_NO_CHANGES:-0}" = 1 ]; then
                  echo "The submitted information didn't contain changes. Submit different information to create a change set."
                else
                  printf 'Modify\\tAppInstance\\tAWS::Lightsail::Instance\\tTrue\\n'
                  printf 'Modify\\tStaticIp\\tAWS::Lightsail::StaticIp\\tFalse\\n'
                fi ;;
              *) ;;
            esac
            exit 0
            """;

    private static final String SSH_STUB = """
            #!/usr/bin/env bash
            printf '%s\\n' "ssh|$*" >> "$STUB_LOG"
            n=$(( $(ls "$STUB_SSH_DIR" | wc -l) + 1 ))
            cat > "$STUB_SSH_DIR/stdin-$n"
            exit 0
            """;

    private static final String LAUNCHER = """
            #!/usr/bin/env bash
            b="$STUB_BIN"
            if command -v cygpath > /dev/null; then b="$(cygpath -u "$b")"; fi
            export PATH="$b:$PATH"
            exec bash "$1"
            """;

    private Shell() {
    }

    static Path bash() {
        if (System.getProperty("os.name").toLowerCase().contains("win")) {
            for (String candidate : List.of("C:/Program Files/Git/bin/bash.exe", "C:/Program Files/Git/usr/bin/bash.exe")) {
                Path p = Path.of(candidate);
                if (Files.exists(p)) {
                    return p;
                }
            }
            fail("Git Bash not found; the infra script tests need bash");
        }
        return Path.of("/bin/bash");
    }

    /**
     * Runs {@code script} with the stubs, in {@code workDir}, with HOME and TMPDIR inside {@code workDir}.
     * {@code stubRoot} holds the stubs, log and captured ssh input, and must be outside {@code workDir}.
     */
    static Result run(Path script, String stdin, Map<String, String> env, Path workDir, Path stubRoot) {
        assertTrue(Files.exists(script), "missing file: " + Infra.ROOT.relativize(script));
        try {
            Path bin = Files.createDirectories(stubRoot.resolve("bin"));
            Path sshDir = Files.createDirectories(stubRoot.resolve("ssh"));
            Path log = stubRoot.resolve("calls.log");
            Files.writeString(log, "");
            writeExecutable(bin.resolve("aws"), AWS_STUB);
            writeExecutable(bin.resolve("ssh"), SSH_STUB);
            Path home = Files.createDirectories(workDir.resolve("home"));
            Path tmp = Files.createDirectories(workDir.resolve("tmp"));
            Path cwd = Files.createDirectories(workDir.resolve("cwd"));

            // Git for Windows' bin/bash.exe puts its own /usr/bin (which has a real ssh) first on
            // PATH, so a launcher puts the stubs back in front inside bash before the script runs.
            Path launcher = stubRoot.resolve("launch.sh");
            writeExecutable(launcher, LAUNCHER);
            ProcessBuilder pb = new ProcessBuilder(bash().toString(), slashes(launcher), slashes(script));
            pb.directory(cwd.toFile());
            Map<String, String> e = pb.environment();
            e.put("PATH", bin + File.pathSeparator + e.getOrDefault("PATH", e.getOrDefault("Path", "")));
            e.remove("Path");
            e.put("HOME", slashes(home));
            e.put("TMPDIR", slashes(tmp));
            e.put("STUB_BIN", slashes(bin));
            e.put("STUB_LOG", slashes(log));
            e.put("STUB_SSH_DIR", slashes(sshDir));
            e.put("STUB_DB_ENDPOINT", DB_ENDPOINT);
            e.put("STUB_DB_PASSWORD", DB_PASSWORD);
            e.put("STUB_STATIC_IP", STATIC_IP);
            e.remove("AWS_REGION");
            e.remove("AWS_DEFAULT_REGION");
            e.remove("AWS_PROFILE");
            e.putAll(env);

            Process process = pb.start();
            process.getOutputStream().write(stdin.getBytes(StandardCharsets.UTF_8));
            process.getOutputStream().close();
            var out = process.getInputStream().readAllBytes();
            var err = process.getErrorStream().readAllBytes();
            if (!process.waitFor(60, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                fail("script timed out: " + script.getFileName());
            }
            List<String> sshInputs = new ArrayList<>();
            try (var files = Files.list(sshDir)) {
                for (Path f : files.sorted().toList()) {
                    sshInputs.add(Files.readString(f, StandardCharsets.UTF_8));
                }
            }
            return new Result(process.exitValue(),
                    new String(out, StandardCharsets.UTF_8),
                    new String(err, StandardCharsets.UTF_8),
                    Files.readAllLines(log, StandardCharsets.UTF_8),
                    sshInputs);
        } catch (IOException | InterruptedException ex) {
            throw new RuntimeException(ex);
        }
    }

    private static void writeExecutable(Path path, String content) throws IOException {
        Files.writeString(path, content.replace("\r\n", "\n"), StandardCharsets.UTF_8);
        try {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwxr-xr-x"));
        } catch (UnsupportedOperationException ignored) {
            // Windows: Git Bash runs files with a shebang regardless of permissions.
        }
    }

    static String slashes(Path p) {
        return p.toAbsolutePath().toString().replace('\\', '/');
    }
}

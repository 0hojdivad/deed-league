package deedleague.delivery;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Runs {@code delivery/deploy-app.sh} under bash with stand-in {@code ssh}, {@code scp}, {@code curl}
 * and {@code sleep} first on PATH, so nothing is copied, connected to or waited for.
 *
 * <p>Stand-in contract the script is written against:
 * <ul>
 *   <li>Every call is appended to the log as {@code ssh|<args>}, {@code scp|<args>},
 *       {@code curl|<args>} or {@code sleep|<args>}.</li>
 *   <li>{@code ssh} and {@code scp} copy the files named by {@code -i} and by
 *       {@code -o UserKnownHostsFile=} into the capture directory as {@code key-N} and
 *       {@code known-hosts-N}, and record those files' paths in {@code paths}.</li>
 *   <li>{@code ssh} fails with "Host key verification failed." (exit 255) when
 *       {@code STUB_BAD_HOST_KEY=1}; answers {@code test -f /opt/deedleague/app.jar} with exit 0 when
 *       {@code STUB_HAS_JAR=1} and 1 otherwise; and fails (exit 1) a command containing
 *       {@code STUB_FAIL} when that is set.</li>
 *   <li>{@code scp} fails when {@code STUB_FAIL=scp}.</li>
 *   <li>{@code curl} prints, as {@code %{http_code}}, the next of the comma-separated codes in
 *       {@code STUB_HEALTH}, repeating the last one.</li>
 * </ul>
 */
final class DeployHarness {

    static final Path ROOT = Path.of("").toAbsolutePath();
    static final Path SCRIPT = ROOT.resolve("delivery/deploy-app.sh");

    record Result(int exit, String output, List<String> calls, Path capture) {
        List<String> matching(String fragment) {
            return calls.stream().filter(c -> c.contains(fragment)).toList();
        }

        int index(String fragment) {
            for (int i = 0; i < calls.size(); i++) {
                if (calls.get(i).contains(fragment)) {
                    return i;
                }
            }
            return -1;
        }
    }

    private static final String CAPTURE = """
            capture() {
              n=$(( $(ls "$STUB_CAPTURE" | grep -c '^key-') + 1 ))
              prev=""
              for a in "$@"; do
                if [ "$prev" = "-i" ]; then cp "$a" "$STUB_CAPTURE/key-$n" 2>/dev/null; echo "$a" >> "$STUB_CAPTURE/paths"; fi
                case "$a" in UserKnownHostsFile=*) f="${a#UserKnownHostsFile=}"; cp "$f" "$STUB_CAPTURE/known-hosts-$n" 2>/dev/null; echo "$f" >> "$STUB_CAPTURE/paths" ;; esac
                prev="$a"
              done
            }
            """;

    private static final String SSH = "#!/usr/bin/env bash\n" + CAPTURE + """
            printf '%s\\n' "ssh|$*" >> "$STUB_LOG"
            capture "$@"
            if [ "${STUB_BAD_HOST_KEY:-0}" = 1 ]; then echo "Host key verification failed." >&2; exit 255; fi
            if [ -n "${STUB_FAIL:-}" ] && [[ "$*" == *"$STUB_FAIL"* ]]; then echo "stub: failed" >&2; exit 1; fi
            if [[ "$*" == *"test -f /opt/deedleague/app.jar"* ]]; then [ "${STUB_HAS_JAR:-0}" = 1 ]; exit $?; fi
            exit 0
            """;

    private static final String SCP = "#!/usr/bin/env bash\n" + CAPTURE + """
            printf '%s\\n' "scp|$*" >> "$STUB_LOG"
            capture "$@"
            if [ "${STUB_BAD_HOST_KEY:-0}" = 1 ]; then echo "Host key verification failed." >&2; exit 255; fi
            if [ "${STUB_FAIL:-}" = scp ]; then echo "stub: upload failed" >&2; exit 1; fi
            exit 0
            """;

    private static final String CURL = """
            #!/usr/bin/env bash
            printf '%s\\n' "curl|$*" >> "$STUB_LOG"
            n=$(( $(cat "$STUB_CAPTURE/curl-count" 2>/dev/null || echo 0) + 1 ))
            echo "$n" > "$STUB_CAPTURE/curl-count"
            IFS=',' read -r -a codes <<< "${STUB_HEALTH:-401}"
            i=$(( n - 1 )); [ "$i" -ge "${#codes[@]}" ] && i=$(( ${#codes[@]} - 1 ))
            printf '%s' "${codes[$i]}"
            exit 0
            """;

    private static final String SLEEP = """
            #!/usr/bin/env bash
            printf '%s\\n' "sleep|$*" >> "$STUB_LOG"
            exit 0
            """;

    private static final String LAUNCHER = """
            #!/usr/bin/env bash
            b="$STUB_BIN"
            if command -v cygpath > /dev/null; then b="$(cygpath -u "$b")"; fi
            export PATH="$b:$PATH"
            exec bash "$1"
            """;

    private DeployHarness() {
    }

    static Path bash() {
        if (System.getProperty("os.name").toLowerCase().contains("win")) {
            for (String candidate : List.of("C:/Program Files/Git/bin/bash.exe", "C:/Program Files/Git/usr/bin/bash.exe")) {
                if (Files.exists(Path.of(candidate))) {
                    return Path.of(candidate);
                }
            }
            fail("Git Bash not found; the delivery script tests need bash");
        }
        return Path.of("/bin/bash");
    }

    /** Runs the deploy script with the stand-ins and {@code env}, from {@code work}; stand-ins live in {@code stubs}. */
    static Result run(Map<String, String> env, Path work, Path stubs) {
        assertTrue(Files.exists(SCRIPT), "missing file: " + ROOT.relativize(SCRIPT));
        try {
            Path bin = Files.createDirectories(stubs.resolve("bin"));
            Path capture = Files.createDirectories(stubs.resolve("capture"));
            Path log = stubs.resolve("calls.log");
            Files.writeString(log, "");
            executable(bin.resolve("ssh"), SSH);
            executable(bin.resolve("scp"), SCP);
            executable(bin.resolve("curl"), CURL);
            executable(bin.resolve("sleep"), SLEEP);
            Path launcher = stubs.resolve("launch.sh");
            executable(launcher, LAUNCHER);
            Path tmp = Files.createDirectories(work.resolve("tmp"));
            Path jar = work.resolve("deedleague.jar");
            Files.writeString(jar, "not really a jar");

            ProcessBuilder pb = new ProcessBuilder(bash().toString(), slashes(launcher), slashes(SCRIPT));
            pb.directory(work.toFile());
            pb.redirectErrorStream(true);
            Map<String, String> e = pb.environment();
            e.put("PATH", bin + File.pathSeparator + e.getOrDefault("PATH", e.getOrDefault("Path", "")));
            e.remove("Path");
            e.put("TMPDIR", slashes(tmp));
            e.put("STUB_BIN", slashes(bin));
            e.put("STUB_LOG", slashes(log));
            e.put("STUB_CAPTURE", slashes(capture));
            e.put("JAR", slashes(jar));
            e.put("DEPLOY_HOST", "203.0.113.10");
            e.put("APP_URL", "https://deedleague.example");
            e.put("DEPLOY_SSH_KEY", DeployAppScriptTest.KEY);
            e.put("DEPLOY_KNOWN_HOSTS", DeployAppScriptTest.KNOWN_HOSTS);
            e.putAll(env);
            Process p = pb.start();
            p.getOutputStream().close();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!p.waitFor(60, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                fail("deploy script timed out");
            }
            return new Result(p.exitValue(), out, Files.readAllLines(log, StandardCharsets.UTF_8), capture);
        } catch (IOException | InterruptedException ex) {
            throw new RuntimeException(ex);
        }
    }

    private static void executable(Path path, String content) throws IOException {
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

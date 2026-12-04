package deedleague.platform;

import deedleague.support.AppTest;
import deedleague.support.Browser;
import deedleague.support.FakeFacebook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** The log output of a full sign-in, /api/me and sign-out holds none of the secrets involved. */
@ExtendWith(OutputCaptureExtension.class)
class LogContentTest extends AppTest {

    // @spec PLAT-LOG-002
    @Test
    void logsHoldNoSecrets(CapturedOutput output) {
        Browser b = browser();
        String state = startSignIn(b);
        String code = facebook.codeFor(newPerson("Log Tester"));
        b.get("/login/oauth2/code/facebook?code=" + code + "&state=" + state);
        b.get("/api/me");
        List<String> secrets = new ArrayList<>(List.of(CLIENT_SECRET, FakeFacebook.tokenFor(code)));
        b.cookie("SESSION").ifPresent(secrets::add);
        b.cookie("XSRF-TOKEN").ifPresent(secrets::add);
        b.postWithCsrf("/api/sign-out");

        String log = output.getAll();
        for (String secret : secrets) {
            assertTrue(!log.contains(secret), "log output contains a secret value");
        }
    }
}

package deedleague.platform;

import deedleague.support.AppTest;
import deedleague.support.Browser;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** Error responses under /api. A test-only endpoint fails with a revealing exception. */
@Import(ErrorResponseTest.FailingEndpoint.class)
class ErrorResponseTest extends AppTest {

    static final String DETAIL = "detail-that-must-not-leak-7Hq";

    @TestConfiguration
    @RestController
    static class FailingEndpoint {
        @GetMapping("/api/test-only/fail")
        String fail() {
            throw new IllegalStateException(DETAIL + " SELECT secret FROM users");
        }
    }

    private Browser signedInBrowser() {
        Browser b = browser();
        signedIn(b, newPerson("Error Tester"));
        return b;
    }

    // @spec PLAT-ERR-001
    @Test
    void unexpectedErrorGivesInternalError() {
        Browser.Response r = signedInBrowser().get("/api/test-only/fail");
        assertEquals(500, r.status());
        assertEquals("{\"error\":\"internal_error\"}", r.body().replace(" ", ""));
    }

    // @spec PLAT-ERR-002
    @Test
    void responsesRevealNoInternals() {
        Browser b = signedInBrowser();
        for (Browser.Response r : new Browser.Response[] {
                b.get("/api/test-only/fail"), b.get("/api/no-such-endpoint"), b.get("/no-such-page"),
                b.post("/api/sign-out"), browser().get("/api/me")}) {
            String body = r.body();
            assertFalse(body.contains(DETAIL) || body.contains("SELECT") || body.contains("Exception")
                    || body.contains("\tat ") || body.contains("\"trace\""),"response " + r.status() + " reveals internals: " + body);
        }
    }

    // @spec PLAT-ERR-003
    @Test
    void unknownApiPathGivesNotFound() {
        Browser.Response r = signedInBrowser().get("/api/no-such-endpoint");
        assertEquals(404, r.status());
        assertEquals("{\"error\":\"not_found\"}", r.body().replace(" ", ""));
    }
}

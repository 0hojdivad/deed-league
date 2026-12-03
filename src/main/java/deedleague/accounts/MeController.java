package deedleague.accounts;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** {@code GET /api/me}: who the signed-in person is. */
// @spec ACCT-API-001, ACCT-USER-007
@RestController
public class MeController {

    /** The body of {@code /api/me}: exactly these fields, never the Facebook ID. */
    public record Me(long id, String displayName, String pictureUrl) {
    }

    private final Users users;

    public MeController(Users users) {
        this.users = users;
    }

    @GetMapping("/api/me")
    public ResponseEntity<?> me(@AuthenticationPrincipal SignedInUser user) {
        return users.find(user.userId())
                .<ResponseEntity<?>>map(u -> ResponseEntity.ok(new Me(u.id(), u.displayName(), u.pictureUrl())))
                .orElseGet(() -> ResponseEntity.status(401).body(deedleague.platform.ApiErrors.body("not_signed_in")));
    }
}

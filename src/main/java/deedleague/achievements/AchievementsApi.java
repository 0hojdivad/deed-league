package deedleague.achievements;

import deedleague.accounts.SignedInUser;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * The achievements API: always the signed-in person's own, never anyone else's.
 * Design: docs/intent/achievements/achievements-design.md § API
 */
@RestController
public class AchievementsApi {

    private final Achievements achievements;

    public AchievementsApi(Achievements achievements) {
        this.achievements = achievements;
    }

    // @spec ACH-API-001, ACH-API-004, ACH-REC-001
    @GetMapping("/api/achievements")
    public List<Map<String, Object>> list(@AuthenticationPrincipal SignedInUser me) {
        return achievements.of(me.userId());
    }

    // @spec ACH-API-003
    @PostMapping("/api/achievements/seen")
    public ResponseEntity<Void> seen(@AuthenticationPrincipal SignedInUser me, @RequestBody(required = false) Map<String, Object> body) {
        achievements.seen(me.userId(), body == null ? null : body.get("keys"));
        return ResponseEntity.noContent().build();
    }
}

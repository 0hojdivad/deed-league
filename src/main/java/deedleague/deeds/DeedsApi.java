package deedleague.deeds;

import deedleague.accounts.SignedInUser;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The deeds API under /api/deeds and /api/balances. Design: docs/intent/deeds/deeds-design.md § API */
@RestController
public class DeedsApi {

    private final Deeds deeds;

    public DeedsApi(Deeds deeds) {
        this.deeds = deeds;
    }

    @ExceptionHandler(DeedsProblem.class)
    public ResponseEntity<Map<String, String>> problem(DeedsProblem p) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("error", p.code());
        if (p.field() != null) {
            body.put("field", p.field());
        }
        return ResponseEntity.status(p.status()).body(body);
    }

    // @spec DEED-REC-001, DEED-REC-006, DEED-REC-008, DEED-INV-001
    @PostMapping("/api/deeds")
    public ResponseEntity<Map<String, Object>> record(@AuthenticationPrincipal SignedInUser me,
                                                      @RequestBody(required = false) Map<String, Object> body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(deeds.record(me.userId(), DeedInput.parse(body)));
    }

    // @spec DEED-LIST-001
    @GetMapping("/api/deeds")
    public Map<String, List<Map<String, Object>>> list(@AuthenticationPrincipal SignedInUser me) {
        return deeds.list(me.userId());
    }

    @PostMapping("/api/deeds/{id}/confirm")
    public Map<String, Object> confirm(@AuthenticationPrincipal SignedInUser me, @PathVariable long id) {
        return deeds.confirm(id, me.userId());
    }

    @PostMapping("/api/deeds/{id}/decline")
    public Map<String, Object> decline(@AuthenticationPrincipal SignedInUser me, @PathVariable long id) {
        return deeds.decline(id, me.userId());
    }

    @PostMapping("/api/deeds/{id}/withdraw")
    public Map<String, Object> withdraw(@AuthenticationPrincipal SignedInUser me, @PathVariable long id) {
        return deeds.withdraw(id, me.userId());
    }

    // @spec DEED-FLOW-003, DEED-REC-004
    @PostMapping("/api/deeds/{id}/points")
    public Map<String, Object> points(@AuthenticationPrincipal SignedInUser me, @PathVariable long id,
                                      @RequestBody(required = false) Map<String, Object> body) {
        int points = DeedInput.points(body == null ? null : body.get("points"));
        return deeds.changePoints(id, me.userId(), points);
    }

    @PostMapping("/api/deeds/{id}/removal")
    public Map<String, Object> askRemoval(@AuthenticationPrincipal SignedInUser me, @PathVariable long id) {
        return deeds.askRemoval(id, me.userId());
    }

    @PostMapping("/api/deeds/{id}/removal/agree")
    public Map<String, Object> agree(@AuthenticationPrincipal SignedInUser me, @PathVariable long id) {
        return deeds.agreeRemoval(id, me.userId());
    }

    @PostMapping("/api/deeds/{id}/removal/refuse")
    public Map<String, Object> refuse(@AuthenticationPrincipal SignedInUser me, @PathVariable long id) {
        return deeds.refuseRemoval(id, me.userId());
    }

    @DeleteMapping("/api/deeds/{id}/removal")
    public Map<String, Object> cancelRemoval(@AuthenticationPrincipal SignedInUser me, @PathVariable long id) {
        return deeds.cancelRemoval(id, me.userId());
    }

    // @spec DEED-BAL-001
    @GetMapping("/api/balances")
    public List<Map<String, Object>> balances(@AuthenticationPrincipal SignedInUser me) {
        return deeds.balances(me.userId());
    }
}

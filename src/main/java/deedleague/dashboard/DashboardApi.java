package deedleague.dashboard;

import deedleague.accounts.SignedInUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * {@code GET /api/dashboard}. A bad {@code from} is refused with {@code invalid_range} by the groups
 * component's error handling. Design: docs/intent/dashboard/dashboard-design.md § API
 */
@RestController
public class DashboardApi {

    private final Dashboard dashboard;

    public DashboardApi(Dashboard dashboard) {
        this.dashboard = dashboard;
    }

    // @spec DASH-API-001, DASH-API-002, DASH-API-003
    @GetMapping("/api/dashboard")
    public Map<String, Object> dashboard(@AuthenticationPrincipal SignedInUser me, @RequestParam(required = false) String from) {
        return dashboard.of(me.userId(), from);
    }
}

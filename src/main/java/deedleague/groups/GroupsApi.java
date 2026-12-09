package deedleague.groups;

import deedleague.accounts.SignedInUser;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.List;
import java.util.Map;

/** The groups API under /api. Design: docs/intent/groups/groups-design.md § API */
@RestController
public class GroupsApi {

    private final Groups groups;
    private final SpouseGroups spouses;

    public GroupsApi(Groups groups, SpouseGroups spouses) {
        this.groups = groups;
        this.spouses = spouses;
    }

    private static Object field(Map<String, Object> body, String name) {
        return body == null ? null : body.get(name);
    }

    private static Map<String, String> link(String token) {
        return Map.of("url", ServletUriComponentsBuilder.fromCurrentContextPath().path("/join/" + token).toUriString());
    }

    // @spec GRP-MAKE-007
    @GetMapping("/api/groups")
    public Map<String, Object> list(@AuthenticationPrincipal SignedInUser me) {
        return groups.list(me.userId(), spouses.proposals(me.userId()));
    }

    // @spec GRP-MAKE-001
    @PostMapping("/api/groups")
    public ResponseEntity<Map<String, Object>> create(@AuthenticationPrincipal SignedInUser me,
                                                      @RequestBody(required = false) Map<String, Object> body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(groups.create(me.userId(), field(body, "name")));
    }

    // @spec GRP-MAKE-008
    @GetMapping("/api/groups/{id}")
    public Map<String, Object> group(@AuthenticationPrincipal SignedInUser me, @PathVariable long id) {
        return groups.detail(id, me.userId());
    }

    // @spec GRP-MAKE-004
    @PatchMapping("/api/groups/{id}")
    public Map<String, Object> rename(@AuthenticationPrincipal SignedInUser me, @PathVariable long id,
                                      @RequestBody(required = false) Map<String, Object> body) {
        return groups.rename(id, me.userId(), field(body, "name"));
    }

    // @spec GRP-BOARD-001
    @GetMapping("/api/groups/{id}/leaderboard")
    public List<Map<String, Object>> leaderboard(@AuthenticationPrincipal SignedInUser me, @PathVariable long id,
                                                 @RequestParam(required = false) String from) {
        return groups.leaderboard(id, me.userId(), from);
    }

    // @spec GRP-MEM-001, GRP-MEM-002, GRP-SPOUSE-008
    @DeleteMapping("/api/groups/{id}/members/{userId}")
    public ResponseEntity<Void> removeMember(@AuthenticationPrincipal SignedInUser me, @PathVariable long id, @PathVariable long userId) {
        groups.removeMember(id, me.userId(), userId);
        return ResponseEntity.noContent().build();
    }

    // @spec GRP-INV-001, GRP-INV-003
    @PostMapping("/api/groups/{id}/invitations")
    public ResponseEntity<Map<String, Object>> invite(@AuthenticationPrincipal SignedInUser me, @PathVariable long id,
                                                      @RequestBody(required = false) Map<String, Object> body) {
        Groups.Invited invited = groups.invite(id, me.userId(), field(body, "userId"));
        return ResponseEntity.status(invited.created() ? HttpStatus.CREATED : HttpStatus.OK).body(invited.invitation());
    }

    // @spec GRP-INV-004
    @PostMapping("/api/group-invitations/{id}/accept")
    public Map<String, Object> acceptInvitation(@AuthenticationPrincipal SignedInUser me, @PathVariable long id) {
        return groups.accept(id, me.userId());
    }

    // @spec GRP-INV-005
    @PostMapping("/api/group-invitations/{id}/decline")
    public ResponseEntity<Void> declineInvitation(@AuthenticationPrincipal SignedInUser me, @PathVariable long id) {
        groups.decline(id, me.userId());
        return ResponseEntity.noContent().build();
    }

    // @spec GRP-SUGG-001
    @GetMapping("/api/groups/{id}/suggestions")
    public List<Map<String, Object>> suggestions(@AuthenticationPrincipal SignedInUser me, @PathVariable long id) {
        return groups.suggestions(id, me.userId());
    }

    // @spec GRP-SUGG-004
    @PostMapping("/api/groups/{id}/suggestions/{userId}/dismiss")
    public ResponseEntity<Void> dismiss(@AuthenticationPrincipal SignedInUser me, @PathVariable long id, @PathVariable long userId) {
        groups.dismiss(id, me.userId(), userId);
        return ResponseEntity.noContent().build();
    }

    // @spec GRP-LINK-001
    @GetMapping("/api/groups/{id}/invite-link")
    public Map<String, String> inviteLink(@AuthenticationPrincipal SignedInUser me, @PathVariable long id) {
        return link(groups.link(id, me.userId()));
    }

    // @spec GRP-LINK-002
    @PostMapping("/api/groups/{id}/invite-link/reset")
    public Map<String, String> resetInviteLink(@AuthenticationPrincipal SignedInUser me, @PathVariable long id) {
        return link(groups.resetLink(id, me.userId()));
    }

    // @spec GRP-SPOUSE-001, GRP-SPOUSE-003
    @PostMapping("/api/spouse-proposals")
    public ResponseEntity<Map<String, Object>> propose(@AuthenticationPrincipal SignedInUser me,
                                                       @RequestBody(required = false) Map<String, Object> body) {
        SpouseGroups.Proposed p = spouses.propose(me.userId(), field(body, "friendId"));
        if (p.groupId() != null) {
            return ResponseEntity.ok(groups.detail(p.groupId(), me.userId()));
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(p.proposal());
    }

    // @spec GRP-SPOUSE-004
    @PostMapping("/api/spouse-proposals/{id}/accept")
    public Map<String, Object> acceptProposal(@AuthenticationPrincipal SignedInUser me, @PathVariable long id) {
        return groups.detail(spouses.accept(id, me.userId()), me.userId());
    }

    // @spec GRP-SPOUSE-006
    @PostMapping("/api/spouse-proposals/{id}/decline")
    public ResponseEntity<Void> declineProposal(@AuthenticationPrincipal SignedInUser me, @PathVariable long id) {
        spouses.decline(id, me.userId());
        return ResponseEntity.noContent().build();
    }

    // @spec GRP-SPOUSE-006
    @DeleteMapping("/api/spouse-proposals/{id}")
    public ResponseEntity<Void> cancelProposal(@AuthenticationPrincipal SignedInUser me, @PathVariable long id) {
        spouses.cancel(id, me.userId());
        return ResponseEntity.noContent().build();
    }

    // @spec GRP-SPOUSE-011
    @GetMapping("/api/spouse")
    public Map<String, Object> spouse(@AuthenticationPrincipal SignedInUser me) {
        return spouses.spouse(me.userId());
    }
}

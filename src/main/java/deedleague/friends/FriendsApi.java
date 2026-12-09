package deedleague.friends;

import deedleague.accounts.SignedInUser;
import deedleague.accounts.Users.User;
import deedleague.platform.ApiErrors;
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
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The friends API under /api. Design: docs/intent/friends/friends-design.md § API */
@RestController
public class FriendsApi {

    /** The body of {@code POST /api/friend-requests}. */
    public record NewRequest(Long userId) {
    }

    private final Friendships friendships;
    private final FriendRequests requests;
    private final Suggestions suggestions;
    private final Invitations invitations;
    private final InvitationMessages messages;
    private final deedleague.accounts.Users users;

    public FriendsApi(Friendships friendships, FriendRequests requests, Suggestions suggestions, Invitations invitations,
                      InvitationMessages messages, deedleague.accounts.Users users) {
        this.friendships = friendships;
        this.requests = requests;
        this.suggestions = suggestions;
        this.invitations = invitations;
        this.messages = messages;
        this.users = users;
    }

    @ExceptionHandler(FriendsProblem.class)
    public ResponseEntity<Map<String, String>> problem(FriendsProblem p) {
        return ResponseEntity.status(p.status()).body(ApiErrors.body(p.code()));
    }

    // @spec FRND-SHIP-002
    @GetMapping("/api/friends")
    public List<User> friends(@AuthenticationPrincipal SignedInUser me) {
        return friendships.friendsOf(me.userId());
    }

    // @spec FRND-SHIP-003, FRND-SHIP-004
    @DeleteMapping("/api/friends/{userId}")
    public ResponseEntity<Void> remove(@AuthenticationPrincipal SignedInUser me, @PathVariable long userId) {
        if (!friendships.remove(me.userId(), userId)) {
            throw new FriendsProblem(HttpStatus.NOT_FOUND, "not_friends");
        }
        return ResponseEntity.noContent().build();
    }

    // @spec FRND-REQ-005
    @GetMapping("/api/friend-requests")
    public Map<String, List<FriendRequests.Request>> friendRequests(@AuthenticationPrincipal SignedInUser me) {
        return Map.of("incoming", requests.incoming(me.userId()), "outgoing", requests.outgoing(me.userId()));
    }

    // @spec FRND-REQ-001, FRND-REQ-002, FRND-REQ-003
    @PostMapping("/api/friend-requests")
    public ResponseEntity<?> send(@AuthenticationPrincipal SignedInUser me, @RequestBody NewRequest body) {
        if (body == null || body.userId() == null) {
            throw new FriendsProblem(HttpStatus.NOT_FOUND, "not_suggested");
        }
        FriendRequests.Sent sent = requests.send(me.userId(), body.userId());
        return sent.friend() != null
                ? ResponseEntity.ok(sent.friend())
                : ResponseEntity.status(HttpStatus.CREATED).body(sent.request());
    }

    // @spec FRND-REQ-006
    @PostMapping("/api/friend-requests/{id}/accept")
    public User accept(@AuthenticationPrincipal SignedInUser me, @PathVariable long id) {
        return requests.accept(me.userId(), id);
    }

    // @spec FRND-REQ-007
    @PostMapping("/api/friend-requests/{id}/decline")
    public ResponseEntity<Void> decline(@AuthenticationPrincipal SignedInUser me, @PathVariable long id) {
        requests.decline(me.userId(), id);
        return ResponseEntity.noContent().build();
    }

    // @spec FRND-REQ-008
    @DeleteMapping("/api/friend-requests/{id}")
    public ResponseEntity<Void> cancel(@AuthenticationPrincipal SignedInUser me, @PathVariable long id) {
        requests.cancel(me.userId(), id);
        return ResponseEntity.noContent().build();
    }

    // @spec FRND-SUGG-001
    @GetMapping("/api/suggestions")
    public List<Suggestions.Suggestion> suggestions(@AuthenticationPrincipal SignedInUser me) {
        return suggestions.of(me.userId());
    }

    // @spec FRND-SUGG-006
    @PostMapping("/api/suggestions/{userId}/dismiss")
    public ResponseEntity<Void> dismiss(@AuthenticationPrincipal SignedInUser me, @PathVariable long userId) {
        suggestions.dismiss(me.userId(), userId);
        return ResponseEntity.noContent().build();
    }

    // @spec FRND-LINK-001
    @GetMapping("/api/invite-link")
    public Map<String, String> inviteLink(@AuthenticationPrincipal SignedInUser me) {
        return link(me.userId(), invitations.personalLink(me.userId()));
    }

    // @spec FRND-LINK-005
    @PostMapping("/api/invite-link/reset")
    public Map<String, String> resetInviteLink(@AuthenticationPrincipal SignedInUser me) {
        return link(me.userId(), invitations.resetPersonalLink(me.userId()));
    }

    private Map<String, String> link(long userId, String token) {
        String name = users.find(userId).map(User::displayName).orElse("");
        InvitationMessages.Message message = messages.personal(name);
        Map<String, String> body = new LinkedHashMap<>();
        body.put("url", joinUrl(token));
        body.put("title", message.title());
        body.put("message", message.message());
        return body;
    }

    static String joinUrl(String token) {
        return ServletUriComponentsBuilder.fromCurrentContextPath().path("/join/" + token).toUriString();
    }

    /** Answered when not signed in too; the description only reaches a signed-in invitee. */
    // @spec FRND-INV-002, FRND-INV-003, FRND-INV-004, FRND-INV-005, ACCT-API-002
    @GetMapping("/api/invitations/{token}")
    public Map<String, Object> invitation(@AuthenticationPrincipal SignedInUser me, @PathVariable String token) {
        Invitations.Description d = invitations.describe(token, me == null ? null : me.userId());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("inviter", d.inviter());
        body.put("kind", d.kind());
        body.put("title", d.message().title());
        body.put("message", d.message().message());
        if (d.deed() != null) {
            Map<String, Object> deed = new LinkedHashMap<>();
            deed.put("inviterDidIt", d.deed().inviterDidIt());
            deed.put("points", d.deed().points());
            if (d.deed().description() != null) {
                deed.put("description", d.deed().description());
            }
            body.put("deed", deed);
        }
        if (d.group() != null) {
            body.put("group", groupBody(d.group()));
        }
        return body;
    }

    // @spec FRND-INV-006, FRND-INV-007, FRND-INV-008, FRND-INV-009, GRP-LINK-005
    @PostMapping("/api/invitations/{token}/accept")
    public Object acceptInvitation(@AuthenticationPrincipal SignedInUser me, @PathVariable String token) {
        Invitations.Accepted accepted = invitations.accept(token, me.userId());
        if (accepted.group() == null) {
            return accepted.inviter();
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("inviter", accepted.inviter());
        body.put("group", groupBody(accepted.group()));
        return body;
    }

    private static Map<String, Object> groupBody(GroupLinks.LinkedGroup group) {
        Map<String, Object> g = new LinkedHashMap<>();
        g.put("id", group.id());
        g.put("name", group.name());
        return g;
    }
}

package deedleague.friends;

import deedleague.accounts.SignedInUser;
import deedleague.accounts.Users;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.client.RestClient;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import org.springframework.web.util.UriComponentsBuilder;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * Connecting the Facebook friend list: its own authorization-code flow, separate from sign-in, that
 * reads the person's Facebook friends who use DeedLeague and stores the matches as suggestions. The
 * access token lives only in this request; the signed-in person is never changed.
 * Design: docs/intent/friends/friends-design.md § Connecting Facebook friends
 */
@Controller
public class FacebookFriends {

    private static final Logger log = LoggerFactory.getLogger(FacebookFriends.class);
    private static final String STATE = "deedleague.facebook-friends.state";
    private static final String FOUND = "redirect:/friends?facebook=found";
    private static final String FAILED = "redirect:/friends?facebook=failed";
    private static final int MAX_PAGES = 100;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Users users;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final RestClient http = RestClient.create();
    private final String dialogBase;
    private final String graphBase;
    private final String clientId;
    private final String clientSecret;

    public FacebookFriends(Users users, JdbcTemplate jdbc, TransactionTemplate transaction,
                           @Value("${deedleague.facebook.dialog-base-url}/${deedleague.facebook.api-version}") String dialogBase,
                           @Value("${deedleague.facebook.graph-base-url}/${deedleague.facebook.api-version}") String graphBase,
                           @Value("${spring.security.oauth2.client.registration.facebook.client-id}") String clientId,
                           @Value("${spring.security.oauth2.client.registration.facebook.client-secret}") String clientSecret) {
        this.users = users;
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.dialogBase = dialogBase;
        this.graphBase = graphBase;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
    }

    private static String callbackUrl() {
        return ServletUriComponentsBuilder.fromCurrentContextPath().path("/friends/facebook/callback").toUriString();
    }

    /** Sends a signed-in person to Facebook's dialog asking for user_friends; anyone else goes home. */
    // @spec FRND-FB-001, FRND-FB-006
    @GetMapping("/friends/facebook")
    public String start(@AuthenticationPrincipal SignedInUser me, HttpSession session) {
        if (me == null) {
            return "redirect:/";
        }
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        String state = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        session.setAttribute(STATE, state);
        String dialog = UriComponentsBuilder.fromUriString(dialogBase + "/dialog/oauth")
                .queryParam("client_id", clientId)
                .queryParam("redirect_uri", callbackUrl())
                .queryParam("state", state)
                .queryParam("response_type", "code")
                .queryParam("scope", "public_profile,user_friends")
                .encode().toUriString();
        return "redirect:" + dialog;
    }

    /** Facebook's answer: on consent, reads the friends and replaces the person's Facebook matches. */
    // @spec FRND-FB-002, FRND-FB-003, FRND-FB-004, FRND-FB-005, FRND-FB-007
    @GetMapping("/friends/facebook/callback")
    public String callback(@AuthenticationPrincipal SignedInUser me, HttpSession session,
                           @RequestParam(required = false) String code, @RequestParam(required = false) String state) {
        if (me == null) {
            return "redirect:/";
        }
        Object expected = session.getAttribute(STATE);
        session.removeAttribute(STATE);
        if (code == null || state == null || !state.equals(expected)) {
            return FAILED;
        }
        try {
            String token = exchange(code);
            String facebookId = String.valueOf(get(graphBase + "/me?fields=id", token).get("id"));
            if (!users.facebookId(me.userId()).map(facebookId::equals).orElse(false)) {
                return FAILED;
            }
            List<String> friendIds = friends(token);
            replaceMatches(me.userId(), friendIds);
            return FOUND;
        } catch (RuntimeException e) {
            log.info("Facebook friends could not be read: {}", e.getClass().getSimpleName());
            return FAILED;
        }
    }

    private String exchange(String code) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("client_id", clientId);
        form.add("client_secret", clientSecret);
        form.add("redirect_uri", callbackUrl());
        form.add("code", code);
        Map<?, ?> answer = http.post().uri(graphBase + "/oauth/access_token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                .retrieve().body(Map.class);
        Object token = answer == null ? null : answer.get("access_token");
        if (!(token instanceof String s) || s.isEmpty()) {
            throw new IllegalStateException("no access token");
        }
        return s;
    }

    private Map<?, ?> get(String url, String token) {
        Map<?, ?> body = http.get().uri(java.net.URI.create(url)).header("Authorization", "Bearer " + token)
                .retrieve().body(Map.class);
        if (body == null) {
            throw new IllegalStateException("empty answer");
        }
        return body;
    }

    /** Every page of /me/friends, following paging.next only while it stays on the Graph API. */
    private List<String> friends(String token) {
        List<String> ids = new ArrayList<>();
        String next = graphBase + "/me/friends?limit=100";
        for (int page = 0; next != null && page < MAX_PAGES; page++) {
            Map<?, ?> body = get(next, token);
            if (body.get("data") instanceof List<?> data) {
                for (Object friend : data) {
                    if (friend instanceof Map<?, ?> f && f.get("id") != null) {
                        ids.add(String.valueOf(f.get("id")));
                    }
                }
            }
            next = body.get("paging") instanceof Map<?, ?> paging && paging.get("next") instanceof String n
                    && n.startsWith(graphBase.substring(0, graphBase.lastIndexOf('/') + 1)) ? n : null;
        }
        return ids;
    }

    private void replaceMatches(long userId, List<String> facebookIds) {
        transaction.executeWithoutResult(t -> {
            jdbc.update("DELETE FROM facebook_friend_matches WHERE user_id = ?", userId);
            jdbc.update("INSERT INTO facebook_friend_matches (user_id, friend_id, found_at) "
                    + "SELECT ?, id, now() FROM users WHERE facebook_id = ANY (?) AND id <> ?",
                    userId, facebookIds.toArray(new String[0]), userId);
        });
    }
}

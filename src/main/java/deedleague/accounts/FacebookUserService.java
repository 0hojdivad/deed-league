package deedleague.accounts;

import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Turns what Facebook's Graph API {@code /me} says about a person into a DeedLeague sign-in:
 * reads {@code id}, {@code name} and {@code picture}, records the sign-in, and returns the
 * signed-in user. The access token is used for this one request and not kept.
 */
// @spec ACCT-SIGNIN-003, ACCT-SIGNIN-006
@Component
public class FacebookUserService implements OAuth2UserService<OAuth2UserRequest, OAuth2User> {

    private final OAuth2UserService<OAuth2UserRequest, OAuth2User> graphApi = new DefaultOAuth2UserService();
    private final Users users;

    public FacebookUserService(Users users) {
        this.users = users;
    }

    @Override
    public OAuth2User loadUser(OAuth2UserRequest request) throws OAuth2AuthenticationException {
        OAuth2User facebook = graphApi.loadUser(request);
        String facebookId = String.valueOf(facebook.getAttributes().get("id"));
        String name = facebook.getAttribute("name");
        long userId = users.recordSignIn(facebookId, name, pictureUrl(facebook.getAttributes()));
        return new SignedInUser(userId);
    }

    /** {@code picture.data.url} from the Graph API response, or null. */
    private static String pictureUrl(Map<String, Object> attributes) {
        if (attributes.get("picture") instanceof Map<?, ?> picture
                && picture.get("data") instanceof Map<?, ?> data
                && data.get("url") instanceof String url) {
            return url;
        }
        return null;
    }
}

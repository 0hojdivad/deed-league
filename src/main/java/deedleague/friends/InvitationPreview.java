package deedleague.friends;

import deedleague.webclient.Branding;
import deedleague.webclient.PageHead;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import org.springframework.web.util.HtmlUtils;

/**
 * The link preview of an invitation page: Open Graph tags in the HTML served for {@code /join/<token>},
 * since messaging apps build previews without running scripts. Nothing is added for a link that does
 * not work, and the deed's description is never included.
 */
// @spec FRND-MSG-004, FRND-MSG-005, FRND-MSG-006, FRND-INV-004
@Component
public class InvitationPreview implements PageHead {

    private static final String PREFIX = "/join/";

    private final Invitations invitations;
    private final Branding branding;

    public InvitationPreview(Invitations invitations, Branding branding) {
        this.invitations = invitations;
        this.branding = branding;
    }

    @Override
    public String headFor(HttpServletRequest request) {
        String path = request.getRequestURI();
        if (!path.startsWith(PREFIX)) {
            return "";
        }
        return invitations.preview(path.substring(PREFIX.length()))
                .map(d -> meta("og:title", d.message().title())
                        + meta("og:description", d.message().message())
                        + meta("og:image", logoUrl())
                        + meta("og:type", "website"))
                .orElse("");
    }

    private String logoUrl() {
        String logo = branding.logoUrl();
        return logo.startsWith("/") ? ServletUriComponentsBuilder.fromCurrentContextPath().path(logo).toUriString() : logo;
    }

    private static String meta(String property, String content) {
        return "<meta property=\"" + property + "\" content=\"" + HtmlUtils.htmlEscape(content, "UTF-8") + "\">\n";
    }
}

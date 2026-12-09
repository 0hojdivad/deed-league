package deedleague.webclient;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Serves the page with the brand filled in, at the paths of every view, and the brand's colours as
 * {@code /brand.css}. Both are built once, at start-up; the unfilled {@code index.html} is never
 * served. Other components can add to a request's page head (see {@link PageHead}).
 */
@RestController
public class BrandedPage {

    private final String page;
    private final String css;
    private final List<PageHead> heads;

    public BrandedPage(Branding branding, List<PageHead> heads) {
        try {
            String template = new ClassPathResource("static/index.html").getContentAsString(StandardCharsets.UTF_8);
            this.page = branding.fill(template);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read the page template", e);
        }
        this.css = branding.css();
        this.heads = heads;
    }

    // @spec WEB-PAGE-001, WEB-BRAND-014, WEB-ROUTE-001, FRND-INV-001
    @GetMapping(path = {"/", "/index.html", "/friends", "/deeds", "/groups", "/groups/*", "/join/**"})
    public ResponseEntity<String> page(HttpServletRequest request) {
        StringBuilder head = new StringBuilder();
        for (PageHead h : heads) {
            head.append(h.headFor(request));
        }
        String body = head.isEmpty() ? page : page.replaceFirst("</head>", java.util.regex.Matcher.quoteReplacement(head + "</head>"));
        return ResponseEntity.ok().contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8)).body(body);
    }

    // @spec WEB-BRAND-010
    @GetMapping("/brand.css")
    public ResponseEntity<String> css() {
        return ResponseEntity.ok().contentType(new MediaType("text", "css", StandardCharsets.UTF_8)).body(css);
    }
}

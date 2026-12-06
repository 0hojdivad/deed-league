package deedleague.webclient;

import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * Serves the page with the brand filled in, and the brand's colours as {@code /brand.css}. Both are
 * built once, at start-up; the unfilled {@code index.html} is never served.
 */
@RestController
public class BrandedPage {

    private final String page;
    private final String css;

    public BrandedPage(Branding branding) {
        try {
            String template = new ClassPathResource("static/index.html").getContentAsString(StandardCharsets.UTF_8);
            this.page = branding.fill(template);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read the page template", e);
        }
        this.css = branding.css();
    }

    // @spec WEB-PAGE-001, WEB-BRAND-014
    @GetMapping(path = {"/", "/index.html"})
    public ResponseEntity<String> page() {
        return ResponseEntity.ok().contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8)).body(page);
    }

    // @spec WEB-BRAND-010
    @GetMapping("/brand.css")
    public ResponseEntity<String> css() {
        return ResponseEntity.ok().contentType(new MediaType("text", "css", StandardCharsets.UTF_8)).body(css);
    }
}

package deedleague.webclient;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The branding settings, read from variables, without starting the application.
 *
 * <p>Contract: {@code Branding.from(lookup)} reads the six {@code BRAND_*} variables through
 * {@code lookup} (null for unset) and throws {@link IllegalStateException} naming the variable for
 * an invalid value; {@code Branding.ink(colour)} gives the text colour for a brand colour;
 * {@code css()} is {@code /brand.css}; {@code fill(template)} replaces the placeholders
 * {@code {{brand.name}}}, {@code {{brand.tagline}}}, {@code {{brand.logo}}} and
 * {@code {{brand.primary}}}.
 */
class BrandingTest {

    static final List<String> COLOURS = List.of("BRAND_COLOUR_PRIMARY", "BRAND_COLOUR_SECONDARY", "BRAND_COLOUR_ACCENT");

    private static Branding from(Map<String, String> variables) {
        return Branding.from(variables::get);
    }

    private static Map<String, String> with(String name, String value) {
        Map<String, String> m = new HashMap<>();
        m.put(name, value);
        return m;
    }

    // @spec WEB-BRAND-001
    @Test
    void unsetVariablesGetTheDefaults() {
        Branding b = from(Map.of());
        assertEquals("DeedLeague", b.name());
        assertEquals("Track your good deeds and see who is the best", b.tagline());
        assertEquals("#9B5DE5", b.primaryColour());
        assertEquals("#FF8C42", b.secondaryColour());
        assertEquals("#3A86FF", b.accentColour());
        assertEquals("/brand/logo.svg", b.logoUrl());
    }

    // @spec WEB-BRAND-001
    @Test
    void setVariablesAreUsed() {
        Branding b = from(Map.of("BRAND_NAME", "Kindly", "BRAND_TAGLINE", "Be kind",
                "BRAND_COLOUR_PRIMARY", "#112233", "BRAND_COLOUR_SECONDARY", "#445566",
                "BRAND_COLOUR_ACCENT", "#778899", "BRAND_LOGO_URL", "https://cdn.example/logo.png"));
        assertEquals("Kindly", b.name());
        assertEquals("Be kind", b.tagline());
        assertEquals("#112233", b.primaryColour());
        assertEquals("#445566", b.secondaryColour());
        assertEquals("#778899", b.accentColour());
        assertEquals("https://cdn.example/logo.png", b.logoUrl());
    }

    // @spec WEB-BRAND-002
    @Test
    void valuesAreTrimmedAndWhitespaceOnlyIsUnset() {
        Branding trimmed = from(Map.of("BRAND_NAME", "  Kindly \t", "BRAND_TAGLINE", " Be kind ",
                "BRAND_COLOUR_PRIMARY", " #112233 ", "BRAND_LOGO_URL", "  /brand/mine.png  "));
        assertEquals("Kindly", trimmed.name());
        assertEquals("Be kind", trimmed.tagline());
        assertEquals("#112233", trimmed.primaryColour());
        assertEquals("/brand/mine.png", trimmed.logoUrl());

        Branding blank = from(Map.of("BRAND_NAME", "   ", "BRAND_TAGLINE", "\t", "BRAND_COLOUR_PRIMARY", "  ",
                "BRAND_COLOUR_SECONDARY", " ", "BRAND_COLOUR_ACCENT", " ", "BRAND_LOGO_URL", "   "));
        Branding defaults = from(Map.of());
        assertEquals(defaults.name(), blank.name());
        assertEquals(defaults.tagline(), blank.tagline());
        assertEquals(defaults.primaryColour(), blank.primaryColour());
        assertEquals(defaults.secondaryColour(), blank.secondaryColour());
        assertEquals(defaults.accentColour(), blank.accentColour());
        assertEquals(defaults.logoUrl(), blank.logoUrl());
    }

    // @spec WEB-BRAND-003
    @Test
    void invalidColoursAreRejectedNamingTheVariable() {
        for (String variable : COLOURS) {
            for (String bad : List.of("red", "#FFF", "#F80", "#GGGGGG", "#1234567", "9B5DE5", "#12345", "rgb(1,2,3)")) {
                IllegalStateException e = assertThrows(IllegalStateException.class, () -> from(with(variable, bad)),
                        variable + "=" + bad + " was accepted");
                assertTrue(e.getMessage().contains(variable), "message does not name " + variable + ": " + e.getMessage());
            }
            assertEquals("#abcdef", colour(from(with(variable, "#abcdef")), variable).toLowerCase());
            assertEquals("#ABCDEF", colour(from(with(variable, "#ABCDEF")), variable).toUpperCase());
        }
    }

    private static String colour(Branding b, String variable) {
        return switch (variable) {
            case "BRAND_COLOUR_PRIMARY" -> b.primaryColour();
            case "BRAND_COLOUR_SECONDARY" -> b.secondaryColour();
            default -> b.accentColour();
        };
    }

    // @spec WEB-BRAND-004
    @Test
    void invalidLogosAreRejectedNamingTheVariable() {
        for (String bad : List.of("//evil.example/logo.png", "/\\evil.example/logo.png", "http://example.com/logo.png",
                "https://", "https:///logo.png", "logo.png", "javascript:alert(1)", "data:image/png;base64,AAAA", "ftp://x/y")) {
            IllegalStateException e = assertThrows(IllegalStateException.class, () -> from(with("BRAND_LOGO_URL", bad)),
                    "BRAND_LOGO_URL=" + bad + " was accepted");
            assertTrue(e.getMessage().contains("BRAND_LOGO_URL"), "message does not name BRAND_LOGO_URL: " + e.getMessage());
        }
        for (String good : List.of("/brand/mine.png", "/logo.svg?v=2", "https://cdn.example/logo.svg", "https://cdn.example:8443/a/b.png")) {
            assertEquals(good, from(with("BRAND_LOGO_URL", good)).logoUrl());
        }
    }

    // @spec WEB-BRAND-011
    @Test
    void inkIsWhicheverOfBlackOrWhiteContrastsMore() {
        assertEquals("#000000", Branding.ink("#FFFFFF"));
        assertEquals("#FFFFFF", Branding.ink("#000000"));
        assertEquals("#000000", Branding.ink("#FFFF00"));
        assertEquals("#FFFFFF", Branding.ink("#0000FF"));
        // Either side of the point where black and white contrast equally.
        assertEquals("#000000", Branding.ink("#777777"));
        assertEquals("#FFFFFF", Branding.ink("#757575"));
        assertEquals("#FFFFFF", Branding.ink("#757575".toLowerCase()));
    }

    // @spec WEB-BRAND-010, WEB-BRAND-011
    @Test
    void stylesheetSetsTheColoursAndInks() {
        String css = from(Map.of("BRAND_COLOUR_PRIMARY", "#FFFFFF", "BRAND_COLOUR_SECONDARY", "#000000",
                "BRAND_COLOUR_ACCENT", "#757575")).css().replaceAll("\\s+", "");
        assertTrue(css.startsWith(":root{"), css);
        for (String declaration : List.of("--brand-primary:#FFFFFF;", "--brand-secondary:#000000;", "--brand-accent:#757575;",
                "--brand-primary-ink:#000000;", "--brand-secondary-ink:#FFFFFF;", "--brand-accent-ink:#FFFFFF;")) {
            assertTrue(css.toLowerCase().contains(declaration.toLowerCase()), "missing " + declaration + " in " + css);
        }
    }

    // @spec WEB-BRAND-008
    @Test
    void fillEscapesValuesAndReplacesEachPlaceholderOnce() {
        Branding b = from(Map.of("BRAND_NAME", "<b>\"Kind\" & 'Co'</b>", "BRAND_TAGLINE", "{{brand.name}} & {{brand.logo}}",
                "BRAND_LOGO_URL", "/logo.svg?a=1&b=\"2\"", "BRAND_COLOUR_PRIMARY", "#123456"));
        String filled = b.fill("<title>{{brand.name}}</title><p>{{brand.tagline}}</p><img src=\"{{brand.logo}}\">"
                + "<meta content=\"{{brand.primary}}\"><h1>{{brand.name}}</h1>");
        assertEquals("<title>&lt;b&gt;&quot;Kind&quot; &amp; &#39;Co&#39;&lt;/b&gt;</title>"
                + "<p>{{brand.name}} &amp; {{brand.logo}}</p>"
                + "<img src=\"/logo.svg?a=1&amp;b=&quot;2&quot;\">"
                + "<meta content=\"#123456\">"
                + "<h1>&lt;b&gt;&quot;Kind&quot; &amp; &#39;Co&#39;&lt;/b&gt;</h1>", filled);
        assertFalse(filled.contains("<b>"), filled);
    }
}

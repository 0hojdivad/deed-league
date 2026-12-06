package deedleague.webclient;

import org.springframework.web.util.HtmlUtils;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The app's brand: name, tagline, colours and logo, read from the {@code BRAND_*} variables with
 * defaults. Design: docs/intent/web-client/web-client-design.md § Branding
 */
public record Branding(String name, String tagline, String primaryColour, String secondaryColour, String accentColour,
                       String logoUrl) {

    public static final String NAME = "BRAND_NAME";
    public static final String TAGLINE = "BRAND_TAGLINE";
    public static final String PRIMARY = "BRAND_COLOUR_PRIMARY";
    public static final String SECONDARY = "BRAND_COLOUR_SECONDARY";
    public static final String ACCENT = "BRAND_COLOUR_ACCENT";
    public static final String LOGO = "BRAND_LOGO_URL";

    private static final Pattern COLOUR = Pattern.compile("#[0-9A-Fa-f]{6}");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{brand\\.(name|tagline|logo|primary)}}");

    /**
     * Reads the branding variables through {@code variables} (null for unset), applying defaults.
     *
     * @throws IllegalStateException naming the variable, for a colour or logo of the wrong form
     */
    // @spec WEB-BRAND-001, WEB-BRAND-002, WEB-BRAND-003, WEB-BRAND-004
    public static Branding from(Function<String, String> variables) {
        Function<String, String> read = variable -> {
            String value = variables.apply(variable);
            return value == null || value.isBlank() ? null : value.strip();
        };
        String name = orDefault(read.apply(NAME), "DeedLeague");
        String tagline = orDefault(read.apply(TAGLINE), "Track your good deeds and see who is the best");
        String primary = colour(PRIMARY, read.apply(PRIMARY), "#9B5DE5");
        String secondary = colour(SECONDARY, read.apply(SECONDARY), "#FF8C42");
        String accent = colour(ACCENT, read.apply(ACCENT), "#3A86FF");
        String logo = read.apply(LOGO);
        if (logo == null) {
            logo = "/brand/logo.svg";
        } else if (!isSitePath(logo) && !isHttpsAddress(logo)) {
            throw new IllegalStateException(LOGO + " must be a path on this site starting with / or an https:// address");
        }
        return new Branding(name, tagline, primary, secondary, accent, logo);
    }

    private static String orDefault(String value, String fallback) {
        return value == null ? fallback : value;
    }

    private static String colour(String variable, String value, String fallback) {
        if (value == null) {
            return fallback;
        }
        if (!COLOUR.matcher(value).matches()) {
            throw new IllegalStateException(variable + " must be a colour written #RRGGBB");
        }
        return value;
    }

    /** A path on this site; "//" and "/\" are read by browsers as addresses on another site. */
    private static boolean isSitePath(String value) {
        return value.startsWith("/") && !value.startsWith("//") && !value.startsWith("/\\");
    }

    private static boolean isHttpsAddress(String value) {
        if (!value.startsWith("https://")) {
            return false;
        }
        try {
            URI uri = new URI(value);
            return uri.getHost() != null && !uri.getHost().isEmpty();
        } catch (URISyntaxException e) {
            return false;
        }
    }

    /** Black or white, whichever has the higher WCAG contrast ratio against {@code colour}. */
    // @spec WEB-BRAND-011
    public static String ink(String colour) {
        double l = luminance(colour);
        double againstBlack = (l + 0.05) / 0.05;
        double againstWhite = 1.05 / (l + 0.05);
        return againstBlack > againstWhite ? "#000000" : "#FFFFFF";
    }

    private static double luminance(String colour) {
        int rgb = Integer.parseInt(colour.substring(1), 16);
        return 0.2126 * channel(rgb >> 16 & 255) + 0.7152 * channel(rgb >> 8 & 255) + 0.0722 * channel(rgb & 255);
    }

    private static double channel(int value) {
        double c = value / 255.0;
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** The content of {@code /brand.css}: the colours and their inks as custom properties. */
    // @spec WEB-BRAND-010, WEB-BRAND-011
    public String css() {
        return ":root {\n"
                + "  --brand-primary: " + primaryColour + ";\n"
                + "  --brand-secondary: " + secondaryColour + ";\n"
                + "  --brand-accent: " + accentColour + ";\n"
                + "  --brand-primary-ink: " + ink(primaryColour) + ";\n"
                + "  --brand-secondary-ink: " + ink(secondaryColour) + ";\n"
                + "  --brand-accent-ink: " + ink(accentColour) + ";\n"
                + "}\n";
    }

    /**
     * Replaces each placeholder in {@code template} once with its HTML-escaped value. Inserted values
     * are never searched for further placeholders.
     */
    // @spec WEB-BRAND-008
    public String fill(String template) {
        Map<String, String> values = Map.of("name", name, "tagline", tagline, "logo", logoUrl, "primary", primaryColour);
        Matcher m = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            m.appendReplacement(out, Matcher.quoteReplacement(HtmlUtils.htmlEscape(values.get(m.group(1)), "UTF-8")));
        }
        m.appendTail(out);
        return out.toString();
    }
}

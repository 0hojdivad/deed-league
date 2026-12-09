package deedleague.webclient;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Extra {@code <head>} markup for a particular request of the page, such as a link preview. Other
 * components provide it; {@link BrandedPage} inserts whatever they return, which must already be
 * HTML-escaped.
 */
public interface PageHead {

    /** Markup for this request's page head, or an empty string. */
    String headFor(HttpServletRequest request);
}

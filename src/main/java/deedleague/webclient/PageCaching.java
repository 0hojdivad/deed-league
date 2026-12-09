package deedleague.webclient;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

/**
 * The page (at every view's path), its script and its stylesheets are served with {@code Cache-Control: no-cache}, so after
 * a deploy or a branding change browsers check for the new version instead of using a cached old
 * one. The font never changes under the same name, so it is cached for a year. Set before anything
 * else writes headers, so Spring Security's default cache headers leave them alone.
 */
// @spec WEB-PAGE-002, WEB-PAGE-006, WEB-ROUTE-001
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class PageCaching extends OncePerRequestFilter {

    private static final Set<String> PAGE_FILES = Set.of("/", "/index.html", "/friends", "/deeds", "/groups", "/app.js", "/styles.css", "/brand.css");
    private static final String JOIN = "/join/";
    private static final String GROUP = "/groups/";
    private static final String FONTS = "/fonts/";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        if (PAGE_FILES.contains(path) || path.startsWith(JOIN) || (path.startsWith(GROUP) && path.indexOf('/', GROUP.length()) < 0)) {
            response.setHeader("Cache-Control", "no-cache");
        } else if (path.startsWith(FONTS) && path.endsWith(".woff2")) {
            response.setHeader("Cache-Control", "public, max-age=31536000, immutable");
        }
        chain.doFilter(request, response);
    }
}

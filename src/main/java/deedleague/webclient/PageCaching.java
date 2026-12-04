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
 * The page and its script are served with {@code Cache-Control: no-cache}, so after a deploy
 * browsers check for the new version instead of running a cached old one. Set before anything
 * else writes headers, so Spring Security's default cache headers leave it alone.
 */
// @spec WEB-PAGE-001, WEB-PAGE-002
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class PageCaching extends OncePerRequestFilter {

    private static final Set<String> PAGE_FILES = Set.of("/", "/index.html", "/app.js");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (PAGE_FILES.contains(request.getRequestURI())) {
            response.setHeader("Cache-Control", "no-cache");
        }
        chain.doFilter(request, response);
    }
}

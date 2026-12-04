package deedleague.platform;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Map;

/**
 * Error responses: under {@code /api}, the {@code {"error": "<code>"}} shape with no internal
 * detail; elsewhere, a bare status.
 */
// @spec PLAT-ERR-001, PLAT-ERR-002, PLAT-ERR-003
@RestControllerAdvice
public class ApiErrors {

    private static final Logger log = LoggerFactory.getLogger(ApiErrors.class);

    /** The body every API error uses. */
    public static Map<String, String> body(String code) {
        return Map.of("error", code);
    }

    private static boolean isApi(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return path.equals("/api") || path.startsWith("/api/");
    }

    private static ResponseEntity<Object> respond(HttpServletRequest request, HttpStatus status, String code) {
        if (!isApi(request)) {
            return ResponseEntity.status(status).build();
        }
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(body(code));
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<Object> notFound(HttpServletRequest request) {
        return respond(request, HttpStatus.NOT_FOUND, "not_found");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> unexpected(HttpServletRequest request, Exception e) {
        log.error("Unexpected error handling {} {}", request.getMethod(), request.getRequestURI(), e);
        return respond(request, HttpStatus.INTERNAL_SERVER_ERROR, "internal_error");
    }
}
